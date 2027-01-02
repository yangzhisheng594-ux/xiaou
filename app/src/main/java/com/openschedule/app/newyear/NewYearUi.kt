package com.openschedule.app.newyear

import com.openschedule.core.ui.XiaouLoader

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

// ─────────────────────────── 跨年烟花粒子（纯 Canvas 叠加层，不拦触摸） ───────────────────────────
// 视觉参考：crashmax-dev/fireworks-js（MIT）的「火箭升空 → 爆炸」两段式与余烬拖尾；
// paullewis/Fireworks（Apache-2.0）的预渲染辉光精灵 + 加色叠加与星形/圆形爆点；
// 本文件用解析弹道（指数阻尼 + 重力）重写，并加入夜空、多层花型与二次分裂。

@Composable
internal fun FireworksOverlay(
    trigger: Int,
    onFinished: () -> Unit,
    onShare: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    if (trigger <= 0) return
    val world = remember { FireworksWorld() }
    var tick by remember { mutableIntStateOf(0) }
    var ended by remember { mutableStateOf(false) }
    val latestOnFinished by rememberUpdatedState(onFinished)
    val latestOnShare by rememberUpdatedState(onShare)
    LaunchedEffect(trigger) {
        ended = false
        val t0 = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val sec = (now - t0) / 1_000_000_000f
            world.time = sec
            tick++
            if (sec > FireworksWorld.TOTAL) {
                if (latestOnShare == null) latestOnFinished() else ended = true
                break
            }
        }
    }
    Box(modifier) {
        Canvas(Modifier.fillMaxSize()) {
            @Suppress("UNUSED_VARIABLE")
            val frame = tick // 读状态：每帧重画
            world.draw(this)
        }
        if (ended) {
            Box(
                Modifier.fillMaxSize().navigationBarsPadding().padding(horizontal = 22.dp, vertical = 34.dp),
                contentAlignment = Alignment.BottomCenter,
            ) {
                Surface(
                    shape = RoundedCornerShape(26.dp),
                    color = Color(0xEE15172E),
                    shadowElevation = 16.dp,
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text("2027，新年快乐", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        Text("烟花放完了，把这一刻发给朋友", color = Color(0xFFC7D0EA), fontSize = 12.5.sp)
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = { latestOnShare?.invoke() },
                            shape = CircleShape,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Rounded.Share, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("分享到朋友圈", fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(onClick = { latestOnFinished() }) {
                            Text("继续逛小U", color = Color(0xFFB9C2DA))
                        }
                    }
                }
            }
        }
    }
}

private const val FW_GOLD = 0
private const val FW_CRIMSON = 1
private const val FW_CYAN = 2
private const val FW_VIOLET = 3
private const val FW_EMERALD = 4
private const val FW_BLUE = 5
private const val FW_MAGENTA = 6
private const val FW_WARM = 7
private const val FW_ORANGE = 8

private val FW_COLORS = intArrayOf(
    0xFFFFC76B.toInt(), 0xFFFF4D6D.toInt(), 0xFF5CE1FF.toInt(), 0xFFB48CFF.toInt(),
    0xFF5FFFA8.toInt(), 0xFF6A9CFF.toInt(), 0xFFFF6AD5.toInt(), 0xFFFFF0C9.toInt(),
    0xFFFF9A4D.toInt(),
)

private enum class BurstPattern { PEONY, CHRYSANTHEMUM, WILLOW, RING, DOUBLE_RING, CROSSETTE }

