package com.openschedule.yuketang

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import kotlin.coroutines.coroutineContext

/**
 * 雨课堂扫码登录的长轮询跑在进程级作用域，不跟页面生命周期绑定：
 * 切去微信后即使 Activity 被回收，只要进程还在就继续等结果；进程被杀则靠已保存的 pending token 回来后重跑。
 *
 * 对齐官方网页版：同一 token 只保持一条 /app-web-login 长连接（最长 180 秒），超时/断线再用同一 token 重连。
 * 认证阶段显式流转（见 YktLoginStage），未知业务码直接 FAILED，不静默当等待；
 * 50201 先试旧密钥，不行交 UI 人工输入 6 位动态码；50202 只提示去官方渠道绑定，绝不自动调 totp/bind 系列接口。
 */
object YktLoginPoller {
    data class State(
        val token: String = "",
        val stage: YktLoginStage = YktLoginStage.IDLE,
        val running: Boolean = false,
        val success: Boolean = false,
        val expired: Boolean = false,
        val error: String? = null,
        val networkError: String? = null,
        val challengeToken: String = "",
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private var job: Job? = null
    private var activeToken: String? = null
    private var startedAt = 0L
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    /** 解析 app-web-login token（JWT）里的 exp；解析失败时按 295 秒兜底。 */
    private fun tokenExpireAt(token: String, now: Long): Long {
        val expMs = runCatching {
            val payload = token.split('.').getOrNull(1) ?: return@runCatching 0L
            val bytes = Base64.decode(payload, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
            val exp = JSONObject(String(bytes)).optLong("exp", 0L)
            if (exp > 0L) exp * 1000L else 0L
        }.getOrDefault(0L)
        return if (expMs in (now + 30_000L)..(now + 310_000L)) expMs else now + 295_000L
    }

    fun start(context: Context, region: YktRegion, token: String) {
        val app = context.applicationContext
        var created: Job? = null
        val begin = System.currentTimeMillis()
        val deadline = tokenExpireAt(token, begin)
        synchronized(lock) {
            if (activeToken == token && job?.isActive == true) return
            job?.cancel()
            activeToken = token
            startedAt = begin
            _state.value = State(token = token, stage = YktLoginStage.WAITING_SCAN, running = true)
            created = scope.launch(start = CoroutineStart.LAZY) { runLoop(app, region, token, deadline) }
            job = created
        }
        created?.start()
    }

    private suspend fun runLoop(app: Context, region: YktRegion, token: String, deadline: Long) {
        val self = coroutineContext[Job]
        val store = YktSessionStore(app)
        var firstFailureAt = 0L
        try {
            while (self?.isActive == true) {
                if (_state.value.success) return
                val remaining = deadline - System.currentTimeMillis()
                if (remaining <= 0L) break
                // 对齐官方网页版：同一 token 单条长连接等满 180 秒，超时续连，绝不在 30 秒空档重连抢一次性确认结果。
                val timeout = remaining.coerceAtMost(180_000L)
                val outcome = try {
                    YktClient.pollLogin(region, token, timeout) { stage -> updateStage(token, stage) }
                } catch (e: YktTransientException) {
                    val now = System.currentTimeMillis()
                    if (firstFailureAt == 0L) firstFailureAt = now
                    if (now - firstFailureAt >= 5_000L) {
                        setNetworkError(token, e.message ?: "登录网络异常，正在重试…")
                    }
                    delay(1_000L)
                    continue
                } catch (e: YktExpiredException) {
                    markExpired(store, token, self)
                    return
                }
                firstFailureAt = 0L
                setNetworkError(token, null)
                when (outcome) {
                    is YktPollResult.Pending -> delay(250L)
                    is YktPollResult.Approved -> {
                        completeSuccess(app, region, token, outcome.sessionId to outcome.user, self)
                        return
                    }
                    is YktPollResult.TotpChallenge -> {
                        handleTotpChallenge(app, region, token, outcome.challengeToken, store, self)
                        return
                    }
                    is YktPollResult.TotpBindRequired -> {
                        markBindRequired(token, self)
                        return
                    }
                }
            }
            markExpired(store, token, self)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            synchronized(lock) {
                if (activeToken == token && !_state.value.success) {
                    store.clearPending()
                    _state.value = State(token = token, stage = YktLoginStage.FAILED, error = e.message ?: "登录失败，请检查网络")
                    activeToken = null
                    if (job === self) job = null
                }
            }
        } finally {
            // 只清理自己这一轮：成功/挑战态收尾会把 job 置空，不能被这里覆盖掉已有状态。
            synchronized(lock) {
                if (job === self) {
                    activeToken = null
                    job = null
                    _state.value = _state.value.copy(running = false)
                }
            }
        }
    }

    /** 50201：先用旧密钥静默试一次；失败或没密钥 → 停在 TOTP_REQUIRED 等用户输入 6 位动态码。 */
    private suspend fun handleTotpChallenge(
        app: Context,
        region: YktRegion,
        token: String,
        challengeToken: String,
        store: YktSessionStore,
        self: Job?,
    ) {
        val secret = store.totpSecret
        if (secret.isNotBlank()) {
            try {
                val result = YktClient.tryTotpSecret(region, challengeToken, secret) { stage -> updateStage(token, stage) }
                if (result != null) {
                    completeSuccess(app, region, token, result, self)
                    return
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: YktTransientException) {
                throw e
            } catch (e: Exception) {
                // 密钥自动验证后换会话失败等：直接失败，让用户刷新或改人工验证。
                synchronized(lock) {
                    if (activeToken == token && !_state.value.success) {
                        _state.value = _state.value.copy(
                            stage = YktLoginStage.FAILED,
                            running = false,
                            error = e.message ?: "动态码验证失败，请刷新二维码重试",
                        )
                        activeToken = null
                        if (job === self) job = null
                    }
                }
                return
            }
        }
        synchronized(lock) {
            if (activeToken == token && !_state.value.success) {
                _state.value = _state.value.copy(
                    stage = YktLoginStage.TOTP_REQUIRED,
                    challengeToken = challengeToken,
                    running = false,
                    networkError = null,
                    error = null,
                )
                activeToken = null
                if (job === self) job = null
            }
        }
    }

    /** 用户在界面输入 6 位动态码后提交：独立任务做 /totp/verify → /pc/web_login → 双重验证。 */
    fun submitTotp(context: Context, region: YktRegion, token: String, challengeToken: String, code: String) {
        val app = context.applicationContext
        var created: Job? = null
        synchronized(lock) {
            val cur = _state.value
            if (cur.token != token || cur.stage != YktLoginStage.TOTP_REQUIRED || cur.running) return
            _state.value = cur.copy(stage = YktLoginStage.VERIFYING, running = true, error = null, networkError = null)
            activeToken = token
            created = scope.launch(start = CoroutineStart.LAZY) {
                val self = coroutineContext[Job]
                try {
                    val result = YktClient.verifyTotp(region, challengeToken, code) { stage -> updateStage(token, stage) }
                    completeSuccess(app, region, token, result, self)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    synchronized(lock) {
                        if (activeToken == token && !_state.value.success) {
                            // 动态码错误 / 网络异常都回到可重输状态（challengeToken 仍保留），用户可重输或刷新二维码。
                            _state.value = _state.value.copy(
                                stage = YktLoginStage.TOTP_REQUIRED,
                                running = false,
                                error = e.message ?: "动态码验证失败，请重新输入",
                            )
                            activeToken = null
                            if (job === self) job = null
                        }
                    }
                }
            }
            job = created
        }
        created?.start()
    }

    private fun markExpired(store: YktSessionStore, token: String, self: Job?) {
        synchronized(lock) {
            if (activeToken == token && !_state.value.success) {
                store.clearPending()
                _state.value = State(token = token, stage = YktLoginStage.EXPIRED, expired = true)
                activeToken = null
                if (job === self) job = null
            }
        }
    }

    private fun markBindRequired(token: String, self: Job?) {
        synchronized(lock) {
            if (activeToken == token && !_state.value.success) {
                // 50202：账号还没绑定动态码验证器。小U 不自动调 totp/bind/init+confirm（协议未经验证，不能替用户绑定验证器）。
                _state.value = _state.value.copy(
                    stage = YktLoginStage.TOTP_BIND_REQUIRED,
                    running = false,
                    networkError = null,
                    error = "该账号尚未绑定雨课堂动态码验证器。请先到雨课堂官方网页/客户端开启并绑定验证器，再回来刷新二维码登录。",
                )
                activeToken = null
                if (job === self) job = null
            }
        }
    }

    private fun updateStage(token: String, stage: YktLoginStage) {
        synchronized(lock) {
            val cur = _state.value
            if (cur.token == token && !cur.success && !cur.expired) {
                _state.value = cur.copy(stage = stage)
            }
        }
    }

    private fun setNetworkError(token: String, message: String?) {
        synchronized(lock) {
            val cur = _state.value
            if (cur.token == token && !cur.success && cur.networkError != message) {
                _state.value = cur.copy(networkError = message)
            }
        }
    }

    private fun completeSuccess(
        app: Context,
        region: YktRegion,
        token: String,
        result: Pair<String, YktUser>,
        sourceJob: Job?,
    ) {
        var mainJob: Job? = null
        synchronized(lock) {
            val cur = _state.value
            if (cur.token != token || cur.success) return
            YktSessionStore(app).apply {
                save(region, result.first, result.second.name, result.second.userId)
                clearPending()
            }
            _state.value = State(token = token, stage = YktLoginStage.AUTHENTICATED, success = true)
            mainJob = job
            activeToken = null
            job = null
            startedAt = 0L
        }
        if (mainJob != null && mainJob !== sourceJob) mainJob?.cancel()
    }

    /**
     * 回到小U时调用 force=false：原长连接还活着就不动它（官方网页版也是同一条连接等满 180 秒），断了才用同一 token 重连。
     * 等待人工输入动态码/去绑定验证器/已失败时不能重开长轮询（token 已确认过一次，重开会拿到失效响应）。
     * 用户点「刷新二维码」时直接换新 token，不走这里。
     */
    fun recheck(context: Context, region: YktRegion, token: String, force: Boolean = false) {
        val st = _state.value
        val waitingUser = st.stage == YktLoginStage.TOTP_REQUIRED ||
            st.stage == YktLoginStage.TOTP_BIND_REQUIRED ||
            st.stage == YktLoginStage.FAILED
        if (st.token == token && (st.success || st.expired || waitingUser)) return
        if (force) {
            YktClient.resetConnections()
            synchronized(lock) {
                if (activeToken == token && job?.isActive == true) {
                    job?.cancel()
                    job = null
                    activeToken = null
                }
            }
        }
        start(context, region, token)
    }

    fun cancel() {
        synchronized(lock) {
            job?.cancel()
            job = null
            activeToken = null
            startedAt = 0L
            _state.value = State()
        }
    }
}
