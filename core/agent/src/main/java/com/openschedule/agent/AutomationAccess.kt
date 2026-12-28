package com.openschedule.agent

import android.content.Context
import android.content.Intent
import kotlinx.coroutines.flow.StateFlow

enum class AccessKey {
    ACCESSIBILITY, NOTIFICATIONS, BATTERY, EXACT_ALARM, NOTIFICATION_ACCESS, PHONE, CONTACTS
}

enum class AccessLevel {
    ON, PARTLY, OFF,

    /** 无障碍服务在系统里被选中，但服务没运行（需关开一次）。 */
    ENABLED_NOT_RUNNING,
}

data class AccessItem(val key: AccessKey, val level: AccessLevel)

sealed interface SandboxInfo {
    data class Ready(val network: Boolean, val version: String?) : SandboxInfo
    data class Installing(val percent: Int, val step: String) : SandboxInfo
    data object NotInstalled : SandboxInfo
    data class Broken(val reason: String) : SandboxInfo
    data class Unsupported(val reason: String) : SandboxInfo
}

interface AutomationAccess {
    /** 权限清单的实时状态；[start] 后持续更新。 */
    val state: StateFlow<List<AccessItem>>
    val sandbox: StateFlow<SandboxInfo>
    fun start()
    fun stop()
    fun refresh()
    fun refreshSandbox()
    suspend fun grantViaHelper(context: Context, key: AccessKey): Boolean
    fun exactAlarmSettings(context: Context): Intent
    fun enableNotificationListener(context: Context)
    fun runtimePermissions(key: AccessKey): Array<String>
    fun ensureSandbox(context: Context, retryFailed: Boolean)
}