package com.openschedule.app

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.os.Build
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import kotlinx.coroutines.delay
import com.openschedule.BuildConfig
import com.openschedule.R
import com.openschedule.adapter.xiaou.XiaouMarkdownText
import com.openschedule.core.ui.LocalIsDarkTheme
import com.openschedule.core.ui.XiaouBlue
import com.openschedule.core.ui.luminousGlassHalo
import com.openschedule.agent.AgentConfirmChoice
import com.openschedule.agent.AgentHost
import com.openschedule.agent.AgentPrompt
import com.openschedule.agent.AgentVoiceSession
import com.openschedule.app.support.DockMath
import com.openschedule.app.support.DockBounds
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

private val AgentAccentLight = Color(0xFF2F6FD6)
private val AgentAccentDark = Color(0xFF8FBEFF)
private val AgentInkLight = Color(0xFF17181B)
private val AgentMutedLight = Color(0xFF6E737D)
private val AgentLineLight = Color(0xFFE8EAEE)

@Composable private fun agentAccent(): Color = if (LocalIsDarkTheme.current) AgentAccentDark else AgentAccentLight
@Composable private fun agentWarn(): Color = if (LocalIsDarkTheme.current) Color(0xFFFFB454) else Color(0xFFC46A00)
@Composable private fun agentInk(): Color = if (LocalIsDarkTheme.current) Color(0xFFF3F5F8) else AgentInkLight
@Composable private fun agentMuted(): Color = if (LocalIsDarkTheme.current) Color(0xFFA4ABB7) else AgentMutedLight
@Composable private fun agentLine(): Color = if (LocalIsDarkTheme.current) Color(0xFF2C323D) else AgentLineLight
@Composable private fun agentCard(): Color = if (LocalIsDarkTheme.current) Color(0xFF171A20) else Color.White
@Composable private fun agentField(): Color = if (LocalIsDarkTheme.current) Color(0xFF20242C) else Color(0xFFF5F6F8)
@Composable private fun agentChip(): Color = if (LocalIsDarkTheme.current) Color(0xFF1E3250) else Color(0xFFEAF3FF)
@Composable private fun agentUserBubble(): Color = if (LocalIsDarkTheme.current) Color(0xFF3A475C) else AgentInkLight

/** 助手回复按 Mika 同款 Markdown 渲染：粗体加粗变深、标题略大、列表和代码块正常排版；用户消息保持纯文本。 */
@Composable private fun AgentMessageBody(text: String, mine: Boolean, fontSize: TextUnit, lineHeight: TextUnit, horizontal: Int, vertical: Int, streaming: Boolean = false) {
    val padding = Modifier.padding(horizontal = horizontal.dp, vertical = vertical.dp)
    if (mine) {
        Text(text, padding, fontSize = fontSize, color = Color.White, lineHeight = lineHeight)
    } else {
        XiaouMarkdownText(
            text = text,
            style = TextStyle(fontSize = fontSize, lineHeight = lineHeight, color = agentInk()),
            modifier = padding,
            dark = LocalIsDarkTheme.current,
            strongColor = if (LocalIsDarkTheme.current) Color.White else Color.Black,
            markerColor = agentMuted(),
            codeFill = agentField(),
            quoteFill = agentField(),
            streaming = streaming,
        )
    }
}

/**
 * 把输入法唤出来。ColorOS 上只调一次 SoftwareKeyboardController.show() 经常被吞（需要再点一下），
 * 这里同时走 Compose show()、WindowInsetsController.show(ime) 和 IMM.showSoftInput，并短暂重试到键盘真的可见。
 */
