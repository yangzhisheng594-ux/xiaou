package com.openschedule.core.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Rect as AndroidRect
import android.os.Handler
import android.os.Looper
import android.view.View
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

/**
 * 用 PixelCopy 抓当前窗口里的一块像素，作为「卡片 → 整页」转场里那张卡面的替身。
 *
 * 在点击后的下一帧、新旧页换手之前调用：此时窗口里还是旧页原样，抓到的就是被点卡片的真实画面。
 * 平台限制、Activity 拿不到或超时时返回 null，调用方退回不带卡面的普通展开。
 */
internal suspend fun captureWindowSnapshot(view: View, boundsInRoot: Rect): ImageBitmap? {
    val activity = view.context.findActivity() ?: return null
    val width = boundsInRoot.width.roundToInt()
    val height = boundsInRoot.height.roundToInt()
    if (width <= 0 || height <= 0) return null

    val location = IntArray(2)
    view.getLocationInWindow(location)
    val decor = activity.window.decorView
    val left = (location[0] + boundsInRoot.left.roundToInt()).coerceIn(0, decor.width.coerceAtLeast(1) - 1)
    val top = (location[1] + boundsInRoot.top.roundToInt()).coerceIn(0, decor.height.coerceAtLeast(1) - 1)
    val right = (location[0] + boundsInRoot.right.roundToInt()).coerceIn(left + 1, decor.width.coerceAtLeast(left + 1))
    val bottom = (location[1] + boundsInRoot.bottom.roundToInt()).coerceIn(top + 1, decor.height.coerceAtLeast(top + 1))
    val w = right - left
    val h = bottom - top
    if (w <= 0 || h <= 0) return null

    val bitmap = try {
        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    } catch (_: Throwable) {
        return null
    }
    val result = CompletableDeferred<ImageBitmap?>()
    val handler = Handler(Looper.getMainLooper())
    var abandoned = false
    try {
        android.view.PixelCopy.request(
            activity.window,
            AndroidRect(left, top, right, bottom),
            bitmap,
            { code ->
                if (abandoned) {
                    bitmap.recycle()
                } else if (code == android.view.PixelCopy.SUCCESS) {
                    result.complete(bitmap.asImageBitmap())
                } else {
                    bitmap.recycle()
                    result.complete(null)
                }
            },
            handler,
        )
    } catch (_: Throwable) {
        bitmap.recycle()
        result.complete(null)
    }
    return try {
        withTimeoutOrNull(70L) { result.await() }
    } finally {
        if (!result.isCompleted) {
            // PixelCopy 的窗口可能仍在写入该 Bitmap，不能立刻 recycle；等回调到达后由回调回收。
            abandoned = true
        }
    }
}

private fun Context.findActivity(): Activity? {
    var context: Context? = this
    while (context is ContextWrapper) {
        if (context is Activity) return context
        context = context.baseContext
    }
    return null
}