package com.openschedule.core.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.isActive
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.tanh

/**
 * 岱宗盒子式「卡片 → 整页」转场：
 * 点哪张卡，新页面就以那张卡的矩形为窗口，等比铺满后长到全屏；底页缩到 0.9、模糊并压暗。
 * 返回时整页先收成卡片大小再落回原位，底页同步退回原样。
 * 页面内容不走透明度交叉淡化，避免旧页文字和新页文字重叠残留。
 */

/** 点击时登记的起点矩形（root 坐标）、圆角像素，以及按下态内缩比例（截图时去掉按压缩小的白边）。 */
data class CardZoomOrigin(val bounds: Rect, val cornerPx: Float, val insetFraction: Float = 0f)

/** 页面推入/返回前，由被点的卡片登记起点；[CardZoomHost] 消费。 */
object CardZoomOrigins {
    private var pending: CardZoomOrigin? = null
    private var armedAt = 0L

    fun arm(bounds: Rect, cornerPx: Float, insetFraction: Float = 0f) {
        if (bounds.width > 1f && bounds.height > 1f) {
            pending = CardZoomOrigin(bounds, cornerPx, insetFraction.coerceIn(0f, 0.08f))
            armedAt = android.os.SystemClock.uptimeMillis()
        }
    }

    internal fun consume(): CardZoomOrigin? {
        val value = pending
        pending = null
        val fresh = android.os.SystemClock.uptimeMillis() - armedAt <= 1_500L
        return value?.takeIf { fresh }
    }

    internal fun clear() {
        pending = null
    }
}

/**
 * 卡面与页面的交接：全部按「窗口长到了几成」排，不按时间（移植自岱宗盒子 CardZoom）。
 * 打开：长到一小段就开始露页面，六成时卡面已退完。
 * 返回：缩到四成以下卡面才浮出来，到原位时已全是卡片。
 */
private object CardZoomHandoff {
    /** 卡面垫的页面底色铺了几成：贴近卡片时没有，只有卡面自己的内容。 */
    fun fillAlpha(grown: Float, popping: Boolean): Float =
        if (popping) smooth(grown / 0.01f) else smooth(grown / 0.05f)

    /** 页面这一层的透明度：底色铺满之后才垫到下面。 */
    fun pageAlpha(grown: Float, popping: Boolean): Float =
        if (popping) smooth((grown - 0.01f) / 0.03f) else smooth((grown - 0.05f) / 0.04f)

    /** 卡面（连同它的底色）盖在页面上的透明度。 */
    fun veilAlpha(grown: Float, popping: Boolean): Float =
        if (popping) 1f - smoother((grown - 0.04f) / 0.34f) else 1f - smoother((grown - 0.1f) / 0.5f)