private class FwShell(
    val start: Float, val flight: Float, val x: Float, val y: Float,
    val pattern: BurstPattern, val color: Int, val accent: Int,
    val count: Int, val v0: Float, val drag: Float, val gravity: Float,
    val life: Float, val size: Float, val trail: Float, val glitter: Float,
    val tilt: Float, val seed: Int,
) {
    val dx = FloatArray(count)
    val dy = FloatArray(count)
    val dz = FloatArray(count)
    val spd = FloatArray(count)
    val col = IntArray(count)
    val jitter = FloatArray(count)
    val burstTime: Float get() = start + flight

    init {
        val rnd = java.util.Random(seed * 7919L + 2027L)
        when (pattern) {
            BurstPattern.RING, BurstPattern.DOUBLE_RING, BurstPattern.CROSSETTE -> {
                val ct = cos(tilt)
                val st = sin(tilt)
                val phase = rnd.nextFloat() * 6.2831853f
                for (i in 0 until count) {
                    val a = phase + i * (6.2831853f / count) + (rnd.nextFloat() - 0.5f) * 0.035f
                    val sn = sin(a)
                    dx[i] = cos(a)
                    dy[i] = sn * ct
                    dz[i] = sn * st
                    spd[i] = when (pattern) {
                        BurstPattern.DOUBLE_RING -> if (i % 2 == 0) 1.0f else 0.62f
                        BurstPattern.CROSSETTE -> 0.92f + rnd.nextFloat() * 0.16f
                        else -> 0.94f + rnd.nextFloat() * 0.12f
                    }
                    col[i] = if (pattern == BurstPattern.DOUBLE_RING && i % 2 == 1) accent else color
                    jitter[i] = 0.88f + rnd.nextFloat() * 0.24f
                }
            }
            else -> {
                // 球面均匀分布：投影到屏幕后仍有近大远小的层次
                for (i in 0 until count) {
                    val z = 1f - 2f * (i + 0.5f) / count
                    val r = sqrt((1f - z * z).coerceAtLeast(0f))
                    val phi = i * 2.3999632f + rnd.nextFloat() * 0.35f
                    dx[i] = cos(phi) * r
                    dy[i] = sin(phi) * r
                    dz[i] = z
                    var s = 0.84f + rnd.nextFloat() * 0.28f
                    var c = color
                    // 花芯：每 9 颗里塞一颗更慢的对比色，避免整团只有一圈
                    if (pattern != BurstPattern.WILLOW && i % 9 == 0) {
                        s *= 0.55f
                        c = accent
                    }
                    spd[i] = s
                    col[i] = c
                    jitter[i] = 0.84f + rnd.nextFloat() * 0.32f
                }
            }
        }
    }
}

private fun makeGlowSprite(argb: Int): ImageBitmap {
    val size = 96
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bmp)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val rgb = argb and 0x00FFFFFF
    fun tint(a: Int) = (rgb or (a shl 24))
    paint.shader = RadialGradient(
        size / 2f, size / 2f, size / 2f,
        intArrayOf(tint(255), tint(238), tint(140), tint(46), tint(0)),
        floatArrayOf(0f, 0.13f, 0.34f, 0.66f, 1f),
        Shader.TileMode.CLAMP,
    )
    canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint)
    return bmp.asImageBitmap()
}

private fun smooth01(v: Float): Float {
    val x = v.coerceIn(0f, 1f)
    return x * x * (3f - 2f * x)
}

internal class FireworksWorld {
    companion object {
        const val TOTAL = 5.9f
        private const val STAR_COUNT = 84
    }

    var time: Float = 0f
    private val sprites: Array<ImageBitmap> = Array(FW_COLORS.size) { makeGlowSprite(FW_COLORS[it]) }
    private val starX = FloatArray(STAR_COUNT)
    private val starY = FloatArray(STAR_COUNT)
    private val starSize = FloatArray(STAR_COUNT)
    private val starPhase = FloatArray(STAR_COUNT)

