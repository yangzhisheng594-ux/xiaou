package com.openschedule.core.ui

import android.content.Context
import android.view.RoundedCorner
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Constraints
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

/**
 * 转场里按窗口实际尺寸重画的卡面（移植自岱宗 ZoomFace / OriginContentOverlay）：
 * 卡面材质铺满窗口，文字内容保持原尺寸排在左上，不被截图拉伸、裁字。
 */
class ZoomFace(val content: @Composable (Modifier) -> Unit)

/** 点击时登记的起点矩形（root 坐标）、圆角像素、按压内缩比例、是否圆钮（走 ButtonZoom 容器变形），以及可选的自绘卡面。 */
data class CardZoomOrigin(
    val bounds: Rect,
    val cornerPx: Float,
    val insetFraction: Float = 0f,
    val round: Boolean = false,
    val face: ZoomFace? = null,
    val key: Any? = null,
)

/** 页面推入/返回前，由被点的卡片登记起点；[CardZoomHost] 消费。 */
object CardZoomOrigins {
    private var pending: CardZoomOrigin? = null
    private var armedAt = 0L
    private var directSwitchAt = 0L

    /** 转场期间被叠加层替身接管的原卡：[BentoCard]/工具卡等拿自己的 key 比对后隐藏，落地同一帧放出来。 */
    var hiddenKey by mutableStateOf<Any?>(null)

    fun arm(
        bounds: Rect,
        cornerPx: Float,
        insetFraction: Float = 0f,
        round: Boolean = false,
        face: ZoomFace? = null,
        key: Any? = null,
    ) {
        if (bounds.width > 1f && bounds.height > 1f) {
            pending = CardZoomOrigin(bounds, cornerPx, insetFraction.coerceIn(0f, 0.08f), round, face, key)
            armedAt = android.os.SystemClock.uptimeMillis()
        }
    }

    /** 底部导航切 Tab：主页面直接换页，不能拿上一页卡片起点给另一个 Tab 做缩回动画。 */
    fun requestDirectSwitch() {
        pending = null
        directSwitchAt = android.os.SystemClock.uptimeMillis()
    }

    /** 不播卡片缩放的覆盖层页面（如校园浏览器）打开时，丢弃原卡登记的起点。 */
    fun discardPending() {
        pending = null
    }

    internal fun consume(): CardZoomOrigin? {
        val value = pending
        pending = null
        val fresh = android.os.SystemClock.uptimeMillis() - armedAt <= 1_500L
        return value?.takeIf { fresh }
    }