    private fun smooth(x: Float): Float {
        val t = x.coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun smoother(x: Float): Float {
        val t = x.coerceIn(0f, 1f)
        return t * t * t * (t * (t * 6f - 15f) + 10f)
    }
}

private enum class CardZoomMode { Idle, Push, Pop, Landing }

private data class LocalOrigin(val bounds: Rect, val cornerPx: Float)

private data class OriginEntry(val origin: LocalOrigin, val snapshot: ImageBitmap?)

/**
 * 页面容器：`targetState` 的深度增加时按 [CardZoomOrigins] 登记的卡片矩形展开，深度减少时缩回该矩形。
 * 同深度切换（底部 Tab）直接切换，不播缩放动画。
 */
@Composable
fun <S> CardZoomHost(
    targetState: S,
    stateKey: (S) -> Any,
    depthOf: (S) -> Int,
    modifier: Modifier = Modifier,
    pageBackground: Color = Color.White,
    content: @Composable (S) -> Unit,
) {
    val density = LocalDensity.current
    val view = LocalView.current
    val screenCornerPx = with(density) { 28.dp.toPx() }
    // 顶页窗口铺满的是 Scaffold 内容区（不含状态栏），到满屏时四角必须是直角；
    // 用 28dp 圆角会悬在状态栏下方露出底色，看起来就是顶部两个角很久不消失。
    val fullCornerPx = 0f
    val saveable = rememberSaveableStateHolder()

    // 两个固定槽位（slotA/slotB）轮流承担“顶页/底页”角色。页面在生命周期内始终留在自己出生的槽位，
// 转场只翻转 topSlot，不把页面内容从顶层槽搬到 behind 槽（旧写法同一 stateKey 同时两处出现，
// rememberSaveable 会被重建清零：返回后列表跳回顶部、卡片替身落在旧位置）。
    var slotA by remember { mutableStateOf<S?>(targetState) }
    var slotB by remember { mutableStateOf<S?>(null) }
    var topSlot by remember { mutableIntStateOf(0) }
    var displayed by remember { mutableStateOf(targetState) }
    var mode by remember { mutableStateOf(CardZoomMode.Idle) }
    var windowRect by remember { mutableStateOf<Rect?>(null) }
    var grown by remember { mutableFloatStateOf(1f) }
    var originCornerPx by remember { mutableFloatStateOf(24f) }
    var originBounds by remember { mutableStateOf<Rect?>(null) }
    var overlaySnapshot by remember { mutableStateOf<ImageBitmap?>(null) }
    var fullSize by remember { mutableStateOf(IntSize.Zero) }
    var rootOffset by remember { mutableStateOf(Offset.Zero) }
    var touchPos by remember { mutableStateOf<Offset?>(null) }
    val origins = remember { ArrayDeque<OriginEntry>() }
    val fullW = fullSize.width.toFloat()
    val fullH = fullSize.height.toFloat()
    val active = mode != CardZoomMode.Idle
    val windowed = mode == CardZoomMode.Push || mode == CardZoomMode.Pop
    val baseState = if (topSlot == 0) slotB else slotA

    Box(
        modifier = modifier
            .onGloballyPositioned {
                fullSize = it.size
                rootOffset = it.boundsInRoot().topLeft
            }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        if (event.type == PointerEventType.Press) {
                            touchPos = event.changes.firstOrNull()?.position
                        }
                    }
                }
            },
    ) {
        LaunchedEffect(targetState) {
            val curTopSlot = topSlot
            val curBase = if (curTopSlot == 0) slotB else slotA
            // 推入动画途中立刻返回：目标又变回底页，取消推入并恢复底页。
            if (mode == CardZoomMode.Push && targetState == curBase) {
                origins.removeLastOrNull()
                if (curTopSlot == 0) slotA = null else slotB = null
                topSlot = 1 - curTopSlot
                displayed = targetState
                mode = CardZoomMode.Idle
                windowRect = null
                grown = 1f
                overlaySnapshot = null
                return@LaunchedEffect
            }
            // 返回动画途中立刻又点回原页：取消返回，清掉刚放进底槽位的目标。
            if (mode == CardZoomMode.Pop && targetState == displayed) {
                val baseSlot = 1 - curTopSlot
                if (baseSlot == 0) slotA = null else slotB = null
                mode = CardZoomMode.Idle
                windowRect = null
                grown = 1f
                overlaySnapshot = null
                return@LaunchedEffect
            }
            if (targetState == displayed) return@LaunchedEffect
            val from = displayed
            val fromDepth = depthOf(from)
            val toDepth = depthOf(targetState)
            if (toDepth == fromDepth) {
                if (toDepth == 0) origins.clear()
                CardZoomOrigins.clear()
                val baseSlot = 1 - curTopSlot
                if (baseSlot == 0) slotA = null else slotB = null
                if (curTopSlot == 0) slotA = targetState else slotB = targetState
                displayed = targetState
                mode = CardZoomMode.Idle
                windowRect = null
                grown = 1f
                overlaySnapshot = null
                return@LaunchedEffect
            }
            val fullW = fullSize.width.toFloat()
            val fullH = fullSize.height.toFloat()
            if (fullW <= 1f || fullH <= 1f) {
                val baseSlot = 1 - curTopSlot
                if (baseSlot == 0) slotA = null else slotB = null
                if (curTopSlot == 0) slotA = targetState else slotB = targetState
                displayed = targetState
                mode = CardZoomMode.Idle
                windowRect = null
                grown = 1f
                overlaySnapshot = null
                return@LaunchedEffect
            }
            val fullRect = Rect(0f, 0f, fullW, fullH)
            if (toDepth > fromDepth) {
                val clicked = CardZoomOrigins.consume()
                val origin = clicked
                    ?.toLocal(rootOffset, fullW, fullH)
                    ?: fallbackOrigin(touchPos, fullW, fullH, density)
                // 趁窗口里仍是旧页原样，抓一块被点卡片的真实画面；抓不到就退回普通展开（不阻塞动画）。
                // 卡片按下时会等比缩小几%，按内缩量裁掉四周白边，转场里卡面才铺得满窗口。
                val snapRect = origin.bounds.insetByFraction(clicked?.insetFraction ?: 0f)
                val rootBounds = snapRect.translate(rootOffset.x, rootOffset.y)
                val snapshot = captureWindowSnapshot(view, rootBounds)
                origins.addLast(OriginEntry(origin, snapshot))
                // 旧页留在原槽位当底页（不搬家）；新页放进另一个空槽位成为顶页。
                val newTop = 1 - curTopSlot
                if (newTop == 0) slotA = targetState else slotB = targetState
                topSlot = newTop
                displayed = targetState
                mode = CardZoomMode.Push
                originCornerPx = origin.cornerPx
                overlaySnapshot = snapshot
                grown = 0f
                windowRect = origin.bounds

                val motion = CardMotion(origin.bounds)
                val startedAt = withFrameNanos { it }
                var prevFrame = startedAt
                var elapsed = 0f
                while (isActive) {
                    val now = withFrameNanos { it }
                    elapsed += ((now - prevFrame).coerceIn(0L, 34_000_000L)) / 1e9f
                    prevFrame = now
                    motion.advance(now, fullRect, CardMotion.Mode.Open)
                    val rect = motion.rect
                    windowRect = rect
                    grown = motion.grown(origin.bounds, Size(fullW, fullH))
                    if (motion.visuallyAt(fullRect) || elapsed >= 0.46f || now - startedAt > 2_500_000_000L) break
                }
                // 推入结束：清掉底页槽位（它的 rememberSaveable 状态存进 saveable holder），顶页一步没挪过槽位。
                val oldSlot = 1 - topSlot
                if (oldSlot == 0) slotA = null else slotB = null
                windowRect = fullRect
                grown = 1f
                mode = CardZoomMode.Idle
                overlaySnapshot = null
            } else {
                val entry = origins.removeLastOrNull()
                val origin = entry?.origin
                    ?: fallbackOrigin(touchPos, fullW, fullH, density)
                // 目标页放进另一个空槽位当底页（从 saveable holder 恢复状态），当前顶页原地收成卡片。
                val baseSlot = 1 - curTopSlot
                if (baseSlot == 0) slotA = targetState else slotB = targetState
                mode = CardZoomMode.Pop
                originCornerPx = origin.cornerPx
                originBounds = origin.bounds
                overlaySnapshot = entry?.snapshot
                grown = 1f
                windowRect = fullRect

                val motion = CardMotion(fullRect)
                val startedAt = withFrameNanos { it }
                var prevFrame = startedAt
                var elapsed = 0f
                while (isActive) {
                    val now = withFrameNanos { it }
                    elapsed += ((now - prevFrame).coerceIn(0L, 34_000_000L)) / 1e9f
                    prevFrame = now
                    motion.advance(now, origin.bounds, CardMotion.Mode.Pop)
                    val rect = motion.rect
                    windowRect = rect
                    grown = motion.grown(origin.bounds, Size(fullW, fullH))
                    if (elapsed >= 0.46f || motion.visuallyAt(origin.bounds) || now - startedAt > 2_500_000_000L) break
                }
                if (motion.visuallyAt(origin.bounds) || motion.settled || elapsed >= 0.9f) {
                    // 清掉旧顶页槽位（存下它的状态），把顶页身份交给已经铺满全屏的目标页槽位。
                    if (topSlot == 0) slotA = null else slotB = null
                    topSlot = 1 - topSlot
                    displayed = targetState
                    mode = CardZoomMode.Idle
                    windowRect = null
                    grown = 1f
                    overlaySnapshot = null
                } else {
                    // 页面转场时钟到这里就结束了：底页恢复原样（不再模糊/压暗），
                    // 只有原卡替身继续收尾落到原位，避免背景一直糊着等弹簧、看起来在卡片位置卡一下。
                    if (topSlot == 0) slotA = null else slotB = null
                    topSlot = 1 - topSlot
                    displayed = targetState
                    mode = CardZoomMode.Landing
                    var tailPrev = prevFrame
                    var tailElapsed = 0f
                    while (isActive) {
                        val now = withFrameNanos { it }
                        tailElapsed += ((now - tailPrev).coerceIn(0L, 34_000_000L)) / 1e9f
                        tailPrev = now
                        motion.advance(now, origin.bounds, CardMotion.Mode.Pop)
                        windowRect = motion.rect
                        grown = motion.grown(origin.bounds, Size(fullW, fullH))
                        if (motion.settled || motion.visuallyAt(origin.bounds) || tailElapsed >= 0.7f) break
                    }
                    mode = CardZoomMode.Idle
                    windowRect = null
                    grown = 1f
                    overlaySnapshot = null
                }
            }
        }

        // 固定双槽位：先声明 slotA 再声明 slotB（声明顺序永不交换），靠 zIndex 控制层级：
        // 0 = 底页，1 = 压暗层，2 = 顶页，3 = 卡面替身。转场只翻转 topSlot，页面内容从不换槽位。
        val renderSlot: @Composable (S?, Boolean) -> Unit = { state, isTop ->
            if (state != null) {
                val layer = if (isTop) {
                    Modifier.graphicsLayer {
                        renderEffect = null
                        val rect = if (windowed) windowRect else null
                        if (rect != null) {
                            val winWidth = rect.width.coerceAtLeast(1f)
                            val winHeight = rect.height.coerceAtLeast(1f)
                            val s = maxOf(winWidth / fullW, winHeight / fullH).coerceIn(0.05f, 1.06f)
                            transformOrigin = TransformOrigin(0f, 0f)
                            scaleX = s
                            scaleY = s
                            translationX = rect.left
                            translationY = rect.top
                            val radius = (originCornerPx + (fullCornerPx - originCornerPx) * grown) / s
                            shape = PixelRoundRectShape(
                                Rect(0f, 0f, winWidth / s, winHeight / s),
                                radius,
                            )
                            clip = true
                            alpha = when {
                                overlaySnapshot != null ->
                                    CardZoomHandoff.pageAlpha(grown, mode == CardZoomMode.Pop)
                                mode == CardZoomMode.Pop ->
                                    ((grown - 0.015f) / (0.06f - 0.015f)).coerceIn(0f, 1f)
                                else -> 1f
                            }
                            compositingStrategy = if (alpha <= 0f) CompositingStrategy.Auto else CompositingStrategy.ModulateAlpha
                        } else {
                            // 动画结束后必须显式还原，否则 graphicsLayer 会保留上一帧的裁剪/透明度把页头裁没。
                            transformOrigin = TransformOrigin(0f, 0f)
                            scaleX = 1f
                            scaleY = 1f
                            translationX = 0f
                            translationY = 0f
                            shape = RectangleShape
                            clip = false
                            alpha = 1f
                            // 恢复默认合成策略，避免 WebView 在无离屏图层时闪白。
                            compositingStrategy = CompositingStrategy.Auto
                        }
                    }
                } else {
                    // 底页：推入时是被盖住的旧页，返回时是正在回来的上一页；缩到 0.9 + 模糊 + 压暗。
                    Modifier.graphicsLayer {
                        val depth = recedeDepth(grown)
                        val scale = 1f + (0.9f - 1f) * depth
                        transformOrigin = TransformOrigin(0.5f, 0.5f)
                        scaleX = scale
                        scaleY = scale
                        translationX = 0f
                        translationY = 0f
                        shape = PixelRoundRectShape(
                            Rect(0f, 0f, fullW, fullH),
                            screenCornerPx / scale,
                        )
                        clip = true
                        val blur = 30.dp.toPx() * blurDepth(grown)
                        renderEffect = if (blur > 0.5f) {
                            BlurEffect(blur, blur, TileMode.Clamp)
                        } else null
                        alpha = 1f
                        compositingStrategy = CompositingStrategy.Auto
                    }
                }
                Box(
                    Modifier
                        .fillMaxSize()
                        .zIndex(if (isTop) 2f else 0f)
                        .then(layer)
                        .drawBehind {
                            if (isTop && mode != CardZoomMode.Idle) drawRect(pageBackground)
                        },
                ) {
                    saveable.SaveableStateProvider(stateKey(state).toString()) {
                        content(state)
                    }
                }
            } else {
                Box(Modifier.fillMaxSize().zIndex(if (isTop) 2f else 0f))
            }
        }
        renderSlot(slotA, topSlot == 0)
        renderSlot(slotB, topSlot == 1)
        if (baseState != null) {
            Box(
                Modifier
                    .fillMaxSize()
                    .zIndex(1f)
                    .drawBehind {
                        drawRect(Color.Black.copy(alpha = 0.42f * recedeDepth(grown)))
                    },
            )
        }

        // 卡面替身：打开时把被点卡片的真实画面铺在窗口上，按 grown 淡出交给页面；
        // 返回时页面先缩、卡面在后半段浮出来，最后整张卡落回原位（移植自岱宗盒子 OriginContentOverlay）。
        val snap = overlaySnapshot
        if (active && snap != null) {
            val popNow = mode == CardZoomMode.Pop || mode == CardZoomMode.Landing
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize().zIndex(3f)) {
                val rect = windowRect ?: return@Canvas
                val winWidth = rect.width.coerceAtLeast(1f)
                val winHeight = rect.height.coerceAtLeast(1f)
                if (winWidth <= 1f || winHeight <= 1f) return@Canvas
                val standIn = if (mode == CardZoomMode.Landing) {
                    val anchor = originBounds ?: return@Canvas
                    val sizeAway = maxOf(
                        abs(rect.width / anchor.width.coerceAtLeast(1f) - 1f),
                        abs(rect.height / anchor.height.coerceAtLeast(1f) - 1f),
                    ) / 0.14f
                    val shiftAway = (rect.center - anchor.center).getDistance() /
                        (anchor.minDimension.coerceAtLeast(1f) * 0.6f)
                    val away = maxOf(sizeAway, shiftAway)
                    val t = ((away - 0.3f) / 0.7f).coerceIn(0f, 1f)
                    t * t * (3f - 2f * t)
                } else 1f
                val veil = CardZoomHandoff.veilAlpha(grown, popNow) * standIn
                if (veil <= 0f) return@Canvas
                val corner = if (mode == CardZoomMode.Landing) {
                    originCornerPx
                } else {
                    lerp(originCornerPx, fullCornerPx, grown.coerceIn(0f, 1f))
                }
                val path = Path().apply {
                    addRoundRect(RoundRect(rect, CornerRadius(corner.coerceAtLeast(0f))))
                }
                val fill = CardZoomHandoff.fillAlpha(grown, popNow)
                if (fill > 0f) {
                    drawPath(path, pageBackground.copy(alpha = pageBackground.alpha * fill * veil))
                }
                clipPath(path) {
                    drawImage(
                        image = snap,
                        dstOffset = IntOffset(rect.left.roundToInt(), rect.top.roundToInt()),
                        dstSize = IntSize(winWidth.roundToInt().coerceAtLeast(1), winHeight.roundToInt().coerceAtLeast(1)),
                        alpha = veil,
                        filterQuality = FilterQuality.High,
                    )
                }
            }
        }
    }
}

