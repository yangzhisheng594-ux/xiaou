package com.openschedule.core.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** 小U 品牌强调色：浅色用高可读品牌蓝，深色用浅品牌蓝，只做小面积高亮。 */
private val BrandAccentLight = XiaouAccent
private val BrandAccentDark = XiaouAccentDark

/**
 * 画液态透镜底部的透光层与球面高光，画在放大内容之下，避免把图标/文字洗白。
 * [motionPx] 是透镜相对选中位的位移（像素），用来让高光随拖动产生视差晃动。
 *
 * 公开给 app 模块的底部导航复用，保证所有液态透镜的质感完全一致。
 */
fun DrawScope.drawLiquidGlassLensBackdrop(
    isDark: Boolean,
    accent: Color,
    motionPx: Float = 0f,
) {
    val w = size.width
    val h = size.height
    val radius = h / 2f
    val shift = motionPx.coerceIn(-w * 0.22f, w * 0.22f)

    // 清透镜体：只铺极薄的透光层，底部透镜里的放大内容保持可见。
    drawRoundRect(
        brush = Brush.verticalGradient(
            if (isDark) {
                listOf(
                    Color.White.copy(alpha = 0.11f),
                    Color.White.copy(alpha = 0.02f),
                    Color(0xFFB9C1CE).copy(alpha = 0.05f),
                )
            } else {
                listOf(
                    Color.White.copy(alpha = 0.08f),
                    Color.White.copy(alpha = 0.015f),
                    Color(0xFFE8ECF2).copy(alpha = 0.10f),
                )
            },
        ),
        cornerRadius = CornerRadius(radius, radius),
    )
    // 顶部偏左的球面镜高光
    drawRoundRect(
        brush = Brush.radialGradient(
            colors = listOf(
                Color.White.copy(alpha = if (isDark) 0.12f else 0.28f),
                Color.White.copy(alpha = 0.08f),
                Color.Transparent,
            ),
            center = Offset(w * 0.32f - shift * 0.85f, h * 0.0f),
            radius = w * 0.60f,
        ),
        cornerRadius = CornerRadius(radius, radius),
    )
    // 右下中性回光：不做蓝色染色
    drawRoundRect(
        brush = Brush.radialGradient(
            colors = listOf(
                Color.White.copy(alpha = if (isDark) 0.05f else 0.14f),
                Color.Transparent,
            ),
            center = Offset(w * 0.78f - shift * 0.4f, h * 1.04f),
            radius = w * 0.56f,
        ),
        cornerRadius = CornerRadius(radius, radius),
    )
}

/**
 * 画液态透镜的边缘色散、镜面描边与底部内阴影，叠在放大内容之上，制造玻璃厚度。
 */
fun DrawScope.drawLiquidGlassLensRim(
    isDark: Boolean,
) {
    val w = size.width
    val h = size.height
    val radius = h / 2f
    // 单层内沿折射边：中性上高光/下暗边，不套双层白描边
    val edgeInset = 0.8.dp.toPx()
    val edgeRadius = (radius - edgeInset).coerceAtLeast(0f)
    drawRoundRect(
        brush = Brush.linearGradient(
            0f to Color.White.copy(alpha = if (isDark) 0.22f else 0.46f),
            0.34f to Color.White.copy(alpha = if (isDark) 0.06f else 0.14f),
            0.66f to Color.Black.copy(alpha = if (isDark) 0.10f else 0.04f),
            1f to Color.Black.copy(alpha = if (isDark) 0.20f else 0.09f),
        ),
        topLeft = Offset(edgeInset, edgeInset),
        size = Size(w - edgeInset * 2, h - edgeInset * 2),
        cornerRadius = CornerRadius(edgeRadius, edgeRadius),
        style = Stroke(width = 1.0.dp.toPx()),
    )
    // 内沿底部暗边，制造球面厚度与真实折射
    val innerInset = 1.6.dp.toPx()
    val innerRadius = (radius - innerInset).coerceAtLeast(0f)
    drawRoundRect(
        brush = Brush.verticalGradient(
            colors = listOf(
                Color.Transparent,
                Color.Transparent,
                Color.Black.copy(alpha = if (isDark) 0.24f else 0.075f),
            ),
        ),
        topLeft = Offset(innerInset, innerInset),
        size = Size(w - innerInset * 2, h - innerInset * 2),
        cornerRadius = CornerRadius(innerRadius, innerRadius),
        style = Stroke(width = 1.4.dp.toPx()),
    )
}

