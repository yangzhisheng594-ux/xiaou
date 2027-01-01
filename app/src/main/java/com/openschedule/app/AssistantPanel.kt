package com.openschedule.app

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke as DrawStroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.openschedule.R
import com.openschedule.core.ui.LocalIsDarkTheme
import com.openschedule.core.ui.XiaouBlue
import com.openschedule.core.ui.luminousGlassHalo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** 三档：只有输入栏（悬浮的一条）、弹窗（铺满宽、贴着屏幕底）、铺满。 */
private enum class AssistantDetent { BAR, SHEET, FULL }

/** 三档各多高（像素），从矮到高。键盘弹出、输入栏长高时整组重算，档位不变。 */
private class AssistantPanelHeights(composer: Float, window: Float, room: Float) {
    private val stops: FloatArray

    init {
        // 键盘弹出后可能连输入栏都放不下：不超出屏幕。
        val full = room.coerceAtLeast(1f)
        val bar = composer.coerceAtMost(full)
        // 上面留出一截够放下页面的大标题，看得出是从哪一页叫出来的。
        val sheet = (window * 0.8f).coerceIn(bar, full)
        stops = floatArrayOf(bar, sheet, full)
    }

    /** 第 [level] 档的高度，两档之间按比例。 */
    fun at(level: Float): Float {
        val l = level.coerceIn(0f, 2f)
        val i = l.toInt().coerceAtMost(1)
        return lerp(stops[i], stops[i + 1], l - i)
    }

    fun levelAt(height: Float): Float {
        for (i in 0..1) {
            if (height > stops[i + 1]) continue
            val span = stops[i + 1] - stops[i]
            return if (span < 1f) i.toFloat() else i + ((height - stops[i]) / span).coerceIn(0f, 1f)
        }
        return 2f
    }

    /** 松手后停在哪一档：按速度再走一小段，取最近的，不低于 [floor]。[velocity] 向下为正。 */
    fun settle(level: Float, velocity: Float, floor: AssistantDetent): AssistantDetent {
        val aim = at(level) - velocity * 0.2f
        return AssistantDetent.entries.filter { it >= floor }.minBy { abs(at(it.ordinal.toFloat()) - aim) }
    }
}

/** 这张卡片开着多少、在哪一档。整个助手的全局一份。 */
@Stable
private class AssistantPanelState {
    /** 从底部的输入胶囊长成卡片走了几成：0 还是输入栏，1 完全是卡片。 */
    val open = Animatable(0f)

    /** 0 = 输入胶囊，1 = 80% 弹窗，2 = 铺满。键盘弹出时 sheet 会与 full 重合并自动顶到键盘上方。 */
    val level = Animatable(0f)

    /** 往下拽过头的那一截（像素），松手时够远就收起。 */
    val pull = Animatable(0f)

    var target by mutableStateOf(AssistantDetent.SHEET)

    /** 布局时算出来的：各档高度、内容排版宽高、底下留给导航条的一截。 */
    var heights = AssistantPanelHeights(0f, 0f, 0f)
    var contentWidth = 0f
    var contentHeight = 0f
    var inset = 0f
    var top by mutableFloatStateOf(0f)

    suspend fun reset() {
        target = AssistantDetent.SHEET
        level.snapTo(0f)
        pull.snapTo(0f)
        open.snapTo(0f)
    }

    suspend fun moveTo(detent: AssistantDetent, velocity: Float = 0f) {
        target = detent
        level.animateTo(detent.ordinal.toFloat(), spring(dampingRatio = 0.86f, stiffness = 380f), velocity)
    }
}

/**
 * 小U的卡片式助手面板：从底部的输入胶囊弹成 80% 高的白卡，点输入框键盘升起时卡片顺势长到键盘上沿，
 * 铺满屏幕上方、输入条稳贴键盘；顶边把手可点击或上下拖拽在「弹窗 / 铺满」之间切换，下拉带阻尼、甩下收起。
 * 所有位置都在布局阶段按当前键盘 inset 计算，内容固定在终态尺寸只随外框露出，不逐帧重排。
 */