    internal fun consumeDirectSwitch(): Boolean {
        val at = directSwitchAt
        directSwitchAt = 0L
        return at > 0L && android.os.SystemClock.uptimeMillis() - at <= 1_500L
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

private data class OriginEntry(
    val origin: LocalOrigin,
    val snapshot: ImageBitmap?,
    val face: ZoomFace?,
    val key: Any? = null,
    val fromKey: Any? = null,
)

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

/** 自绘卡面在窗口里最多跟着放大多少（同岱宗 FACE_ZOOM）：其余靠材质延边，文字不跟着放大好几倍。 */
private const val FACE_ZOOM = 0.75f

/** 全局是否有 CardZoomHost 正在做窗口转场：宿主据此在转场期间收起底栏，避免底栏浮在遮罩/缩放卡面之上。 */
object CardZoomActivity {
    private val hosts = mutableSetOf<Any>()
    var active by mutableStateOf(false)
        private set

    internal fun setHostActive(id: Any, on: Boolean) {
        if (on) hosts.add(id) else hosts.remove(id)
        val now = hosts.isNotEmpty()
        if (now != active) active = now
    }
}

/** 大圆角要外扩多少才盖住小圆角：两者半径之差的 1 − 1/√2（同岱宗 CORNER_BLEED）。 */
private const val CORNER_BLEED = 0.2929f

/** 非全屏宿主（内嵌在内容区的二级 CardZoomHost）在接近满屏的最后一段把圆角收回直角。 */
private const val NESTED_CORNER_SETTLE_START = 0.94f

private fun windowCornerPx(
    originCornerPx: Float,
    grown: Float,
    screenCornerPx: Float,
    fullBleed: Boolean,
): Float {
    val g = grown.coerceIn(0f, 1f)
    val reference = lerp(originCornerPx, screenCornerPx, g)
    if (fullBleed) return reference
    val t = ((g - NESTED_CORNER_SETTLE_START) / (1f - NESTED_CORNER_SETTLE_START)).coerceIn(0f, 1f)
    val settle = t * t * (3f - 2f * t)
    return reference * (1f - settle)
}

/** 物理屏幕圆角（px），照搬岱宗 ScreenCorner.kt：从 Display 同步读，读不到退回框架资源。 */
@Composable
private fun rememberScreenCornerPx(): Float {
    val context = LocalContext.current
    val density = LocalDensity.current
    return remember(context, density) {
        val display = runCatching { context.display }.getOrNull()
        val fromDisplay = display?.let { d ->
            SCREEN_CORNERS.maxOf { d.getRoundedCorner(it)?.radius ?: 0 }
        } ?: 0
        val px = when {
            fromDisplay > 0 -> fromDisplay
            else -> resourceCornerPx(context) ?: with(density) { 28.dp.toPx().roundToInt() }
        }
        px.coerceAtLeast(0).toFloat()
    }
}

private val SCREEN_CORNERS = intArrayOf(
    RoundedCorner.POSITION_TOP_LEFT,
    RoundedCorner.POSITION_TOP_RIGHT,
    RoundedCorner.POSITION_BOTTOM_RIGHT,
    RoundedCorner.POSITION_BOTTOM_LEFT,
)

private fun resourceCornerPx(context: Context): Int? {
    val res = context.resources
    for (name in arrayOf("rounded_corner_radius_bottom", "rounded_corner_radius")) {
        val id = res.getIdentifier(name, "dimen", "android")
        if (id != 0) res.getDimensionPixelSize(id).takeIf { it > 0 }?.let { return it }
    }
    return null
}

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
    pageBackgroundOf: ((S) -> Color)? = null,
    content: @Composable (S) -> Unit,
) {
    val view = LocalView.current
    // 照岱宗 ScreenCorner.kt：从 Display 同步读物理屏幕圆角，首帧就准（#976）。
    val screenCornerPx = rememberScreenCornerPx()
    val backgroundOf: (S) -> Color = pageBackgroundOf ?: { pageBackground }
    var hostFullBleed by remember { mutableStateOf(false) }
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
    var overlayFace by remember { mutableStateOf<ZoomFace?>(null) }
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
    val topState = if (topSlot == 0) slotA else slotB
    val hasOverlay = overlaySnapshot != null || overlayFace != null
    val hostId = remember { Any() }
    DisposableEffect(active) {
        CardZoomActivity.setHostActive(hostId, active)
        onDispose {
            if (active) {
                CardZoomActivity.setHostActive(hostId, false)
                CardZoomOrigins.hiddenKey = null
            }
        }
    }

    Box(
        modifier = modifier
            .onGloballyPositioned {
                fullSize = it.size
                val bounds = it.boundsInRoot()
                rootOffset = bounds.topLeft
                val rootW = view.rootView.width.toFloat()
                val rootH = view.rootView.height.toFloat()
                hostFullBleed = rootW > 0f && rootH > 0f &&
                    bounds.left <= 1f && bounds.top <= 1f &&
                    bounds.width >= rootW - 2f && bounds.height >= rootH - 2f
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
                overlayFace = null
                CardZoomOrigins.hiddenKey = null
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
                overlayFace = null
                CardZoomOrigins.hiddenKey = null
                slideProgress = 0f
                return@LaunchedEffect
            }
            if (targetState == displayed) return@LaunchedEffect
            // 底部导航切 Tab：不播卡片缩放，直接换页并清掉上一页记录的卡片起点，避免错卡面叠到新 Tab。
            if (CardZoomOrigins.consumeDirectSwitch()) {
                origins.clear()
                CardZoomOrigins.clear()
                val baseSlot = 1 - curTopSlot
                if (baseSlot == 0) slotA = null else slotB = null
                if (curTopSlot == 0) slotA = targetState else slotB = targetState
                displayed = targetState
                mode = CardZoomMode.Idle
                windowRect = null
                grown = 1f
                overlaySnapshot = null
                overlayFace = null
                CardZoomOrigins.hiddenKey = null
                slideProgress = 0f
                return@LaunchedEffect
            }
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
                overlayFace = null
                CardZoomOrigins.hiddenKey = null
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
                overlayFace = null
                CardZoomOrigins.hiddenKey = null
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
                    overlayFace = null
                    CardZoomOrigins.hiddenKey = null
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
                CardZoomOrigins.hiddenKey = clicked.key
                // 抓被点起点此刻的真实画面；给了自绘卡面就不必截图（文字不拉伸、不裁字）。
                val snapshot = if (clicked.face == null) {
                    val snapRect = origin.bounds.insetByFraction(clicked.insetFraction)
                    val rootBounds = snapRect.translate(rootOffset.x, rootOffset.y)
                    captureWindowSnapshot(view, rootBounds)
                } else {
                    null
                }
                origins.addLast(OriginEntry(origin, snapshot, clicked.face, clicked.key, fromKey = stateKey(from)))
                // 旧页留在原槽位当底页（不搬家）；新页放进另一个空槽位成为顶页。
                val newTop = 1 - curTopSlot
                if (newTop == 0) slotA = targetState else slotB = targetState
                topSlot = newTop
                displayed = targetState
                mode = CardZoomMode.Push
                originCornerPx = origin.cornerPx
                originBounds = origin.bounds
                overlaySnapshot = snapshot
                overlayFace = clicked.face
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
                    var prevFrame = startedAt
                    var elapsed = 0f
                    while (isActive) {
                        val now = withFrameNanos { it }
                        val rawDt = ((now - prevFrame) / 1e9f).coerceIn(0f, MAX_RAW_FRAME)
                        prevFrame = now
                        elapsed += if (motionScale <= 0.001f) EXPAND_SECONDS else scaled(rawDt)
                        motion.advance(now, fullRect, CardMotion.Mode.Open, motionScale)
                        windowRect = motion.rect
                        grown = motion.grown(origin.bounds, Size(fullW, fullH))
                        // 照岱宗 ExpandMotion：导航时钟固定 460ms，弹簧不必等完全 settled。
                        if (motion.settled || elapsed >= EXPAND_SECONDS || now - startedAt > 6_000_000_000L) break
                    }
                }
                // 推入结束：清掉底页槽位（它的 rememberSaveable 状态存进 saveable holder），顶页一步没挪过槽位。
                val oldSlot = 1 - topSlot
                if (oldSlot == 0) slotA = null else slotB = null
                windowRect = fullRect
                grown = 1f
                mode = CardZoomMode.Idle
                overlaySnapshot = null
                overlayFace = null
                CardZoomOrigins.hiddenKey = null
            } else {
                // 只 peek 不 remove：返回途中被取消（又点回原页）时起点仍然保留，下次返回还能落回原卡片。
                val peek = origins.lastOrNull()
                // 起点必须确实来自目标页（fromKey 匹配）；否则是跨页切换，绝不能用别的页面的卡片做缩回动画。
                val entry = peek?.takeIf { it.fromKey == stateKey(targetState) }
                if (peek != null && entry == null) {
                    origins.clear()
                    // 切回根 Tab（depth 0）而不是原页返回：直接换页，不播任何旧卡面动画。
                    if (toDepth == 0) {
                        CardZoomOrigins.clear()
                        val baseSlot = 1 - curTopSlot
                        if (baseSlot == 0) slotA = null else slotB = null
                        if (curTopSlot == 0) slotA = targetState else slotB = targetState
                        displayed = targetState
                        mode = CardZoomMode.Idle
                        windowRect = null
                        grown = 1f
                        overlaySnapshot = null
                        overlayFace = null
                        CardZoomOrigins.hiddenKey = null
                        slideProgress = 0f
                        return@LaunchedEffect
                    }
                }
                // 没登记起点：整屏滑出，回到上一页。
                if (entry == null) {
                    val baseSlot = 1 - curTopSlot
                    if (baseSlot == 0) slotA = targetState else slotB = targetState
                    mode = CardZoomMode.SlidePop
                    windowRect = null
                    grown = 1f
                    overlaySnapshot = null
                    overlayFace = null
                    CardZoomOrigins.hiddenKey = null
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
                overlayFace = entry.face
                CardZoomOrigins.hiddenKey = entry.key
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
                    var prevFrame = startedAt
                    var elapsed = 0f
                    while (isActive) {
                        val now = withFrameNanos { it }
                        val rawDt = ((now - prevFrame) / 1e9f).coerceIn(0f, MAX_RAW_FRAME)
                        prevFrame = now
                        elapsed += if (motionScale <= 0.001f) EXPAND_SECONDS else scaled(rawDt)
                        motion.advance(now, origin.bounds, CardMotion.Mode.Pop, motionScale)
                        windowRect = motion.rect
                        grown = motion.grown(origin.bounds, Size(fullW, fullH))
                        // 照岱宗 ExpandMotion：导航时钟固定 460ms 到点收尾，不再等弹簧完全静止，
                        // 否则卡片已落位但底栏还被叠加层挡着，造成返回末尾“卡一下”。
                        if (motion.settled || elapsed >= EXPAND_SECONDS || now - startedAt > 6_000_000_000L) break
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
                overlayFace = null
                CardZoomOrigins.hiddenKey = null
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
                                    // 照岱宗 ExpandTransition.kt：屏幕上的圆角向物理屏幕圆角收敛。
                                    val radius = windowCornerPx(
                                        originCornerPx, grown, screenCornerPx, hostFullBleed,
                                    ) / s
                                    shape = PixelRoundRectShape(
                                        Rect(0f, 0f, winWidth / s, winHeight / s),
                                        radius,
                                    )
                                    clip = true
                                    alpha = when {
                                        zoomRound && hasOverlay ->
                                            ButtonZoom.contentAlpha(grown)
                                        hasOverlay ->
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
                            if (isTop && windowed) drawRect(backgroundOf(state))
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
        val face = overlayFace
        if (active && windowed && (snap != null || face != null)) {
            val round = zoomRound
            val popNow = mode == CardZoomMode.Pop
            val windowColor = topState?.let(backgroundOf) ?: pageBackground
            if (!round && face != null) {
                CardFaceOverlay(
                    face = face,
                    rect = { windowRect },
                    originBounds = originBounds,
                    originCornerPx = originCornerPx,
                    grown = { grown },
                    popping = popNow,
                    windowColor = windowColor,
                    screenCornerPx = screenCornerPx,
                    fullBleed = hostFullBleed,
                )
            } else if (snap != null) {
            Canvas(Modifier.fillMaxSize().zIndex(3f)) {
                val rect = windowRect ?: return@Canvas
                val winWidth = rect.width.coerceAtLeast(1f)
                val winHeight = rect.height.coerceAtLeast(1f)
                if (winWidth <= 1f || winHeight <= 1f) return@Canvas
                if (round) {
                    val anchor = originBounds ?: return@Canvas
                    val p = grown
                    val corner = windowCornerPx(
                        anchor.minDimension / 2f, p, screenCornerPx, hostFullBleed,
                    )
                    val path = Path().apply {
                        addRoundRect(RoundRect(rect, CornerRadius(corner.coerceAtLeast(0f))))
                    }
                    val coverA = ButtonZoom.coverAlpha(p)
                    if (coverA <= 0f) return@Canvas
                    // 按钮面板：底色从按钮的半透明长成实底（同岱宗 ButtonMorphCover）。
                    val fill = ButtonZoom.coverFill(p)
                    if (fill > 0f) {
                        drawPath(path, windowColor.copy(alpha = windowColor.alpha * fill * coverA))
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
                    val corner = windowCornerPx(originCornerPx, grown, screenCornerPx, hostFullBleed)
                    val path = Path().apply {
                        addRoundRect(RoundRect(rect, CornerRadius(corner.coerceAtLeast(0f))))
                    }
                    val fill = CardZoomHandoff.fillAlpha(grown, popNow)
                    if (fill > 0f) {
                        drawPath(path, windowColor.copy(alpha = windowColor.alpha * fill * veil))
                    }
                    // 照岱宗 OriginContentOverlay：卡面内容等比放大、不拉伸变形；多出来的边缘由窗口裁掉。
                    // 卡面自己的圆角跟着放大时会比窗口圆角大，四角露底色；四边各外扩 bleed，
                    // 让卡面圆角整段落在窗口圆角之外，角上只由窗口来裁（同 CORNER_BLEED）。
                    val anchor = originBounds
                    clipPath(path) {
                        if (anchor != null) {
                            val fromW = anchor.width.coerceAtLeast(1f)
                            val fromH = anchor.height.coerceAtLeast(1f)
                            var cover = maxOf(winWidth / fromW, winHeight / fromH)
                            var bleed = 0f
                            repeat(2) {
                                bleed = ((originCornerPx * cover - corner).coerceAtLeast(0f) * CORNER_BLEED)
                                cover = maxOf(
                                    (winWidth + 2f * bleed) / fromW,
                                    (winHeight + 2f * bleed) / fromH,
                                )
                            }
                            val dw = fromW * cover
                            val dh = fromH * cover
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
}

private class FaceFit(
    val layoutW: Int,
    val layoutH: Int,
    val scale: Float,
    val bleed: Float,
    val winW: Float,
    val winH: Float,
)

private fun faceFit(rect: Rect?, originBounds: Rect?, originCornerPx: Float, corner: Float): FaceFit? {
    if (rect == null) return null
    val winW = rect.width.coerceAtLeast(1f)
    val winH = rect.height.coerceAtLeast(1f)
    if (winW <= 1f || winH <= 1f) return null
    val fromW = originBounds?.width?.coerceAtLeast(1f) ?: winW
    val fromH = originBounds?.height?.coerceAtLeast(1f) ?: winH
    val tight = minOf(winW / fromW, winH / fromH).coerceAtLeast(0.01f)
    val scale = if (tight > 1f) 1f + (tight - 1f) * FACE_ZOOM else tight
    val bleed = ((originCornerPx * scale - corner).coerceAtLeast(0f) * CORNER_BLEED)
    val layoutW = ((winW + bleed * 2f) / scale).roundToInt().coerceAtLeast(1)
    val layoutH = ((winH + bleed * 2f) / scale).roundToInt().coerceAtLeast(1)
    return FaceFit(layoutW, layoutH, scale, bleed, winW, winH)
}

/** 自绘卡面叠加层：照岱宗 OriginContentOverlay 用布局 + graphicsLayer 按窗口实时重画卡面，不拿位图拉伸裁字。 */
@Composable
private fun CardFaceOverlay(
    face: ZoomFace,
    rect: () -> Rect?,
    originBounds: Rect?,
    originCornerPx: Float,
    grown: () -> Float,
    popping: Boolean,
    windowColor: Color,
    screenCornerPx: Float,
    fullBleed: Boolean,
) {
    Box(
        Modifier
            .fillMaxSize()
            .zIndex(3f)
            .graphicsLayer {
                val r = rect()
                if (r == null) {
                    alpha = 0f
                    return@graphicsLayer
                }
                val g = grown()
                val corner = windowCornerPx(originCornerPx, g, screenCornerPx, fullBleed)
                translationX = r.left
                translationY = r.top
                shape = PixelRoundRectShape(
                    Rect(0f, 0f, r.width.coerceAtLeast(1f), r.height.coerceAtLeast(1f)),
                    corner.coerceAtLeast(0f),
                )
                clip = true
                alpha = CardZoomHandoff.veilAlpha(g, popping)
            }
            .drawBehind {
                val r = rect() ?: return@drawBehind
                val g = grown()
                val fill = CardZoomHandoff.fillAlpha(g, popping)
                if (fill > 0f) {
                    drawRect(windowColor.copy(alpha = windowColor.alpha * fill))
                }
            },
    ) {
        Box(
            Modifier
                .layout { measurable, _ ->
                    val g = grown()
                    val corner = windowCornerPx(originCornerPx, g, screenCornerPx, fullBleed)
                    val fit = faceFit(rect(), originBounds, originCornerPx, corner)
                    if (fit == null) {
                        val placeable = measurable.measure(Constraints.fixed(1, 1))
                        layout(0, 0) { placeable.place(0, 0) }
                    } else {
                        val placeable = measurable.measure(Constraints.fixed(fit.layoutW, fit.layoutH))
                        layout(fit.layoutW, fit.layoutH) { placeable.place(0, 0) }
                    }
                }
                .graphicsLayer {
                    val g = grown()
                    val corner = windowCornerPx(originCornerPx, g, screenCornerPx, fullBleed)
                    val fit = faceFit(rect(), originBounds, originCornerPx, corner)
                    if (fit != null) {
                        transformOrigin = TransformOrigin(0f, 0f)
                        scaleX = fit.scale
                        scaleY = fit.scale
                        translationX = -fit.bleed
                        translationY = -fit.bleed
                    }
                },
        ) {
            face.content(Modifier.fillMaxSize())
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