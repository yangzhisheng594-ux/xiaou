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
 * 绝不并发第二条探测请求——服务端确认结果只投递一次，两条连接互相抢或某条吞掉异常，页面就永远停在「正在确认登录结果」。
 * 用户回前台/点刷新时，先取消旧连接（可能已被系统掐断），再用同一 token 重新建立唯一一条长连接。
 */
object YktLoginPoller {
    data class State(
        val token: String = "",
        val running: Boolean = false,
        val success: Boolean = false,
        val expired: Boolean = false,
        val error: String? = null,
        val networkError: String? = null,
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
            _state.value = State(token = token, running = true)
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
                // app-web-login 单条长连接会挂起等待确认，单段最多 30 秒，超时后用同一 token 续上。
                val timeout = remaining.coerceAtMost(30_000L)
                val result = try {
                    YktClient.pollLogin(region, token, timeout)
                } catch (e: YktTransientException) {
                    val now = System.currentTimeMillis()
                    if (firstFailureAt == 0L) firstFailureAt = now
                    if (now - firstFailureAt >= 5_000L) {
                        setNetworkError(token, e.message ?: "登录网络异常，正在重试…")
                    }
                    delay(1_000L)
                    continue
                }
                firstFailureAt = 0L
                setNetworkError(token, null)
                if (result != null) {
                    completeSuccess(app, region, token, result, self)
                    return
                }
                if (_state.value.success) return
                // 纯网络超时/抖动：用同一 token 立刻重连；服务端异常快速返回时也留一点间隔，避免空转打爆接口。
                delay(250L)
            }
            synchronized(lock) {
                if (activeToken == token && !_state.value.success) {
                    store.clearPending()
                    _state.value = State(token = token, expired = true)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            synchronized(lock) {
                if (activeToken == token && !_state.value.success) {
                    store.clearPending()
                    _state.value = State(token = token, error = e.message ?: "登录失败，请检查网络")
                }
            }
        } finally {
            // 只清理自己这一轮：成功收尾会把 job 置空，不能被这里覆盖掉 success 状态。
            synchronized(lock) {
                if (job === self) {
                    activeToken = null
                    job = null
                    _state.value = _state.value.copy(running = false)
                }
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
            _state.value = State(token = token, success = true)
            mainJob = job
            activeToken = null
            job = null
            startedAt = 0L
        }
        if (mainJob != null && mainJob !== sourceJob) mainJob?.cancel()
    }

    /**
     * 回到小U时调用 force=false：原长连接还活着就不动它（官方网页版也是同一条连接等满 180 秒），断了才用同一 token 重连。
     * 用户点「刷新登录状态」时调用 force=true：取消当前连接，用同一 token 重新建立唯一一条长连接。
     */
    fun recheck(context: Context, region: YktRegion, token: String, force: Boolean = false) {
        val st = _state.value
        // 成功/已过期是终态不重开；报错（多为换会话/网络异常）允许重试。
        if (st.token == token && (st.success || st.expired)) return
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
