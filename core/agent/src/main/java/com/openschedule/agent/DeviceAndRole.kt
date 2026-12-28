package com.openschedule.agent

import android.content.Context
import android.content.Intent

interface DefaultAssistantRole {
    fun held(context: Context): Boolean
    fun settingsIntent(context: Context): Intent
}

/** 系统与开发能力（终端/沙箱）按需运行环境状态，不把大文件放进首次安装包。 */
data class AgentRuntimeStatus(
    val state: String,
    val percent: Int = 0,
    val detail: String = "",
    val installed: Boolean = false,
    val totalBytes: Long = 0L,
)

interface DeviceAccess {
    /** 以只读方式核对 shell 服务身份：成功返回 0（Root）或 2000（ADB），否则 null。 */
    suspend fun verifyShellIdentity(context: Context): Int?

    /** 终端/沙箱运行环境（Alpine rootfs）当前状态；按需下载，首次用到才需要。 */
    fun runtimeStatus(context: Context): AgentRuntimeStatus = AgentRuntimeStatus("missing")

    /** 开始或继续下载/安装运行环境，返回是否已提交任务。 */
    fun startRuntimeDownload(context: Context): Boolean = false
}