/**
 * iOS 26 风格「液态玻璃」容器：背景真实透镜模糊 + 极低白罩 + 顶部镜面高光 + 底部焦散 + 双层高光描边。
 * [alpha] 只控制白罩浓度（0.5–0.95 之间变化很小），不会再把玻璃变成不透明白块。
 * 不传 [haze] 时退回半透明渐变玻璃底，仍能透出壁纸/背景色。
 */
@Composable
fun LiquidGlassSurface(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 20.dp,
    alpha: Float = 0.75f,
    shadowElevation: Dp = 6.dp,
    haze: HazeState? = null,
    content: @Composable () -> Unit,
) {
    val isDark = LocalIsDarkTheme.current
    val backdrop = LocalLiquidBackdrop.current
    val renderer = remember { LiquidLensRenderer() }
    val wallpaper = LocalWallpaperActive.current
    var coords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val shape = RoundedCornerShape(cornerRadius)
    val density = LocalDensity.current
    val opacity = alpha.coerceIn(0f, 1f)
    val style = remember(isDark, density) {
        with(density) {
            LiquidLensStyle(
                blurPx = 14.dp.toPx(),
                lensHeightPx = 14.dp.toPx(),
                lensAmountPx = 10.dp.toPx(),
                dispersion = if (isDark) 0.08f else 0.10f,
                saturation = 1.18f,
                depthEffect = 0.26f,
                paddingPx = 20.dp.toPx(),
            )
        }
    }
    Box(
        modifier = modifier
            .then(
                if (shadowElevation > 0.dp) {
                    Modifier.shadow(
                        elevation = shadowElevation,
                        shape = shape,
                        clip = false,
                        ambientColor = Color.Black.copy(alpha = if (isDark) 0.24f else 0.025f),
                        spotColor = Color.Black.copy(alpha = if (isDark) 0.34f else 0.06f),
                    )
                } else {
                    Modifier
                },
            )
            .clip(shape)
            .onGloballyPositioned { coords = it }
            .drawBehind {
                val w = size.width
                val h = size.height
                val radiusPx = cornerRadius.toPx().coerceAtMost(size.minDimension / 2f)
                val veil = if (wallpaper) 0.26f else 0f
                val a = opacity.coerceIn(0f, 1f)
                if (isDark) {
                    drawRoundRect(
                        brush = Brush.linearGradient(
                            0f to Color(0xFF444B58).copy(alpha = 0.28f * a),
                            0.50f to Color(0xFF1F242C).copy(alpha = 0.16f * a),
                            1f to Color(0xFF11151B).copy(alpha = 0.12f * a),
                            start = Offset(0f, 0f),
                            end = Offset(0f, h),
                        ),
                        cornerRadius = CornerRadius(radiusPx, radiusPx),
                    )
                    drawRoundRect(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.14f * a),
                                Color.White.copy(alpha = 0.03f * a),
                                Color.Transparent
                            ),
                            center = Offset(w * 0.20f, 0f),
                            radius = w * 0.72f,
                        ),
                        cornerRadius = CornerRadius(radiusPx, radiusPx),
                    )
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color(0xFF9FB3D0).copy(alpha = 0.07f * a)),
                            startY = h * 0.72f,
                            endY = h,
                        ),
                        cornerRadius = CornerRadius(radiusPx, radiusPx),
                    )
                } else {
                    drawRoundRect(
                        brush = Brush.linearGradient(
                            0f to Color.White.copy(alpha = (0.24f * a + veil).coerceAtMost(1f)),
                            0.48f to Color(0xFFFAFCFE).copy(alpha = (0.07f * a + veil).coerceAtMost(1f)),
                            1f to Color(0xFFE7EDF5).copy(alpha = (0.11f * a + veil).coerceAtMost(1f)),
                            start = Offset(0f, 0f),
                            end = Offset(0f, h),
                        ),
                        cornerRadius = CornerRadius(radiusPx, radiusPx),
                    )
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.42f * a),
                                Color.White.copy(alpha = 0.10f * a),
                                Color.Transparent
                            ),
                            startY = 0f,
                            endY = h * 0.22f,
                        ),
                        cornerRadius = CornerRadius(radiusPx, radiusPx),
                    )
                    drawRoundRect(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.28f * a),
                                Color.White.copy(alpha = 0.05f * a),
                                Color.Transparent
                            ),
                            center = Offset(w * 0.20f, 0f),
                            radius = w * 0.72f,
                        ),
                        cornerRadius = CornerRadius(radiusPx, radiusPx),
                    )
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color(0xFF8798AE).copy(alpha = 0.075f * a)),
                            startY = h * 0.72f,
                            endY = h,
                        ),
                        cornerRadius = CornerRadius(radiusPx, radiusPx),
                    )
                    drawRoundRect(
                        brush = Brush.radialGradient(
                            colors = listOf(Color.White.copy(alpha = 0.16f * a), Color.Transparent),
                            center = Offset(w * 0.74f, h),
                            radius = w * 0.55f,
                        ),
                        cornerRadius = CornerRadius(radiusPx, radiusPx),
                    )
                }
                drawRoundRect(
                    brush = Brush.linearGradient(
                        0f to Color.White.copy(alpha = if (isDark) 0.30f else 0.50f),
                        0.16f to if (isDark) Color.White.copy(alpha = 0.12f) else Color(0xFFDDE4EC).copy(alpha = 0.42f),
                        0.50f to Color(0xFFC4CDD9).copy(alpha = if (isDark) 0.10f else 0.34f),
                        0.80f to Color(0xFFB0BBC9).copy(alpha = if (isDark) 0.14f else 0.38f),
                        1f to Color(0xFF8C99AC).copy(alpha = if (isDark) 0.26f else 0.44f),
                    ),
                    cornerRadius = CornerRadius(radiusPx, radiusPx),
                    style = Stroke(width = 0.85.dp.toPx()),
                )
            },    ) {
        content()
    }
}

