package com.openschedule.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

// Seed once per plugin, respecting subsequent removals; also upgrade installed plugins when
// the APK ships a newer bundled .osplugin (seed prefs alone would keep the stale copy).
internal suspend fun AppGraph.installCampusPlugins(context: Context) = withContext(Dispatchers.IO) {
    val prefs = context.getSharedPreferences("campus_seed", Context.MODE_PRIVATE)
    val packages = context.assets.list("").orEmpty().filter { it.startsWith("hzau.") && it.endsWith(".osplugin") }
    for (asset in packages) {
        val id = asset.substringBefore('-')
        val seeded = prefs.getBoolean(id, false)
        val installed = moduleStore.modules.value.firstOrNull { it.manifest.id == id }
        val shouldInstall = when {
            seeded && installed == null -> false // 用户主动移除过，不重新装回
            installed == null -> true
            else -> {
                val bundledVersion = readBundledPluginVersion(context, asset)
                bundledVersion != null && comparePluginVersions(bundledVersion, installed.manifest.version) > 0
            }
        }
        if (!shouldInstall) continue
        val file = File(context.cacheDir, asset)
        try {
            context.assets.open(asset).use { input -> file.outputStream().use { input.copyTo(it) } }
            if (moduleStore.install(file).isFailure) continue
        } catch (_: java.io.IOException) {
            continue
        } finally { file.delete() }
        prefs.edit().putBoolean(id, true).apply()
    }
    nativePlugins.refresh()
}

private fun readBundledPluginVersion(context: Context, asset: String): String? = runCatching {
    java.util.zip.ZipInputStream(context.assets.open(asset)).use { zip ->
        var entry = zip.nextEntry
        while (entry != null) {
            if (entry.name == "plugin.json") {
                return@use org.json.JSONObject(zip.bufferedReader().readText()).optString("version")
            }
            entry = zip.nextEntry
        }
        null
    }
}.getOrNull()

private fun comparePluginVersions(a: String, b: String): Int {
    val pa = a.removePrefix("v").removePrefix("V").split(".").map { it.toIntOrNull() ?: 0 }
    val pb = b.removePrefix("v").removePrefix("V").split(".").map { it.toIntOrNull() ?: 0 }
    for (i in 0 until maxOf(pa.size, pb.size)) {
        val diff = pa.getOrElse(i) { 0 }.compareTo(pb.getOrElse(i) { 0 })
        if (diff != 0) return diff
    }
    return 0
}

@Composable
internal fun WelcomeSteps(onFinish: (String?) -> Unit) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    val title = listOf("欢迎来到小U", "认识小人偶", "按需开启无障碍")[step]
    val detail = listOf(
        "不登录也能用：手动添加课程、看校历和公告。想自动导入课表，再去「我的 → 设置 → 导入课表」，账号只保存在本机。",
        "拖到顺手的位置，点一下展开对话，长按说话，合上后它就在页面上待命。在「我的」配置模型。发送前请确认内容可交给所选服务商。",
        "普通问答无需授权。使用读屏功能时再开启权限。请勿将验证码、密码或支付信息交给助手。",
    )[step]
    AlertDialog(
        onDismissRequest = { onFinish("home") },
        icon = {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
                Icon(listOf(Icons.Rounded.School, Icons.Rounded.ChatBubble, Icons.Rounded.Security)[step], null,
                    modifier = Modifier.padding(16.dp).size(32.dp))
            }
        },
        title = { Text(title) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(detail, style = MaterialTheme.typography.bodyLarge)
            LinearProgressIndicator(progress = { (step + 1) / 3f }, modifier = Modifier.fillMaxWidth())
        } },
        dismissButton = { TextButton(onClick = { onFinish("home") }) { Text("先逛学堂") } },
        confirmButton = { Button(onClick = { if (step == 2) onFinish("settings") else step++ }) {
            Text(if (step == 2) "去我的" else "下一步")
        } },
    )
}
