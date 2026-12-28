package com.wangzan101.mika

import android.content.Context
import com.wangzan101.mika.cap.sandbox.BundledRuntime
import com.wangzan101.mika.cap.sandbox.RuntimeDownload
import com.wangzan101.mika.cap.sandbox.RuntimePreparer
import com.wangzan101.mika.cap.sandbox.SandboxState
import com.wangzan101.mika.core.cap.sandbox.SandboxStatus

/** 给小U 的“系统与开发”面板读沙箱运行环境状态、触发按需下载。 */
object XiaouRuntimeBridge {
    data class RuntimeInfo(
        val state: String,
        val percent: Int,
        val detail: String,
        val installed: Boolean,
        val totalBytes: Long,
    )

    private fun app(context: Context): MikaApp? = context.applicationContext as? MikaApp

    fun status(context: Context): RuntimeInfo {
        val a = app(context) ?: return RuntimeInfo("missing", 0, "运行环境未下载", false, BundledRuntime.BYTES)
        val total = BundledRuntime.BYTES
        val cached = RuntimeDownload.isCached(a)
        val state = SandboxState.get(a).status.value
        return when (state) {
            is SandboxStatus.Ready -> RuntimeInfo("ready", 100, "运行环境已就绪", true, total)
            is SandboxStatus.Installing -> RuntimeInfo("installing", state.percent.coerceIn(0, 100), state.step.ifBlank { "正在安装运行环境…" }, false, total)
            is SandboxStatus.NotInstalled -> when {
                RuntimePreparer.current != null || cached ->
                    RuntimeInfo("installing", if (cached) 45 else 5, if (cached) "正在安装运行环境…" else "正在下载运行环境…", false, total)
                else -> RuntimeInfo("missing", 0, "未下载 · 约 ${total / 1024 / 1024}MB", false, total)
            }
            is SandboxStatus.Broken -> RuntimeInfo("broken", 0, "安装中断：${state.reason.ifBlank { "上次没装完" }}", false, total)
            is SandboxStatus.Unsupported -> RuntimeInfo("unsupported", 0, state.reason, false, total)
        }
    }

    fun start(context: Context): Boolean = runCatching {
        val a = context.applicationContext
        RuntimePreparer.ensure(a, retryFailed = true)
        true
    }.getOrDefault(false)
}