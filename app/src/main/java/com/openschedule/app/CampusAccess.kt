package com.openschedule.app

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.wangzan101.mika.cap.phone.a11y.breadthFirst
import com.wangzan101.mika.cap.phone.a11y.passwordInput
import com.wangzan101.mika.core.learn.memory.SensitiveFilter

internal data class CampusAction(val tag: String, val description: String, val input: String? = null)

internal fun campusAction(q: String): CampusAction? {
    val what = q.drop(2).trimStart(' ', '：', ':')
    if (q.startsWith("输入") && what.length in 1..40 && SensitiveFilter.hit(what) == null && !what.contains('\n'))
        return CampusAction("campus_search_field", "将学堂搜索框替换为「$what」", what)
    if (!q.startsWith("点击")) return null
    if (what == "搜索") return CampusAction("campus_search", "打开学堂搜索")
    val tool = learnable.values.singleOrNull { it.title == what } ?: return null
    return CampusAction("campus_${tool.key}", "打开学堂中的「$what」")
}

class CampusAccess : AccessibilityService() {
    companion object {
        internal var connected by mutableStateOf<CampusAccess?>(null)
            private set
    }
    override fun onServiceConnected() { connected = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit
    override fun onUnbind(intent: Intent?): Boolean {
        if (connected === this) connected = null
        return super.onUnbind(intent)
    }
    override fun onDestroy() { if (connected === this) connected = null; super.onDestroy() }

    // On-demand reads only. Do not enumerate text, credentials, web content or other apps.
    internal fun perform(action: CampusAction?): String {
        if (getSystemService(KeyguardManager::class.java).isDeviceLocked) return "设备已锁定，未执行。"
        val root = rootInActiveWindow?.takeIf { it.packageName == packageName } ?: return "请回到小U的学堂页面重试。"
        val labels = learnable.mapKeys { "campus_" + it.key }.mapValues { it.value.title } +
            mapOf("campus_search" to "搜索", "campus_search_field" to "搜索框")
        val nodes = root.breadthFirst(240).filter { n ->
            n.packageName == packageName && n.isVisibleToUser && n.isEnabled && !n.isPassword &&
                !passwordInput(n.inputType) && n.viewIdResourceName in labels
        }.toList()
        if (nodes.isEmpty()) return "没有找到可操作的学堂入口，请在学堂首页或搜索页重试。"
        if (action == null) return "当前可见入口：" + nodes.mapNotNull { labels[it.viewIdResourceName] }.distinct().joinToString("、") +
            "。可以说「点击搜索」。来源：本机学堂 · ${java.time.LocalDate.now()}"
        val node = nodes.firstOrNull { it.viewIdResourceName == action.tag } ?: return "目标不在当前屏幕上，未执行。请先滚动到目标位置。"
        if (!node.refresh() || !node.isVisibleToUser || node.packageName != packageName || node.viewIdResourceName != action.tag ||
            node.isPassword || passwordInput(node.inputType)) return "页面已变化，请重新确认。"
        val ok = if (action.input == null) {
            node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        } else {
            node.isEditable && action.tag == "campus_search_field" && node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, action.input)
            })
        }
        return if (ok) "操作已交给学堂，请核对结果。" else "控件未接受操作，请在页面手动完成。"
    }
}

@Composable
internal fun AccessConfirmation(s: AssistantState) {
    val action = s.pendingAction ?: return
    AlertDialog(onDismissRequest = { s.pendingAction = null }, title = { Text("确认这次操作？") },
        text = { Text(action.description) },
        confirmButton = { TextButton({ s.pendingAction = null; s.executeAction(action) }) { Text("确认执行") } },
        dismissButton = { TextButton({ s.pendingAction = null }) { Text("取消") } })
}

@Composable
internal fun AccessSettings() {
    val context = LocalContext.current
    val service = CampusAccess.connected
    Text(if (service != null) "已连接 · 仅限小U" else "未开启 · 普通问答无需此权限")
    Text("开启后可在学堂点悬浮球，输入「读屏」「点击搜索」或在搜索页说「输入空教室」。只识别学堂里已标记的功能入口，不读取网页、账号内容或其他应用。操作前会再次确认。")
    Button({ runCatching { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }.onFailure {
        Toast.makeText(context, "请打开系统设置里的无障碍服务", Toast.LENGTH_SHORT).show()
    } }) { Text("打开系统无障碍设置") }
    if (service != null) TextButton({ service.disableSelf() }) { Text("关闭小U无障碍辅助") }
}
