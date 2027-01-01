package com.openschedule.adapter.xiaou

import android.Manifest
import android.content.Context
import android.content.Intent
import com.openschedule.agent.AccessItem
import com.openschedule.agent.AccessKey
import com.openschedule.agent.AccessLevel
import com.openschedule.agent.AutomationAccess
import com.openschedule.agent.SandboxInfo
import com.wangzan101.mika.cap.phone.PhoneServices
import com.wangzan101.mika.cap.sandbox.RuntimePreparer
import com.wangzan101.mika.cap.sandbox.SandboxState
import com.wangzan101.mika.core.cap.sandbox.SandboxStatus
import com.wangzan101.mika.proactive.ListenerComponent
import com.wangzan101.mika.settings.AccessibilityState
import com.wangzan101.mika.settings.PermissionLevel
import com.wangzan101.mika.settings.PermissionRow
import com.wangzan101.mika.settings.SystemPermission
import com.wangzan101.mika.settings.SystemPermissions
import com.wangzan101.mika.settings.SystemStatus
import com.wangzan101.mika.settings.SystemStatusMonitor
import com.wangzan101.mika.task.TriggerRuntime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class XiaouAutomation(context: Context) : AutomationAccess {
    private val app = context.applicationContext
    private val monitor = SystemStatusMonitor(app, PhoneServices.of(app).shellControl)
    private val sandboxState = SandboxState.get(app)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(snapshot(monitor.status.value))
    override val state: StateFlow<List<AccessItem>> = _state.asStateFlow()

    private val _sandbox = MutableStateFlow(sandboxInfo())
    override val sandbox: StateFlow<SandboxInfo> = _sandbox.asStateFlow()

    private var collector: Job? = null

    init {
        scope.launch { sandboxState.status.collect { _sandbox.value = sandboxInfo() } }
    }

    override fun start() {
        monitor.start()
        if (collector == null) {
            collector = scope.launch { monitor.status.collect { _state.value = snapshot(it) } }
        }
        _state.value = snapshot(monitor.status.value)
    }

    override fun stop() {
        collector?.cancel()
        collector = null
        monitor.stop()
    }

    override fun refresh() {
        monitor.refresh()
        _state.value = snapshot(monitor.status.value)
    }

    override fun refreshSandbox() {
        sandboxState.refresh()
        _sandbox.value = sandboxInfo()
    }

    override suspend fun grantViaHelper(context: Context, key: AccessKey): Boolean =
        SystemPermissions.grantViaHelper(context.applicationContext, permission(key))

    override fun exactAlarmSettings(context: Context): Intent =
        TriggerRuntime.exactAlarmSettings(context.applicationContext)

    override fun enableNotificationListener(context: Context) =
        ListenerComponent.enable(context.applicationContext)

    override fun runtimePermissions(key: AccessKey): Array<String> = when (key) {
        AccessKey.NOTIFICATIONS -> arrayOf(Manifest.permission.POST_NOTIFICATIONS)
        AccessKey.PHONE -> SystemPermissions.PHONE.toTypedArray()
        AccessKey.CONTACTS -> SystemPermissions.CONTACTS.toTypedArray()
        else -> emptyArray()
    }

    override fun ensureSandbox(context: Context, retryFailed: Boolean) {
        RuntimePreparer.ensure(context.applicationContext, retryFailed)
    }

    private fun snapshot(status: SystemStatus): List<AccessItem> =
        SystemPermissions.read(app, status).map { row -> item(row, status) }

    private fun item(row: PermissionRow, status: SystemStatus): AccessItem = when (row.permission) {
        SystemPermission.Accessibility -> AccessItem(
            AccessKey.ACCESSIBILITY,
            when (status.accessibility) {
                AccessibilityState.On -> AccessLevel.ON
                AccessibilityState.EnabledNotRunning -> AccessLevel.ENABLED_NOT_RUNNING
                AccessibilityState.Off -> AccessLevel.OFF
            },
        )
        else -> AccessItem(
            row.permission.toKey(),
            when (row.level) {
                PermissionLevel.On -> AccessLevel.ON
                PermissionLevel.Partly -> AccessLevel.PARTLY
                PermissionLevel.Off -> AccessLevel.OFF
            },
        )
    }

    private fun sandboxInfo(): SandboxInfo = when (val status = sandboxState.status.value) {
        is SandboxStatus.Ready -> SandboxInfo.Ready(status.network, sandboxState.installedVersion)
        is SandboxStatus.Installing -> SandboxInfo.Installing(status.percent, status.step)
        SandboxStatus.NotInstalled -> SandboxInfo.NotInstalled
        is SandboxStatus.Broken -> SandboxInfo.Broken(status.reason)
        is SandboxStatus.Unsupported -> SandboxInfo.Unsupported(status.reason)
    }

    private fun permission(key: AccessKey): SystemPermission = when (key) {
        AccessKey.ACCESSIBILITY -> SystemPermission.Accessibility
        AccessKey.NOTIFICATIONS -> SystemPermission.Notifications
        AccessKey.BATTERY -> SystemPermission.Battery
        AccessKey.EXACT_ALARM -> SystemPermission.ExactAlarm
        AccessKey.NOTIFICATION_ACCESS -> SystemPermission.NotificationAccess
        AccessKey.PHONE -> SystemPermission.Phone
        AccessKey.CONTACTS -> SystemPermission.Contacts
    }

    private fun SystemPermission.toKey(): AccessKey = when (this) {
        SystemPermission.Accessibility -> AccessKey.ACCESSIBILITY
        SystemPermission.Notifications -> AccessKey.NOTIFICATIONS
        SystemPermission.Battery -> AccessKey.BATTERY
        SystemPermission.ExactAlarm -> AccessKey.EXACT_ALARM
        SystemPermission.NotificationAccess -> AccessKey.NOTIFICATION_ACCESS
        SystemPermission.Phone -> AccessKey.PHONE
        SystemPermission.Contacts -> AccessKey.CONTACTS
    }
}