    private val shells = listOf(
        // 开场：金菊 + 赤牡丹
        FwShell(0.12f, 0.70f, 0.30f, 0.355f, BurstPattern.CHRYSANTHEMUM, FW_GOLD, FW_WARM, 150, 0.46f, 1.75f, 0.24f, 2.10f, 1.00f, 0.13f, 0.35f, 0.10f, 11),
        FwShell(0.42f, 0.74f, 0.71f, 0.375f, BurstPattern.PEONY, FW_CRIMSON, FW_GOLD, 140, 0.46f, 2.10f, 0.22f, 1.70f, 1.00f, 0.07f, 0.15f, -0.12f, 12),
        // 青色光环
        FwShell(0.80f, 0.80f, 0.50f, 0.255f, BurstPattern.RING, FW_CYAN, FW_WARM, 84, 0.44f, 2.00f, 0.16f, 1.80f, 1.05f, 0.06f, 0.00f, 0.95f, 13),
        // 紫色十字分裂（Crossette）
        FwShell(1.18f, 0.78f, 0.22f, 0.315f, BurstPattern.CROSSETTE, FW_VIOLET, FW_GOLD, 12, 0.40f, 1.70f, 0.18f, 1.90f, 1.10f, 0.07f, 0.00f, 1.02f, 14),
        // 翠绿牡丹
        FwShell(1.55f, 0.74f, 0.80f, 0.315f, BurstPattern.PEONY, FW_EMERALD, FW_WARM, 130, 0.43f, 2.15f, 0.22f, 1.65f, 0.95f, 0.065f, 0.20f, 0.18f, 15),
        // 金色垂柳（Willow）
        FwShell(1.94f, 0.84f, 0.40f, 0.235f, BurstPattern.WILLOW, FW_GOLD, FW_ORANGE, 150, 0.42f, 1.15f, 0.46f, 2.35f, 0.95f, 0.24f, 0.30f, 0.00f, 16),
        // 品红双环
        FwShell(2.30f, 0.78f, 0.64f, 0.265f, BurstPattern.DOUBLE_RING, FW_MAGENTA, FW_CYAN, 110, 0.46f, 2.00f, 0.18f, 1.75f, 1.00f, 0.055f, 0.00f, -1.0f, 17),
        // 电光蓝菊
        FwShell(2.62f, 0.78f, 0.18f, 0.275f, BurstPattern.CHRYSANTHEMUM, FW_BLUE, FW_CYAN, 130, 0.40f, 1.65f, 0.23f, 2.00f, 0.90f, 0.12f, 0.30f, 0.10f, 18),
        FwShell(2.95f, 0.72f, 0.82f, 0.335f, BurstPattern.PEONY, FW_CRIMSON, FW_WARM, 120, 0.42f, 2.10f, 0.22f, 1.60f, 0.95f, 0.07f, 0.15f, 0.20f, 19),
        // 压轴齐放：金柳居中 + 赤牡丹 + 青紫光环
        FwShell(3.28f, 0.62f, 0.50f, 0.225f, BurstPattern.WILLOW, FW_GOLD, FW_ORANGE, 170, 0.47f, 1.10f, 0.44f, 1.90f, 1.05f, 0.26f, 0.35f, 0.00f, 20),
        FwShell(3.42f, 0.66f, 0.27f, 0.325f, BurstPattern.PEONY, FW_CRIMSON, FW_GOLD, 150, 0.46f, 2.00f, 0.22f, 1.55f, 1.00f, 0.07f, 0.20f, -0.15f, 21),
        FwShell(3.50f, 0.64f, 0.74f, 0.305f, BurstPattern.RING, FW_CYAN, FW_VIOLET, 90, 0.45f, 2.00f, 0.17f, 1.60f, 1.00f, 0.06f, 0.00f, -1.02f, 22),
    )

    init {
        val rnd = java.util.Random(20270101L)
        for (i in 0 until STAR_COUNT) {
            starX[i] = rnd.nextFloat()
            starY[i] = rnd.nextFloat() * 0.72f
            starSize[i] = 0.7f + rnd.nextFloat() * 1.3f
            starPhase[i] = rnd.nextFloat() * 6.2831853f
        }
    }

    fun draw(scope: DrawScope) {
        val w = scope.size.width
        val h = scope.size.height
        if (w <= 0f || h <= 0f) return
        val unit = min(w, h)
        val t = time.coerceIn(0f, TOTAL)
        val skyIn = smooth01(t / 0.30f)
        val skyOut = 1f - smooth01((t - (TOTAL - 0.95f)) / 0.95f)
        val bgA = skyIn * skyOut
        drawNightSky(scope, w, h, unit, t, bgA)
        for (sh in shells) {
            val launchT = t - sh.start
            if (launchT < 0f) continue
            if (t < sh.burstTime) {
                drawRocket(scope, sh, launchT, w, h, unit, bgA)
            } else {
                val bt = t - sh.burstTime
                if (bt <= sh.life + 0.30f) drawBurst(scope, sh, bt, w, h, unit, bgA)
            }
        }
    }

