package com.openschedule.app

// Adapted from Mika cap/phone/setup/ShizukuController.kt (Apache-2.0).
// The official client owns pairing. XiaoU never collects pairing codes or accepts shell commands.
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.openschedule.agent.AgentHost
import kotlinx.coroutines.CancellationException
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
    Text("Android 11 及以上可在官方 Shizuku 客户端完成无线调试配对。配对码只在客户端填写。授权可授予较高系统权限，目前仅用于检查服务身份，校园功能无需此权限。")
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
        Text("仅执行一次 id -u，核对服务身份后断开。不接受自定义命令。")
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
        }, enabled = !checking) { Text("执行只读自检") }
    }
    TextButton({ state = connection(context); note = "状态已刷新。" }, enabled = !checking) { Text("检查连接") }
    if (note.isNotEmpty()) Text(note)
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
    Text("在系统设置中选择小U作为默认数字助理。设备支持时，从助理快捷键唤起可预览系统提供的当前屏幕截图。点击「在小U查看」后进入对话，仍须手动点「发送」才会把截图交给模型。电源键和截图支持因系统而异。普通问答不需要授权。")
    Button({ runCatching { context.startActivity(role.settingsIntent(context)) }.onFailure { failed = true } }) { Text("打开系统助理设置") }
    if (failed) Text("请在系统设置中搜索「默认应用」。")
}