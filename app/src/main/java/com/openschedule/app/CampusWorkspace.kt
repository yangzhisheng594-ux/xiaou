package com.openschedule.app

// XiaoU adaptation of Mika's AgentDisplay geometry and touch forwarding (Apache-2.0).
// Own-content presentation only. No mirroring, screen capture or system input injection.
import android.annotation.SuppressLint
import android.app.Presentation
import android.content.Context
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.view.*
import android.widget.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.openschedule.core.model.WeekMath
import com.wangzan101.mika.cap.phone.display.DisplayFrameGeometry
import com.wangzan101.mika.cap.phone.display.normalizeTouchCoord
import com.wangzan101.mika.cap.phone.display.scaleTouchToDisplay
import java.time.LocalDate

@Composable
internal fun Workspace(graph: AppGraph) {
    var failed by remember { mutableStateOf(false) }
    var current by remember { mutableStateOf("正在启动") }
    Text("独立显示本机课表、指南与公告。点击下方页面切换，关闭后释放虚拟屏。仅支持小U内容。")
    if (failed) Text("系统无法创建虚拟屏，请从学堂直接打开对应功能。", color = MaterialTheme.colorScheme.error)
    else {
        Text("虚拟屏 · $current", style = MaterialTheme.typography.labelLarge)
        AndroidView(factory = { context -> CampusDisplay(context, graph, { current = it }, { failed = true }) },
            modifier = Modifier.testTag("virtual_panel").fillMaxWidth().aspectRatio(0.86f), onRelease = { it.release() }, update = {})
    }
}

@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
private class CampusDisplay(context: Context, private val graph: AppGraph, private val onPage: (String) -> Unit,
                            private val failed: () -> Unit) : TextureView(context), TextureView.SurfaceTextureListener {
    private val geometry = DisplayFrameGeometry(720, 838, Surface.ROTATION_0)
    private var session: VirtualDisplay? = null
    private var panel: Presentation? = null
    private var target: Surface? = null
    init { surfaceTextureListener = this }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        try {
            texture.setDefaultBufferSize(geometry.width, geometry.height)
            val surface = Surface(texture).also { target = it }
            val virtual = checkNotNull(context.getSystemService(DisplayManager::class.java).createVirtualDisplay(
                "小U校园小窗", geometry.width, geometry.height, 320, surface,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION or DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY,
            ))
            session = virtual
            val page = Presentation(context, virtual.display)
            panel = page
            page.setContentView(content(page.context))
            page.show()
        } catch (e: Exception) {
            android.util.Log.w("CampusDisplay", "虚拟屏不可用: ${e.javaClass.simpleName}")
            release()
            failed()
        }
    }
    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit
    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean { release(); return true }
    fun release() {
        runCatching { panel?.dismiss() }; panel = null
        session?.release(); session = null
        target?.release(); target = null
    }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val dialog = panel ?: return false
        if (event.actionMasked == MotionEvent.ACTION_DOWN) parent.requestDisallowInterceptTouchEvent(true)
        val touch = MotionEvent.obtain(event)
        try {
            touch.setLocation(scaleTouchToDisplay(normalizeTouchCoord(event.x, width), geometry.width),
                scaleTouchToDisplay(normalizeTouchCoord(event.y, height), geometry.height))
            dialog.dispatchTouchEvent(touch)
        } finally { touch.recycle() }
        return true
    }

    private fun content(ctx: Context): View {
        val root = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.rgb(242, 246, 255)); setPadding(20, 20, 20, 20) }
        val tabs = LinearLayout(ctx)
        val scroll = ScrollView(ctx)
        val text = TextView(ctx).apply { textSize = 16f; setTextColor(Color.rgb(24, 43, 77)); setPadding(16, 20, 16, 24); setLineSpacing(6f, 1f) }
        scroll.addView(text)
        root.addView(tabs)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        val labels = listOf("今日课表", "办事指南", "通知")
        fun show(index: Int) {
            val date = LocalDate.now()
            val table = graph.timetableStore.active
            val week = WeekMath.parseDate(table.semesterStart)?.let { WeekMath.weekOf(date, it) }
            text.text = when (index) {
                0 -> when {
                    table.courses.isEmpty() -> "$date\n\n还没有课程，请先到课表页导入。"
                    week == null || week !in 1..table.totalWeeks -> "$date\n\n请检查学期及开学日期。"
                    else -> "$date · 第 $week 周\n\n" + table.lessons(week, date.dayOfWeek.value)
                        .joinToString("\n\n") { it.course.name + "\n" + it.describe(table) }.ifBlank { "今天没有课。" }
                }
                1 -> guides.joinToString("\n\n") { it.body }
                else -> graph.announcementStore.announcements.value.joinToString("\n\n") { "${it.date} · ${it.title}\n${it.content}" }.ifEmpty { "暂无缓存通知" }
            }
            scroll.scrollTo(0, 0)
            onPage(labels[index])
            for (i in labels.indices) (tabs.getChildAt(i) as Button).setTextColor(if (i == index) Color.rgb(28, 85, 201) else Color.DKGRAY)
        }
        labels.forEachIndexed { i, label ->
            tabs.addView(Button(ctx).apply { this.text = label; setOnClickListener { show(i) } }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        show(0)
        return root
    }
}