    private fun drawNightSky(scope: DrawScope, w: Float, h: Float, unit: Float, t: Float, alpha: Float) {
        if (alpha <= 0.002f) return
        scope.drawRect(
            brush = Brush.verticalGradient(
                0f to Color(0xFF02030A),
                0.42f to Color(0xFF07102B),
                0.80f to Color(0xFF140D2A),
                1f to Color(0xFF05040D),
            ),
            alpha = 0.96f * alpha,
        )
        scope.drawRect(
            brush = Brush.radialGradient(
                // 边缘必须过渡到透明，不能落到固定色，否则高屏上会出现一道圆弧“地平线”
                colors = listOf(Color(0xFF3A2A78), Color(0xFF1B1548), Color(0x001B1548)),
                center = Offset(w * 0.5f, h * 0.78f),
                radius = w * 1.05f,
            ),
            alpha = 0.46f * alpha,
        )
        for (i in 0 until STAR_COUNT) {
            val tw = 0.55f + 0.45f * sin(t * (0.9f + i * 0.013f) + starPhase[i])
            val r = (0.9f + starSize[i] * 1.1f) * unit / 1000f
            scope.drawCircle(
                color = Color(0xFFDCE7FF),
                radius = r.coerceAtLeast(0.7f),
                center = Offset(starX[i] * w, starY[i] * h),
                alpha = ((0.22f + 0.38f * tw) * alpha).coerceIn(0f, 1f),
            )
        }
    }

    private fun rocketPoint(sh: FwShell, lt: Float, w: Float, h: Float, unit: Float): Offset {
        val p = (lt / sh.flight).coerceIn(0f, 1f)
        val q = 1f - p
        val ease = 1f - q * q * q
        val tx = sh.x * w
        val ty = sh.y * h
        val sx = tx + sin(sh.start * 9.1f) * w * 0.035f
        val sy = h + unit * 0.05f
        val sway = sin(p * 3.1415927f) * sin(sh.start * 5.3f) * w * 0.012f
        return Offset(sx + (tx - sx) * ease + sway, sy + (ty - sy) * ease)
    }

    private fun drawRocket(scope: DrawScope, sh: FwShell, lt: Float, w: Float, h: Float, unit: Float, alphaMul: Float) {
        var newer: Offset? = null
        for (j in 12 downTo 0) {
            val sampleT = lt - j * 0.027f
            if (sampleT < 0f) continue
            val p = rocketPoint(sh, sampleT, w, h, unit)
            val k = 1f - j / 13f
            val age = j / 13f
            val jitter = sin(sh.seed * 31f + j * 12.9898f) * unit * 0.0045f * (0.35f + age)
            val fall = age * age * unit * 0.040f
            val pos = Offset(p.x + jitter, p.y + fall)
            val a = (0.10f + 0.58f * k * k) * alphaMul
            val colorIdx = if (j % 4 == 0) FW_ORANGE else FW_GOLD
            val sizePx = (unit * (0.016f + 0.020f * k)).roundToInt()
            drawSprite(scope, sprites[colorIdx], pos, sizePx, a * 0.72f)
            newer?.let { n ->
                scope.drawLine(
                    color = Color(FW_COLORS[colorIdx]),
                    start = n,
                    end = pos,
                    strokeWidth = (unit * 0.0038f).coerceAtLeast(1.2f),
                    cap = StrokeCap.Round,
                    alpha = a * 0.34f,
                    blendMode = BlendMode.Plus,
                )
            }
            newer = pos
        }
        val head = rocketPoint(sh, lt, w, h, unit)
        drawSprite(scope, sprites[FW_WARM], head, (unit * 0.13f).roundToInt(), 0.50f * alphaMul)
        drawSprite(scope, sprites[FW_GOLD], head, (unit * 0.060f).roundToInt(), 0.95f * alphaMul)
        scope.drawCircle(Color.White, (unit * 0.0075f).coerceAtLeast(1.8f), head, alpha = alphaMul)
    }