private suspend fun showKeyboardReliably(view: View, show: () -> Unit) {
    val imm = view.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
    repeat(4) { attempt ->
        if (ViewCompat.getRootWindowInsets(view)?.isVisible(WindowInsetsCompat.Type.ime()) == true) return
        runCatching { show() }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { view.windowInsetsController?.show(android.view.WindowInsets.Type.ime()) }
        }
        runCatching { imm?.showSoftInput(view, 0) }
        if (attempt == 3) return
        delay(if (attempt == 0) 90 else 140)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AssistantOverlay(
    s: AssistantState,
    graph: AppGraph,
    launch: (String) -> Unit,
    dockBounds: () -> Rect? = { null },
    onDockCoverChange: (Boolean) -> Unit = {},
    proactiveNotice: ProactiveNotice? = null,
    onOpenProactiveNotice: (ProactiveNotice) -> Unit = {},
    proactiveSuppressed: Boolean = false,
) {
    val context = LocalContext.current
    val speech = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val words = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (result.resultCode == Activity.RESULT_OK && !words.isNullOrBlank()) s.ask(s.draft + words)
    }
    val speak = {
        // Adapted from Mika voice/SystemSpeech.kt (Apache-2.0). Delegate recording to the system UI.
        val request = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "说出问题，核对文字后再发送")
        }
        try { speech.launch(request) } catch (_: Exception) {
            Toast.makeText(context, "系统未提供语音输入，请安装语音服务或使用键盘。", Toast.LENGTH_LONG).show()
        }
    }
    var focusChat by remember { mutableStateOf(false) }
    var sheetMounted by remember { mutableStateOf(false) }
    var callOpen by remember { mutableStateOf(false) }
    var fromChat by remember { mutableStateOf(false) }
    // 点悬浮球时小U立刻回的那一句（岱宗 PidaiStage.speak/PokeWhisper 同一套交互），
    // 面板收起后清空，避免从别的入口再打开时还挂着上次戳出来的旧句子。
    var pokedHint by remember { mutableStateOf<String?>(null) }
    val view = LocalView.current
    val proactive = remember { ProactiveBubbleState(context) }
    ProactiveBubbleEffects(proactive, proactiveNotice)
    ProactiveBubbleSuppression(
        state = proactive,
        suppressed = s.panel.isNotEmpty() || sheetMounted || proactiveSuppressed,
        notice = proactiveNotice,
    )
    val securePanel = s.panel in setOf("model", "memory", "skills")
    DisposableEffect(securePanel) {
        val window = runCatching {
            var c: Context? = view.context
            while (c is ContextWrapper && c !is Activity) c = c.baseContext
            (c as? Activity)?.window
        }.getOrNull()
        if (securePanel) window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { if (securePanel) window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
    LaunchedEffect(s.panel) {
        if (s.panel.isEmpty()) { focusChat = false; fromChat = false; pokedHint = null }
    }
    val pocket = BuildConfig.ASSISTANT_FORM == "pocket"
    val pocketChatOpen = pocket && s.panel == "chat"
    if (s.visible && !sheetMounted && s.panel.isEmpty()) {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().padding(6.dp).padding(bottom = 76.dp)) {
            val w = constraints.maxWidth
            val h = constraints.maxHeight
            val d = with(LocalDensity.current) { s.size.dp.roundToPx() }
            val area = DockBounds(w, 0, 0, w, h, 0, w)
            val range = (w - d).coerceAtLeast(1)
            val ballLeft = (range * s.x).roundToInt()
            val ballTop = DockMath.y(s.y, area, d)
            var ballDragging by remember { mutableStateOf(false) }
            var pokeTick by remember { mutableIntStateOf(0) }
            // 小人偶：3D 小沙僧直接立在页面上（不再套蓝底圆球），拖动时轻微放大回弹，点击/长按手势沿用原悬浮球
            Box(
                modifier = Modifier.offset { IntOffset(ballLeft, ballTop) }
                    .size(s.size.dp)
                    // 透明人偶不套圆球，也不要默认按压水波纹：否则点按/长按时整个方块会染成灰底
                    .combinedClickable(interactionSource = remember { MutableInteractionSource() }, indication = null,
                        onClickLabel = "问小U", onLongClickLabel = "说话",
                        onLongClick = { if (!s.busy) speak() },
                        onClick = {
                            // 先挑一句回复：点小人偶不只是冷冰冰地打开输入框，而是像岱宗盒子那样先跟我搭一句话。
                            pokeTick++
                            pokedHint = proactive.poke()?.text
                            focusChat = true
                            s.ask()
                        })
                    .pointerInput(area, d) {
                        detectDragGestures(
                            onDragStart = { ballDragging = true },
                            onDragEnd = { ballDragging = false; s.saveBall() },
                            onDragCancel = { ballDragging = false; s.saveBall() },
                        ) { change, delta ->
                            change.consume()
                            s.x = DockMath.dragX((range * s.x + delta.x).roundToInt(), area, d).toFloat() / range
                            val next = DockMath.y(s.y, area, d) + delta.y.roundToInt()
                            s.y = DockMath.fraction(DockMath.fitY(next, area, d), area, d)
                        }
                    },
            ) {
                AssistantDoll(
                    s = s,
                    dragging = ballDragging,
                    pokeTick = pokeTick,
                    modifier = Modifier.matchParentSize(),
                )
            }
            ProactiveBubbleOverlay(
                state = proactive,
                notice = proactiveNotice,
                onOpenNotice = onOpenProactiveNotice,
                ballLeft = ballLeft,
                ballTop = ballTop,
                ballSize = d,
            )
        }
    }
    if (pocketChatOpen) {
        PocketInAppChatHost(
            s = s,
            graph = graph,
            onDismiss = { fromChat = false; focusChat = false; s.panel = "" },
            onSettings = { fromChat = true; focusChat = false; s.panel = "model" },
        )
    } else AssistantPanelHost(
        panel = s.panel,
        focusOnOpen = focusChat,
        dock = dockBounds,
        onDockCoverChange = onDockCoverChange,
        collapsedHint = pokedHint ?: when {
            s.config.url() == null -> "先接一个模型，填好 API Key 就能开聊"
            s.lines.isEmpty() -> "今天想让我帮你做点什么？"
            else -> "点这里展开对话"
        },
        onFocusConsumed = { focusChat = false },
        onDismissRequest = { fromChat = false; focusChat = false; s.panel = "" },
        onVisibilityChange = { sheetMounted = it },
    ) { currentPanel, autoFocus, onAutoFocusConsumed, isCollapsed, onExpand ->
        val close = {
            if (fromChat && currentPanel != "chat") { fromChat = false; s.panel = "chat" }
            else { fromChat = false; focusChat = false; s.panel = "" }
        }
        if (currentPanel == "chat") {
            AccessConfirmation(s)
            Chat(s, {
                val command = s.draft.trim()
                val tool = learnable.values.firstOrNull { command == "打开" + it.title }
                val plan = s.skills.saved.firstOrNull { command == "回放" + it.goal }
                when {
                    s.photo != null -> s.send(graph)
                    tool != null -> { s.draft = ""; s.panel = ""; launch(tool.key) }
                    plan != null && s.skills.recording == null -> { s.draft = ""; s.panel = ""; s.skills.play(plan) }
                    command == "教小U" -> { s.panel = "skills"; s.draft = "" }
                    command.startsWith("回放") -> s.failure = "请结束当前示范，并在「教小U」核对流程名称。"
                    command == "读屏" || command == "问这一屏" || command.startsWith("点击") || command.startsWith("输入") -> s.requestAccess(command)
                    else -> s.send(graph)
                }
            }, speak, { fromChat = true; s.panel = "model" }, call = { callOpen = true },
                autoFocus = autoFocus, onAutoFocusConsumed = onAutoFocusConsumed,
                collapsed = isCollapsed, onExpand = onExpand)
        } else {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(panelNames[currentPanel].orEmpty(), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = close) { Text(if (fromChat) "返回对话" else "关闭") }
                }
                when (currentPanel) {
                    "model" -> ModelSettings(s, close)
                    "memory" -> MemorySettings(s)
                    "persona" -> PersonaSettings(s)
                    "ball" -> BallSettings(s)
                    "skills" -> SkillSettings(s) { launch("home") }
                    "access" -> AccessSettings()
                    "automation" -> AutomationSettings()
                    "system" -> SystemDevSettings()
                    "device" -> DeviceSettings()
                    "role" -> AssistantRoleSettings()
                    "workspace" -> Workspace(graph)
                }
            }
        }
    }
    if (callOpen) VoiceCallSheet(s, graph) { callOpen = false }
}

@Composable
private fun GlassCircleButton(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    com.openschedule.core.ui.DzhzGlassIconButton(
        icon = icon,
        contentDescription = label,
        onClick = onClick,
        enabled = enabled,
        iconSize = 20.dp,
        iconTint = if (enabled) XiaouBlue else agentMuted().copy(alpha = 0.45f),
    )
}

private data class Ability(val label: String, val query: String, val icon: ImageVector)

/** 本机就能答的问题（不配模型也能直接用）。 */
private val PRIMARY_ABILITIES = listOf(
    Ability("今天有课吗", "今天有课吗", Icons.Rounded.CalendarMonth),
    Ability("明天几点有课", "明天几点有课", Icons.Rounded.Schedule),
    Ability("本周课表", "本周课表", Icons.Rounded.ViewWeek),
    Ability("查空教室", "查空教室", Icons.Rounded.MeetingRoom),
    Ability("最近公告", "最近有什么公告", Icons.Rounded.Campaign),
    Ability("宿舍报修", "宿舍报修", Icons.Rounded.Handyman),
)
/** 需要接模型后能答的示范问题。 */
private val EXTRA_ABILITIES = listOf(
    Ability("帮我把周五的实验加进日程", "帮我把周五的实验加进日程", Icons.Rounded.EditCalendar),
    Ability("现在去哪自习", "现在去哪自习", Icons.Rounded.SelfImprovement),
    Ability("这周有考试吗", "这周有考试吗", Icons.Rounded.Quiz),
    Ability("饭卡还剩多少", "饭卡还剩多少", Icons.Rounded.CreditCard),
)

