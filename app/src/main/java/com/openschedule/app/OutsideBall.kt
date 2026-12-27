package com.openschedule.app

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.wangzan101.mika.capsule.CapsuleDocking
import com.wangzan101.mika.capsule.DockArea
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs

internal class OutsideBall(private val app: OpenScheduleApp, private val prefs: SharedPreferences, scope: CoroutineScope) {
    private val wm = app.getSystemService(WindowManager::class.java)
    private var view: TextView? = null
    var enabled by mutableStateOf(prefs.getBoolean("outside", false) && Settings.canDrawOverlays(app))
        private set
    init {
        scope.launch { app.foreground.visible.collect { visible ->
            if (!visible && enabled) show() else hide()
        } }
    }
    fun change(enable: Boolean) {
        enabled = enable && Settings.canDrawOverlays(app)
        prefs.edit().putBoolean("outside", enabled).apply()
        if (!enabled) hide()
    }
    fun hide() {
        view?.let { runCatching { wm.removeViewImmediate(it) } }
        view = null
    }
    @SuppressLint("ClickableViewAccessibility")
    private fun show() {
        if (view != null || !Settings.canDrawOverlays(app)) return
        val metrics = app.applicationContext.resources.displayMetrics
        val width = metrics.widthPixels
        val height = metrics.heightPixels
        val size = (prefs.getInt("size", 54) * metrics.density).toInt()
        val area = DockArea(width, 0, 0, width, height - size, 0, width)
        val range = (width - size).coerceAtLeast(1)
        val params = WindowManager.LayoutParams(size, size, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (range * prefs.getFloat("outsideX", .96f)).toInt()
            y = CapsuleDocking.y(prefs.getFloat("outsideY", .76f), area, size)
            title = "小U快捷入口"
        }
        val button = TextView(app).apply {
            text = "小U"; gravity = Gravity.CENTER; textSize = 16f; setTextColor(Color.WHITE)
            contentDescription = "打开小U，长按关闭悬浮球"
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xff245ddc.toInt()) }
            setOnClickListener {
                if (!app.getSystemService(KeyguardManager::class.java).isDeviceLocked) {
                    runCatching { app.startActivity(Intent(app, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        .putExtra(MainActivity.EXTRA_OPEN_TAB, "assistant")) }
                        .onFailure { Toast.makeText(app, "请从桌面打开小U", Toast.LENGTH_SHORT).show() }
                }
            }
            setOnLongClickListener { change(false); true }
            var x0 = 0f; var y0 = 0f; var startX = 0; var startY = 0; var moving = false
            val slop = ViewConfiguration.get(app).scaledTouchSlop
            setOnTouchListener { v, event ->
                val dx = event.rawX - x0; val dy = event.rawY - y0
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        x0 = event.rawX; y0 = event.rawY; startX = params.x; startY = params.y; moving = false
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (abs(dx) > slop || abs(dy) > slop) { moving = true; v.cancelLongPress(); v.isPressed = false }
                        if (moving) {
                            params.x = CapsuleDocking.dragX(startX + dx.toInt(), area, size)
                            params.y = CapsuleDocking.fitY(startY + dy.toInt(), area, size)
                            runCatching { wm.updateViewLayout(v, params) }
                        }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (moving) {
                        prefs.edit().putFloat("outsideX", params.x.toFloat() / range)
                            .putFloat("outsideY", CapsuleDocking.fraction(params.y, area, size)).apply()
                    }
                }
                moving
            }
        }
        runCatching { wm.addView(button, params); view = button }.onFailure { change(false) }
    }
}

@Composable
internal fun OutsideBallSetting(ball: OutsideBall) {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    LifecycleResumeEffect(Unit) {
        granted = Settings.canDrawOverlays(context)
        if (!granted) ball.change(false)
        onPauseOrDispose { }
    }
    Text("应用外快捷入口 · 后台进程存活时显示，点按返回小U，长按关闭。系统可能清理后台进程。")
    if (granted) FilterChip(ball.enabled, { ball.change(!ball.enabled) }, { Text(if (ball.enabled) "关闭应用外悬浮球" else "开启应用外悬浮球") })
    else TextButton({ runCatching { context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))) }
        .onFailure { Toast.makeText(context, "请在系统设置中允许小U显示在其他应用上层", Toast.LENGTH_LONG).show() }
    }) { Text("前往授权后返回开启") }
}