    private fun drawBurst(scope: DrawScope, sh: FwShell, t: Float, w: Float, h: Float, unit: Float, alphaMul: Float) {
        val center = Offset(sh.x * w, sh.y * h)
        val flash = (1f - t / 0.28f).coerceIn(0f, 1f)
        if (flash > 0f) {
            drawSprite(scope, sprites[sh.accent], center, (unit * (0.50f + 0.75f * (1f - flash))).roundToInt(), 0.24f * flash * flash * alphaMul)
            drawSprite(scope, sprites[FW_WARM], center, (unit * (0.20f + 0.24f * flash)).roundToInt(), 0.36f * flash * alphaMul)
        }
        if (sh.pattern == BurstPattern.CROSSETTE) {
            drawCrossette(scope, sh, t, center, unit, alphaMul)
            return
        }
        val k = sh.drag
        val inv = 1f / k
        val g = sh.gravity
        for (i in 0 until sh.count) {
            val tt = t - (i and 7) * 0.004f
            if (tt <= 0f || tt >= sh.life) continue
            val sp = sh.v0 * sh.spd[i] * sh.jitter[i]
            val vx0 = sh.dx[i] * sp
            val vy0 = sh.dy[i] * sp
            val e = exp(-k * tt)
            val oneMinus = 1f - e
            val dispX = vx0 * oneMinus * inv
            val dispY = vy0 * oneMinus * inv + g * inv * (tt - oneMinus * inv)
            val pos = Offset(center.x + dispX * unit, center.y + dispY * unit)
            val vx = vx0 * e
            val vy = vy0 * e + g * inv * oneMinus
            val u = (tt / sh.life).coerceIn(0f, 1f)
            val fade = 1f - u
            val depth = 0.78f + 0.22f * sh.dz[i]
            var a = fade * fade * depth
            if (sh.glitter > 0f && i % 7 == 0) {
                a *= 0.38f + 0.62f * abs(sin(tt * 34f + i * 1.73f + sh.seed))
            }
            val fadeIn = (tt / 0.05f).coerceIn(0f, 1f)
            a *= fadeIn * alphaMul
            drawSpark(
                scope = scope,
                colorIdx = sh.col[i],
                pos = pos,
                vxPx = vx * unit,
                vyPx = vy * unit,
                trailSec = sh.trail,
                alpha = a,
                size = sh.size * (0.78f + 0.28f * fade) * (0.85f + 0.15f * depth),
                unit = unit,
            )
        }
    }

    private fun drawCrossette(scope: DrawScope, sh: FwShell, t: Float, center: Offset, unit: Float, alphaMul: Float) {
        val split = 0.42f
        val kp = 1.70f
        val invp = 1f / kp
        val gp = sh.gravity
        val ep = exp(-kp * split)
        val oneMinusP = 1f - ep
        val childLife = 0.88f
        val kc = 2.20f
        val invc = 1f / kc
        val gc = gp + 0.05f
        val tt = t - split
        for (i in 0 until sh.count) {
            val sp = sh.v0 * sh.spd[i]
            val vx0 = sh.dx[i] * sp
            val vy0 = sh.dy[i] * sp
            if (t < split) {
                val k = 1.8f
                val inv = 1f / k
                val e = exp(-k * t)
                val om = 1f - e
                val px = center.x + vx0 * om * inv * unit
                val py = center.y + (vy0 * om * inv + gp * inv * (t - om * inv)) * unit
                val vx = vx0 * e
                val vy = vy0 * e + gp * inv * om
                val a = (t / 0.035f).coerceIn(0f, 1f) * (1f - ((t - (split - 0.07f)) / 0.07f).coerceIn(0f, 1f))
                drawSpark(scope, sh.color, Offset(px, py), vx * unit, vy * unit, sh.trail * 1.5f, a * alphaMul, sh.size * 1.3f, unit, bright = true)
                continue
            }
            if (tt <= 0f || tt >= childLife) continue
            val sx = center.x + vx0 * oneMinusP * invp * unit
            val sy = center.y + (vy0 * oneMinusP * invp + gp * invp * (split - oneMinusP * invp)) * unit
            val svx = vx0 * ep
            val svy = vy0 * ep + gp * invp * oneMinusP
            val u = (tt / childLife).coerceIn(0f, 1f)
            val fade = 1f - u
            val alpha = fade * fade * (tt / 0.03f).coerceIn(0f, 1f) * alphaMul
            for (c in 0 until 4) {
                val ca = i * 0.9f + c * 1.5707964f + 0.35f * sin(i * 3.1f + sh.seed)
                val cvx = svx * 0.45f + cos(ca) * 0.24f
                val cvy = svy * 0.45f + sin(ca) * 0.24f
                val ec = exp(-kc * tt)
                val omc = 1f - ec
                val px = sx + cvx * omc * invc * unit
                val py = sy + (cvy * omc * invc + gc * invc * (tt - omc * invc)) * unit
                val vx = cvx * ec
                val vy = cvy * ec + gc * invc * omc
                val colorIdx = if (c % 2 == 0) sh.accent else sh.color
                drawSpark(scope, colorIdx, Offset(px, py), vx * unit, vy * unit, 0.10f, alpha, sh.size * 0.88f, unit)
            }
        }
    }