@Composable
private fun rememberLiquidGlassSurfaceMeta() = Unit
/**
 * 液态玻璃分段标签栏：
 * - 选中项是独立的一枚玻璃透镜，带弹簧阻尼滑动到目标标签；
 * - 支持左右拖动透镜，松手自动吸附到最近标签；拖过两端会有橡胶阻尼；
 * - 选中与点击都有触感反馈，文本强调色使用 Apple Blue。
 */
@Composable
fun LiquidGlassTabBar(
    titles: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    haze: HazeState? = null,
) {
    if (titles.isEmpty()) return
    val isDark = LocalIsDarkTheme.current
    val accent = LocalBrandAccent.current
    val idle = if (isDark) Color.White.copy(alpha = 0.62f) else Color(0xFF1D1D1F).copy(alpha = 0.56f)
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val safeIndex = selectedIndex.coerceIn(0, titles.lastIndex)
    val latestOnSelect by rememberUpdatedState(onSelect)
    val latestSafe by rememberUpdatedState(safeIndex)
    var tokenPos by remember { mutableFloatStateOf(safeIndex.toFloat()) }
    var velocityPx by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    var knownSelected by remember { mutableIntStateOf(safeIndex) }
    var motionJob by remember { mutableStateOf<Job?>(null) }

    LiquidGlassSurface(
        modifier = modifier,
        cornerRadius = 22.dp,
        alpha = 0.72f,
        shadowElevation = 5.dp,
        haze = haze,
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val pad = 4.dp
            val gap = 4.dp
            val tabWidth = (maxWidth - pad * 2 - gap * (titles.size - 1)) / titles.size
            val tabWidthPx = with(density) { tabWidth.toPx() }
            val stepPx = with(density) { (tabWidth + gap).toPx() }
            val lensHeight = 38.dp
            val pillShape = RoundedCornerShape(19.dp)
            val bulge by animateFloatAsState(
                targetValue = if (dragging) 1.05f else 1f,
                animationSpec = spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMediumLow),
                label = "tabLensBulge",
            )

            fun animateTokenTo(target: Int) {
                motionJob?.cancel()
                val start = tokenPos
                if (abs(start - target) < 0.001f) {
                    tokenPos = target.toFloat()
                    velocityPx = 0f
                    return
                }
                motionJob = scope.launch {
                    var prev = start
                    Animatable(start).animateTo(
                        targetValue = target.toFloat(),
                        animationSpec = spring(dampingRatio = 0.68f, stiffness = 460f),
                    ) {
                        val d = value - prev
                        velocityPx = d * stepPx
                        prev = value
                        tokenPos = value
                    }
                    tokenPos = target.toFloat()
                    velocityPx = 0f
                }
            }

            LaunchedEffect(safeIndex) {
                if (safeIndex == knownSelected) return@LaunchedEffect
                knownSelected = safeIndex
                if (!dragging) animateTokenTo(safeIndex)
            }

            val moving = dragging || abs(velocityPx) > 0.35f
            val stretchPx = if (moving) {
                (abs(velocityPx) / stepPx * tabWidthPx * 0.22f)
                    .coerceIn(0f, with(density) { 9.dp.toPx() })
            } else 0f
            val stretchDp = with(density) { stretchPx.toDp() }
            val lensW = tabWidth + stretchDp
            val lensLeft = pad + with(density) { (tokenPos * stepPx).toDp() } - stretchDp / 2
            val motionPx = tokenPos * stepPx - safeIndex * stepPx

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(pad)
                    .pointerInput(titles.size, stepPx, safeIndex) {
                        if (titles.size <= 1) return@pointerInput
                        var dragStartPos = 0f
                        var dragTotal = 0f
                        detectHorizontalDragGestures(
                            onDragStart = {
                                motionJob?.cancel()
                                dragging = true
                                dragStartPos = tokenPos
                                dragTotal = 0f
                                velocityPx = 0f
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            },
                            onHorizontalDrag = { change, amount ->
                                change.consume()
                                dragTotal += amount
                                val raw = dragStartPos + dragTotal / stepPx
                                tokenPos = when {
                                    raw < 0f -> (-raw * 0.24f).coerceAtMost(0.30f).let { -it }
                                    raw > titles.lastIndex -> titles.lastIndex + ((raw - titles.lastIndex) * 0.24f).coerceAtMost(0.30f)
                                    else -> raw
                                }
                                velocityPx = velocityPx * 0.62f + amount * 0.38f
                            },
                            onDragEnd = {
                                dragging = false
                                val target = tokenPos.roundToInt().coerceIn(0, titles.lastIndex)
                                val current = latestSafe
                                knownSelected = target
                                if (target != current) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    latestOnSelect(target)
                                }
                                animateTokenTo(target)
                            },
                            onDragCancel = {
                                dragging = false
                                animateTokenTo(latestSafe)
                            },
                        )
                    },
                horizontalArrangement = Arrangement.spacedBy(gap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                titles.forEachIndexed { i, title ->
                    val proximity = (1f - abs(tokenPos - i).coerceIn(0f, 1.45f)).coerceIn(0f, 1f)
                    val scale = 1f + 0.065f * proximity
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(lensHeight)
                            .clip(pillShape)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) {
                                if (i != safeIndex) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    latestOnSelect(i)
                                }
                            }
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = if (proximity > 0.5f) FontWeight.SemiBold else FontWeight.Medium,
                                letterSpacing = (-0.1).sp,
                            ),
                            color = lerp(idle, accent, proximity),
                        )
                    }
                }
            }

            // 液态透镜：透明球面玻璃里放大并轻微折射底下的标签内容，随手指直接移动。
            Box(
                modifier = Modifier
                    .offset(x = lensLeft, y = pad)
                    .width(lensW)
                    .height(lensHeight)
                    .graphicsLayer {
                        scaleX = bulge
                        scaleY = if (dragging) 0.96f else 1f - 0.05f * (stretchPx / with(density) { 9.dp.toPx() })
                        transformOrigin = TransformOrigin.Center
                    }
                    .shadow(
                        elevation = 5.dp,
                        shape = pillShape,
                        clip = false,
                        ambientColor = Color.Black.copy(alpha = if (isDark) 0.26f else 0.06f),
                        spotColor = Color.Black.copy(alpha = if (isDark) 0.30f else 0.10f),
                    )
                    .clip(pillShape)
                    .drawBehind {
                        drawLiquidGlassLensBackdrop(isDark, accent, motionPx)
                        drawLiquidGlassLensRim(isDark)
                    },
            )
        }
    }
}
/**
 * 液态玻璃滑动确认：按住玻璃滑块向右拖到底触发，提前松手会弹簧回弹。
 * 放在危险/不可逆操作前替代点按按钮，减少误触。
 */