private fun recedeDepth(grown: Float): Float = grown.coerceIn(0f, 1f).pow(1.5f)

private fun blurDepth(grown: Float): Float {
    val left = 1f - grown.coerceIn(0f, 1f)
    return 1f - left * left
}

private fun Rect.insetByFraction(fraction: Float): Rect {
    if (fraction <= 0f) return this
    val dx = width * fraction
    val dy = height * fraction
    return Rect(left + dx, top + dy, right - dx, bottom - dy)
}

private fun CardZoomOrigin.toLocal(rootOffset: Offset, fullW: Float, fullH: Float): LocalOrigin {
    val translated = bounds.translate(-rootOffset.x, -rootOffset.y)
    val left = translated.left.coerceIn(0f, (fullW - 48f).coerceAtLeast(0f))
    val top = translated.top.coerceIn(0f, (fullH - 48f).coerceAtLeast(0f))
    val right = translated.right.coerceIn(left + 1f, fullW)
    val bottom = translated.bottom.coerceIn(top + 1f, fullH)
    return LocalOrigin(Rect(left, top, right, bottom), cornerPx.coerceAtLeast(0f))
}

private fun fallbackOrigin(touch: Offset?, fullW: Float, fullH: Float, density: Density): LocalOrigin {
    val cw = with(density) { 160.dp.toPx() }.coerceAtMost(fullW * 0.6f)
    val ch = with(density) { 104.dp.toPx() }.coerceAtMost(fullH * 0.35f)
    val center = touch ?: Offset(fullW / 2f, fullH / 2f)
    val cx = center.x.coerceIn(cw / 2f + 8f, (fullW - cw / 2f - 8f).coerceAtLeast(cw / 2f + 8f))
    val cy = center.y.coerceIn(ch / 2f + 8f, (fullH - ch / 2f - 8f).coerceAtLeast(ch / 2f + 8f))
    return LocalOrigin(
        Rect(cx - cw / 2f, cy - ch / 2f, cx + cw / 2f, cy + ch / 2f),
        with(density) { 22.dp.toPx() },
    )
}