    private fun drawSpark(
        scope: DrawScope, colorIdx: Int, pos: Offset, vxPx: Float, vyPx: Float, trailSec: Float,
        alpha: Float, size: Float, unit: Float, bright: Boolean = false,
    ) {
        if (alpha <= 0.004f) return
        val a = alpha.coerceIn(0f, 1f)
        val ci = if (colorIdx in FW_COLORS.indices) colorIdx else FW_WARM
        val safeColor = Color(FW_COLORS[ci])
        val tailX = pos.x - vxPx * trailSec
        val tailY = pos.y - vyPx * trailSec
        val wPx = (unit * 0.0042f * size).coerceAtLeast(1.15f)
        scope.drawLine(
            color = safeColor,
            start = Offset(tailX, tailY),
            end = pos,
            strokeWidth = wPx,
            cap = StrokeCap.Round,
            alpha = a * 0.40f,
            blendMode = BlendMode.Plus,
        )
        val inner = 0.36f
        scope.drawLine(
            color = Color(0xFFFFF6E0),
            start = Offset(pos.x - vxPx * trailSec * inner, pos.y - vyPx * trailSec * inner),
            end = pos,
            strokeWidth = wPx * 0.60f,
            cap = StrokeCap.Round,
            alpha = a * 0.48f,
            blendMode = BlendMode.Plus,
        )
        val side = (unit * (if (bright) 0.085f else 0.058f) * size).roundToInt().coerceAtLeast(10)
        drawSprite(scope, sprites[ci], pos, side, a * 0.62f)
        scope.drawCircle(
            color = Color(0xFFFFFDF4),
            radius = (unit * 0.0030f * size).coerceAtLeast(1.0f),
            center = pos,
            alpha = (a * 0.92f).coerceIn(0f, 1f),
        )
    }

