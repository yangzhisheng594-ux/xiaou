package com.openschedule.yuketang

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 雨课堂扫码登录的长轮询跑在进程级作用域，不跟页面生命周期绑定：
 * 切去微信后即使 Activity 被回收，只要进程还在就继续等结果；进程被杀则靠已保存的 pending token 回来后重跑。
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
    private var job: Job? = null
    private var activeToken: String? = null
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    fun start(context: Context, region: YktRegion, token: String) {
        if (activeToken == token && job?.isActive == true) return
        job?.cancel()
        activeToken = token
        _state.value = State(token = token, running = true)
        val app = context.applicationContext
        val store = YktSessionStore(app)
        job = scope.launch {
            val deadline = System.currentTimeMillis() + 280_000L
            try {
                while (isActive && System.currentTimeMillis() < deadline) {
                    val result = YktClient.pollLogin(region, token)
                    if (result != null) {
                        store.save(region, result.first, result.second.name, result.second.userId)
                        store.clearPending()
                        _state.value = State(token = token, success = true)
                        return@launch
                    }
                    // 长轮询超时通常已过去 35s；服务端异常快速返回时也留一点间隔，避免空转打爆接口。
                    delay(200L)
                }
                if (isActive) {
                    store.clearPending()
                    _state.value = State(token = token, expired = true)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                store.clearPending()
                _state.value = State(token = token, error = e.message ?: "登录失败，请检查网络")
            } finally {
                if (activeToken == token) {
                    activeToken = null
                    job = null
                    _state.value = _state.value.copy(running = false)
                }
            }
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
        activeToken = null
        _state.value = State()
    }
}