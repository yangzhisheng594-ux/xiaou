// Copyright 2026 wangzan101. Apache-2.0. Adapted from Mika for XiaoU.
package com.openschedule.app.assist

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.service.voice.VoiceInteractionSession
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.openschedule.app.MainActivity
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import kotlin.math.max

internal class XiaoUScreenSession(context: android.content.Context) : VoiceInteractionSession(context) {
    private var root: FrameLayout? = null
    private var screenshot: Bitmap? = null
    private val density = context.resources.displayMetrics.density
    private fun dp(value: Int) = (value * density).toInt()

    override fun onCreateContentView(): View = FrameLayout(context).also { root = it }

    override fun onHandleScreenshot(screenshot: Bitmap?) {
        // 先移除仍引用旧 Bitmap 的 ImageView，再回收旧图，避免绘制已回收 Bitmap 崩溃。
        root?.removeAllViews()
        val previous = this.screenshot
        if (previous !== screenshot) {
            this.screenshot = screenshot
            previous?.takeIf { !it.isRecycled }?.recycle()
        } else {
            this.screenshot = screenshot
        }
        val view = root ?: return
        val bitmap = screenshot
        if (bitmap == null) {
            view.addView(TextView(context).apply {
                text = "系统未提供屏幕截图，请关闭后在对话里手动选择图片。"
                setPadding(dp(24), dp(28), dp(24), dp(28))
            })
            return
        }
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(12))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(24).toFloat()
                setColor(0xfff7f8fc.toInt())
            }
        }
        card.addView(TextView(context).apply {
            text = "检查屏幕截图"
            textSize = 20f
            setTextColor(Color.rgb(25, 35, 55))
            setPadding(dp(4), dp(2), dp(4), dp(5))
        })
        card.addView(TextView(context).apply {
            textSize = 13f
            setTextColor(Color.rgb(74, 83, 101))
            setPadding(dp(4), dp(3), dp(4), dp(9))
        })
        val image = ImageView(context).apply {
            contentDescription = "本机待确认的屏幕截图"
            scaleType = ImageView.ScaleType.FIT_CENTER
            setBackgroundColor(Color.rgb(231, 235, 242))
            setImageBitmap(bitmap)
        }
        val scroll = ScrollView(context).apply {
            clipToPadding = true
            addView(image, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(340)))
        }
        card.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(340)))
        val actions = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
        }
        val open = Button(context).apply { text = "在小U查看"; isEnabled = false; setOnClickListener { openInXiaoU() } }
        actions.addView(Button(context).apply { text = "取消"; setOnClickListener { cancelReview() } },
            LinearLayout.LayoutParams(0, dp(52), 1f))
        actions.addView(open, LinearLayout.LayoutParams(0, dp(52), 1.3f))
        card.addView(actions, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        view.addView(card, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER,
        ).apply { leftMargin = dp(18); rightMargin = dp(18) })
        image.post {
            val height = max(dp(210), (view.height - dp(220)).coerceAtMost(dp(460)))
            scroll.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height)
            image.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height)
            open.isEnabled = true
        }
    }

    private fun openInXiaoU() {
        val original = screenshot ?: return
        var pending: File? = null
        try {
            val directory = File(context.cacheDir, "xiaou-assist").apply { mkdirs() }
            require(directory.isDirectory)
            // 兜底清理：上次打开后因进程被杀等原因没来得及删除的过期临时截图。
            directory.listFiles().orEmpty().filter { it.lastModified() < System.currentTimeMillis() - 60 * 60_000L }
                .forEach { it.delete() }
            val largest = max(original.width, original.height)
            val scaled = if (largest > 1440) {
                val ratio = 1440f / largest
                Bitmap.createScaledBitmap(original, (original.width * ratio).toInt(), (original.height * ratio).toInt(), true)
            } else original
            try {
                val bytes = ByteArrayOutputStream()
                check(scaled.compress(Bitmap.CompressFormat.JPEG, 78, bytes) && bytes.size() in 1..3_000_000)
                val file = File(directory, "${UUID.randomUUID()}.jpg")
                pending = file
                file.writeBytes(bytes.toByteArray())
                context.startActivity(Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra(MainActivity.EXTRA_OPEN_TAB, "assistant")
                    .putExtra(MainActivity.EXTRA_ASSIST_SCREENSHOT, file.canonicalPath))
                pending = null
                hide()
            } finally { if (scaled !== original) scaled.recycle() }
        } catch (_: Exception) {
            // 写文件后启动失败时立刻删掉，别把没人引用的截图留在缓存里。
            pending?.delete()
            onHandleScreenshot(screenshot)
        }
    }

    private fun cancelReview() {
        // 先撤掉视图与窗口，再回收 Bitmap，防止 ImageView 在隐藏前重绘已回收位图。
        root?.removeAllViews()
        hide()
        val old = screenshot
        screenshot = null
        old?.takeIf { !it.isRecycled }?.recycle()
    }

    override fun onDestroy() {
        root?.removeAllViews()
        val old = screenshot
        screenshot = null
        root = null
        super.onDestroy()
        old?.takeIf { !it.isRecycled }?.recycle()
    }
}