@Composable
internal fun AssistantPanelHost(
    panel: String,
    focusOnOpen: Boolean,
    collapsedHint: String,
    dock: () -> Rect? = { null },
    onDockCoverChange: (Boolean) -> Unit = {},
    onFocusConsumed: () -> Unit,
    onDismissRequest: () -> Unit,
    onVisibilityChange: (Boolean) -> Unit,
    content: @Composable (panel: String, autoFocus: Boolean, onAutoFocusConsumed: () -> Unit, collapsed: Boolean, onExpand: () -> Unit) -> Unit,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val state = remember { AssistantPanelState() }
    var visible by remember { mutableStateOf(false) }
    var shownPanel by remember { mutableStateOf("") }
    var landed by remember { mutableStateOf(false) }
    var collapsed by remember { mutableStateOf(false) }
    var hintShown by remember { mutableStateOf(false) }
    // 胶囊态气泡每次出现都从底边弹上来，对应岱宗 PokeWhisper 的冒出感。
    val hintPop = remember { Animatable(1f) }
    val dismiss by rememberUpdatedState(onDismissRequest)
    val visibility by rememberUpdatedState(onVisibilityChange)

    if (visible) BackHandler(onBack = dismiss)
    val latestDockCover by rememberUpdatedState(onDockCoverChange)
    // 与岱宗 PidaiStage 同一个交接点：面板长过底栏 12% 才把底栏藏起，收回时降到 12% 前恢复。
    LaunchedEffect(Unit) {
        snapshotFlow { visible && state.open.value > 0.12f }.collect { latestDockCover(it) }
    }
    DisposableEffect(Unit) { onDispose { latestDockCover(false); visibility(false) } }

    LaunchedEffect(panel) {
        if (panel.isNotEmpty()) {
            shownPanel = panel
            if (!visible) {
                state.reset()
                landed = false
                // 岱宗盒子式底弹版：点悬浮球直接把 80% 对话弹层从底部弹出来，接着看上一条继续聊，不再先缩成单条输入胶囊。
                val barOpen = false
                collapsed = barOpen
                hintShown = barOpen && collapsedHint.isNotEmpty()
                if (barOpen) state.target = AssistantDetent.BAR
                visible = true
                visibility(true)
                if (barOpen) {
                    // 岱宗 PidaiInputPanel：底栏先稳住、小U落位（HOP_MS=170ms）后才把焦点交给输入框，
                    // 键盘不会抢在底栏变形前面把面板顶乱。
                    launch { state.open.animateTo(1f, spring(dampingRatio = 0.7f, stiffness = 440f)) }
                    delay(170)
                    landed = true
                } else {
                    coroutineScope {
                        launch { state.open.animateTo(1f, spring(dampingRatio = 0.72f, stiffness = 460f)) }
                        launch { state.level.animateTo(1f, spring(dampingRatio = 0.86f, stiffness = 380f)) }
                    }
                    landed = true
                }
            } else if (state.open.value < 1f) {
                // 收到一半又点开：接着长回去，不重新弹一次。
                landed = false
                state.open.animateTo(1f, spring(dampingRatio = 0.84f, stiffness = 420f))
                landed = true
            }
        } else if (visible) {
            landed = false
            hintShown = false
            keyboard?.hide()
            state.open.animateTo(0f, spring(dampingRatio = 1f, stiffness = 520f))
            visible = false
            visibility(false)
            state.reset()
            shownPanel = ""
            collapsed = false
        }
    }

    if (shownPanel.isNotEmpty() && shownPanel != "chat") {
        LaunchedEffect(shownPanel) { keyboard?.hide() }
    }

    LaunchedEffect(collapsed, hintShown, collapsedHint) {
        if (collapsed && hintShown && collapsedHint.isNotEmpty()) {
            hintPop.snapTo(0f)
            hintPop.animateTo(1f, spring(dampingRatio = 0.56f, stiffness = 380f))
        }
    }

    if (!visible) return

    val ime = WindowInsets.ime
    val nav = WindowInsets.navigationBars
    val status = WindowInsets.statusBars
    val gap = with(density) { 8.dp.toPx() }
    val side = with(density) { 12.dp.toPx() }
    val maxWidth = with(density) { 640.dp.toPx() }
    val minBar = with(density) { 52.dp.toPx() }
    val startWidth = with(density) { 280.dp.toPx() }
    val corner = with(density) { 28.dp.toPx() }
    val orb = with(density) { 44.dp.toPx() }
    val dark = LocalIsDarkTheme.current
    val collapsedForPaper by remember { derivedStateOf { state.level.value < 0.04f } }
    // 岱宗 PidaiInputPanel：输入栏态是 surfaceContainer(#F0F0F0)，展开成弹窗变 surface(#FFFFFF)。
    val paper by animateColorAsState(
        targetValue = if (collapsedForPaper) {
            if (dark) Color(0xFF26282D) else Color(0xFFF0F0F0)
        } else {
            if (dark) Color(0xFF171A20) else Color.White
        },
        label = "assistantPanelPaper",
    )
    val rim = if (dark) Color.White.copy(alpha = 0.12f) else Color(0xFF1C1B18).copy(alpha = 0.08f)
    val handleColor = if (dark) Color.White.copy(alpha = 0.34f) else Color(0xFF6E737D).copy(alpha = 0.38f)
    val scrimColor = Color.Black

    /** 卡片此刻的位置，[width]、[height] 是窗口大小。 */
    fun card(width: Float, height: Float): Rect {
        // 0 是悬浮的输入胶囊，1 是贴底的弹窗：四周的空隙随它收掉，弹窗的底色一直铺到导航条底下。
        val k = state.level.value.coerceIn(0f, 1f)
        val keys = ime.getBottom(density).toFloat()
        val pill = nav.getBottom(density).toFloat()
        val floating = height - maxOf(keys, pill) - gap
        val bottom = lerp(floating, height - keys, k)
        val top = status.getTop(density).toFloat() + gap
        state.inset = (pill - keys).coerceAtLeast(0f) * k
        state.heights = AssistantPanelHeights(
            composer = minBar.coerceAtMost((floating - top).coerceAtLeast(1f)),
            window = height,
            room = height - keys - top,
        )
        val h = state.heights.at(state.level.value)
        val barWidth = minOf(width - 2 * side, maxWidth)
        // 输入胶囊态按胶囊宽度排版；展开后按整窗宽度排版，开场/变身只裁外框，不逐帧重排文字。
        state.contentWidth = if (collapsed) barWidth else width
        // 胶囊态内容按整张弹窗高度排好，只露出底部输入框那一截。
        val holdBar = collapsed && state.target == AssistantDetent.BAR && state.level.value < 0.04f
        state.contentHeight = if (holdBar) state.heights.at(1f) else h
        val kWidth = lerp(barWidth, width, k)
        val end = Rect((width - kWidth) / 2f, bottom - h, (width + kWidth) / 2f, bottom)
        val p = state.open.value
        // 岱宗 PidaiInputPanel：主界面有底栏时，从底栏本体的窗口矩形（dock）长出来，第一帧两者完全重合。
        // 子页没有底栏时才退回底部中间一条输入胶囊的兜底起点。
        val fromW = minOf(width - 2 * side, startWidth)
        val from = dock() ?: Rect(
            (width - fromW) / 2f, floating - minBar,
            (width + fromW) / 2f, floating,
        )
        // 拽下来的那一截跟着收起一起消掉，不然收完那一帧会差出一截。
        val pull = state.pull.value * p.coerceIn(0f, 1f)
        val left = lerp(from.left, end.left, p)
        val right = lerp(from.right, end.right, p)
        // 键盘比卡片长得快时把卡片顶上去，不钻到键盘后面。
        val base = minOf(lerp(from.bottom, end.bottom, p), end.bottom)
        return Rect(left, base - lerp(from.height, end.height, p), right, base).translate(0f, pull)
    }

    fun shape(): RoundedCornerShape {
        val low = 28.dp * (1f - state.level.value.coerceIn(0f, 1f))
        return RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp, bottomEnd = low, bottomStart = low)
    }

    /** 从胶囊输入条展开成对话弹窗：先收起键盘，卡片长到 80% 后再把对话内容淡进来。 */
    val expand: () -> Unit = {
        if (collapsed) {
            hintShown = false
            keyboard?.hide()
            scope.launch {
                state.moveTo(AssistantDetent.SHEET)
                collapsed = false
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        // 遮罩：随 open 渐显，点外面收起。
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind { drawRect(scrimColor, alpha = 0.34f * state.open.value.coerceIn(0f, 1f)) }
                .pointerInput(Unit) {
                    detectTapGestures { dismiss() }
                }
                .semantics {
                    contentDescription = "收起小U"
                    onClick { dismiss(); true }
                },
        )
        // 卡片本体：布局阶段直接按档位/键盘插值位置，动画不重组。
        Box(
            Modifier
                .layout { measurable, constraints ->
                    val r = card(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
                    val pw = r.width.roundToInt().coerceAtLeast(0)
                    val ph = r.height.roundToInt().coerceAtLeast(0)
                    val placeable = measurable.measure(Constraints.fixed(pw, ph))
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        placeable.place(r.left.roundToInt(), r.top.roundToInt())
                    }
                }
                .graphicsLayer {
                    // 默认离屏合成淡出。这里不能用 ModulateAlpha：它会让半透明收尾帧把
                    // 关闭中的输入卡片渲染成一条压灰胶囊 + 横穿底栏的白条。
                    alpha = (state.open.value / 0.12f).coerceIn(0f, 1f)
                }
                .graphicsLayer {
                    shape = shape()
                    clip = true
                    // 投影在收尾淡出段按 s^4 提前退场，避免从半透明底色里透出来压灰底栏。
                    val s = (state.open.value / 0.12f).coerceIn(0f, 1f)
                    shadowElevation = 14.dp.toPx() * s * s * s * s
                }
                .background(paper)
                .semantics {
                    if (state.level.value < 0.04f) {
                        customActions = listOf(CustomAccessibilityAction("展开对话") { expand(); true })
                    }
                }
                .drawWithContent {
                    drawContent()
                    drawOutline(
                        shape().createOutline(size, layoutDirection, this),
                        rim,
                        style = DrawStroke(1.dp.toPx()),
                    )
                }
                // 卡片上没被里面吃掉的点按别漏到后面的遮罩上。
                .pointerInput(Unit) { detectTapGestures { } },
        ) {
            // 内容一直按长成后的大小排版，长的过程只是露出更多，不逐帧重排。
            Box(
                Modifier
                    .layout { measurable, constraints ->
                        val cw = state.contentWidth.roundToInt().coerceAtLeast(0)
                        val ch = (state.contentHeight - state.inset).roundToInt().coerceAtLeast(0)
                        val placeable = measurable.measure(Constraints.fixed(cw, ch))
                        layout(constraints.maxWidth, constraints.maxHeight) {
                            placeable.place(
                                (constraints.maxWidth - placeable.width) / 2,
                                constraints.maxHeight - state.inset.roundToInt() - placeable.height,
                            )
                        }
                    }
                    .graphicsLayer { alpha = ((state.open.value - 0.28f) / 0.62f).coerceIn(0f, 1f) }
                    .consumeWindowInsets(WindowInsets.systemBars.union(WindowInsets.ime).union(WindowInsets.displayCutout)),
            ) {
                Box(Modifier.fillMaxSize().padding(top = if (collapsed) 0.dp else 18.dp)) {
                    AnimatedContent(
                        targetState = shownPanel to collapsed,
                        transitionSpec = { fadeIn(tween(220, delayMillis = 60)) togetherWith fadeOut(tween(140)) },
                        label = "assistantPanelContent",
                        modifier = Modifier.fillMaxSize(),
                    ) { (current, isCollapsed) ->
                        content(
                            current,
                            focusOnOpen && current == "chat" && landed,
                            onFocusConsumed,
                            isCollapsed,
                            expand,
                        )
                    }
                }
            }
        }
        // 顶部把手：整条顶边可抓，往下拖收起，往上拖铺满，点一下在弹窗和铺满之间换。
        val drag = rememberDraggableState { delta ->
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                val heights = state.heights
                val lowest = heights.at(AssistantDetent.SHEET.ordinal.toFloat())
                val now = heights.at(state.level.value)
                val want = now - state.pull.value - delta
                if (want < lowest) {
                    state.level.snapTo(AssistantDetent.SHEET.ordinal.toFloat())
                    state.pull.snapTo(lowest - want)
                } else {
                    state.pull.snapTo(0f)
                    state.level.snapTo(heights.levelAt(want))
                }
            }
        }
        val pulled: suspend CoroutineScope.(Float) -> Unit = { velocity ->
            val far = with(density) { 96.dp.toPx() }
            val flick = with(density) { 900.dp.toPx() }
            if (state.pull.value > far || state.pull.value > 0f && velocity > flick) {
                dismiss()
            } else {
                launch {
                    state.pull.animateTo(0f, spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMedium))
                }
                val to = state.heights.settle(state.level.value, velocity, AssistantDetent.SHEET)
                keyboard?.hide()
                state.moveTo(to)
            }
        }
        if (!collapsed) {
            Box(
                Modifier
                    .layout { measurable, constraints ->
                        val r = card(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
                        val hPx = with(density) { 28.dp.roundToPx() }
                        val placeable = measurable.measure(
                            Constraints.fixed(r.width.roundToInt().coerceAtLeast(0), hPx),
                        )
                        layout(constraints.maxWidth, constraints.maxHeight) {
                            placeable.place(r.left.roundToInt(), r.top.roundToInt())
                        }
                    }
                    .graphicsLayer { alpha = ((state.open.value - 0.35f) / 0.45f).coerceIn(0f, 1f) }
                    .draggable(orientation = Orientation.Vertical, state = drag, onDragStopped = pulled)
                    .clickable(interactionSource = null, indication = null, onClickLabel = "切换弹窗和铺满") {
                        keyboard?.hide()
                        scope.launch {
                            state.moveTo(
                                if (state.target == AssistantDetent.FULL) AssistantDetent.SHEET else AssistantDetent.FULL,
                            )
                        }
                    },
                contentAlignment = Alignment.TopCenter,
            ) {
                Box(
                    Modifier
                        .padding(top = 10.dp)
                        .size(width = 40.dp, height = 4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(handleColor),
                )
            }
        }
        // 小U蹲在卡片上沿靠右，卡片顶到状态栏以下时隐去。
        Box(
            Modifier
                .layout { measurable, constraints ->
                    val r = card(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
                    state.top = r.top
                    val sizePx = orb.roundToInt()
                    val placeable = measurable.measure(Constraints.fixed(sizePx, sizePx))
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        placeable.place(
                            (r.right - 16.dp.toPx() - orb).roundToInt(),
                            (r.top - orb * 0.62f).roundToInt(),
                        )
                    }
                }
                .graphicsLayer {
                    val statusTop = status.getTop(density).toFloat()
                    val room = ((state.top - statusTop - with(density) { 28.dp.toPx() }) / orb).coerceIn(0f, 1f)
                    val appear = ((state.open.value - 0.35f) / 0.45f).coerceIn(0f, 1f)
                    alpha = room * appear
                    val scale = 0.72f + 0.28f * state.open.value.coerceIn(0f, 1.06f)
                    scaleX = scale
                    scaleY = scale
                }
                // 胶囊态不拦触摸：小U压在发送键上方时，点按仍要落到输入条/发送键上。
                .then(if (collapsed) Modifier else Modifier.pointerInput(Unit) { detectTapGestures { } }),
        ) {
            Image(
                painter = painterResource(R.drawable.xiaou_brand),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .shadow(
                        elevation = 8.dp,
                        shape = CircleShape,
                        clip = false,
                        ambientColor = Color.Black.copy(alpha = 0.10f),
                        spotColor = Color.Black.copy(alpha = 0.16f),
                    )
                    .clip(CircleShape)
                    .background(XiaouBlue)
                    .border(
                        width = 1.4.dp,
                        brush = Brush.linearGradient(
                            listOf(
                                Color.White.copy(alpha = 0.96f),
                                Color.White.copy(alpha = 0.58f),
                                Color(0xFFD9EAFF).copy(alpha = 0.76f),
                            )
                        ),
                        shape = CircleShape,
                    ),
            )
        }
        // 胶囊态上方的蓝色聊天气泡：点悬浮球时像岱宗盒子一样先弹一句，点气泡展开对话弹窗。
        if (collapsed && hintShown && collapsedHint.isNotEmpty()) {
            Box(
                Modifier
                    .layout { measurable, constraints ->
                        val r = card(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
                        val maxW = (r.width - orb - with(density) { 30.dp.toPx() }).roundToInt().coerceAtLeast(120)
                        val placeable = measurable.measure(Constraints(maxWidth = maxW))
                        layout(constraints.maxWidth, constraints.maxHeight) {
                            val x = (r.left + with(density) { 10.dp.toPx() }).roundToInt()
                            val y = (r.top - placeable.height - with(density) { 6.dp.toPx() }).roundToInt()
                            placeable.place(x, y)
                        }
                    }
                    .graphicsLayer {
                        val appear = ((state.open.value - 0.35f) / 0.45f).coerceIn(0f, 1f)
                        val pop = hintPop.value.coerceIn(0f, 1f)
                        alpha = appear * pop
                        translationY = (1f - pop) * with(density) { 12.dp.toPx() }
                        scaleX = 0.84f + 0.16f * pop
                        scaleY = 0.84f + 0.16f * pop
                    }
                    .shadow(
                        10.dp,
                        RoundedCornerShape(20.dp),
                        ambientColor = Color(0xFF1D4ED8).copy(alpha = 0.22f),
                        spotColor = Color(0xFF1D4ED8).copy(alpha = 0.30f),
                    )
                    .clip(RoundedCornerShape(20.dp))
                    .background(Brush.verticalGradient(listOf(Color(0xFF3B82F6), Color(0xFF2563EB))))
                    .border(1.dp, Color.White.copy(alpha = 0.24f), RoundedCornerShape(20.dp))
                    .clickable(onClickLabel = "展开对话") { expand() }
                    .padding(start = 12.dp, end = 14.dp, top = 9.dp, bottom = 9.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Image(
                        painter = painterResource(R.drawable.xiaou_brand),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(20.dp).clip(CircleShape),
                    )
                    Spacer(Modifier.width(7.dp))
                    Text(
                        collapsedHint,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}