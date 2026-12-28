package com.openschedule.core.ui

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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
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
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** Apple 体系里唯一强调色：交互蓝。 */
private val AppleBlueLight = Color(0xFF0071E3)
private val AppleBlueDark = Color(0xFF2997FF)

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
    val shape = RoundedCornerShape(cornerRadius)
    val tintAlpha = (0.06f + alpha.coerceIn(0f, 1f) * 0.20f).coerceIn(0.07f, 0.27f)
    val tintColor = if (isDark) Color(0xFF1C1C1E) else Color(0xFFFAFAFC)
    val style = remember(isDark, tintAlpha) {
        HazeStyle(
            backgroundColor = Color.Transparent,
            tints = listOf(HazeTint(tintColor.copy(alpha = tintAlpha))),
            blurRadius = 28.dp,
            noiseFactor = 0f,
            fallbackTint = HazeTint(tintColor.copy(alpha = if (isDark) 0.64f else 0.58f)),
        )
    }
    // 玻璃本体的透光渐变：左上偏亮，右下略暗，保证能看清背后的内容。
    val glassFill = Brush.verticalGradient(
        if (isDark) {
            listOf(Color.White.copy(alpha = 0.11f), Color.White.copy(alpha = 0.025f))
        } else {
            listOf(Color.White.copy(alpha = 0.46f), Color.White.copy(alpha = 0.14f))
        },
    )
    val rimBrush = if (isDark) {
        Brush.linearGradient(
            0f to Color.White.copy(alpha = 0.52f),
            0.28f to Color.White.copy(alpha = 0.12f),
            0.62f to Color.White.copy(alpha = 0.03f),
            1f to Color.White.copy(alpha = 0.30f),
        )
    } else {
        Brush.linearGradient(
            0f to Color.White.copy(alpha = 0.96f),
            0.30f to Color.White.copy(alpha = 0.38f),
            0.68f to Color.Black.copy(alpha = 0.045f),
            1f to Color.Black.copy(alpha = 0.11f),
        )
    }
    val innerRim = if (isDark) Color.White.copy(alpha = 0.13f) else Color.White.copy(alpha = 0.48f)
    val caustic = if (isDark) Color(0xFF8FC7FF).copy(alpha = 0.10f) else Color.White.copy(alpha = 0.30f)

    Box(
        modifier = modifier
            .then(
                if (shadowElevation > 0.dp) {
                    Modifier.shadow(
                        elevation = shadowElevation,
                        shape = shape,
                        clip = false,
                        ambientColor = Color.Black.copy(alpha = if (isDark) 0.30f else 0.06f),
                        spotColor = Color.Black.copy(alpha = if (isDark) 0.42f else 0.14f),
                    )
                } else {
                    Modifier
                },
            )
            .clip(shape)
            .then(
                if (haze != null) Modifier.hazeEffect(haze, style) else Modifier,
            )
            .background(glassFill)
            .drawBehind {
                // 顶部偏左的镜面辉光
                drawRect(
                    Brush.radialGradient(
                        colors = listOf(Color.White.copy(alpha = if (isDark) 0.18f else 0.54f), Color.Transparent),
                        center = Offset(size.width * 0.24f, -size.height * 0.12f),
                        radius = maxOf(size.width * 0.62f, size.height * 1.15f),
                    ),
                )
                // 底部右侧的冷色焦散，模拟折射聚光
                drawRect(
                    Brush.radialGradient(
                        colors = listOf(caustic, Color.Transparent),
                        center = Offset(size.width * 0.84f, size.height * 1.08f),
                        radius = maxOf(size.width * 0.55f, size.height * 0.9f),
                    ),
                )
                // 顶部一线高光
                drawLine(
                    brush = Brush.horizontalGradient(
                        listOf(Color.Transparent, Color.White.copy(alpha = if (isDark) 0.30f else 0.82f), Color.Transparent),
                    ),
                    start = Offset(size.width * 0.16f, 1.2f),
                    end = Offset(size.width * 0.84f, 1.2f),
                    strokeWidth = 1.1.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }
            .border(0.9.dp, rimBrush, shape)
            .drawWithContent {
                drawContent()
                // 内层玻璃折射边：贴着外框的一圈细白光
                val inset = 1.4.dp.toPx()
                val radius = (cornerRadius.toPx() - inset).coerceAtLeast(0f)
                drawRoundRect(
                    color = innerRim,
                    topLeft = Offset(inset, inset),
                    size = Size(size.width - inset * 2, size.height - inset * 2),
                    cornerRadius = CornerRadius(radius, radius),
                    style = Stroke(width = 0.7.dp.toPx()),
                )
            },
    ) {
        content()
    }
}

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
    val accent = if (isDark) AppleBlueDark else AppleBlueLight
    val idle = if (isDark) Color.White.copy(alpha = 0.62f) else Color(0xFF1D1D1F).copy(alpha = 0.56f)
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val safeIndex = selectedIndex.coerceIn(0, titles.lastIndex)
    var dragDp by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }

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
            val stepPx = with(density) { (tabWidth + gap).toPx() }
            val maxOffsetPx = stepPx * titles.lastIndex
            val basePx = stepPx * safeIndex
            val rawPx = (basePx + dragDp).coerceIn(
                if (titles.size > 1) -stepPx * 0.18f else 0f,
                if (titles.size > 1) maxOffsetPx + stepPx * 0.18f else 0f,
            )
            val lensX by animateDpAsState(
                targetValue = with(density) { rawPx.toDp() },
                animationSpec = spring(dampingRatio = 0.76f, stiffness = Spring.StiffnessMedium),
                label = "tabLens",
            )
            val stretchDp = with(density) {
                val overshoot = when {
                    rawPx < 0f -> -rawPx
                    rawPx > maxOffsetPx -> rawPx - maxOffsetPx
                    else -> 0f
                }
                (overshoot / density.density).coerceIn(0f, 14f).toFloat()
            }.dp
            val lensHeight = 38.dp
            val pillShape = RoundedCornerShape(19.dp)

            // 玻璃透镜画在文字 Row 之下：先放透镜，再放标签文字。
            Box(
                modifier = Modifier
                    .offset(x = pad + lensX, y = pad)
                    .width(tabWidth + stretchDp)
                    .height(lensHeight)
                    .shadow(
                        elevation = 4.dp,
                        shape = pillShape,
                        clip = false,
                        ambientColor = Color.Black.copy(alpha = if (isDark) 0.3f else 0.06f),
                        spotColor = Color.Black.copy(alpha = if (isDark) 0.35f else 0.10f),
                    )
                    .clip(pillShape)
                    .background(
                        Brush.verticalGradient(
                            if (isDark) {
                                listOf(Color.White.copy(alpha = 0.24f), accent.copy(alpha = 0.16f), Color.White.copy(alpha = 0.07f))
                            } else {
                                listOf(Color.White.copy(alpha = 0.92f), Color.White.copy(alpha = 0.58f), accent.copy(alpha = 0.08f))
                            },
                        ),
                    )
                    .border(
                        0.9.dp,
                        Brush.linearGradient(
                            listOf(
                                Color.White.copy(alpha = if (isDark) 0.50f else 0.98f),
                                Color.White.copy(alpha = if (isDark) 0.10f else 0.35f),
                                Color.White.copy(alpha = if (isDark) 0.26f else 0.62f),
                            ),
                        ),
                        pillShape,
                    )
                    .drawBehind {
                        drawRect(
                            Brush.radialGradient(
                                listOf(Color.White.copy(alpha = if (isDark) 0.18f else 0.58f), Color.Transparent),
                                center = Offset(size.width * 0.30f, -size.height * 0.1f),
                                radius = size.width * 0.8f,
                            ),
                        )
                    },
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(pad)
                    .pointerInput(titles.size, safeIndex) {
                        if (titles.size <= 1) return@pointerInput
                        detectHorizontalDragGestures(
                            onDragStart = {
                                dragging = true
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            },
                            onHorizontalDrag = { change, amount ->
                                change.consume()
                                dragDp = (dragDp + amount).coerceIn(
                                    -stepPx * 1.25f,
                                    (maxOffsetPx - basePx) + stepPx * 1.25f,
                                )
                            },
                            onDragEnd = {
                                val target = ((basePx + dragDp) / stepPx).roundToInt().coerceIn(0, titles.lastIndex)
                                dragDp = 0f
                                dragging = false
                                if (target != safeIndex) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSelect(target)
                                }
                            },
                            onDragCancel = {
                                dragDp = 0f
                                dragging = false
                            },
                        )
                    },
                horizontalArrangement = Arrangement.spacedBy(gap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                titles.forEachIndexed { i, title ->
                    val selected = i == safeIndex
                    val scale by animateFloatAsState(
                        targetValue = if (selected) 1f else if (dragging) 0.98f else 1f,
                        animationSpec = spring(dampingRatio = 0.66f, stiffness = Spring.StiffnessMediumLow),
                        label = "tabScale",
                    )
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
                                    onSelect(i)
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
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                letterSpacing = (-0.1).sp,
                            ),
                            color = if (selected) accent else idle,
                        )
                    }
                }
            }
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