@Composable
fun LiquidGlassSlideToConfirm(
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    accent: Color = MaterialTheme.colorScheme.primary,
    confirmedLabel: String = label,
    onConfirm: () -> Unit,
) {
    val isDark = LocalIsDarkTheme.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val trackHeight = 56.dp
    val thumbSize = 48.dp
    val pad = 4.dp
    val trackShape = RoundedCornerShape(28.dp)
    val thumbShape = RoundedCornerShape(24.dp)
    val ink = if (isDark) Color.White.copy(alpha = 0.70f) else Color(0xFF1D1D1F).copy(alpha = 0.58f)

    LiquidGlassSurface(
        modifier = modifier.fillMaxWidth().height(trackHeight),
        cornerRadius = 28.dp,
        alpha = 0.62f,
        shadowElevation = 3.dp,
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val maxOffsetPx = with(density) { (maxWidth - thumbSize - pad * 2).coerceAtLeast(0.dp).toPx() }
            var offsetPx by remember { mutableFloatStateOf(0f) }
            var settled by remember { mutableStateOf(false) }
            val progress = if (maxOffsetPx > 0f) (offsetPx / maxOffsetPx).coerceIn(0f, 1f) else 0f
            val fillAlpha = (progress * 0.30f + 0.08f).coerceAtMost(0.4f)

            // 进度底光
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .fillMaxSize()
                    .padding(pad)
                    .clip(trackShape)
                    .background(
                        Brush.horizontalGradient(
                            listOf(accent.copy(alpha = fillAlpha), accent.copy(alpha = fillAlpha * 0.3f)),
                        ),
                    ),
            )
            Text(
                text = if (settled) confirmedLabel else label,
                color = ink.copy(alpha = (1f - progress * 0.75f).coerceIn(0.2f, 0.7f)),
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.2.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(start = 28.dp, end = 12.dp),
            )
            // 滑块
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = pad)
                    .offset { IntOffset(offsetPx.roundToInt(), 0) }
                    .size(thumbSize)
                    .clip(thumbShape)
                    .background(
                        Brush.verticalGradient(
                            if (isDark) {
                                listOf(Color(0xFF3A3A3C), Color(0xFF252527))
                            } else {
                                listOf(Color.White.copy(alpha = 0.96f), Color(0xFFE9E9EF).copy(alpha = 0.94f))
                            },
                        ),
                        thumbShape,
                    )
                    .border(
                        0.9.dp,
                        Brush.linearGradient(
                            listOf(
                                Color.White.copy(alpha = if (isDark) 0.55f else 0.98f),
                                accent.copy(alpha = 0.22f),
                                Color.White.copy(alpha = if (isDark) 0.18f else 0.55f),
                            ),
                        ),
                        thumbShape,
                    )
                    .drawBehind {
                        drawCircle(
                            brush = Brush.radialGradient(
                                listOf(Color.White.copy(alpha = if (isDark) 0.18f else 0.6f), Color.Transparent),
                                center = Offset(size.width * 0.3f, size.height * 0.12f),
                                radius = size.width * 0.9f,
                            ),
                        )
                    }
                    .pointerInput(enabled, maxOffsetPx) {
                        if (!enabled) return@pointerInput
                        detectHorizontalDragGestures(
                            onDragStart = {
                                settled = false
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            },
                            onHorizontalDrag = { change, amount ->
                                change.consume()
                                offsetPx = (offsetPx + amount).coerceIn(0f, maxOffsetPx)
                            },
                            onDragEnd = {
                                if (offsetPx >= maxOffsetPx * 0.86f) {
                                    settled = true
                                    haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                                    onConfirm()
                                }
                                // 无论成功或提前松手都回弹，避免残留半拉状态
                                scope.launch {
                                    val start = offsetPx
                                    val steps = 18
                                    for (i in 1..steps) {
                                        val t = i.toFloat() / steps
                                        val eased = 1f - (1f - t) * (1f - t)
                                        offsetPx = start * (1f - eased)
                                        kotlinx.coroutines.delay(8)
                                    }
                                    offsetPx = 0f
                                    settled = false
                                }
                            },
                            onDragCancel = {
                                scope.launch {
                                    offsetPx = 0f
                                    settled = false
                                }
                            },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = accent.copy(alpha = if (enabled) 0.92f else 0.4f),
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }
}

/** 液态玻璃主按钮：胶囊高光玻璃，按下有弹簧缩放，自动触感反馈。 */
@Composable
fun LiquidGlassButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    accent: Color = MaterialTheme.colorScheme.primary,
) {
    val isDark = LocalIsDarkTheme.current
    val haptic = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.955f else 1f,
        animationSpec = spring(dampingRatio = 0.58f, stiffness = Spring.StiffnessMedium),
        label = "glassBtnScale",
    )
    val shape = RoundedCornerShape(15.dp)
    val contentAlpha = if (enabled) 1f else 0.42f
    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = contentAlpha
            }
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    listOf(
                        accent.copy(alpha = if (isDark) 0.82f else 0.92f),
                        accent.copy(alpha = if (isDark) 0.64f else 0.78f),
                    ),
                ),
                shape,
            )
            .border(
                0.9.dp,
                Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.62f), accent.copy(alpha = 0.22f), Color.Black.copy(alpha = 0.06f)),
                ),
                shape,
            )
            .clickable(
                enabled = enabled,
                interactionSource = interaction,
                indication = null,
            ) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .padding(horizontal = 18.dp, vertical = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.1.sp,
            maxLines = 1,
        )
    }
}