package com.openschedule.app

import android.app.KeyguardManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.ImageView
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.AbstractComposeView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.openschedule.R
import com.openschedule.app.support.DockBounds
import com.openschedule.app.support.DockMath
import com.openschedule.core.ui.OpenScheduleTheme
import kotlin.math.abs
import kotlin.math.min

/**
 * ZZ Pocket 式悬浮对话窗：系统级悬浮球常驻在其他应用上层，点一下在原地展开一张可拖动的对话卡片，
 * 继续用同一份 AssistantState 里的对话记录；最小化回到悬浮球，不需要跳进小U主界面。
 */
class PocketOverlayService : android.app.Service() {
    companion object {
        private const val CHANNEL_ID = "xiaou_pocket_overlay"
        private const val NOTIFY_ID = 0x58A1

        fun start(context: Context) {
            runCatching {
                ContextCompat.startForegroundService(context, Intent(context, PocketOverlayService::class.java))
            }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, PocketOverlayService::class.java)) }
        }
    }

    private lateinit var wm: WindowManager
    private var density = 1f
    private var screenW = 0
    private var screenH = 0
    private var statusBar = 0
    private val prefs by lazy { getSharedPreferences("xiaou_floating", MODE_PRIVATE) }
    private val assistant by lazy { AssistantState.shared(application) }
    private val graph by lazy { (application as OpenScheduleApp).graph }

    private var ball: ImageView? = null
    private var ballParams: WindowManager.LayoutParams? = null
    private var chatHost: ComposeOverlayHost? = null
    private var chatParams: WindowManager.LayoutParams? = null
    private var chatRestY = 0
    private var imeBottom = 0

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WindowManager::class.java)
        val metrics = resources.displayMetrics
        density = metrics.density
        screenW = metrics.widthPixels
        screenH = metrics.heightPixels
        statusBar = runCatching {
            resources.getIdentifier("status_bar_height", "dimen", "android").let { id ->
                if (id > 0) resources.getDimensionPixelSize(id) else dp(28)
            }
        }.getOrDefault(dp(28))
        startForegroundCompat()
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        showBall()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (ball == null && Settings.canDrawOverlays(this)) showBall()
        return START_STICKY
    }

    override fun onDestroy() {
        hideChat()
        removeBall()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun dp(value: Int): Int = (value * density).toInt()

    private fun startForegroundCompat() {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "小U悬浮窗", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "小U悬浮球和悬浮对话窗常驻运行"
                    setShowBadge(false)
                },
            )
        }
        val launch = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(MainActivity.EXTRA_OPEN_TAB, "assistant"),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("小U悬浮窗")
            .setContentText("点悬浮球继续对话")
            .setOngoing(true)
            .setContentIntent(launch)
            .build()
        startForeground(NOTIFY_ID, notification)
    }

    private fun showBall() {
        if (ball != null || !Settings.canDrawOverlays(this)) return
        val size = (prefs.getInt("size", 54) * density).toInt()
        val area = DockBounds(screenW, 0, 0, screenW, screenH, 0, screenW)
        val range = (screenW - size).coerceAtLeast(1)
        val params = WindowManager.LayoutParams(
            size, size,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = DockMath.dragX((range * prefs.getFloat("outsideX", .96f)).toInt(), area, size)
            y = DockMath.y(prefs.getFloat("outsideY", .76f), area, size)
            title = "小U悬浮球"
        }
        val image = ImageView(this).apply {
            setImageResource(R.mipmap.ic_launcher_round)
            scaleType = ImageView.ScaleType.CENTER_CROP
            contentDescription = "打开小U悬浮对话窗"
            setOnClickListener {
                if (!getSystemService(KeyguardManager::class.java).isDeviceLocked) toggleChat()
            }
            setOnLongClickListener {
                assistant.outside.change(false)
                true
            }
            var x0 = 0f; var y0 = 0f; var startX = 0; var startY = 0; var moving = false
            val slop = ViewConfiguration.get(this@PocketOverlayService).scaledTouchSlop
            setOnTouchListener { v, event ->
                val dx = event.rawX - x0
                val dy = event.rawY - y0
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        x0 = event.rawX; y0 = event.rawY; startX = params.x; startY = params.y; moving = false
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (abs(dx) > slop || abs(dy) > slop) {
                            moving = true
                            v.cancelLongPress()
                            v.isPressed = false
                        }
                        if (moving) {
                            params.x = DockMath.dragX(startX + dx.toInt(), area, size)
                            params.y = DockMath.fitY(startY + dy.toInt(), area, size)
                            runCatching { wm.updateViewLayout(v, params) }
                        }
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (moving) {
                        prefs.edit().putFloat("outsideX", params.x.toFloat() / range)
                            .putFloat("outsideY", DockMath.fraction(params.y, area, size)).apply()
                    }
                }
                moving
            }
        }
        runCatching {
            wm.addView(image, params)
            ball = image
            ballParams = params
        }
    }

    private fun removeBall() {
        ball?.let { runCatching { wm.removeViewImmediate(it) } }
        ball = null
        ballParams = null
    }

    private fun toggleChat() {
        if (chatHost != null) hideChat() else showChat()
    }

    private fun showChat() {
        if (chatHost != null) return
        val width = min(screenW - dp(24), dp(400))
        val height = min((screenH * 0.58f).toInt(), dp(560))
        chatRestY = (statusBar + dp(20)).coerceAtMost((screenH - height).coerceAtLeast(dp(8)))
        val params = WindowManager.LayoutParams(
            width, height,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = ((screenW - width) / 2).coerceAtLeast(0)
            y = chatRestY
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
            title = "小U悬浮对话窗"
        }
        val host = ComposeOverlayHost(this).apply {
            content = {
                OpenScheduleTheme {
                    val drag = Modifier.pointerInput(Unit) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            moveChatBy(dragAmount.x, dragAmount.y)
                        }
                    }
                    PocketChatCard(
                        s = assistant,
                        graph = graph,
                        onMinimize = { hideChat() },
                        onSettings = {
                            hideChat()
                            runCatching {
                                startActivity(
                                    Intent(this@PocketOverlayService, MainActivity::class.java)
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                                        .putExtra(MainActivity.EXTRA_OPEN_TAB, "assistant"),
                                )
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                        dragModifier = drag,
                        autoFocus = true,
                    )
                }
            }
        }
        ViewCompat.setOnApplyWindowInsetsListener(host) { v, insets ->
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            imeBottom = ime
            val p = chatParams
            if (p != null) {
                val targetY = if (ime > 0) {
                    (screenH - ime - p.height - dp(8)).coerceAtLeast(dp(6))
                } else {
                    chatRestY
                }
                if (p.y != targetY) {
                    p.y = targetY
                    runCatching { wm.updateViewLayout(v, p) }
                }
            }
            insets
        }
        runCatching {
            wm.addView(host, params)
            chatHost = host
            chatParams = params
        }.onFailure { hideChat() }
    }

    private fun hideChat() {
        chatHost?.let { runCatching { wm.removeViewImmediate(it) } }
        chatHost = null
        chatParams = null
        imeBottom = 0
    }

    private fun moveChatBy(dx: Float, dy: Float) {
        val p = chatParams ?: return
        val host = chatHost ?: return
        p.x = (p.x + dx.toInt()).coerceIn(0, (screenW - p.width).coerceAtLeast(0))
        val maxY = (screenH - p.height).coerceAtLeast(0)
        p.y = (p.y + dy.toInt()).coerceIn(0, maxY)
        if (imeBottom == 0) chatRestY = p.y
        runCatching { wm.updateViewLayout(host, p) }
    }
}

/** 给 WindowManager 里的 ComposeView 提供生命周期与状态保存宿主。 */
private class ComposeOverlayHost(context: Context) : AbstractComposeView(context), LifecycleOwner, SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private val saveController = SavedStateRegistryController.create(this)
    var content: (@Composable () -> Unit)? = null

    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = saveController.savedStateRegistry

    init {
        saveController.performRestore(null)
        setViewTreeLifecycleOwner(this)
        setViewTreeSavedStateRegistryOwner(this)
        registry.currentState = Lifecycle.State.RESUMED
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        registry.currentState = Lifecycle.State.RESUMED
    }

    override fun onDetachedFromWindow() {
        registry.currentState = Lifecycle.State.DESTROYED
        super.onDetachedFromWindow()
    }

    @Composable
    override fun Content() {
        content?.invoke()
    }
}
