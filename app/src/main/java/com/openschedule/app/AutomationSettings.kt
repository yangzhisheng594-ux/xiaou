package com.openschedule.app

// 小U「权限与自动化」：经 Agent 端口检查并开启手机自动化必需的系统权限、终端沙箱运行环境。
// 系统状态与授权动作由引擎适配层实现，小U 只负责展示与引导。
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
import com.openschedule.agent.AccessItem
import com.openschedule.agent.AccessKey
import com.openschedule.agent.AccessLevel
import com.openschedule.agent.AgentHost
import com.openschedule.agent.AutomationAccess
import com.openschedule.agent.SandboxInfo
import kotlinx.coroutines.launch

private fun permissionTitle(p: AccessKey): String = when (p) {
    AccessKey.ACCESSIBILITY -> "无障碍 · 手机自动化"
    AccessKey.NOTIFICATIONS -> "通知"
    AccessKey.BATTERY -> "电池优化白名单"
    AccessKey.EXACT_ALARM -> "精确闹钟"
    AccessKey.NOTIFICATION_ACCESS -> "通知使用权（读通知）"
    AccessKey.PHONE -> "电话权限"
    AccessKey.CONTACTS -> "通讯录权限"
}

private fun permissionPurpose(p: AccessKey): String = when (p) {
    AccessKey.ACCESSIBILITY -> "读屏、点击、输入等手机自动操作必开，小U 的自动化工具靠它执行。"
    AccessKey.NOTIFICATIONS -> "任务进度、结果和定时提醒。"
    AccessKey.BATTERY -> "后台不被清理，长任务不被系统掐断。"
    AccessKey.EXACT_ALARM -> "定时任务准点触发。"
    AccessKey.NOTIFICATION_ACCESS -> "读取通知类工具（通知摘要、提醒提取）需要。"
    AccessKey.PHONE -> "电话、通话相关工具需要。"
    AccessKey.CONTACTS -> "联系人相关工具需要。"
}

private fun permissionState(item: AccessItem): String = when (item.key) {
    AccessKey.ACCESSIBILITY -> when (item.level) {
        AccessLevel.ON -> "已开启"
        AccessLevel.ENABLED_NOT_RUNNING -> "已选中 · 服务未运行，需关开一次"
        else -> "未开启"
    }
    else -> when (item.level) {
        AccessLevel.ON -> "已开启"
        AccessLevel.PARTLY -> "部分 · 电池仍被优化"
        else -> "未开启"
    }
}

@Composable
internal fun AutomationSettings() {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val scope = rememberCoroutineScope()
    val automation = remember { AgentHost.of(appContext).automation }
    DisposableEffect(automation) {
        automation.start()
        onDispose { automation.stop() }
    }
    val rows by automation.state.collectAsState()
    val sandboxStatus by automation.sandbox.collectAsState()

    val runtimeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        automation.refresh()
    }
    LifecycleResumeEffect(Unit) {
        automation.refresh()
        automation.refreshSandbox()
        onPauseOrDispose { }
    }

    val missing = rows.count { it.level != AccessLevel.ON }

    Text("手机自动化", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    Text(if (missing == 0) "自动化所需权限已齐。" else "还有 $missing 项没开。点一行去开启；开完返回本页会自动刷新。")

    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface) {
        Column {
            rows.forEach { row ->
                val on = row.level == AccessLevel.ON
                Row(
                    Modifier.fillMaxWidth().clickable {
                        scope.launch {
                            when (row.key) {
                                AccessKey.ACCESSIBILITY -> {
                                    runCatching { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                                        .onFailure { toast(context, "请到系统设置 · 无障碍里开启小U") }
                                }
                                AccessKey.NOTIFICATION_ACCESS -> {
                                    automation.enableNotificationListener(appContext)
                                    runCatching { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
                                        .onFailure { toast(context, "请到系统设置 · 通知使用权里允许小U") }
                                }
                                else -> {
                                    val done = runCatching { automation.grantViaHelper(appContext, row.key) }.getOrDefault(false)
                                    if (done) {
                                        automation.refresh()
                                        toast(context, "${permissionTitle(row.key)}已开启")
                                    } else {
                                        fallbackGrant(context, appContext, row.key, launcher = runtimeLauncher, automation = automation)
                                    }
                                }
                            }
                        }
                    }.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(permissionTitle(row.key), fontWeight = FontWeight.Medium)
                        Text(permissionPurpose(row.key), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(
                        permissionState(row),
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
        is SandboxInfo.Ready -> Text(
            "运行环境已就绪（${if (sb.network) "可联网" else "离线"}）" + (sb.version?.let { " · 版本 $it" } ?: ""),
            color = MaterialTheme.colorScheme.primary,
        )
        is SandboxInfo.Installing -> {
            Text("正在准备运行环境 ${sb.percent}% · ${sb.step}")
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        SandboxInfo.NotInstalled -> {
            Text("未安装。小U 的终端、Linux 沙箱和文件类工具需要随包的运行环境（解压约 240MB，只需一次）。")
            Button({ automation.ensureSandbox(appContext, retryFailed = true); toast(context, "已开始安装，可留在本页看进度") }) { Text("安装运行环境") }
        }
        is SandboxInfo.Broken -> {
            Text("上次没装完：${sb.reason}")
            Button({ automation.ensureSandbox(appContext, retryFailed = true); toast(context, "继续安装中") }) { Text("继续安装") }
        }
        is SandboxInfo.Unsupported -> Text("这台设备不支持沙箱：${sb.reason}")
    }
    if (sandboxStatus is SandboxInfo.Ready) {
        OutlinedButton({ automation.ensureSandbox(appContext, retryFailed = true); toast(context, "已检查运行环境") }) { Text("检查运行环境") }
    }
    Text("终端命令由小U 的 Agent 在任务中调用 run_command、读写文件等工具使用，无需手动操作。网页自动化（Skydive）依赖外部账号，本版本未接入。", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

    Spacer(Modifier.height(4.dp))
    DeviceSettings()
}

private fun fallbackGrant(
    context: Context,
    appContext: Context,
    key: AccessKey,
    launcher: androidx.activity.result.ActivityResultLauncher<Array<String>>,
    automation: AutomationAccess,
) {
    when (key) {
        AccessKey.NOTIFICATIONS -> {
            if (Build.VERSION.SDK_INT >= 33) {
                launcher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
            } else {
                openNotificationSettings(context)
            }
        }
        AccessKey.BATTERY -> runCatching {
            context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }.onFailure { toast(context, "请到系统设置 · 电池优化里把「小U」设为不限制") }
        AccessKey.EXACT_ALARM -> runCatching {
            context.startActivity(automation.exactAlarmSettings(appContext))
        }.onFailure { toast(context, "请到应用信息里允许闹钟和提醒") }
        AccessKey.PHONE -> launcher.launch(automation.runtimePermissions(AccessKey.PHONE))
        AccessKey.CONTACTS -> launcher.launch(automation.runtimePermissions(AccessKey.CONTACTS))
        AccessKey.ACCESSIBILITY -> runCatching {
            context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }.onFailure { toast(context, "请到系统设置 · 无障碍里开启") }
        AccessKey.NOTIFICATION_ACCESS -> {
            automation.enableNotificationListener(appContext)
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