/** 裁剪用的形状：页面上的一块圆角矩形，[radius] 是缩放前的像素半径。 */
private class PixelRoundRectShape(private val rect: Rect, private val radius: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rounded(RoundRect(rect, CornerRadius(radius)))
}

/**
 * 卡片窗口的运动（移植自岱宗盒子 CardMotion）：中心 X/Y、宽/高各一根带速度的弹簧。
 * 打开时位置比大小快，先抛向中央再铺开；返回时先收小再甩回原位并略过冲。
 */
private class CardMotion(start: Rect) {
    private var cx = start.center.x
    private var cy = start.center.y
    private var w = start.width
    private var h = start.height
    private var vx = 0f
    private var vy = 0f
    private var vw = 0f
    private var vh = 0f
    private var mode = Mode.Open
    private var target = start
    private var lastNanos = Long.MIN_VALUE
    private var spanX = 0f
    private var spanY = 0f
    private var sideW = 0f
    private var sideH = 0f
    private var spanW = 0f

    enum class Mode { Open, Pop }

    val rect: Rect
        get() {
            var x = cx
            var y = cy
            var width = w
            var height = h
            if (mode == Mode.Pop) {
                val drift = minOf(target.width, target.height) * POP_DRIFT
                x = target.center.x + capped(cx - target.center.x, -sign(spanX), drift)
                y = target.center.y + capped(cy - target.center.y, -sign(spanY), drift)
                width = target.width + capped(w - target.width, -sideW, target.width * POP_SQUASH)
                height = target.height + capped(h - target.height, -sideH, target.height * POP_SQUASH)
            }
            if (abs(spanY) > 1f) {
                val along = (1f - (cy - target.center.y) / spanY).coerceIn(0f, 1f)
                y -= abs(spanX) * ARC * 4f * along * (1f - along)
            }
            return Rect(x - width / 2f, y - height / 2f, x + width / 2f, y + height / 2f)
        }

