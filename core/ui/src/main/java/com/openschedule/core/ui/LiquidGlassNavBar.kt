package com.openschedule.core.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

@Immutable
data class LiquidNavItem(
    val label: String,
    val icon: ImageVector,
    val badge: Boolean = false
)

private fun rubberBandLens(x: Float, min: Float, max: Float, coeff: Float = 0.26f): Float =
    when {
        x < min -> (min - (min - x) * coeff).coerceAtLeast(min - 0.34f)
        x > max -> (max + (x - max) * coeff).coerceAtMost(max + 0.34f)
        else -> x
    }

/**
 * 底部液态玻璃导航：选中透镜实时跟手拖动，越过项目自动拉出液滴/液桥，
 * 松手按最近项目弹簧吸附；图标/文字按透镜距离连续缩放并过渡颜色，切换有玻璃水波和触感。
 */
@Composable
fun LiquidGlassNavBar(
    items: List<LiquidNavItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    opacity: Float = 1f,
    dark: Boolean = LocalIsDarkTheme.current,
    accent: Color = LocalBrandAccent.current
) {
    if (items.isEmpty()) return
    val lastIndex = items.lastIndex
    val safeSelected = selectedIndex.coerceIn(0, lastIndex)
    val idleColor = if (dark) Color.White.copy(alpha = 0.72f) else XiaouInk.copy(alpha = 0.74f)
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val backdrop = LocalLiquidBackdrop.current
    val scope = rememberCoroutineScope()
    val latestOnSelect by rememberUpdatedState(onSelect)
    val latestSafeSelected by rememberUpdatedState(safeSelected)

    var lensPos by remember { mutableFloatStateOf(safeSelected.toFloat()) } // 以“项目序号”为单位的透镜中心
    var velocityPx by remember { mutableFloatStateOf(0f) } // 每帧位移（px），驱动拉伸与拖尾
    var dragging by remember { mutableStateOf(false) }
    var pressed by remember { mutableStateOf(false) }
    val press by animateFloatAsState(
        targetValue = if (pressed || dragging) 1f else 0f,
        animationSpec = tween(160),
        label = "navPress"
    )
    var knownSelected by remember { mutableIntStateOf(safeSelected) }
    var motionJob by remember { mutableStateOf<Job?>(null) }
    val ripple = remember { Animatable(1f) }
    val barRenderer = remember { LiquidFusionRenderer() }
    val pillRenderer = remember { LiquidFusionRenderer() }
    val pillShadowPaint = rememberSoftShadowPaint(6f)
    var barCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val navOpacity = opacity.coerceIn(0f, 1f)

    fun animateLensTo(targetSlot: Int) {
        motionJob?.cancel()
        val start = lensPos
        if (abs(start - targetSlot) < 0.001f) {
            lensPos = targetSlot.toFloat()
            velocityPx = 0f
            return
        }
        motionJob = scope.launch {
            var prev = start
            Animatable(start).animateTo(
                targetValue = targetSlot.toFloat(),
                animationSpec = spring(dampingRatio = 0.66f, stiffness = 430f)
            ) {
                val delta = value - prev
                velocityPx = delta
                prev = value
                lensPos = value
            }
            lensPos = targetSlot.toFloat()
            velocityPx = 0f
        }
    }

    fun pulseRipple() {
        scope.launch {
            ripple.stop()
            ripple.snapTo(0f)
            ripple.animateTo(1f, tween(420, easing = FastOutSlowInEasing))
        }
    }

    LaunchedEffect(safeSelected) {
        if (safeSelected == knownSelected) return@LaunchedEffect
        knownSelected = safeSelected
        if (!dragging) {
            animateLensTo(safeSelected)
            pulseRipple()
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val down = event.changes.any { it.pressed }
                        if (down != pressed) pressed = down
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .height(64.dp)
                .graphicsLayer {
                    scaleX = 1f + 0.012f * press
                    scaleY = 1f + 0.016f * press
                }
                .shadow(
                    elevation = 9.dp,
                    shape = RoundedCornerShape(32.dp),
                    clip = false,
                    ambientColor = Color.Black.copy(alpha = if (dark) 0.26f else 0.055f),
                    spotColor = Color.Black.copy(alpha = if (dark) 0.34f else 0.10f)
                )
                .onGloballyPositioned { barCoords = it }
        ) {
            val slots = items.size.coerceAtLeast(1)
            val slotW = maxWidth / slots
            val slotPx = with(density) { slotW.toPx() }

            // 玻璃底座
            Canvas(Modifier.matchParentSize()) {
                val w = size.width
                val h = size.height
                val style = LiquidFusionStyle(
                    blurPx = (3.6f + 2.2f * press).dp.toPx(),
                    lensHeightPx = (19f + 7f * press).dp.toPx(),
                    lensAmountPx = (21f + 9f * press).dp.toPx(),
                    dispersion = 0.06f + 0.03f * press,
                    saturation = 1.12f,
                    depthEffect = 0.50f + 0.12f * press,
                    paddingPx = 24.dp.toPx(),
                    fusionPx = 0f,
                    tintAlpha = (0.005f + 0.016f * navOpacity).coerceIn(0.005f, 0.026f),
                    rimAlpha = 0.84f,
                    glow = 0.10f + 0.08f * press
                )
                drawFusedLiquidGlass(
                    backdrop = backdrop,
                    renderer = barRenderer,
                    owner = barCoords,
                    lobes = listOf(LiquidLobe(w / 2f, h / 2f, w / 2f, h / 2f)),
                    style = style,
                    fallbackAlpha = (0.30f + 0.20f * navOpacity).coerceIn(0.28f, 0.52f)
                )
            }

            // 会跟手拖动、拉伸、液滴融合的选中透镜
            Canvas(Modifier.matchParentSize()) {
                val sw = slotPx
                val cy = size.height / 2f
                // 选中玻璃透镜比整个格子略窄，形成一颗独立的清透气泡，而不是整格蓝底胶囊
                val restW = (sw * 0.78f).coerceAtLeast(60.dp.toPx())
                val restH = 48.dp.toPx()
                val cx = (sw * (lensPos + 0.5f)).coerceIn(-sw * 0.26f, size.width + sw * 0.26f)

                val moving = dragging || abs(velocityPx) > 0.30f
                val stretch = if (moving) {
                    (abs(velocityPx) / (sw * 0.50f)).coerceIn(0f, 0.22f)
                } else 0f
                val cw = restW * (1f + stretch) * (1f + 0.018f * press)
                val ch = restH * (1f - 0.40f * stretch) * (1f + 0.012f * press)
                val left = cx - cw / 2f
                val top = cy - ch / 2f
                val radius = ch / 2f

                // 水波光圈：中性折射环，不做彩色描边
                val rp = ripple.value
                if (rp > 0.002f && rp < 0.998f) {
                    val r0 = restH * 0.52f
                    for (k in 0..1) {
                        val pk = (rp * 1.22f - k * 0.22f).coerceIn(0f, 1f)
                        if (pk <= 0.01f || pk >= 0.99f) continue
                        val rr = r0 * (0.72f + 1.30f * pk)
                        val a = (1f - pk) * (if (k == 0) 0.26f else 0.10f)
                        drawCircle(
                            color = Color(0xFF8A93A2).copy(alpha = a * 0.42f),
                            radius = rr,
                            center = Offset(cx, cy),
                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.0.dp.toPx() * (1f - k * 0.2f))
                        )
                        drawCircle(
                            color = Color.White.copy(alpha = a * 0.55f),
                            radius = rr,
                            center = Offset(cx, cy),
                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 0.8.dp.toPx() * (1f - k * 0.2f))
                        )
                    }
                }

                // 拖动/吸附时的尾部圆液滴：速度越快拖得越远，越远越小，过远自动断开
                val tailShift = if (moving) (velocityPx * 4.4f).coerceIn(-sw * 0.9f, sw * 0.9f) else 0f
                val tailActive = moving && abs(tailShift) > 3.dp.toPx()
                val tailScale = if (tailActive) {
                    (1f - (abs(tailShift) / (sw * 1.55f)).coerceIn(0f, 0.78f))
                } else 0f
                val tailHalfW = restH * 0.16f * tailScale
                val tailHalfH = tailHalfW
                val rawTailCx = cx - tailShift
                val tailCx = rawTailCx.coerceIn(restH * 0.30f, size.width - restH * 0.30f)
                val gap = abs(cx - tailCx) - (cw * 0.5f + tailHalfW)
                val fusionK = if (tailActive) {
                    liquidFusionK(gapPx = gap, minPx = 14.dp.toPx(), maxPx = 34.dp.toPx())
                } else 0f
                val lobes = buildList {
                    add(LiquidLobe(cx, cy, cw * 0.5f, ch * 0.5f))
                    if (tailActive && tailHalfW > 0.5f) {
                        add(LiquidLobe(tailCx, cy, tailHalfW, tailHalfH))
                    }
                }

                drawLiquidSoftShadow(
                    paint = pillShadowPaint,
                    x = left,
                    y = top,
                    w = cw,
                    h = ch,
                    radiusPx = radius,
                    offsetY = (2.0f + 0.8f * press).dp.toPx(),
                    alpha = 0.12f + 0.08f * press
                )

                val style = LiquidFusionStyle(
                    blurPx = (2.8f + 2.0f * press).dp.toPx(),
                    lensHeightPx = (17f + 7f * press).dp.toPx(),
                    lensAmountPx = (20f + 9f * press).dp.toPx(),
                    dispersion = 0.04f + 0.02f * press,
                    saturation = 1.08f,
                    depthEffect = 0.52f + 0.14f * press,
                    paddingPx = 24.dp.toPx(),
                    fusionPx = fusionK,
                    tintAlpha = 0.007f + 0.014f * navOpacity + 0.016f * press,
                    rimAlpha = 0.86f,
                    glow = 0.22f + 0.16f * press
                )
                drawFusedLiquidGlass(
                    backdrop = backdrop,
                    renderer = pillRenderer,
                    owner = barCoords,
                    lobes = lobes,
                    style = style,
                    fallbackAlpha = 0.34f
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(items.size, slotPx, safeSelected) {
                        if (items.size <= 1) return@pointerInput
                        var dragStartPos = 0f
                        var dragTotal = 0f
                        detectHorizontalDragGestures(
                            onDragStart = {
                                motionJob?.cancel()
                                scope.launch {
                                    ripple.stop()
                                    ripple.snapTo(1f)
                                }
                                dragging = true
                                dragStartPos = lensPos
                                dragTotal = 0f
                                velocityPx = 0f
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            },
                            onHorizontalDrag = { change, amount ->
                                change.consume()
                                dragTotal += amount
                                val raw = dragStartPos + dragTotal / slotPx
                                lensPos = rubberBandLens(raw, 0f, lastIndex.toFloat())
                                velocityPx = velocityPx * 0.62f + amount * 0.38f
                            },
                            onDragEnd = {
                                dragging = false
                                val target = lensPos.roundToInt().coerceIn(0, lastIndex)
                                val current = latestSafeSelected
                                knownSelected = target
                                if (target != current) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    latestOnSelect(target)
                                }
                                animateLensTo(target)
                                pulseRipple()
                            },
                            onDragCancel = {
                                dragging = false
                                animateLensTo(latestSafeSelected)
                            }
                        )
                    },
                verticalAlignment = Alignment.CenterVertically
            ) {
                items.forEachIndexed { i, item ->
                    val proximity = (1f - abs(lensPos - i).coerceIn(0f, 1.45f)).coerceIn(0f, 1f)
                    val iconScale = 1f + 0.18f * proximity
                    val contentColor = lerp(idleColor, accent, proximity)
                    val selected = i == safeSelected
                    val interactionSource = remember { MutableInteractionSource() }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clickable(interactionSource = interactionSource, indication = null) {
                                if (!selected) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    latestOnSelect(i)
                                }
                            },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Box {
                            Icon(
                                imageVector = item.icon,
                                contentDescription = buildString {
                                    append(item.label)
                                    if (item.badge) append("，有可用更新")
                                },
                                tint = contentColor,
                                modifier = Modifier
                                    .size(22.dp)
                                    .graphicsLayer {
                                        scaleX = iconScale
                                        scaleY = iconScale
                                        translationY = -2.4.dp.toPx() * proximity
                                    }
                            )
                            if (item.badge) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .offset(x = 3.dp, y = (-2).dp)
                                        .size(7.dp)
                                        .background(MaterialTheme.colorScheme.error, CircleShape)
                                        .border(1.dp, MaterialTheme.colorScheme.surface, CircleShape)
                                )
                            }
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = item.label,
                            fontSize = 11.sp,
                            lineHeight = 13.sp,
                            fontWeight = if (proximity > 0.5f) FontWeight.SemiBold else FontWeight.Medium,
                            textAlign = TextAlign.Center,
                            color = contentColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .padding(horizontal = 2.dp)
                                .graphicsLayer {
                                    val s = 1f + 0.06f * proximity
                                    scaleX = s
                                    scaleY = s
                                }
                        )
                    }
                }
            }
        }
    }
}