    private fun drawSprite(scope: DrawScope, sprite: ImageBitmap, pos: Offset, sidePx: Int, alpha: Float) {
        if (alpha <= 0.003f) return
        val half = sidePx / 2
        scope.drawImage(
            image = sprite,
            dstOffset = IntOffset((pos.x - half).roundToInt(), (pos.y - half).roundToInt()),
            dstSize = IntSize(sidePx, sidePx),
            alpha = alpha.coerceIn(0f, 1f),
            blendMode = BlendMode.Plus,
        )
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

// ─────────────────────────── 彩蛋结束 · 分享到朋友圈（昵称 + 海报 + 文案 + 拉起微信） ───────────────────────────

internal data class MomentShareRequest(
    val fileName: String,
    val hint: String = "",
    val makeCard: (String) -> Bitmap,
    val makeCaption: (String) -> String,
)

@Composable
internal fun MomentShareDialog(
    request: MomentShareRequest,
    defaultNickname: String,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var nickname by remember(request) {
        mutableStateOf(NewYearShare.cleanNickname(defaultNickname).ifBlank { "华农同学" })
    }
    var card by remember(request) { mutableStateOf<Bitmap?>(null) }
    var cardNick by remember(request) { mutableStateOf("") }
    var generating by remember(request) { mutableStateOf(true) }
    var sharing by remember(request) { mutableStateOf(false) }
    val cleanNick = NewYearShare.cleanNickname(nickname).ifBlank { "华农同学" }

    // 改署名后稍等片刻再重绘，避免每敲一个字都生成一整张 1080×1920 海报。
    LaunchedEffect(request, cleanNick) {
        generating = true
        if (cleanNick != cardNick) delay(240)
        val bmp = runCatching { withContext(Dispatchers.Default) { request.makeCard(cleanNick) } }.getOrNull()
        if (bmp != null) {
            card = bmp
            cardNick = cleanNick
        }
        generating = false
    }
    val busy = sharing || generating || card == null
    val imageBitmap = remember(card) { card?.asImageBitmap() }

    Dialog(onDismissRequest = { if (!sharing) onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            Modifier.fillMaxSize().imePadding().padding(horizontal = 20.dp, vertical = 26.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(shape = RoundedCornerShape(26.dp), color = MaterialTheme.colorScheme.surface) {
                Column(
                    Modifier.padding(16.dp).verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("分享到朋友圈", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = nickname,
                        onValueChange = { raw ->
                            val cleaned = raw.replace("\n", " ")
                            if (cleaned.length <= 16) nickname = cleaned
                        },
                        label = { Text("朋友圈署名（你的微信昵称或名字）", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(10.dp))
                    Box(
                        Modifier.fillMaxWidth().height(352.dp).clip(RoundedCornerShape(18.dp)).background(Color(0xFF0C0D10)),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (imageBitmap != null) {
                            Image(
                                bitmap = imageBitmap,
                                contentDescription = "朋友圈分享海报",
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Fit,
                            )
                        }
                        if (generating) {
                            XiaouLoader(size = 28.dp)
                        }
                    }
                    if (request.hint.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            request.hint,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Button(
                        enabled = !busy,
                        onClick = {
                            if (busy) return@Button
                            sharing = true
                            scope.launch {
                                try {
                                    val nick = NewYearShare.rememberNickname(context, cleanNick)
                                    val bmp = if (cardNick == nick && card != null) {
                                        card!!
                                    } else {
                                        withContext(Dispatchers.Default) { request.makeCard(nick) }
                                    }
                                    card = bmp
                                    cardNick = nick
                                    val caption = request.makeCaption(nick)
                                    val res = NewYearShare.shareToMoments(context, bmp, request.fileName, caption)
                                    val msg = when {
                                        res.launched && res.viaWeChat -> "配图已带到微信，文案已复制；进朋友圈粘贴发送"
                                        res.launched -> "文案已复制；选「微信 → 分享到朋友圈」发送"
                                        else -> "没找到可分享的应用；文案已复制，可先保存到相册"
                                    }
                                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                    if (res.launched) onDismiss()
                                } catch (_: Throwable) {
                                    Toast.makeText(context, "分享失败，请重试", Toast.LENGTH_SHORT).show()
                                } finally {
                                    sharing = false
                                }
                            }
                        },
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (sharing) {
                            XiaouLoader(size = 18.dp, color = MaterialTheme.colorScheme.onPrimary)
                        } else {
                            Icon(Icons.Rounded.Share, null, Modifier.size(18.dp))
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(if (sharing) "正在打开微信…" else "分享到朋友圈", fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(
                            enabled = !busy,
                            onClick = {
                                val bmp = card ?: return@OutlinedButton
                                scope.launch {
                                    val ok = withContext(Dispatchers.IO) {
                                        NewYearShare.saveToGallery(context, bmp, request.fileName)
                                    }
                                    Toast.makeText(
                                        context,
                                        if (ok) "已保存到相册「小U」" else "保存失败，请重试",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                            shape = CircleShape,
                            modifier = Modifier.weight(1f),
                        ) { Text("保存相册", fontSize = 13.sp, maxLines = 1) }
                        OutlinedButton(
                            enabled = !busy,
                            onClick = {
                                scope.launch {
                                    val caption = request.makeCaption(cleanNick)
                                    NewYearShare.copyCaption(context, caption)
                                    Toast.makeText(context, "文案已复制", Toast.LENGTH_SHORT).show()
                                }
                            },
                            shape = CircleShape,
                            modifier = Modifier.weight(1f),
                        ) { Text("复制文案", fontSize = 13.sp, maxLines = 1) }
                    }
                    TextButton(onClick = onDismiss, enabled = !sharing) { Text("关闭") }
                }
            }
        }
    }
}
