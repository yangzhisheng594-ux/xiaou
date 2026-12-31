package com.openschedule.yuketang

import android.content.Context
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
import kotlin.coroutines.coroutineContext

/**
 * 雨课堂扫码登录的长轮询跑在进程级作用域，不跟页面生命周期绑定：
 * 切去微信后即使 Activity 被回收，只要进程还在就继续等结果；进程被杀则靠已保存的 pending token 回来后重跑。
 *
 * 关键约束：服务端一条长轮询会挂起最多 180 秒，确认结果只投递给当时存活的等待连接。
 * 因此回前台/点刷新只能「另起一条探测请求」，绝不能取消正在等待的原连接，否则确认结果会丢失、页面永远停在等待中。
 */
object YktLoginPoller {
    data class State(
        val token: String = "",
        val running: Boolean = false,
        val success: Boolean = false,
        val expired: Boolean = false,
        val error: String? = null,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private var job: Job? = null
    private var activeToken: String? = null
    private var startedAt = 0L
    private var lastProbeAt = 0L
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    fun start(context: Context, region: YktRegion, token: String) {
        val app = context.applicationContext
        var created: Job? = null
        val begin = System.currentTimeMillis()
        synchronized(lock) {
            if (activeToken == token && job?.isActive == true) return
            job?.cancel()
            activeToken = token
            startedAt = begin
            lastProbeAt = 0L
            _state.value = State(token = token, running = true)
            created = scope.launch(start = CoroutineStart.LAZY) { runLoop(app, region, token, begin) }
            job = created
        }
        created?.start()
    }

    private suspend fun runLoop(app: Context, region: YktRegion, token: String, begin: Long) {
        val self = coroutineContext[Job]
        val store = YktSessionStore(app)
        val deadline = begin + 280_000L
        try {
            while (self?.isActive == true && System.currentTimeMillis() < deadline) {
                if (_state.value.success) return
                val remaining = deadline - System.currentTimeMillis()
                // 和官方网页版 login.ts 的 POLL_TIMEOUT_MS=35s 对齐：长轮询按 35 秒一轮重连，
                // 不把连接挂 180 秒（退后台再回来时旧 socket 可能已被系统掐断却迟迟不返回，页面看着像没扫）。
                val timeout = remaining.coerceAtMost(35_000L).coerceAtLeast(3_000L)
                val result = YktClient.pollLogin(region, token, timeout)
                if (result != null) {
                    completeSuccess(app, region, token, result, self)
                    return
                }
                if (_state.value.success) return
                // 服务端异常快速返回时也留一点间隔，避免空转打爆接口。
                delay(200L)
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
     * 回到小U或点「刷新登录状态」时调用：
     * 原长轮询仍在跑就保持不动，只并发补一条 25 秒的探测请求（3 秒内不重复）；
     * 原轮询已结束（如切后台被系统掐断）才重新启动完整轮询。
     */
    fun recheck(context: Context, region: YktRegion, token: String, force: Boolean = false) {
        val st = _state.value
        // 成功/已过期是终态不重开；报错（多为切后台时网络被掐断）允许重试。
        if (st.token == token && (st.success || st.expired)) return
        val app = context.applicationContext
        val now = System.currentTimeMillis()
        var launchProbe = false
        synchronized(lock) {
            if (activeToken == token && job?.isActive == true) {
                if (!force && now - lastProbeAt < 3_000L) return
                lastProbeAt = now
                launchProbe = true
            }
        }
        if (launchProbe) {
            scope.launch {
                val result = runCatching { YktClient.pollLogin(region, token, 15_000L) }.getOrNull()
                if (result != null) completeSuccess(app, region, token, result, coroutineContext[Job])
            }
            return
        }
        start(context, region, token)
    }

    fun cancel() {
        synchronized(lock) {
            job?.cancel()
            job = null
            activeToken = null
            startedAt = 0L
            lastProbeAt = 0L
            _state.value = State()
        }
    }
}