/** 胶囊态和弹窗态共用的底部输入条；[bare] 时去掉内层白底/描边/投影，由外层胶囊卡片当壳。 */
@Composable
private fun AgentComposer(
    s: AssistantState,
    bare: Boolean,
    focusRequester: FocusRequester,
    onRequestKeyboard: () -> Unit,
    micClick: () -> Unit,
    listening: Boolean,
    pickImage: () -> Unit,
    canSend: Boolean,
    sendDark: Boolean,
    onSend: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(30.dp),
        color = if (bare) Color.Transparent else agentCard(),
        border = if (bare) null else BorderStroke(1.dp, agentLine()),
        shadowElevation = if (bare) 0.dp else 4.dp,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = pickImage,
                enabled = !s.busy, modifier = Modifier.size(48.dp),
            ) { Icon(Icons.Rounded.Image, "选择图片", tint = agentInk().copy(alpha = 0.78f)) }
            Box(
                Modifier.weight(1f).heightIn(min = 44.dp).padding(horizontal = 2.dp)
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                if (event.type == PointerEventType.Press) onRequestKeyboard()
                            }
                        }
                    },
                contentAlignment = Alignment.CenterStart,
            ) {
                if (s.draft.isEmpty()) Text(if (listening) "正在听，再点一次麦克风结束" else "发消息或问小U…", fontSize = 15.sp, color = agentMuted().copy(alpha = 0.72f), maxLines = 1)
                BasicTextField(
                    value = s.draft,
                    onValueChange = { s.draft = it.take(6000); s.failure = "" },
                    modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                    maxLines = 4,
                    textStyle = TextStyle(fontSize = 15.sp, color = agentInk()),
                    cursorBrush = SolidColor(agentAccent()),
                )
            }
            IconButton(micClick, enabled = !s.busy, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Rounded.Mic, "语音输入", tint = if (listening) Color(0xFFD5483B) else agentInk().copy(alpha = 0.78f), modifier = Modifier.size(21.dp))
            }
            Box(
                modifier = Modifier.size(48.dp).clip(CircleShape).clickable(
                    enabled = canSend,
                    role = androidx.compose.ui.semantics.Role.Button,
                    onClickLabel = "发送",
                    onClick = onSend,
                ),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    modifier = Modifier.size(40.dp),
                    shape = CircleShape,
                    color = if (canSend) agentInk() else agentField(),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.AutoMirrored.Rounded.Send,
                            null,
                            Modifier.size(19.dp),
                            tint = if (canSend) {
                                if (sendDark) Color(0xFF14161A) else Color.White
                            } else agentMuted().copy(alpha = 0.6f),
                        )
                    }
                }
            }
        }
    }
}

/**
 * 把对话列表真正贴到底部：scrollToItem 只保证最后一项「顶部」对齐视口顶部，
 * 最后一条回答比可视区高时（尤其键盘升起后）底部会被输入框切掉；这里再按最后一项的底边补滚动。
 */
