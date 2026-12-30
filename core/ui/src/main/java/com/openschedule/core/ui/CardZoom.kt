package com.openschedule.core.ui

import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.MotionDurationScale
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
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.isActive
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.tanh

/**
 * 岱宗盒子式「卡片 → 整页」转场（对照 XJTUToolbox shared/navigation ExpandTransition.kt）：
 * - 有登记起点（卡片/圆钮）：窗口按 CardMotion 弹簧或 ButtonZoom 分段曲线长到全屏；
 *   返回时弹簧/曲线继续落到原卡，底页的模糊与压暗跟同一个 grown 走，直到落稳才一起恢复；
 * - 没有登记起点（搜索、列表等非卡片入口）：照岱宗主界面走 360ms 整屏平移，
 *   不再从触摸点编一个假卡片矩形硬做缩放。
 */

/** 点击时登记的起点矩形（root 坐标）、圆角像素、按压内缩比例，以及是否圆钮（走 ButtonZoom 容器变形）。 */
data class CardZoomOrigin(
    val bounds: Rect,
    val cornerPx: Float,
    val insetFraction: Float = 0f,
    val round: Boolean = false,
)

/** 页面推入/返回前，由被点的卡片登记起点；[CardZoomHost] 消费。 */
object CardZoomOrigins {
    private var pending: CardZoomOrigin? = null
    private var armedAt = 0L

