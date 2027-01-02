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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.graphics.shapes.CornerRounding
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.MutableCubic
import androidx.graphics.shapes.RoundedPolygon
import kotlinx.coroutines.delay

/**
 * 小U 统一加载动画（选定方案 A）：直接采用岱宗盒子 MorphingLoader 的真实形变源码，
 * 三角 → 圆角方 → 圆三段形变，每段 280ms 形变 + 520ms 停顿，单色品牌强调色，深色模式自动跟随。
 * 保留原函数签名（secondaryColor / durationMs）让全仓库调用方无需改动即可统一切到新动画；
 * 颜色以 color / LocalBrandAccent 为准，单色方案不再使用渐变双色。
 */
@Suppress("UNUSED_PARAMETER")
@Composable
fun XiaouLoader(
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
    color: Color = LocalBrandAccent.current,
    secondaryColor: Color = Color.Unspecified,
    durationMs: Int = 1400,
) {
    MorphPolygonLoader(
        modifier = modifier,
        size = size,
        color = color,
        morphDurationMs = 280,
        pauseDurationMs = 520,
    )
}

/**
 * 岱宗盒子原版几何与节奏：RoundedPolygon 三角(3, 0.22) → 方(4, 0.32) → 圆(10, 1.0)，
 * Morph 插值 + normalized 归一化；仅把主题色/减弱动效换成本项目已有的 CompositionLocal。
 */
@Composable
internal fun MorphPolygonLoader(
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    color: Color = LocalBrandAccent.current,
    morphDurationMs: Int = 280,
    pauseDurationMs: Int = 520,
) {
    val morphs = remember {
        val shapes = listOf(
            RoundedPolygon(numVertices = 3, rounding = CornerRounding(0.22f)),
            RoundedPolygon(numVertices = 4, rounding = CornerRounding(0.32f)),
            RoundedPolygon(numVertices = 10, rounding = CornerRounding(1f)),
        ).map { it.normalized() }
        shapes.indices.map { i -> Morph(shapes[i], shapes[(i + 1) % shapes.size]) }
    }
    val segmentMs = (morphDurationMs + pauseDurationMs).coerceAtLeast(120)
    val morphFraction = (morphDurationMs.toFloat() / segmentMs).coerceIn(0f, 1f)
    val phase by rememberInfiniteTransition(label = "xiaou_morph_loader").animateFloat(
        initialValue = 0f,
        targetValue = morphs.size.toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = segmentMs * morphs.size,
                easing = LinearEasing,
            ),
        ),
        label = "xiaou_morph_loader_phase",
    )
    val path = remember { Path() }
    val cubic = remember { MutableCubic() }
    val reduced = LocalReducedEffects.current
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val side = minOf(w, h)
        if (w <= 0f || h <= 0f) return@Canvas
        val (segment, progress) = morphPhaseToSegment(phase, morphs.size, morphFraction)
        path.setToMorph(morphs[segment], progress, cubic)
        val shapeSide = side * 0.82f
        val left = (w - shapeSide) / 2f
        val top = (h - shapeSide) / 2f
        withTransform({
            translate(left = left, top = top)
            scale(scaleX = shapeSide, scaleY = shapeSide, pivot = Offset.Zero)
        }) {
            if (!reduced) {
                // 仅在原版单色形状外保留一圈很淡的品牌柔光，避免白底上形变边缘显得生硬
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(color.copy(alpha = 0.10f), color.copy(alpha = 0f)),
                        center = Offset(0.5f, 0.5f),
                        radius = 0.68f,
                    ),
                    radius = 0.68f,
                    center = Offset(0.5f, 0.5f),
                )
            }
            drawPath(path = path, color = color)
        }
    }
}

private fun Path.setToMorph(morph: Morph, progress: Float, cubic: MutableCubic) {
    rewind()
    var first = true
    morph.forEachCubic(progress, cubic) {
        if (first) moveTo(it.anchor0X, it.anchor0Y)
        first = false
        cubicTo(it.control0X, it.control0Y, it.control1X, it.control1Y, it.anchor1X, it.anchor1Y)
    }
    close()
}

private fun morphPhaseToSegment(phase: Float, segmentCount: Int, morphFraction: Float): Pair<Int, Float> {
    val segment = phase.toInt().coerceIn(0, segmentCount - 1)
    val withinSegment = phase - segment
    val safeFraction = morphFraction.coerceAtLeast(0.0001f)
    return segment to (withinSegment / safeFraction).coerceIn(0f, 1f)
}

/**
 * 页面/卡片级加载块：加载动画 + 可选一行说明。
 * 先等 150ms 再淡入，很快就回来的请求不会闪一下。
 */
@Composable
fun XiaouLoading(
    message: String? = null,
    modifier: Modifier = Modifier,
    loaderColor: Color = LocalBrandAccent.current,
    size: Dp = 44.dp,
    delayMs: Long = 150,
) {
    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        if (delayMs > 0) delay(delayMs)
        shown.animateTo(1f, tween(220))
    }
    Box(
        modifier = modifier.fillMaxWidth().padding(vertical = 40.dp).graphicsLayer { alpha = shown.value },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            XiaouLoader(size = size, color = loaderColor)
            if (message != null) {
                Spacer(Modifier.height(12.dp))
                Text(
                    message,
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
