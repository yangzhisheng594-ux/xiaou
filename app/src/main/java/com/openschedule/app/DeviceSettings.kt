package com.openschedule.app

// Adapted from Mika cap/phone/setup/ShizukuController.kt (Apache-2.0).
// The official client owns pairing. XiaoU never collects pairing codes or accepts shell commands.
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.openschedule.agent.AgentHost
import com.openschedule.core.ui.XiaouLoader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import rikka.shizuku.Shizuku

private const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
private const val REQUEST = 341

private data class ShizukuConnection(
    val installed: Boolean,
    val running: Boolean,
    val permissionGranted: Boolean,
) {
    val ready: Boolean get() = running && permissionGranted
}

private fun connection(context: Context): ShizukuConnection {
    val running = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
    val installed = running || context.packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE) != null
    val permissionGranted = running && runCatching {
        !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)
    return ShizukuConnection(installed, running, permissionGranted)
}

@Composable
internal fun DeviceSettings() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val agent = remember { AgentHost.of(context.applicationContext) }
    var checking by remember { mutableStateOf(false) }
    var state by remember { mutableStateOf(connection(context)) }
    var note by remember { mutableStateOf("") }
    LifecycleResumeEffect(Unit) {
        state = connection(context)
        onPauseOrDispose { }
    }
    DisposableEffect(Unit) {
        val received = Shizuku.OnBinderReceivedListener { state = connection(context) }
        val dead = Shizuku.OnBinderDeadListener { state = connection(context); note = "服务已断开。" }
        val permission = Shizuku.OnRequestPermissionResultListener { code, _ ->
            if (code == REQUEST) state = connection(context)
        }
        Shizuku.addBinderReceivedListenerSticky(received)
        Shizuku.addBinderDeadListener(dead)
        Shizuku.addRequestPermissionResultListener(permission)
        onDispose {
            Shizuku.removeBinderReceivedListener(received)
            Shizuku.removeBinderDeadListener(dead)
            Shizuku.removeRequestPermissionResultListener(permission)
        }
    }
    Text(when {
        !state.installed -> "未找到 Shizuku 客户端"
        !state.running -> "已安装，服务尚未运行"
        !state.permissionGranted -> "服务运行中，小U尚未授权"
        else -> "已连接并授权"
    }, style = MaterialTheme.typography.titleMedium)
    OutlinedButton({
        val intent = context.packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE)
            ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/zh-hans/guide/setup/"))
        runCatching { context.startActivity(intent) }.onFailure { note = "无法打开客户端或官网，请检查系统浏览器。" }
    }) { Text(if (state.installed) "打开 Shizuku" else "查看官方配对指南") }
    if (state.running && !state.ready) Button({
        runCatching {
            if (!Shizuku.isPreV11() && !Shizuku.shouldShowRequestPermissionRationale()) Shizuku.requestPermission(REQUEST)
            else note = "请在新版 Shizuku 客户端手动管理授权。"
        }.onFailure { note = "无法请求授权，请检查客户端。" }
    }) { Text("请求 Shizuku 授权") }
    if (state.ready) {
        OutlinedButton({
            checking = true
            note = "正在检查…"
            scope.launch {
                try {
                    note = when (agent.device.verifyShellIdentity(context.applicationContext)) {
                        2000 -> "只读命令验证通过 · ADB"
                        0 -> "只读命令验证通过 · Root"
                        else -> "未验证服务身份，请检查客户端版本和连接。"
                    }
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { note = "检查未通过，请核对 Shizuku 授权和版本。" }
                finally { checking = false; state = connection(context) }
            }
        }, enabled = !checking) {
            if (checking) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    XiaouLoader(size = 16.dp)
                    Text("正在检查…")
                }
            } else {
                Text("执行只读自检")
            }
        }
    }
    TextButton({ state = connection(context); note = "状态已刷新。" }, enabled = !checking) { Text("检查连接") }
    if (note.isNotEmpty()) Text(note)
}

/** 系统与开发能力：复用 Mika 的终端/沙箱，运行环境按需下载，不塞进首次安装包。 */
@Composable
internal fun SystemDevSettings() {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val agent = remember { AgentHost.of(appContext) }
    var status by remember { mutableStateOf(agent.device.runtimeStatus(appContext)) }
    var starting by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            status = agent.device.runtimeStatus(appContext)
            delay(700)
        }
    }
    Text("系统与开发能力", style = MaterialTheme.typography.titleMedium)
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                when (status.state) {
                    "ready" -> "运行环境已就绪"
                    "installing" -> "运行环境下载/安装中 ${status.percent}%"
                    "broken" -> "运行环境安装中断"
                    "unsupported" -> "当前设备不支持终端沙箱"
                    else -> "运行环境未下载"
                },
                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
            )
            if (status.detail.isNotBlank()) Text(status.detail, style = MaterialTheme.typography.bodySmall)
            if (status.state == "installing") {
                LinearProgressIndicator(progress = { status.percent.coerceIn(0, 100) / 100f }, modifier = Modifier.fillMaxWidth())
            }
            if (status.state != "ready" && status.state != "unsupported") {
                Button(
                    onClick = {
                        starting = true
                        val ok = agent.device.startRuntimeDownload(appContext)
                        if (!ok) starting = false
                        status = agent.device.runtimeStatus(appContext)
                    },
                    enabled = !starting && status.state != "installing",
                ) {
                    Text(
                        when {
                            status.state == "installing" -> "正在处理…"
                            status.state == "broken" -> "重新下载并修复"
                            status.state == "missing" && status.detail.contains("未下载") && status.percent == 0 ->
                                "下载运行环境（约 ${(status.totalBytes / 1024 / 1024).coerceAtLeast(1)}MB）"
                            else -> "安装运行环境"
                        },
                    )
                }
            }
            Text(
                when (status.state) {
                    "ready" -> "终端和系统工具现在可直接使用。"
                    "installing" -> "保持小U 在前台或后台运行即可，下载完成后状态会自动更新。"
                    "broken" -> "点击重新下载会从头校验并恢复运行环境。"
                    "unsupported" -> "这台设备缺少 arm64-v8a，无法运行终端沙箱。"
                    else -> "不下载也不影响聊天、课表、雨课堂和校园功能。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun AssistantRoleSettings() {
    val context = LocalContext.current
    val role = remember { AgentHost.of(context.applicationContext).assistantRole }
    var selected by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        selected = role.held(context)
        onPauseOrDispose { }
    }
    Text(if (selected) "小U是当前默认助理" else "由你选择默认助理", style = MaterialTheme.typography.titleMedium)
    Button({ runCatching { context.startActivity(role.settingsIntent(context)) }.onFailure { failed = true } }) { Text("打开系统助理设置") }
}