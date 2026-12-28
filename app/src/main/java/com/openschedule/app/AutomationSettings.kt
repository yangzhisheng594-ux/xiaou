package com.openschedule.app

// 小U「权限与自动化」：复用 Mika 的 SystemPermissions / 沙箱状态，把手机自动化必需的系统权限、
// 终端沙箱运行环境集中到一页里检查与开启。不复制 Mika 页面。
import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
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
import kotlinx.coroutines.launch

private fun permissionTitle(p: SystemPermission): String = when (p) {
    SystemPermission.Accessibility -> "无障碍 · 手机自动化"
    SystemPermission.Notifications -> "通知"
    SystemPermission.Battery -> "电池优化白名单"
    SystemPermission.ExactAlarm -> "精确闹钟"
    SystemPermission.NotificationAccess -> "通知使用权（读通知）"
    SystemPermission.Phone -> "电话权限"
    SystemPermission.Contacts -> "通讯录权限"
}

private fun permissionPurpose(p: SystemPermission): String = when (p) {
    SystemPermission.Accessibility -> "读屏、点击、输入等手机自动操作必开，小U 的自动化工具靠它执行。"
    SystemPermission.Notifications -> "任务进度、结果和定时提醒。"
    SystemPermission.Battery -> "后台不被清理，长任务不被系统掐断。"
    SystemPermission.ExactAlarm -> "定时任务准点触发。"
    SystemPermission.NotificationAccess -> "读取通知类工具（通知摘要、提醒提取）需要。"
    SystemPermission.Phone -> "电话、通话相关工具需要。"
    SystemPermission.Contacts -> "联系人相关工具需要。"
}

private fun permissionState(row: PermissionRow, status: SystemStatus): String = when (row.permission) {
    SystemPermission.Accessibility -> when (status.accessibility) {
        AccessibilityState.On -> "已开启"
        AccessibilityState.EnabledNotRunning -> "已选中 · 服务未运行，需关开一次"
        AccessibilityState.Off -> "未开启"
    }
    else -> when (row.level) {
        PermissionLevel.On -> "已开启"
        PermissionLevel.Partly -> "部分 · 电池仍被优化"
        PermissionLevel.Off -> "未开启"
    }
}

private fun permissionOn(row: PermissionRow, status: SystemStatus): Boolean = when (row.permission) {
    SystemPermission.Accessibility -> status.accessibility == AccessibilityState.On
    else -> row.level == PermissionLevel.On
}

