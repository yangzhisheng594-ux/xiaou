package com.openschedule.app.newyear

import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.cos
import kotlin.math.sin

// ─────────────────────────── 跨年烟花粒子（纯 Canvas 叠加层，不拦触摸） ───────────────────────────

@Composable
internal fun FireworksOverlay(trigger: Int, onFinished: () -> Unit, modifier: Modifier = Modifier) {
    if (trigger <= 0) return
    val world = remember { FireworksWorld() }
    var tick by remember { mutableIntStateOf(0) }
    val latestOnFinished by rememberUpdatedState(onFinished)
    LaunchedEffect(trigger) {
        val t0 = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val sec = (now - t0) / 1_000_000_000f
            world.time = sec
            tick++
            if (sec > FireworksWorld.TOTAL) break
        }
        latestOnFinished()
    }
    Canvas(modifier) {
        @Suppress("UNUSED_VARIABLE")
        val frame = tick // 读状态：每帧重画
        world.draw(this)
    }
}

internal class FireworksWorld {
    companion object { const val TOTAL = 3.2f }

    var time: Float = 0f
    private val rnd = java.util.Random(20270101L)
    private val burstCount = 5
    private val perBurst = 56
    private val life = 1.5f
    private val starts = FloatArray(burstCount) { it * 0.36f }
    private val cx = FloatArray(burstCount) { 0.18f + rnd.nextFloat() * 0.64f }
    private val cy = FloatArray(burstCount) { 0.10f + rnd.nextFloat() * 0.32f }
    private val angles = FloatArray(burstCount * perBurst) { rnd.nextFloat() * 6.2831853f }
    private val speed = FloatArray(burstCount * perBurst) { 0.05f + rnd.nextFloat() * 0.13f }
    private val palette = intArrayOf(
        0xFFF5C451.toInt(), 0xFFFF7A90.toInt(), 0xFF7DD3FC.toInt(), 0xFFC4B5FD.toInt(), 0xFF86EFAC.toInt(),
    )
    private val colors = IntArray(burstCount * perBurst) { i -> palette[(i / perBurst + i) % palette.size] }

    fun draw(scope: androidx.compose.ui.graphics.drawscope.DrawScope) {
        val w = scope.size.width
        val h = scope.size.height
        val unit = minOf(w, h)
        for (b in 0 until burstCount) {
            val lt = time - starts[b]
            if (lt < 0f || lt > life) continue
            val u = lt / life
            val alpha = (1f - u).coerceIn(0f, 1f)
            val flash = (1f - lt / 0.22f).coerceIn(0f, 1f)
            if (flash > 0f) {
                scope.drawCircle(
                    Color.White, radius = unit * 0.03f * (1f - flash * 0.5f),
                    center = Offset(cx[b] * w, cy[b] * h), alpha = flash * 0.9f,
                )
            }
            for (j in 0 until perBurst) {
                val idx = b * perBurst + j
                val a = angles[idx]
                val sp = speed[idx]
                val x = (cx[b] + cos(a) * sp * u) * w
                val y = (cy[b] + sin(a) * sp * u + 0.09f * u * u) * h
                val radius = (unit * 0.006f * (1f - u * 0.55f)).coerceAtLeast(1.5f)
                scope.drawCircle(Color(colors[idx]), radius = radius, center = Offset(x, y), alpha = alpha)
            }
        }
    }
}

// ─────────────────────────── 分享卡预览弹层：保存到相册 / 系统分享 ───────────────────────────

@Composable
internal fun ShareCardDialog(bitmap: Bitmap, fileName: String, hint: String = "", onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }
    Dialog(onDismissRequest = { if (!busy) onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 36.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(shape = RoundedCornerShape(26.dp), color = MaterialTheme.colorScheme.surface) {
                Column(
                    Modifier.padding(16.dp).verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Image(
                        bitmap = imageBitmap,
                        contentDescription = "分享卡",
                        modifier = Modifier.fillMaxWidth()
                            .aspectRatio(bitmap.width.toFloat() / bitmap.height.toFloat())
                            .clip(RoundedCornerShape(18.dp)),
                        contentScale = ContentScale.Fit,
                    )
                    if (hint.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Text(hint, fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(enabled = !busy, onClick = {
                            if (busy) return@Button
                            busy = true
                            scope.launch {
                                try {
                                    val ok = runCatching {
                                        withContext(Dispatchers.IO) { NewYearShare.saveToGallery(context, bitmap, fileName) }
                                    }.getOrDefault(false)
                                    Toast.makeText(context, if (ok) "已保存到相册「小U」" else "保存失败，请重试", Toast.LENGTH_SHORT).show()
                                } finally {
                                    busy = false
                                }
                            }
                        }, shape = CircleShape) { Text(if (busy) "处理中…" else "保存到相册") }
                        Button(enabled = !busy, onClick = {
                            if (busy) return@Button
                            busy = true
                            scope.launch {
                                try {
                                    val ok = runCatching {
                                        withContext(Dispatchers.IO) { NewYearShare.shareBitmap(context, bitmap, fileName) }
                                    }.getOrDefault(false)
                                    if (!ok) Toast.makeText(context, "没有可分享的应用", Toast.LENGTH_SHORT).show()
                                } finally {
                                    busy = false
                                }
                            }
                        }, shape = CircleShape) { Text("分享") }
                    }
                    TextButton(onClick = onDismiss, enabled = !busy) { Text("关闭") }
                }
            }
        }
    }
}
