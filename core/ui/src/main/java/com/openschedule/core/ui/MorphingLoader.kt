package com.openschedule.core.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * 整页加载用的形状形变动画：圆角三角 → 圆角方块 → 圆，节奏对齐岱宗盒子的 MorphingLoader
 * （每段形变 280ms，停 520ms，循环一轮 2.4s），只在 Canvas 绘制阶段读动画值。
 */
@Composable
fun MorphingLoader(
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    color: Color = LocalBrandAccent.current,
    morphDurationMs: Int = 280,
    pauseDurationMs: Int = 520,
) {
    val shapes = 3
    val segmentMs = morphDurationMs + pauseDurationMs
    val totalMs = segmentMs * shapes
    val morphFraction = (morphDurationMs.toFloat() / segmentMs).coerceIn(0f, 1f)
    val transition = rememberInfiniteTransition(label = "morphing_loader")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = shapes.toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = totalMs, easing = LinearEasing),
        ),
        label = "morphing_loader_phase",
    )
    val path = remember { Path() }
    Canvas(modifier = modifier.size(size)) {
        val p = phase.coerceIn(0f, shapes - 0.0001f)
        val segment = p.toInt().coerceIn(0, shapes - 1)
        val within = p - segment
        val next = (segment + 1) % shapes
        val raw = (within / morphFraction.coerceAtLeast(0.0001f)).coerceIn(0f, 1f)
        val eased = raw * raw * (3f - 2f * raw)
        val cx = this.size.width / 2f
        val cy = this.size.height / 2f
        val radius = min(this.size.width, this.size.height) * 0.42f
        path.reset()
        val samples = 96
        for (i in 0 until samples) {
            val angle = -PI.toFloat() / 2f + i.toFloat() / samples * (2f * PI.toFloat())
            val r = lerp(shapeRadius(segment, angle), shapeRadius(next, angle), eased)
            val x = cx + cos(angle) * r * radius
            val y = cy + sin(angle) * r * radius
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        drawPath(path, color)
    }
}

/** 0 圆角三角、1 圆角方块、2 圆：按极坐标取边，三条曲线可直接逐角度插值。 */
private fun shapeRadius(shape: Int, angle: Float): Float = when (shape) {
    0 -> {
        val t = (cos(3f * (angle + PI.toFloat() / 2f)) + 1f) / 2f
        0.62f + 0.38f * t.pow(0.65f)
    }
    1 -> {
        val n = 4.6f
        val raw = 1f / (abs(cos(angle)).pow(n) + abs(sin(angle)).pow(n)).pow(1f / n)
        raw / 2f.pow(0.5f - 1f / n)
    }
    else -> 0.96f
}

private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

/**
 * 整页加载：形变加载器 + 可选一行说明。先等 150ms 再淡入，很快就回来的读取不会闪一下。
 */
@Composable
fun MorphingLoading(
    message: String? = null,
    modifier: Modifier = Modifier,
    loaderColor: Color = LocalBrandAccent.current,
) {
    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(150)
        shown.animateTo(1f, tween(200))
    }
    Box(
        modifier = modifier.fillMaxWidth().padding(vertical = 44.dp).graphicsLayer { alpha = shown.value },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            MorphingLoader(color = loaderColor)
            if (message != null) {
                Spacer(Modifier.height(14.dp))
                Text(
                    message,
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