    fun arm(bounds: Rect, cornerPx: Float, insetFraction: Float = 0f, round: Boolean = false) {
        if (bounds.width > 1f && bounds.height > 1f) {
            pending = CardZoomOrigin(bounds, cornerPx, insetFraction.coerceIn(0f, 0.08f), round)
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
 */
private object CardZoomHandoff {
    fun fillAlpha(grown: Float, popping: Boolean): Float =
        if (popping) smooth(grown / 0.01f) else smooth(grown / 0.05f)

    fun pageAlpha(grown: Float, popping: Boolean): Float =
        if (popping) smooth((grown - 0.01f) / 0.03f) else smooth((grown - 0.05f) / 0.04f)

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

/**
 * 圆钮 ↔ 整页的容器变形（移植自岱宗盒子 ButtonZoom）：不走弹簧，按 460ms 进度套分段曲线。
 * 窗口从按钮矩形飞到屏幕中央并铺开；返回时先快收再落地回弹（进度短暂小于 0 时在原位缩一下）。
 */
private object ButtonZoom {
    private const val RECEDE_SCALE = 0.9f
    private const val FADE_END = 0.05f
    private const val POP_SETTLE = 0.18f
    private const val POP_SQUASH = 0.03f
    private const val FLIGHT_END = 0.5f
    private const val GROW_START = 0.06f
    private const val GROW_START_H = 0.04f
    private const val BAR_FLIGHT_TARGET = 0.68f

    fun ease(x: Float): Float = cubicBezierEase(0.3f, 0.15f, 0.6f, 0.95f, x)

    fun window(from: Rect, full: Size, u: Float, risesFromBottom: Boolean = false): Rect {
        if (u < 0f) {
            val k = 1f + u
            return Rect(
                from.center.x - from.width * k / 2f, from.center.y - from.height * k / 2f,
                from.center.x + from.width * k / 2f, from.center.y + from.height * k / 2f,
            )
        }
        val p = u.coerceAtMost(1f)
        val flight = easeOut(p / FLIGHT_END)
        val growW = grown(p)
        val growH = 0.14f * flight + 0.86f * frontGrow((p - GROW_START_H) / (1f - GROW_START_H))
        val cx = lerp(from.center.x, full.width / 2f, flight)
        val cy = if (risesFromBottom) {
            lerp(
                lerp(from.center.y, full.height * BAR_FLIGHT_TARGET, flight),
                full.height / 2f,
                smoothStep((p - GROW_START) / (1f - GROW_START)),
            )
        } else {
            lerp(from.center.y, full.height / 2f, flight)
        }
        val w = lerp(from.width, full.width, growW)
        val h = lerp(from.height, full.height, growH)
        return Rect(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f)
    }

    /** 页面内容的透明度：窗口长到一定大小后才从按钮面板下浮出来。 */
    fun contentAlpha(u: Float): Float = smoothStep((grown(u) - 0.09f) / 0.29f)

    /** 盖在页面上的按钮面板透明度，和 contentAlpha 交叉。 */
    fun coverAlpha(u: Float): Float = 1f - smoothStep((grown(u) - 0.14f) / 0.32f)

    /** 按钮面板底色从半透明（按钮自身的玻璃感）长成实底。 */
    fun coverFill(u: Float): Float = 0.55f + 0.45f * smoothStep(grown(u) / 0.09f)

    /** 返回落地前 12% 进度内，按钮画面按 grow 铺满窗口；之后切成原尺寸图标居中。 */
    fun nearButton(u: Float): Float = smoothStep(u / 0.12f)

    /** 返回进度重映射：前段先快收、飞回原位时速度归零；最后 18% 在原位轻轻缩一下再回正。 */
    fun popProgress(p: Float): Float {
        if (p >= POP_SETTLE) return ((p - POP_SETTLE) / (1f - POP_SETTLE)).pow(1.8f)
        val s = sin(PI.toFloat() * p / POP_SETTLE)
        return -POP_SQUASH * s * s
    }

    fun grown(u: Float): Float {
        val p = u.coerceIn(0f, 1f)
        return 0.18f * easeOut(p / FLIGHT_END) + 0.82f * frontGrow((p - GROW_START) / (1f - GROW_START))
    }

    private fun smoothStep(x: Float): Float {
        val t = x.coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun frontGrow(x: Float): Float {
        val t = x.coerceIn(0f, 1f)
        val r = (1f - t) * (1f - t)
        return 1f - r * r * (1f + 4f * t)
    }

    private fun easeOut(x: Float): Float {
        val t = x.coerceIn(0f, 1f)
        return 1f - (1f - t) * (1f - t)
    }
}

private enum class CardZoomMode { Idle, Push, Pop, SlidePush, SlidePop }

private data class LocalOrigin(val bounds: Rect, val cornerPx: Float, val round: Boolean)

private data class OriginEntry(val origin: LocalOrigin, val snapshot: ImageBitmap?)

/** 岱宗 AppPageMotion：无起点子页转场 360ms (0.4, 0, 0.2, 1)。 */
private fun slideEase(x: Float): Float = cubicBezierEase(0.4f, 0f, 0.2f, 1f, x)

/** 三次贝塞尔缓动求值（x 为时间进度，按 x 二分反求参数 u 再取 y）。 */
private fun cubicBezierEase(x1: Float, y1: Float, x2: Float, y2: Float, x: Float): Float {
    val target = x.coerceIn(0f, 1f)
    if (target <= 0f) return 0f
    if (target >= 1f) return 1f
    var lo = 0f
    var hi = 1f
    repeat(24) {
        val mid = (lo + hi) / 2f
        if (bezierValue(mid, x1, x2) < target) lo = mid else hi = mid
    }
    return bezierValue((lo + hi) / 2f, y1, y2)
}

private fun bezierValue(t: Float, p1: Float, p2: Float): Float {
    val inv = 1f - t
    return 3f * inv * inv * t * p1 + 3f * inv * t * t * p2 + t * t * t
}

private const val EXPAND_SECONDS = 0.46f
private const val SLIDE_SECONDS = 0.36f
private const val MAX_RAW_FRAME = 0.034f

/**
 * 页面容器：`targetState` 的深度增加时按 [CardZoomOrigins] 登记的起点展开，深度减少时缩回该起点。
 * 没登记起点时照岱宗默认转场整屏滑入/滑出；同深度切换（底部 Tab）直接切换。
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
    // 顶页窗口铺满的是 Scaffold 内容区（不含状态栏），到满屏时四角必须是直角。
    val fullCornerPx = 0f
    val saveable = rememberSaveableStateHolder()

    // 两个固定槽位（slotA/slotB）轮流承担“顶页/底页”角色。页面在生命周期内留在自己出生的槽位，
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
    var slideProgress by remember { mutableFloatStateOf(0f) }
    var zoomRound by remember { mutableStateOf(false) }
    val origins = remember { ArrayDeque<OriginEntry>() }
    val fullW = fullSize.width.toFloat()
    val fullH = fullSize.height.toFloat()
    val active = mode != CardZoomMode.Idle
    val windowed = mode == CardZoomMode.Push || mode == CardZoomMode.Pop
    val sliding = mode == CardZoomMode.SlidePush || mode == CardZoomMode.SlidePop
    val baseState = if (topSlot == 0) slotB else slotA

    Box(
        modifier = modifier
            .onGloballyPositioned {
                fullSize = it.size
                rootOffset = it.boundsInRoot().topLeft
            },
    ) {
        LaunchedEffect(targetState) {
            val motionScale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
            fun scaled(rawDt: Float): Float =
                if (motionScale <= 0.001f) 1f else rawDt / motionScale

            val curTopSlot = topSlot
            val curBase = if (curTopSlot == 0) slotB else slotA
            // 推入动画途中立刻返回：目标又变回底页，取消推入并恢复底页。
            if ((mode == CardZoomMode.Push || mode == CardZoomMode.SlidePush) && targetState == curBase) {
                if (mode == CardZoomMode.Push) origins.removeLastOrNull()
                if (curTopSlot == 0) slotA = null else slotB = null
                topSlot = 1 - curTopSlot
                displayed = targetState
                mode = CardZoomMode.Idle
                windowRect = null
                grown = 1f
                overlaySnapshot = null
                slideProgress = 0f
                return@LaunchedEffect
            }
            // 返回动画途中立刻又点回原页：取消返回，清掉刚放进底槽位的目标（起点仍留在栈里）。
            if ((mode == CardZoomMode.Pop || mode == CardZoomMode.SlidePop) && targetState == displayed) {
                val baseSlot = 1 - curTopSlot
                if (baseSlot == 0) slotA = null else slotB = null
                mode = CardZoomMode.Idle
                windowRect = null
                grown = 1f
                overlaySnapshot = null
                slideProgress = 0f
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
                slideProgress = 0f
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
                slideProgress = 0f
                return@LaunchedEffect
            }
            val fullRect = Rect(0f, 0f, fullW, fullH)
            if (toDepth > fromDepth) {
                val clicked = CardZoomOrigins.consume()
                // 没登记起点：照岱宗主界面走默认整屏平移，绝不凭空编卡片矩形。
                if (clicked == null) {
                    val newTop = 1 - curTopSlot
                    if (newTop == 0) slotA = targetState else slotB = targetState
                    topSlot = newTop
                    displayed = targetState
                    mode = CardZoomMode.SlidePush
                    windowRect = null
                    grown = 1f
                    overlaySnapshot = null
                    slideProgress = 0f
                    val startedAt = withFrameNanos { it }
                    var prevFrame = startedAt
                    var elapsed = 0f
                    while (isActive) {
                        val now = withFrameNanos { it }
                        val rawDt = ((now - prevFrame) / 1e9f).coerceIn(0f, MAX_RAW_FRAME)
                        prevFrame = now
                        elapsed += if (motionScale <= 0.001f) SLIDE_SECONDS else scaled(rawDt)
                        val t = if (motionScale <= 0.001f) 1f else (elapsed / SLIDE_SECONDS).coerceIn(0f, 1f)
                        slideProgress = slideEase(t)
                        if (t >= 1f) break
                    }
                    val oldSlot = 1 - topSlot
                    if (oldSlot == 0) slotA = null else slotB = null
                    mode = CardZoomMode.Idle
                    slideProgress = 0f
                    return@LaunchedEffect
                }
                val origin = clicked.toLocal(rootOffset, fullW, fullH)
                // 抓被点起点此刻的真实画面；抓不到就退回普通展开（不阻塞动画）。
                val snapRect = origin.bounds.insetByFraction(clicked.insetFraction)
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
                originBounds = origin.bounds
                overlaySnapshot = snapshot
                zoomRound = origin.round
                grown = 0f
                windowRect = origin.bounds

                val startedAt = withFrameNanos { it }
                if (origin.round) {
                    var prevFrame = startedAt
                    var elapsed = 0f
                    while (isActive) {
                        val now = withFrameNanos { it }
                        val rawDt = ((now - prevFrame) / 1e9f).coerceIn(0f, MAX_RAW_FRAME)
                        prevFrame = now
                        elapsed += if (motionScale <= 0.001f) EXPAND_SECONDS else scaled(rawDt)
                        val u = if (motionScale <= 0.001f) 1f else (elapsed / EXPAND_SECONDS).coerceIn(0f, 1f)
                        val p = ButtonZoom.ease(u)
                        windowRect = ButtonZoom.window(origin.bounds, Size(fullW, fullH), p)
                        grown = p
                        if (u >= 1f) break
                    }
                } else {
                    val motion = CardMotion(origin.bounds)
                    while (isActive) {
                        val now = withFrameNanos { it }
                        motion.advance(now, fullRect, CardMotion.Mode.Open, motionScale)
                        windowRect = motion.rect
                        grown = motion.grown(origin.bounds, Size(fullW, fullH))
                        if (motion.settled || now - startedAt > 6_000_000_000L) break
                    }
                }
                // 推入结束：清掉底页槽位（它的 rememberSaveable 状态存进 saveable holder），顶页一步没挪过槽位。
                val oldSlot = 1 - topSlot
                if (oldSlot == 0) slotA = null else slotB = null
                windowRect = fullRect
                grown = 1f
                mode = CardZoomMode.Idle
                overlaySnapshot = null
            } else {
                // 只 peek 不 remove：返回途中被取消（又点回原页）时起点仍然保留，下次返回还能落回原卡片。
                val entry = origins.lastOrNull()
                // 没登记起点：整屏滑出，回到上一页。
                if (entry == null) {
                    val baseSlot = 1 - curTopSlot
                    if (baseSlot == 0) slotA = targetState else slotB = targetState
                    mode = CardZoomMode.SlidePop
                    windowRect = null
                    grown = 1f
                    overlaySnapshot = null
                    slideProgress = 0f
                    val startedAt = withFrameNanos { it }
                    var prevFrame = startedAt
                    var elapsed = 0f
                    while (isActive) {
                        val now = withFrameNanos { it }
                        val rawDt = ((now - prevFrame) / 1e9f).coerceIn(0f, MAX_RAW_FRAME)
                        prevFrame = now
                        elapsed += if (motionScale <= 0.001f) SLIDE_SECONDS else scaled(rawDt)
                        val t = if (motionScale <= 0.001f) 1f else (elapsed / SLIDE_SECONDS).coerceIn(0f, 1f)
                        slideProgress = slideEase(t)
                        if (t >= 1f) break
                    }
                    if (topSlot == 0) slotA = null else slotB = null
                    topSlot = 1 - topSlot
                    displayed = targetState
                    mode = CardZoomMode.Idle
                    slideProgress = 0f
                    return@LaunchedEffect
                }
                val origin = entry.origin
                // 目标页放进另一个空槽位当底页（从 saveable holder 恢复状态），当前顶页原地收成卡片。
                val baseSlot = 1 - curTopSlot
                if (baseSlot == 0) slotA = targetState else slotB = targetState
                mode = CardZoomMode.Pop
                originCornerPx = origin.cornerPx
                originBounds = origin.bounds
                overlaySnapshot = entry.snapshot
                zoomRound = origin.round
                grown = 1f
                windowRect = fullRect

                val startedAt = withFrameNanos { it }
                if (origin.round) {
                    var prevFrame = startedAt
                    var elapsed = 0f
                    while (isActive) {
                        val now = withFrameNanos { it }
                        val rawDt = ((now - prevFrame) / 1e9f).coerceIn(0f, MAX_RAW_FRAME)
                        prevFrame = now
                        elapsed += if (motionScale <= 0.001f) EXPAND_SECONDS else scaled(rawDt)
                        val navT = if (motionScale <= 0.001f) 1f else (elapsed / EXPAND_SECONDS).coerceIn(0f, 1f)
                        // 返回：先镜像 Easing 再套 popProgress，最后 18% 在原位落地回弹。
                        val eased = 1f - ButtonZoom.ease(navT)
                        val p = ButtonZoom.popProgress(eased)
                        windowRect = ButtonZoom.window(origin.bounds, Size(fullW, fullH), p)
                        grown = p
                        if (navT >= 1f) break
                    }
                } else {
                    val motion = CardMotion(fullRect)
                    while (isActive) {
                        val now = withFrameNanos { it }
                        motion.advance(now, origin.bounds, CardMotion.Mode.Pop, motionScale)
                        windowRect = motion.rect
                        grown = motion.grown(origin.bounds, Size(fullW, fullH))
                        // 照岱宗 OriginContentOverlay：导航时钟结束后弹簧接着走，底页的模糊/压暗跟着 grown 一起恢复，
                        // 落稳（settled）再交接回真卡片；不再提前结束转场、提前揭掉模糊造成“卡一下”。
                        if (motion.settled || now - startedAt > 6_000_000_000L) break
                    }
                }
                origins.removeLastOrNull()
                // 清掉旧顶页槽位（存下它的状态），把顶页身份交给已经恢复好的目标页槽位。
                if (topSlot == 0) slotA = null else slotB = null
                topSlot = 1 - topSlot
                displayed = targetState
                mode = CardZoomMode.Idle
                windowRect = null
                grown = 1f
                overlaySnapshot = null
            }
        }

        // 固定双槽位：先声明 slotA 再声明 slotB，靠 zIndex 控制层级：
        // 0 = 底页，1 = 压暗层，2 = 顶页，3 = 卡面替身。转场只翻转 topSlot，页面内容从不换槽位。
        val renderSlot: @Composable (S?, Boolean) -> Unit = { state, isTop ->
            if (state != null) {
                val layer = if (isTop) {
                    Modifier.graphicsLayer {
                        renderEffect = null
                        shape = RectangleShape
                        clip = false
                        transformOrigin = TransformOrigin(0f, 0f)
                        scaleX = 1f
                        scaleY = 1f
                        translationX = 0f
                        translationY = 0f
                        alpha = 1f
                        compositingStrategy = CompositingStrategy.Auto
                        when (mode) {
                            CardZoomMode.SlidePush -> {
                                translationX = (1f - slideProgress) * fullW
                            }
                            CardZoomMode.SlidePop -> {
                                translationX = slideProgress * fullW
                            }
                            CardZoomMode.Push, CardZoomMode.Pop -> {
                                val rect = windowRect
                                if (rect != null) {
                                    val winWidth = rect.width.coerceAtLeast(1f)
                                    val winHeight = rect.height.coerceAtLeast(1f)
                                    val s = if (zoomRound) {
                                        maxOf(winWidth / fullW, winHeight / fullH).coerceIn(0.01f, 1f)
                                    } else {
                                        maxOf(winWidth / fullW, winHeight / fullH).coerceIn(0.05f, 1.06f)
                                    }
                                    transformOrigin = TransformOrigin(0f, 0f)
                                    scaleX = s
                                    scaleY = s
                                    translationX = rect.left
                                    translationY = rect.top
                                    val radius = (originCornerPx + (fullCornerPx - originCornerPx) * grown.coerceIn(0f, 1f)) / s
                                    shape = PixelRoundRectShape(
                                        Rect(0f, 0f, winWidth / s, winHeight / s),
                                        radius,
                                    )
                                    clip = true
                                    alpha = when {
                                        zoomRound && overlaySnapshot != null ->
                                            ButtonZoom.contentAlpha(grown)
                                        overlaySnapshot != null ->
                                            CardZoomHandoff.pageAlpha(grown, mode == CardZoomMode.Pop)
                                        mode == CardZoomMode.Pop ->
                                            ((grown - 0.015f) / (0.06f - 0.015f)).coerceIn(0f, 1f)
                                        else -> 1f
                                    }
                                    compositingStrategy = if (alpha <= 0f) CompositingStrategy.Auto else CompositingStrategy.ModulateAlpha
                                }
                            }
                            else -> {}
                        }
                    }
                } else {
                    // 底页：推入时是被盖住的旧页，返回时是正在回来的上一页；缩到 0.9 + 模糊 + 压暗。
                    // 整屏平移转场按岱宗默认：底页往前缘视差 1/4 屏、略微变淡。
                    Modifier.graphicsLayer {
                        renderEffect = null
                        shape = RectangleShape
                        clip = false
                        transformOrigin = TransformOrigin(0.5f, 0.5f)
                        scaleX = 1f
                        scaleY = 1f
                        translationX = 0f
                        translationY = 0f
                        alpha = 1f
                        compositingStrategy = CompositingStrategy.Auto
                        when (mode) {
                            CardZoomMode.SlidePush -> {
                                translationX = -0.25f * fullW * slideProgress
                                alpha = 1f - 0.1f * slideProgress
                            }
                            CardZoomMode.SlidePop -> {
                                translationX = -0.25f * fullW * (1f - slideProgress)
                                alpha = 1f - 0.1f * (1f - slideProgress)
                            }
                            CardZoomMode.Push, CardZoomMode.Pop -> {
                                val depth = recedeDepth(grown, zoomRound)
                                val scale = 1f + (0.9f - 1f) * depth
                                transformOrigin = TransformOrigin(0.5f, 0.5f)
                                scaleX = scale
                                scaleY = scale
                                shape = PixelRoundRectShape(
                                    Rect(0f, 0f, fullW, fullH),
                                    screenCornerPx / scale,
                                )
                                clip = true
                                val blur = 30.dp.toPx() * blurDepth(grown)
                                renderEffect = if (blur > 0.5f) {
                                    BlurEffect(blur, blur, TileMode.Clamp)
                                } else null
                            }
                            else -> {}
                        }
                    }
                }
                Box(
                    Modifier
                        .fillMaxSize()
                        .zIndex(if (isTop) 2f else 0f)
                        .then(layer)
                        .drawBehind {
                            if (isTop && windowed) drawRect(pageBackground)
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
        if (baseState != null && windowed) {
            Box(
                Modifier
                    .fillMaxSize()
                    .zIndex(1f)
                    .drawBehind {
                        drawRect(Color.Black.copy(alpha = 0.42f * recedeDepth(grown, zoomRound)))
                    },
            )
        }

        // 卡面替身：有起点时按窗口画起点真实画面（卡片走 CardZoom 交接，圆钮走 ButtonMorph 面板+图标）。
        val snap = overlaySnapshot
        if (active && snap != null && windowed) {
            val round = zoomRound
            val popNow = mode == CardZoomMode.Pop
            Canvas(Modifier.fillMaxSize().zIndex(3f)) {
                val rect = windowRect ?: return@Canvas
                val winWidth = rect.width.coerceAtLeast(1f)
                val winHeight = rect.height.coerceAtLeast(1f)
                if (winWidth <= 1f || winHeight <= 1f) return@Canvas
                if (round) {
                    val anchor = originBounds ?: return@Canvas
                    val p = grown
                    val u = p.coerceIn(0f, 1f)
                    val corner = lerp(anchor.minDimension / 2f, fullCornerPx, u)
                    val path = Path().apply {
                        addRoundRect(RoundRect(rect, CornerRadius(corner.coerceAtLeast(0f))))
                    }
                    val coverA = ButtonZoom.coverAlpha(p)
                    if (coverA <= 0f) return@Canvas
                    // 按钮面板：底色从按钮的半透明长成实底（同岱宗 ButtonMorphCover）。
                    val fill = ButtonZoom.coverFill(p)
                    if (fill > 0f) {
                        drawPath(path, pageBackground.copy(alpha = pageBackground.alpha * fill * coverA))
                    }
                    val fromW = anchor.width.coerceAtLeast(1f)
                    val fromH = anchor.height.coerceAtLeast(1f)
                    val k = ButtonZoom.nearButton(p)
                    clipPath(path) {
                        // 贴近按钮的一小段：按钮画面铺满窗口；离开按钮后：按钮画面恢复原尺寸居中，面板继续长大。
                        // 按钮截图按圆形裁剪（截图方框四角是页面底色，不裁会在白色面板上留一圈灰方块）。
                        val a = coverA * (1f - k)
                        if (a > 0f) {
                            val grow = maxOf(winWidth / fromW, winHeight / fromH)
                            val dw = fromW * grow
                            val dh = fromH * grow
                            val radius = minOf(dw, dh) / 2f
                            val circle = Path().apply {
                                addOval(Rect(rect.center.x - radius, rect.center.y - radius, rect.center.x + radius, rect.center.y + radius))
                            }
                            clipPath(circle) {
                                drawImage(
                                    image = snap,
                                    dstOffset = IntOffset(
                                        (rect.center.x - dw / 2f).roundToInt(),
                                        (rect.center.y - dh / 2f).roundToInt(),
                                    ),
                                    dstSize = IntSize(dw.roundToInt().coerceAtLeast(1), dh.roundToInt().coerceAtLeast(1)),
                                    alpha = a,
                                    filterQuality = FilterQuality.High,
                                )
                            }
                        }
                        val b = coverA * k
                        if (b > 0f) {
                            val radius = minOf(fromW, fromH) / 2f
                            val circle = Path().apply {
                                addOval(Rect(rect.center.x - radius, rect.center.y - radius, rect.center.x + radius, rect.center.y + radius))
                            }
                            clipPath(circle) {
                                drawImage(
                                    image = snap,
                                    dstOffset = IntOffset(
                                        (rect.center.x - fromW / 2f).roundToInt(),
                                        (rect.center.y - fromH / 2f).roundToInt(),
                                    ),
                                    dstSize = IntSize(fromW.roundToInt().coerceAtLeast(1), fromH.roundToInt().coerceAtLeast(1)),
                                    alpha = b,
                                    filterQuality = FilterQuality.High,
                                )
                            }
                        }
                    }
                } else {
                    val veil = CardZoomHandoff.veilAlpha(grown, popNow)
                    if (veil <= 0f) return@Canvas
                    val corner = lerp(originCornerPx, fullCornerPx, grown.coerceIn(0f, 1f))
                    val path = Path().apply {
                        addRoundRect(RoundRect(rect, CornerRadius(corner.coerceAtLeast(0f))))
                    }
                    val fill = CardZoomHandoff.fillAlpha(grown, popNow)
                    if (fill > 0f) {
                        drawPath(path, pageBackground.copy(alpha = pageBackground.alpha * fill * veil))
                    }
                    // 照岱宗 OriginContentOverlay：卡面内容等比放大、不拉伸变形；多出来的边缘由窗口裁掉。
                    val anchor = originBounds
                    clipPath(path) {
                        if (anchor != null) {
                            val cover = maxOf(
                                winWidth / anchor.width.coerceAtLeast(1f),
                                winHeight / anchor.height.coerceAtLeast(1f),
                            )
                            val dw = anchor.width * cover
                            val dh = anchor.height * cover
                            drawImage(
                                image = snap,
                                dstOffset = IntOffset(
                                    (rect.center.x - dw / 2f).roundToInt(),
                                    (rect.center.y - dh / 2f).roundToInt(),
                                ),
                                dstSize = IntSize(dw.roundToInt().coerceAtLeast(1), dh.roundToInt().coerceAtLeast(1)),
                                alpha = veil,
                                filterQuality = FilterQuality.High,
                            )
                        } else {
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
    }
}

private fun recedeDepth(grown: Float, round: Boolean): Float =
    if (round) grown.coerceIn(0f, 1f) else grown.coerceIn(0f, 1f).pow(1.5f)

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
    return LocalOrigin(Rect(left, top, right, bottom), cornerPx.coerceAtLeast(0f), round)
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

    fun advance(nowNanos: Long, to: Rect, next: Mode, motionScale: Float = 1f) {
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
        // 照岱宗 SystemMotion.scaled：先限住卡住的帧，再按系统动画时长缩放折算。
        var left = ((nowNanos - lastNanos) / 1e9f).coerceIn(0f, MAX_FRAME_SECONDS)
        left = if (motionScale <= 0.001f) 10f else left / motionScale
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