@Composable
internal fun AutomationSettings() {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val scope = rememberCoroutineScope()
    val monitor = remember { SystemStatusMonitor(appContext, PhoneServices.of(appContext).shellControl) }
    DisposableEffect(monitor) {
        monitor.start()
        onDispose { monitor.stop() }
    }
    val status by monitor.status.collectAsState()
    val sandbox = remember { SandboxState.get(appContext) }
    val sandboxStatus by sandbox.status.collectAsState()

    val runtimeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        monitor.refresh()
    }
    LifecycleResumeEffect(Unit) {
        monitor.refresh()
        sandbox.refresh()
        onPauseOrDispose { }
    }

    val rows = SystemPermissions.read(appContext, status)
    val missing = rows.count { !permissionOn(it, status) }

    Text("手机自动化", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    Text(if (missing == 0) "自动化所需权限已齐。" else "还有 $missing 项没开。点一行去开启；开完返回本页会自动刷新。")

    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface) {
        Column {
            rows.forEach { row ->
                val on = permissionOn(row, status)
                Row(
                    Modifier.fillMaxWidth().clickable {
                        scope.launch {
                            when (row.permission) {
                                SystemPermission.Accessibility -> {
                                    runCatching { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                                        .onFailure { toast(context, "请到系统设置 · 无障碍里开启小U") }
                                }
                                SystemPermission.NotificationAccess -> {
                                    ListenerComponent.enable(appContext)
                                    runCatching { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
                                        .onFailure { toast(context, "请到系统设置 · 通知使用权里允许小U") }
                                }
                                else -> {
                                    val done = runCatching { SystemPermissions.grantViaHelper(appContext, row.permission) }.getOrDefault(false)
                                    if (done) {
                                        monitor.refresh()
                                        toast(context, "${permissionTitle(row.permission)}已开启")
                                    } else {
                                        fallbackGrant(context, appContext, row.permission, runtimeLauncher)
                                    }
                                }
                            }
                        }
                    }.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(permissionTitle(row.permission), fontWeight = FontWeight.Medium)
                        Text(permissionPurpose(row.permission), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(
                        permissionState(row, status),
                        fontSize = 13.sp,
                        color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    )
                }
                if (row != rows.last()) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.surfaceVariant)
            }
        }
    }
    Text("若点了没跳转或请求框没出现，到系统「应用信息 → 权限」里手动开启。开启「无障碍 · 手机自动化」后，小U 的读屏、点击、输入等工具才能执行。", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

    Text("终端与沙箱", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    when (val sb = sandboxStatus) {
        is SandboxStatus.Ready -> Text(
            "运行环境已就绪（${if (sb.network) "可联网" else "离线"}）" + (sandbox.installedVersion?.let { " · 版本 $it" } ?: ""),
            color = MaterialTheme.colorScheme.primary,
        )
        is SandboxStatus.Installing -> {
            Text("正在准备运行环境 ${sb.percent}% · ${sb.step}")
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        SandboxStatus.NotInstalled -> {
            Text("未安装。小U 的终端、Linux 沙箱和文件类工具需要随包的运行环境（解压约 240MB，只需一次）。")
            Button({ RuntimePreparer.ensure(appContext, retryFailed = true); toast(context, "已开始安装，可留在本页看进度") }) { Text("安装运行环境") }
        }
        is SandboxStatus.Broken -> {
            Text("上次没装完：${sb.reason}")
            Button({ RuntimePreparer.ensure(appContext, retryFailed = true); toast(context, "继续安装中") }) { Text("继续安装") }
        }
        is SandboxStatus.Unsupported -> Text("这台设备不支持沙箱：${sb.reason}")
    }
    if (sandboxStatus is SandboxStatus.Ready) {
        OutlinedButton({ RuntimePreparer.ensure(appContext, retryFailed = true); toast(context, "已检查运行环境") }) { Text("检查运行环境") }
    }
    Text("终端命令由小U 的 Agent 在任务中调用 run_command、读写文件等工具使用，无需手动操作。网页自动化（Skydive）依赖外部账号，本版本未接入。", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

    Spacer(Modifier.height(4.dp))
    DeviceSettings()
}

private fun fallbackGrant(
    context: Context,
    appContext: Context,
    p: SystemPermission,
    launcher: androidx.activity.result.ActivityResultLauncher<Array<String>>,
) {
    when (p) {
        SystemPermission.Notifications -> {
            if (Build.VERSION.SDK_INT >= 33) {
                launcher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
            } else {
                openNotificationSettings(context)
            }
        }
        SystemPermission.Battery -> runCatching {
            context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }.onFailure { toast(context, "请到系统设置 · 电池优化里把「小U」设为不限制") }
        SystemPermission.ExactAlarm -> runCatching {
            context.startActivity(TriggerRuntime.exactAlarmSettings(appContext))
        }.onFailure { toast(context, "请到应用信息里允许闹钟和提醒") }
        SystemPermission.Phone -> launcher.launch(SystemPermissions.PHONE.toTypedArray())
        SystemPermission.Contacts -> launcher.launch(SystemPermissions.CONTACTS.toTypedArray())
        SystemPermission.Accessibility -> runCatching {
            context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }.onFailure { toast(context, "请到系统设置 · 无障碍里开启") }
        SystemPermission.NotificationAccess -> {
            ListenerComponent.enable(appContext)
            runCatching { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
                .onFailure { toast(context, "请到系统设置 · 通知使用权里允许小U") }
        }
    }
}

private fun openNotificationSettings(context: Context) {
    runCatching {
        context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
    }.onFailure { toast(context, "请到应用信息 · 通知里开启") }
}

private fun toast(context: Context, msg: String) {
    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
}