    fun grown(anchor: Rect, full: Size): Float {
        val room = full.width - anchor.width
        return if (room <= 1f) 0f else ((rect.width - anchor.width) / room).coerceIn(0f, 1f)
    }

    val settled: Boolean
        get() = abs(cx - target.center.x) < 0.5f && abs(cy - target.center.y) < 0.5f &&
            abs(w - target.width) < 0.5f && abs(h - target.height) < 0.5f &&
            abs(vx) + abs(vy) + abs(vw) + abs(vh) < 20f

    /**
     * 画出来的窗口已经贴到目标矩形（含返回时的过冲软封顶与弧线）。
     * 不能再用内部 raw 弹簧速度判断“停稳”：返回时位置被 capped 封在原位，raw 速度还要衰减几百毫秒，
     * 画面早就停在卡片位置不动了，用户看到的就是返回末尾卡一下。
     */
    fun visuallyAt(anchor: Rect): Boolean {
        val r = rect
        return abs(r.left - anchor.left) < 1f && abs(r.top - anchor.top) < 1f &&
            abs(r.right - anchor.right) < 1f && abs(r.bottom - anchor.bottom) < 1f
    }

    fun advance(nowNanos: Long, to: Rect, next: Mode) {
        if (lastNanos == Long.MIN_VALUE || next != mode) {
            val first = lastNanos == Long.MIN_VALUE
            mode = next
            spanX = cx - to.center.x
            spanY = cy - to.center.y
            sideW = sign(w - to.width)
            sideH = sign(h - to.height)
            spanW = w - to.width
            if (first && next == Mode.Open) {
                vx = OPEN_KICK_MOVE * OPEN.x * (to.center.x - cx)
                vy = OPEN_KICK_MOVE * OPEN.y * (to.center.y - cy)
                vw = OPEN_KICK_SIZE * OPEN.w * (to.width - w)
                vh = OPEN_KICK_SIZE * OPEN.h * (to.height - h)
            }
            if (first) lastNanos = nowNanos
        }
        if (mode == Mode.Pop && abs(spanW) > 1f) {
            val follow = 1f - ((w - to.width) / spanW).coerceIn(0f, 1f)
            cx += (to.center.x - target.center.x) * follow
            cy += (to.center.y - target.center.y) * follow
        }
        target = to
        var left = ((nowNanos - lastNanos) / 1e9f).coerceIn(0f, MAX_FRAME_SECONDS)
        lastNanos = nowNanos
        val spec = if (mode == Mode.Open) OPEN else POP
        while (left > 0f) {
            val dt = minOf(left, STEP_SECONDS)
            left -= dt
            vx += (-spec.x * spec.x * (cx - to.center.x) - 2f * spec.dx * spec.x * vx) * dt
            vy += (-spec.y * spec.y * (cy - to.center.y) - 2f * spec.dy * spec.y * vy) * dt
            vw += (-spec.w * spec.w * (w - to.width) - 2f * spec.ds * spec.w * vw) * dt
            vh += (-spec.h * spec.h * (h - to.height) - 2f * spec.ds * spec.h * vh) * dt
            cx += vx * dt
            cy += vy * dt
            w += vw * dt
            h += vh * dt
        }
        if (mode == Mode.Open) {
            if ((w - to.width) * sideW < 0f) { w = to.width; vw = 0f }
            if ((h - to.height) * sideH < 0f) { h = to.height; vh = 0f }
        }
    }

    private fun capped(offset: Float, side: Float, cap: Float): Float {
        val over = offset * side
        return if (over <= 0f || cap <= 0f) offset else side * cap * tanh(over / cap)
    }

    private class Spec(
        val x: Float, val y: Float, val w: Float, val h: Float,
        val dx: Float, val dy: Float, val ds: Float,
    )

    companion object {
        private val OPEN = Spec(x = 28f, y = 21f, w = 18f, h = 16f, dx = 1f, dy = 1f, ds = 1f)
        private val POP = Spec(x = 18.5f, y = 15.5f, w = 21.5f, h = 21.5f, dx = 0.86f, dy = 0.72f, ds = 0.8f)
        private const val OPEN_KICK_MOVE = 0.55f
        private const val OPEN_KICK_SIZE = 0.25f
        private const val ARC = 0.16f
        private const val POP_SQUASH = 0.04f
        private const val POP_DRIFT = 0.06f
        private const val STEP_SECONDS = 0.004f
        private const val MAX_FRAME_SECONDS = 0.034f
    }
}