private suspend fun LazyListState.scrollToBottom(itemCount: Int) {
    if (itemCount <= 0) return
    val lastIndex = itemCount - 1
    suspend fun overflow(): Int {
        val info = layoutInfo
        val last = info.visibleItemsInfo.lastOrNull { it.index == lastIndex } ?: return Int.MIN_VALUE
        return last.offset + last.size - info.viewportEndOffset
    }
    var delta = overflow()
    if (delta == Int.MIN_VALUE) {
        scrollToItem(lastIndex)
        withFrameNanos { }
        delta = overflow()
    }
    if (delta != Int.MIN_VALUE && delta > 0) runCatching { scrollBy(delta.toFloat()) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Chat(
    s: AssistantState,
    send: () -> Unit,
    voice: () -> Unit,
    configure: () -> Unit,
    call: () -> Unit,
    autoFocus: Boolean,
    onAutoFocusConsumed: () -> Unit,
    collapsed: Boolean,
    onExpand: () -> Unit,
) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { if (it != null) s.replacePhoto(it) }
    val list = rememberLazyListState()
    var viewportHeight by remember { mutableIntStateOf(0) }
    var askScreen by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }
    var showAll by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val view = LocalView.current
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    val requestKeyboard = rememberUpdatedState<() -> Unit> {
        scope.launch {
            runCatching { focusRequester.requestFocus() }
            withFrameNanos { }
            runCatching { focusRequester.requestFocus() }
            showKeyboardReliably(view) { keyboard?.show() }
        }
    }
    LaunchedEffect(autoFocus) {
        if (!autoFocus) return@LaunchedEffect
        runCatching { focusRequester.requestFocus() }
        withFrameNanos { }
        runCatching { focusRequester.requestFocus() }
        showKeyboardReliably(view) { keyboard?.show() }
        onAutoFocusConsumed()
    }
    var speaker by remember { mutableStateOf<TextToSpeech?>(null) }
    DisposableEffect(Unit) { onDispose { speaker?.shutdown(); speaker = null } }
    val agentVoice = remember { AgentHost.of(context.applicationContext).voice }
    var voiceSession by remember { mutableStateOf<AgentVoiceSession?>(null) }
    var listening by remember { mutableStateOf(false) }
    var micGranted by remember { mutableStateOf(false) }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        micGranted = granted
        if (!granted) Toast.makeText(context, "需要麦克风权限才能语音输入。", Toast.LENGTH_SHORT).show()
    }
    val beginVoice: () -> Unit = {
        val session = runCatching { agentVoice.start(context.applicationContext, "zh-CN") }.getOrNull()
        if (session == null) {
            Toast.makeText(context, "语音引擎启动失败。", Toast.LENGTH_SHORT).show()
        } else {
            voiceSession = session
            listening = true
            s.failure = ""
            scope.launch {
                session.events.collect { ev ->
                    when (ev.kind) {
                        "partial" -> s.draft = (ev.stable + ev.tail).take(6000)
                        "final" -> {
                            if (ev.text.isNotBlank()) s.draft = ev.text.take(6000)
                            if (voiceSession === session) { voiceSession = null; listening = false }
                        }
                        "failed" -> {
                            s.failure = ev.reason.ifBlank { "语音输入不可用。" }
                            if (voiceSession === session) { voiceSession = null; listening = false }
                        }
                    }
                }
                if (voiceSession === session) { voiceSession = null; listening = false }
            }
        }
    }
    LaunchedEffect(micGranted) { if (micGranted) beginVoice() }
    DisposableEffect(Unit) { onDispose { voiceSession?.cancel(); voiceSession = null } }
    val micClick: () -> Unit = {
        if (listening) {
            voiceSession?.release()
            listening = false
        } else if (!s.busy) {
            if (!agentVoice.available(context.applicationContext)) {
                voice()
            } else if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                micGranted = false
                micPermission.launch(Manifest.permission.RECORD_AUDIO)
            } else {
                beginVoice()
            }
        }
    }
    val readAloud: (String) -> Unit = { text ->
        speaker?.shutdown()
        speaker = TextToSpeech(context.applicationContext) { status ->
            val tts = speaker
            if (tts != null && (status != TextToSpeech.SUCCESS || tts.setLanguage(Locale.SIMPLIFIED_CHINESE) < 0 ||
                    tts.speak(text.take(TextToSpeech.getMaxSpeechInputLength()), TextToSpeech.QUEUE_FLUSH, null, "reply") == TextToSpeech.ERROR))
                Toast.makeText(context, "请检查系统中文朗读服务", Toast.LENGTH_SHORT).show()
        }
    }
    val liveShown = s.busy && s.prompt == null
    val showChat = s.lines.isNotEmpty() || s.busy || s.pendingUser.isNotBlank()
    val rowCount = s.lines.size + (if (s.pendingUser.isNotBlank()) 1 else 0) + (if (liveShown) 1 else 0)
    LaunchedEffect(rowCount, s.liveReply.length, s.pendingUser, viewportHeight) {
        if (rowCount > 0 && viewportHeight > 0) list.scrollToBottom(rowCount)
    }
    val hour by produceState(initialValue = java.time.LocalTime.now().hour) {
        while (true) {
            kotlinx.coroutines.delay(60_000)
            value = java.time.LocalTime.now().hour
        }
    }
    val greeting = when (hour) { in 5..8 -> "早安"; in 9..11 -> "上午好"; in 12..13 -> "中午好"; in 14..17 -> "下午好"; else -> "晚上好" }
    val pickImage: () -> Unit = {
        if (collapsed) onExpand()
        runCatching { picker.launch("image/*") }.onFailure { s.failure = "找不到图片选择器" }
    }
    val submit: () -> Unit = {
        if (collapsed) onExpand()
        send()
    }
    val requestKeyboardNow: () -> Unit = { requestKeyboard.value() }
    val canSend = !s.busy && (s.draft.isNotBlank() || s.photo != null)
    val sendDark = LocalIsDarkTheme.current

    // 从悬浮球点开时只挂一条底部输入胶囊：上面不铺 80% 白卡，和键盘一起升起；发消息/点气泡/选图再展开。
    if (collapsed) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
            AgentComposer(
                s = s, bare = true, focusRequester = focusRequester,
                onRequestKeyboard = requestKeyboardNow, micClick = micClick, listening = listening,
                pickImage = pickImage, canSend = canSend, sendDark = sendDark, onSend = submit,
            )
        }
        return
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp).padding(top = 6.dp, bottom = 10.dp)) {
        // 顶部：新 Logo 圆章 + 状态，右四个白底圆钮（问这一屏 / 通话 / 模型设置 / 清空）
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(38.dp), contentAlignment = Alignment.Center) {
                Image(
                    painter = painterResource(R.drawable.xiaou_brand),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(38.dp).clip(CircleShape).border(1.5.dp, XiaouBlue.copy(alpha = 0.55f), CircleShape),
                )
                if (s.busy) AgentAvatarHalo(waiting = s.prompt != null)
            }
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)) {
                Text("小U", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = agentInk())
                val status = when {
                    s.stopping -> "正在停止…"
                    s.busy && s.prompt != null -> "停下来，等你处理"
                    s.busy && s.liveSteps.isNotEmpty() -> "正在处理 · 第 ${s.liveSteps.size} 步"
                    s.busy -> "正在处理…"
                    s.config.url() == null -> "本机可查课表、公告和办事指南"
                    else -> "已接 ${s.config.model.ifBlank { "模型" }}"
                }
                Text(
                    status,
                    fontSize = 11.sp,
                    color = if (s.busy) (if (s.prompt != null) agentWarn() else agentAccent()) else agentMuted(),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                GlassCircleButton(Icons.Rounded.Screenshot, "问这一屏", enabled = !s.busy) { askScreen = true }
                GlassCircleButton(Icons.Rounded.PhoneInTalk, "语音通话", enabled = !s.busy, onClick = call)
                GlassCircleButton(Icons.Rounded.Tune, "模型设置", enabled = !s.busy, onClick = configure)
                GlassCircleButton(Icons.Rounded.DeleteOutline, "清空对话", enabled = s.lines.isNotEmpty() && !s.busy) { clearing = true }
            }
        }

        if (!showChat) {
            Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 4.dp).padding(top = 18.dp)) {
                Text(greeting, fontSize = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp, color = agentInk())
                Spacer(Modifier.height(5.dp))
                Text("今天想让我帮你做点什么？", fontSize = 14.sp, color = agentMuted())
                Spacer(Modifier.height(18.dp))
                // 白底品牌 hero 卡（没配模型=接模型引导；配了=已经就绪）
                val cardDark = LocalIsDarkTheme.current
                val heroShape = RoundedCornerShape(26.dp)
                val heroInk = agentInk()
                Box(
                    Modifier.fillMaxWidth().clip(heroShape)
                        .background(
                            Brush.linearGradient(
                                if (cardDark) listOf(Color(0xFF1F242D), Color(0xFF181C24))
                                else listOf(Color.White, Color(0xFFF4F8FE)),
                            ),
                        )
                        .border(1.dp, agentLine(), heroShape)
                        .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = configure),
                ) {
                    Box(Modifier.matchParentSize()) {
                        Box(
                            Modifier.align(Alignment.BottomEnd).size(150.dp).offset(x = 34.dp, y = 30.dp)
                                .background(
                                    Brush.radialGradient(
                                        listOf(
                                            XiaouBlue.copy(alpha = if (cardDark) 0.12f else 0.18f),
                                            Color.Transparent,
                                        ),
                                    ),
                                ),
                        )
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                if (s.config.url() == null) "先接一个模型" else "小U已就绪",
                                fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp, color = heroInk,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                if (s.config.url() == null) "填好 API Key 就能开聊，推荐 DeepSeek" else "${s.config.model.ifBlank { "已接模型" }} · 还能查课表、公告和办事指南",
                                fontSize = 13.sp, lineHeight = 18.sp, color = agentMuted(),
                            )
                            Spacer(Modifier.height(14.dp))
                            Surface(shape = CircleShape, color = heroInk) {
                                Text(
                                    "去配置 →",
                                    Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                                    color = if (cardDark) Color(0xFF14161A) else Color.White,
                                    fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                        Spacer(Modifier.width(10.dp))
                        Image(
                            painter = painterResource(R.drawable.xiaou_brand),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(78.dp)
                                .clip(CircleShape)
                                .border(2.dp, XiaouBlue.copy(alpha = 0.50f), CircleShape),
                        )
                    }
                }
                Spacer(Modifier.height(20.dp))
                Text("我能做什么", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = agentInk())
                Spacer(Modifier.height(10.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val abilities = if (showAll) PRIMARY_ABILITIES + EXTRA_ABILITIES else PRIMARY_ABILITIES
                    abilities.forEach { a ->
                        Surface(
                            onClick = { s.ask(a.query) },
                            shape = CircleShape,
                            color = agentCard(),
                            border = BorderStroke(1.dp, agentLine()),
                        ) {
                            Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(a.icon, null, Modifier.size(15.dp), tint = agentAccent())
                                Spacer(Modifier.width(6.dp))
                                Text(a.label, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = agentInk())
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                TextButton(onClick = { showAll = !showAll }, contentPadding = PaddingValues(0.dp)) {
                    Text(if (showAll) "收起能力" else "全部能力", color = agentAccent(), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        } else {
            LazyColumn(
                Modifier.fillMaxWidth().weight(1f).padding(top = 10.dp).onSizeChanged { viewportHeight = it.height }, state = list,
                contentPadding = PaddingValues(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(s.lines) { line ->
                    val mine = line.role == "user" || line.role == "localUser"
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
                        if (!mine) Row(verticalAlignment = Alignment.CenterVertically) {
                            Image(
                                painter = painterResource(R.drawable.xiaou_brand),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(22.dp).clip(CircleShape).border(1.dp, XiaouBlue.copy(alpha = 0.45f), CircleShape),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(if (line.role == "local") "小U · 本机" else "小U · 联网", style = MaterialTheme.typography.labelMedium, color = agentMuted())
                            IconButton({ readAloud(line.text) }, Modifier.size(40.dp)) { Icon(Icons.AutoMirrored.Rounded.VolumeUp, "朗读回答", Modifier.size(17.dp), tint = agentMuted()) }
                        }
                        Surface(
                            shape = if (mine) RoundedCornerShape(22.dp, 22.dp, 6.dp, 22.dp) else RoundedCornerShape(22.dp, 22.dp, 22.dp, 6.dp),
                            color = if (mine) agentUserBubble() else agentCard(),
                            border = if (mine) null else BorderStroke(1.dp, agentLine()),
                            shadowElevation = if (mine) 0.dp else 1.dp,
                        ) {
                            SelectionContainer {
                                AgentMessageBody(line.text, mine, 15.sp, 22.sp, 15, 11)
                            }
                        }
                    }
                }
                if (s.pendingUser.isNotBlank()) {
                    item(key = "pending-user") {
                        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
                            Surface(
                                shape = RoundedCornerShape(22.dp, 22.dp, 6.dp, 22.dp),
                                color = agentUserBubble(),
                            ) {
                                SelectionContainer {
                                    AgentMessageBody(s.pendingUser, mine = true, fontSize = 15.sp, lineHeight = 22.sp, horizontal = 15, vertical = 11)
                                }
                            }
                        }
                    }
                }
                if (liveShown) {
                    item(key = "live-assistant") { AgentLiveBubble(s) }
                }
            }
        }

        if (!s.busy && s.lastSummary.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            AgentDoneRow(s.lastSummary)
        }
        s.prompt?.let { prompt ->
            Spacer(Modifier.height(8.dp))
            AgentPromptCard(prompt, s)
        }
        if (s.failure.isNotEmpty()) Text(s.failure, Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
        if (s.photo != null) {
            Surface(shape = RoundedCornerShape(12.dp), color = agentCard().copy(alpha = 0.92f), border = BorderStroke(1.dp, agentLine())) {
                TextButton({ s.clearPhoto() }, enabled = !s.busy) { Text("已选 1 张图片，将发送给模型 · 移除", fontSize = 13.sp) }
            }
        }
        Spacer(Modifier.height(8.dp))
        // 白底胶囊输入条：豆包式「底部单条输入 + 右侧墨黑主按钮」
        AgentComposer(
            s = s, bare = false, focusRequester = focusRequester,
            onRequestKeyboard = requestKeyboardNow, micClick = micClick, listening = listening,
            pickImage = pickImage, canSend = canSend, sendDark = sendDark, onSend = send,
        )
    }
    if (askScreen) AlertDialog(onDismissRequest = { askScreen = false }, title = { Text("问这一屏") },
        confirmButton = { TextButton({
            askScreen = false
            runCatching { picker.launch("image/*") }.onFailure { s.failure = "找不到图片选择器" }
        }) { Text("选择截图") } },
        dismissButton = { TextButton({ askScreen = false; s.requestAccess("读屏") }) { Text("读学堂入口") } })
    if (clearing) AlertDialog(onDismissRequest = { clearing = false }, title = { Text("清空本机对话？") },
        text = { Text("已保存的偏好会保留。此操作无法撤销。") }, confirmButton = { TextButton({ s.clear(); clearing = false }) { Text("清空") } },
        dismissButton = { TextButton({ clearing = false }) { Text("取消") } })
}

/** 顶栏头像在忙时的思考光晕（参考岱宗盒子 PidaiOrb 的旋转弧与呼吸光）：不增加布局高度。 */
@Composable
private fun AgentAvatarHalo(waiting: Boolean) {
    val color = if (waiting) agentWarn() else agentAccent()
    val t by rememberInfiniteTransition(label = "agentHalo").animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(if (waiting) 1200 else 1900, easing = LinearEasing), RepeatMode.Restart),
        label = "agentHaloT",
    )
    Canvas(Modifier.size(38.dp)) {
        val r = 18.3.dp.toPx()
        drawCircle(color.copy(alpha = if (waiting) 0.18f + 0.14f * t else 0.30f * (1f - t)), radius = r, style = Stroke(1.8.dp.toPx()))
        if (!waiting) {
            drawArc(
                color.copy(alpha = 0.85f), startAngle = t * 360f, sweepAngle = 90f, useCenter = false,
                topLeft = Offset(center.x - r, center.y - r),
                size = androidx.compose.ui.geometry.Size(r * 2, r * 2),
                style = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round),
            )
        }
    }
}

/** 实时计时：每 250ms 刷新一次，只在忙时走。 */
@Composable
private fun rememberAgentElapsed(busy: Boolean, startedAt: Long): State<Long> =
    produceState(initialValue = 0L, busy, startedAt) {
        if (!busy || startedAt <= 0L) { value = 0L; return@produceState }
        while (true) {
            value = ((System.currentTimeMillis() - startedAt) / 1000).coerceAtLeast(0)
            delay(250)
        }
    }

/** 执行中 / 等你处理的任务卡：状态点、当前动作、计时、实时步骤、停止。 */
@Composable
private fun AgentRunCard(s: AssistantState) {
    val waiting = s.prompt != null
    val stopping = s.stopping
    val accent = if (waiting) agentWarn() else agentAccent()
    val elapsed by rememberAgentElapsed(s.busy, s.turnStartedAt)
    var expanded by remember { mutableStateOf(true) }
    val steps = s.liveSteps
    val recent = steps.takeLast(4)
    val title = when {
        stopping -> "正在停止…"
        s.prompt is AgentPrompt.Confirm -> "小U 停下来等你确认"
        s.prompt is AgentPrompt.Input -> "小U 停下来等你回答"
        s.prompt is AgentPrompt.Takeover -> "小U 停下来等你接手"
        else -> "小U 正在处理"
    }
    val subtitle = when {
        stopping -> "马上停下来"
        s.prompt is AgentPrompt.Confirm -> "确认后才会继续执行"
        s.prompt is AgentPrompt.Input -> "回答后继续处理"
        s.prompt is AgentPrompt.Takeover -> "你处理完后点继续"
        s.liveText.isNotBlank() -> s.liveText
        recent.isNotEmpty() -> "正在继续下一步"
        else -> "正在准备…"
    }
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = agentCard(),
        border = BorderStroke(1.dp, if (waiting) accent.copy(alpha = 0.45f) else agentLine()),
        shadowElevation = if (waiting) 0.dp else 1.dp,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AgentStatusDot(waiting = waiting, stopping = stopping)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(title, Modifier.weight(1f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = if (waiting) accent else agentInk())
                        Text(formatAgentElapsed(elapsed), fontSize = 11.5.sp, color = agentMuted())
                    }
                    Spacer(Modifier.height(3.dp))
                    Text(
                        subtitle, fontSize = 12.5.sp, lineHeight = 18.sp,
                        color = if (waiting) accent.copy(alpha = 0.9f) else agentMuted(),
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
                if (recent.isNotEmpty()) {
                    IconButton(onClick = { expanded = !expanded }, modifier = Modifier.size(30.dp)) {
                        Icon(
                            if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                            if (expanded) "收起步骤" else "展开步骤",
                            Modifier.size(20.dp), tint = agentMuted(),
                        )
                    }
                }
            }
            if (expanded && recent.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                if (steps.size > recent.size) {
                    Text("前面还有 ${steps.size - recent.size} 步", Modifier.padding(start = 22.dp, bottom = 4.dp), fontSize = 11.sp, color = agentMuted())
                }
                recent.forEachIndexed { idx, step ->
                    AgentStepRow(
                        text = step,
                        current = idx == recent.lastIndex && !waiting && !stopping,
                        last = idx == recent.lastIndex,
                        accent = accent,
                    )
                }
            }
            if (s.canStop) {
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.End) {
                    Surface(onClick = { s.cancel() }, shape = CircleShape, color = agentField(), border = BorderStroke(1.dp, agentLine())) {
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Stop, null, Modifier.size(13.dp), tint = agentMuted())
                            Spacer(Modifier.width(4.dp))
                            Text("停止", fontSize = 12.sp, color = agentMuted(), fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AgentStatusDot(waiting: Boolean, stopping: Boolean) {
    val color = when {
        stopping -> agentMuted()
        waiting -> agentWarn()
        else -> agentAccent()
    }
    val t by rememberInfiniteTransition(label = "agentDot").animateFloat(
        0f, 1f,
        infiniteRepeatable(
            tween(if (waiting) 900 else 1700, easing = if (waiting) FastOutSlowInEasing else LinearEasing),
            if (waiting) RepeatMode.Reverse else RepeatMode.Restart,
        ),
        label = "agentDotT",
    )
    Canvas(Modifier.size(18.dp)) {
        val r = 4.dp.toPx()
        when {
            stopping -> drawCircle(color.copy(alpha = 0.4f), radius = r + 2.dp.toPx(), style = Stroke(1.5.dp.toPx()))
            waiting -> drawCircle(color.copy(alpha = 0.32f * t), radius = r + 5.dp.toPx() * t, style = Stroke(1.5.dp.toPx()))
            else -> drawCircle(color.copy(alpha = 0.5f * (1f - t)), radius = r + 6.dp.toPx() * t, style = Stroke(1.5.dp.toPx()))
        }
        drawCircle(color, radius = r)
    }
}

@Composable
private fun AgentStepRow(text: String, current: Boolean, last: Boolean, accent: Color) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Column(Modifier.width(12.dp).padding(start = 3.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(5.dp))
            if (current) {
                val t by rememberInfiniteTransition(label = "stepDot").animateFloat(
                    0.55f, 1f,
                    infiniteRepeatable(tween(700, easing = FastOutSlowInEasing), RepeatMode.Reverse),
                    label = "stepDotT",
                )
                Box(
                    Modifier.size(7.dp)
                        .graphicsLayer { alpha = t; scaleX = 0.85f + 0.15f * t; scaleY = 0.85f + 0.15f * t }
                        .background(accent, CircleShape),
                )
            } else {
                Box(Modifier.size(6.dp).background(if (last) accent else agentMuted().copy(alpha = 0.45f), CircleShape))
            }
            if (!last) Box(Modifier.padding(top = 2.dp).width(1.5.dp).weight(1f).background(agentLine()))
        }
        Spacer(Modifier.width(8.dp))
        Text(
            text,
            Modifier.padding(bottom = if (last) 0.dp else 6.dp).weight(1f),
            fontSize = 12.5.sp, lineHeight = 18.sp,
            color = if (current) agentInk() else agentMuted(),
            fontWeight = if (current) FontWeight.Medium else FontWeight.Normal,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun AgentDoneRow(summary: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.CheckCircle, null, Modifier.size(14.dp), tint = agentMuted())
        Spacer(Modifier.width(5.dp))
        Text(summary, fontSize = 11.5.sp, color = agentMuted())
    }
}

/**
 * 像 Mika / 豆包一样把「正在想」和流式回答直接画在对话流里的助手气泡中：
 * 还没开口时三个起伏小点；一开口就按累计原文流式渲染 Markdown，不再另起一张状态卡。
 */
@Composable
private fun AgentLiveBubble(s: AssistantState, compact: Boolean = false) {
    val text = s.liveReply.trim()
    val steps = s.liveSteps.takeLast(1)
    val avatar = if (compact) 20.dp else 22.dp
    val fontSize = if (compact) 14.sp else 15.sp
    val lineHeight = if (compact) 21.sp else 22.sp
    val hpad = if (compact) 13 else 15
    val vpad = if (compact) 9 else 11
    val hint = s.liveText.trim()
    val label = when {
        s.stopping -> "正在停止…"
        s.liveSteps.isNotEmpty() -> hint.ifBlank { "正在处理…" }
        hint.isNotBlank() && hint != "正在思考…" && !hint.startsWith("正在回复：") -> hint
        else -> "在想"
    }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.Start) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Image(
                painter = painterResource(R.drawable.xiaou_brand),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(avatar).clip(CircleShape).border(1.dp, XiaouBlue.copy(alpha = 0.45f), CircleShape),
            )
            Spacer(Modifier.width(6.dp))
            Text("小U", style = MaterialTheme.typography.labelMedium, color = agentMuted())
            Spacer(Modifier.weight(1f))
            if (s.canStop || s.stopping) {
                TextButton(
                    onClick = { s.cancel() },
                    enabled = s.canStop,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.height(28.dp),
                ) {
                    Text(if (s.stopping) "正在停止…" else "停止", fontSize = 12.sp, color = agentMuted(), fontWeight = FontWeight.Medium)
                }
            }
        }
        Surface(
            shape = if (compact) RoundedCornerShape(20.dp, 20.dp, 20.dp, 6.dp) else RoundedCornerShape(22.dp, 22.dp, 22.dp, 6.dp),
            color = agentCard(),
            border = BorderStroke(1.dp, agentLine()),
            shadowElevation = 1.dp,
        ) {
            Column(Modifier.fillMaxWidth()) {
                if (text.isNotBlank()) {
                    SelectionContainer {
                        AgentMessageBody(text, mine = false, fontSize = fontSize, lineHeight = lineHeight, horizontal = hpad, vertical = vpad, streaming = true)
                    }
                } else {
                    Row(
                        Modifier.padding(horizontal = hpad.dp, vertical = if (compact) 11.dp else 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AgentThinkingDots()
                        Spacer(Modifier.width(8.dp))
                        Text(label, fontSize = if (compact) 13.sp else 13.5.sp, color = agentMuted(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (steps.isNotEmpty()) {
                    Text(
                        steps.last(),
                        Modifier.padding(horizontal = hpad.dp).padding(bottom = if (compact) 9.dp else 10.dp),
                        fontSize = 11.5.sp, lineHeight = 16.sp, color = agentMuted(),
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** 还没开口时三个依次起伏的小点（对齐 Mika DeskReply 的 ThinkingDots）。 */
@Composable
private fun AgentThinkingDots() {
    Row(Modifier.padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        repeat(3) { i ->
            val phase by rememberInfiniteTransition(label = "agentThink$i").animateFloat(
                0f, 1f,
                infiniteRepeatable(
                    tween(600, easing = FastOutSlowInEasing),
                    RepeatMode.Reverse,
                    initialStartOffset = StartOffset(i * 150),
                ),
                label = "agentThinkP$i",
            )
            Box(
                Modifier.size(6.dp).graphicsLayer {
                    alpha = 0.25f + 0.75f * phase
                    translationY = -3.dp.toPx() * phase
                }.background(agentMuted(), CircleShape),
            )
        }
    }
}

/** 小U 执行中被 Mika 工具链拦住时的应用内交互卡：确认花钱/删除、回答问题、接手处理。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AgentPromptCard(prompt: AgentPrompt, s: AssistantState) {
    Surface(shape = RoundedCornerShape(16.dp), color = agentCard(), border = BorderStroke(1.dp, agentLine()), shadowElevation = 2.dp) {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            when (prompt) {
                is AgentPrompt.Confirm -> {
                    Text("需要你确认", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = agentInk())
                    Spacer(Modifier.height(4.dp))
                    Text(prompt.detail, fontSize = 13.sp, color = agentInk(), lineHeight = 19.sp)
                    Spacer(Modifier.height(8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(onClick = { s.confirmPrompt(AgentConfirmChoice.ONCE) }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) { Text("仅本次同意", fontSize = 13.sp) }
                        if (prompt.taskWide) TextButton(onClick = { s.confirmPrompt(AgentConfirmChoice.TASK) }) { Text("本任务同类都允许", fontSize = 13.sp) }
                        TextButton(onClick = { s.confirmPrompt(AgentConfirmChoice.DECLINE) }) { Text("拒绝", fontSize = 13.sp, color = MaterialTheme.colorScheme.error) }
                    }
                }
                is AgentPrompt.Input -> {
                    var reply by remember(prompt) { mutableStateOf("") }
                    Text("小U 想问你", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = agentInk())
                    Spacer(Modifier.height(4.dp))
                    Text(prompt.prompt, fontSize = 13.sp, color = agentInk(), lineHeight = 19.sp)
                    if (prompt.options.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            prompt.options.forEach { option ->
                                Surface(onClick = { s.answerPrompt(option) }, shape = CircleShape, color = agentChip(), border = BorderStroke(1.dp, agentLine())) {
                                    Text(option, Modifier.padding(horizontal = 12.dp, vertical = 6.dp), fontSize = 13.sp, color = agentAccent())
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(Modifier.weight(1f), shape = RoundedCornerShape(12.dp), color = agentField(), border = BorderStroke(1.dp, agentLine())) {
                            Box(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                                if (reply.isEmpty()) Text("输入回答…", fontSize = 13.sp, color = agentMuted())
                                BasicTextField(reply, { reply = it.take(1000) }, Modifier.fillMaxWidth(), textStyle = TextStyle(fontSize = 14.sp, color = agentInk()), cursorBrush = SolidColor(agentAccent()))
                            }
                        }
                        Spacer(Modifier.width(6.dp))
                        TextButton(onClick = { s.answerPrompt(reply) }, enabled = reply.isNotBlank()) { Text("回答", fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
                    }
                }
                is AgentPrompt.Takeover -> {
                    Text("需要你接手一下", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = agentInk())
                    Spacer(Modifier.height(4.dp))
                    Text(prompt.detail, fontSize = 13.sp, color = agentInk(), lineHeight = 19.sp)
                    Spacer(Modifier.height(8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(onClick = { s.finishTakeoverPrompt(false) }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) { Text("我已处理完，继续", fontSize = 13.sp) }
                        TextButton(onClick = { s.finishTakeoverPrompt(true) }) { Text("跳过这步", fontSize = 13.sp) }
                    }
                }
            }
        }
    }
}

/** 小U 悬浮对话卡片：ZZ Pocket 式悬浮窗和服务通知共用；在卡片内接着同一份对话记录继续聊。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PocketChatCard(
    s: AssistantState,
    graph: AppGraph,
    onMinimize: () -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
    dragModifier: Modifier = Modifier,
    autoFocus: Boolean = false,
) {
    val dark = LocalIsDarkTheme.current
    val keyboard = LocalSoftwareKeyboardController.current
    val view = LocalView.current
    val list = rememberLazyListState()
    var viewportHeight by remember { mutableIntStateOf(0) }
    val focusRequester = remember { FocusRequester() }
    val paper = if (dark) Color(0xF2161A21) else Color(0xF7FFFFFF)
    val rim = if (dark) Color.White.copy(alpha = 0.14f) else Color(0xFF1C1B18).copy(alpha = 0.08f)
    val status = when {
        s.stopping -> "正在停止…"
        s.busy && s.prompt != null -> "停下来，等你处理"
        s.busy && s.liveSteps.isNotEmpty() -> "正在处理 · 第 ${s.liveSteps.size} 步"
        s.busy -> "正在处理…"
        s.config.url() == null -> "本机可查课表、公告和办事指南"
        else -> "已接 ${s.config.model.ifBlank { "模型" }}"
    }
    val submit: () -> Unit = {
        if (!s.busy) {
            val command = s.draft.trim()
            if (command.isNotEmpty()) {
                if (command == "教小U") { s.draft = ""; s.panel = "skills" } else s.send(graph)
            }
        }
    }
    val liveShown = s.busy && s.prompt == null
    val showChat = s.lines.isNotEmpty() || s.busy || s.pendingUser.isNotBlank()
    val rowCount = s.lines.size + (if (s.pendingUser.isNotBlank()) 1 else 0) + (if (liveShown) 1 else 0)
    LaunchedEffect(rowCount, s.liveReply.length, s.pendingUser, viewportHeight) {
        if (rowCount > 0 && viewportHeight > 0) list.scrollToBottom(rowCount)
    }
    LaunchedEffect(autoFocus) {
        if (!autoFocus) return@LaunchedEffect
        runCatching { focusRequester.requestFocus() }
        withFrameNanos { }
        runCatching { focusRequester.requestFocus() }
        showKeyboardReliably(view) { keyboard?.show() }
    }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(26.dp),
        color = paper,
        border = BorderStroke(1.dp, rim),
        shadowElevation = 18.dp,
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().then(dragModifier).padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(34.dp), contentAlignment = Alignment.Center) {
                    Image(
                        painter = painterResource(R.drawable.xiaou_brand),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(34.dp).clip(CircleShape).border(1.4.dp, XiaouBlue.copy(alpha = 0.55f), CircleShape),
                    )
                    if (s.busy) AgentAvatarHalo(waiting = s.prompt != null)
                }
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text("小U", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = agentInk())
                    Text(
                        status,
                        fontSize = 11.sp,
                        color = if (s.busy) (if (s.prompt != null) agentWarn() else agentAccent()) else agentMuted(),
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = onSettings, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.Tune, "模型设置", Modifier.size(18.dp), tint = agentMuted())
                }
                IconButton(onClick = onMinimize, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.Remove, "收回悬浮球", Modifier.size(20.dp), tint = agentMuted())
                }
            }
            if (!showChat) {
                Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp)) {
                    Text("今天想让我帮你做点什么？", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = agentInk())
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (s.config.url() == null) "先接一个模型，或直接问本机课表、公告" else "小U在悬浮窗里接着聊",
                        fontSize = 12.sp, color = agentMuted(),
                    )
                    Spacer(Modifier.height(12.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("今天有课吗", "本周课表", "查空教室", "最近有什么公告").forEach { q ->
                            Surface(
                                onClick = { if (!s.busy) { s.draft = q; s.send(graph) } },
                                shape = CircleShape,
                                color = agentChip(),
                                border = BorderStroke(1.dp, agentLine()),
                            ) {
                                Text(q, Modifier.padding(horizontal = 11.dp, vertical = 7.dp), fontSize = 12.sp, fontWeight = FontWeight.Medium, color = agentInk())
                            }
                        }
                    }
                    if (s.config.url() == null) {
                        Spacer(Modifier.height(12.dp))
                        Surface(
                            onClick = onSettings,
                            shape = RoundedCornerShape(16.dp),
                            color = agentCard(),
                            border = BorderStroke(1.dp, agentLine()),
                        ) {
                            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("先接一个模型", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = agentInk())
                                    Text("填好 API Key 就能开聊，推荐 DeepSeek", fontSize = 11.sp, color = agentMuted())
                                }
                                Text("去配置 →", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = agentAccent())
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    Modifier.fillMaxWidth().weight(1f).padding(horizontal = 14.dp).padding(top = 4.dp).onSizeChanged { viewportHeight = it.height },
                    state = list,
                    contentPadding = PaddingValues(vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(s.lines) { line ->
                        val mine = line.role == "user" || line.role == "localUser"
                        Column(Modifier.fillMaxWidth(), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
                            if (!mine) Row(verticalAlignment = Alignment.CenterVertically) {
                                Image(
                                    painter = painterResource(R.drawable.xiaou_brand),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(20.dp).clip(CircleShape).border(1.dp, XiaouBlue.copy(alpha = 0.45f), CircleShape),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(if (line.role == "local") "小U · 本机" else "小U · 联网", style = MaterialTheme.typography.labelSmall, color = agentMuted())
                            }
                            Surface(
                                shape = if (mine) RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp) else RoundedCornerShape(20.dp, 20.dp, 20.dp, 6.dp),
                                color = if (mine) agentUserBubble() else agentCard(),
                                border = if (mine) null else BorderStroke(1.dp, agentLine()),
                                shadowElevation = if (mine) 0.dp else 1.dp,
                            ) {
                                SelectionContainer {
                                    AgentMessageBody(line.text, mine, 14.sp, 21.sp, 13, 9)
                                }
                            }
                        }
                    }
                    if (s.pendingUser.isNotBlank()) {
                        item(key = "pocket-pending-user") {
                            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
                                Surface(shape = RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp), color = agentUserBubble()) {
                                    SelectionContainer {
                                        AgentMessageBody(s.pendingUser, mine = true, fontSize = 14.sp, lineHeight = 21.sp, horizontal = 13, vertical = 9)
                                    }
                                }
                            }
                        }
                    }
                    if (liveShown) {
                        item(key = "pocket-live-assistant") { AgentLiveBubble(s, compact = true) }
                    }
                }
            }
            if (!s.busy && s.lastSummary.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Box(Modifier.padding(horizontal = 14.dp)) { AgentDoneRow(s.lastSummary) }
            }
            s.prompt?.let { prompt ->
                Spacer(Modifier.height(4.dp))
                Box(Modifier.padding(horizontal = 12.dp)) { AgentPromptCard(prompt, s) }
            }
            if (s.failure.isNotEmpty()) {
                Text(s.failure, Modifier.padding(horizontal = 14.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
            }
            Spacer(Modifier.height(4.dp))
            Surface(
                shape = CircleShape,
                color = agentField(),
                border = BorderStroke(1.dp, agentLine()),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp).padding(bottom = 10.dp),
            ) {
                Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    BasicTextField(
                        value = s.draft,
                        onValueChange = { s.draft = it.take(6000) },
                        modifier = Modifier.weight(1f).padding(vertical = 9.dp).focusRequester(focusRequester),
                        textStyle = TextStyle(color = agentInk(), fontSize = 14.sp),
                        cursorBrush = SolidColor(agentAccent()),
                        maxLines = 4,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { submit() }),
                        decorationBox = { inner ->
                            if (s.draft.isEmpty()) Text("继续问小U…", color = agentMuted(), fontSize = 14.sp)
                            inner()
                        },
                    )
                    val canSend = s.draft.isNotBlank() || s.photo != null
                    IconButton(
                        onClick = { if (s.busy) s.cancel() else submit() },
                        enabled = s.busy || canSend,
                        modifier = Modifier.size(42.dp),
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = if (s.busy) agentWarn() else if (canSend) agentInk() else agentLine(),
                            modifier = Modifier.size(32.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    if (s.busy) Icons.Rounded.Stop else Icons.AutoMirrored.Rounded.Send,
                                    if (s.busy) "停止" else "发送",
                                    Modifier.size(16.dp),
                                    tint = if (s.busy || canSend) Color.White else agentMuted(),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 小U 应用内悬浮窗形态（参考智在郑大 AssistantBall + MorphAssistantWindow）：
 * 悬浮球停在页面上时可直接拖动；点开后从球的位置弹性放大成一张悬浮对话卡，
 * 收回/点空白处时按原路缩回球的位置，全程不申请系统悬浮窗权限。
 */
@Composable
internal fun PocketInAppChatHost(s: AssistantState, graph: AppGraph, onDismiss: () -> Unit, onSettings: () -> Unit) {
    val dark = LocalIsDarkTheme.current
    val keyboard = LocalSoftwareKeyboardController.current
    var closing by remember { mutableStateOf(false) }
    val morph = remember { Animatable(0f) }
    val close: () -> Unit = {
        if (!closing) {
            keyboard?.hide()
            closing = true
        }
    }
    BackHandler { if (!closing) close() }
    LaunchedEffect(closing) {
        if (closing) {
            morph.animateTo(0f, spring(dampingRatio = 0.9f, stiffness = 520f))
            onDismiss()
        } else {
            morph.animateTo(1f, spring(dampingRatio = 0.82f, stiffness = 360f))
        }
    }
    Box(Modifier.fillMaxSize()) {
        // 整屏轻遮罩：连底栏一起压住，避免卡片开着时还能点到底栏切页
        Box(
            Modifier.fillMaxSize()
                .graphicsLayer { alpha = (if (dark) 0.42f else 0.24f) * morph.value.coerceIn(0f, 1f) }
                .background(Color.Black)
                .pointerInput(closing) { detectTapGestures { if (!closing) close() } },
        )
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
            val density = LocalDensity.current
            val wPx = constraints.maxWidth.toFloat()
            val hPx = constraints.maxHeight.toFloat()
            val ballPx = with(density) { s.size.dp.toPx() }
            val topPx = with(density) { 48.dp.toPx() }
            val edgePx = with(density) { 6.dp.toPx() }
            val bottomGapPx = with(density) { 76.dp.toPx() }
            // 键盘顶起时可用高度会变小：卡片跟着缩，不把输入条顶出屏幕
            val availableH = (maxHeight - 56.dp).coerceAtLeast(220.dp)
            val cardH = minOf(maxHeight * 0.68f, 620.dp, availableH)
            val cardHPx = with(density) { cardH.toPx() }
            // 球心位置（与 AssistantOverlay 里悬浮球的容器内边距和落点一致）
            val areaW = (wPx - edgePx * 2f).coerceAtLeast(1f)
            val areaH = (hPx - edgePx * 2f - bottomGapPx).coerceAtLeast(1f)
            val ballCx = edgePx + (areaW - ballPx) * s.x + ballPx / 2f
            val ballCy = edgePx + (areaH - ballPx) * s.y + ballPx / 2f
            val cardCenterX = wPx / 2f
            val cardCenterY = topPx + cardHPx / 2f
            Box(
                Modifier.align(Alignment.TopCenter)
                    .padding(top = 48.dp, start = 12.dp, end = 12.dp)
                    .widthIn(max = 460.dp)
                    .fillMaxWidth()
                    .height(cardH)
                    .graphicsLayer {
                        val m = morph.value.coerceIn(0f, 1f)
                        val scale = 0.16f + 0.84f * m
                        scaleX = scale
                        scaleY = scale
                        translationX = (ballCx - cardCenterX) * (1f - m)
                        translationY = (ballCy - cardCenterY) * (1f - m)
                        alpha = m
                        transformOrigin = TransformOrigin.Center
                    },
            ) {
                PocketChatCard(
                    s = s,
                    graph = graph,
                    onMinimize = close,
                    onSettings = onSettings,
                    modifier = Modifier.fillMaxSize(),
                    autoFocus = true,
                )
            }
        }
        // 收回动画过程中挡住卡片内的误触，避免刚点收回又切到设置页
        if (closing) {
            Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } })
        }
    }
}