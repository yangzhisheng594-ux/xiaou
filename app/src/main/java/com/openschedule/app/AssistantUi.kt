package com.openschedule.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.core.content.ContextCompat
import com.openschedule.agent.AgentConfirmChoice
import com.openschedule.agent.AgentHost
import com.openschedule.agent.AgentPrompt
import com.openschedule.agent.AgentVoiceSession
import com.openschedule.app.support.DockMath
import com.openschedule.app.support.DockBounds
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

private val AgentBlue = Color(0xFF2F6BFF)
private val AgentInk = Color(0xFF15171A)
private val AgentMuted = Color(0xFF7A818C)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AssistantOverlay(s: AssistantState, graph: AppGraph, launch: (String) -> Unit) {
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
    if (s.visible) {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().padding(6.dp).padding(bottom = 76.dp)) {
            val w = constraints.maxWidth
            val h = constraints.maxHeight
            val d = with(LocalDensity.current) { s.size.dp.roundToPx() }
            val area = DockBounds(w, 0, 0, w, h, 0, w)
            val range = (w - d).coerceAtLeast(1)
            // 液态玻璃悬浮球：蓝渐变 + 高光边
            Box(
                modifier = Modifier.offset { IntOffset((range * s.x).roundToInt(), DockMath.y(s.y, area, d)) }
                    .size(s.size.dp).shadow(10.dp, CircleShape, ambientColor = Color(0x332F6BFF), spotColor = Color(0x332F6BFF))
                    .clip(CircleShape)
                    .background(Brush.linearGradient(listOf(Color(0xFF6FA0FF), Color(0xFF2F6BFF))))
                    .border(1.dp, Color.White.copy(alpha = 0.45f), CircleShape)
                    .combinedClickable(onClickLabel = "问小U", onLongClickLabel = "说话",
                        onLongClick = { if (!s.busy) speak() }, onClick = { s.ask() })
                    .pointerInput(area, d) {
                        detectDragGestures(onDragEnd = s::saveBall, onDragCancel = s::saveBall) { change, delta ->
                            change.consume()
                            s.x = DockMath.dragX((range * s.x + delta.x).roundToInt(), area, d).toFloat() / range
                            val next = DockMath.y(s.y, area, d) + delta.y.roundToInt()
                            s.y = DockMath.fraction(DockMath.fitY(next, area, d), area, d)
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "小U", color = Color.White, fontWeight = FontWeight.Bold,
                    fontSize = (s.size * 0.30f).sp, maxLines = 1, softWrap = false,
                    letterSpacing = 0.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
    }
    if (s.panel.isEmpty()) return
    var callOpen by remember { mutableStateOf(false) }
    var fromChat by remember { mutableStateOf(false) }
    val close = {
        if (fromChat && s.panel != "chat") { fromChat = false; s.panel = "chat" }
        else s.panel = ""
    }
    val chat = s.panel == "chat"
    ModalBottomSheet(
        onDismissRequest = { s.panel = "" },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Color.Transparent,
        dragHandle = null,
        tonalElevation = 0.dp,
        properties = ModalBottomSheetProperties(securePolicy = if (s.panel in setOf("model", "memory", "skills")) SecureFlagPolicy.SecureOn else SecureFlagPolicy.Inherit),
    ) {
        if (chat) AccessConfirmation(s)
        if (chat) GlassAgentSheet {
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
            }, speak, { fromChat = true; s.panel = "model" }, call = { callOpen = true })
        } else GlassAgentSheet {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(panelNames[s.panel].orEmpty(), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = close) { Text(if (fromChat) "返回对话" else "关闭") }
                }
                when (s.panel) {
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

/** 液态玻璃面板底：淡蓝白纵向渐变 + 顶部高光描边 + 大圆角，键盘弹起时整体上推。 */
@Composable
private fun GlassAgentSheet(content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)
    Column(
        Modifier.fillMaxWidth()
            .shadow(18.dp, shape, ambientColor = Color(0x22000000), spotColor = Color(0x22000000))
            .clip(shape)
            .background(Brush.verticalGradient(listOf(Color(0xFFF8FAFF), Color(0xFFEEF2FA), Color(0xFFF3F5FB))))
            .border(width = 1.dp, brush = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.95f), Color.White.copy(alpha = 0.15f))), shape = shape)
            .navigationBarsPadding()
            .imePadding(),
    ) {
        Box(Modifier.padding(top = 8.dp).size(width = 38.dp, height = 4.dp).clip(CircleShape).background(Color(0x3315171A)).align(Alignment.CenterHorizontally))
        content()
    }
}

@Composable
private fun GlassCircleButton(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(40.dp).shadow(6.dp, CircleShape, ambientColor = Color(0x14000000), spotColor = Color(0x14000000)),
        shape = CircleShape,
        color = Color.White.copy(alpha = if (enabled) 0.9f else 0.55f),
        border = BorderStroke(1.dp, Color.White),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, label, Modifier.size(19.dp), tint = if (enabled) AgentInk else Color(0xFFB4BAC4))
        }
    }
}

private data class Ability(val label: String, val query: String, val icon: ImageVector, val tint: Color)

/** 本机就能答的问题（不配模型也能直接用）。 */
private val PRIMARY_ABILITIES = listOf(
    Ability("今天有课吗", "今天有课吗", Icons.Rounded.CalendarMonth, Color(0xFF2B76FF)),
    Ability("明天几点有课", "明天几点有课", Icons.Rounded.Schedule, Color(0xFF5B5FEF)),
    Ability("本周课表", "本周课表", Icons.Rounded.ViewWeek, Color(0xFF4F46E5)),
    Ability("查空教室", "查空教室", Icons.Rounded.MeetingRoom, Color(0xFF0891B2)),
    Ability("最近公告", "最近有什么公告", Icons.Rounded.Campaign, Color(0xFFEF4444)),
    Ability("宿舍报修", "宿舍报修", Icons.Rounded.Handyman, Color(0xFF10B981)),
)
/** 需要接模型后能答的示范问题。 */
private val EXTRA_ABILITIES = listOf(
    Ability("帮我把周五的实验加进日程", "帮我把周五的实验加进日程", Icons.Rounded.EditCalendar, Color(0xFF7C3AED)),
    Ability("现在去哪自习", "现在去哪自习", Icons.Rounded.SelfImprovement, Color(0xFF059669)),
    Ability("这周有考试吗", "这周有考试吗", Icons.Rounded.Quiz, Color(0xFFF59E0B)),
    Ability("饭卡还剩多少", "饭卡还剩多少", Icons.Rounded.CreditCard, Color(0xFF16A34A)),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Chat(s: AssistantState, send: () -> Unit, voice: () -> Unit, configure: () -> Unit, call: () -> Unit) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { if (it != null) s.replacePhoto(it) }
    val list = rememberLazyListState()
    var askScreen by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }
    var showAll by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(380)
        runCatching { focusRequester.requestFocus() }
        keyboard?.show()
    }
    var speaker by remember { mutableStateOf<TextToSpeech?>(null) }
    DisposableEffect(Unit) { onDispose { speaker?.shutdown(); speaker = null } }
    val scope = rememberCoroutineScope()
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
    LaunchedEffect(s.lines.size, s.busy) { if (s.lines.isNotEmpty()) list.scrollToItem(s.lines.lastIndex) }
    val greeting = remember {
        when (java.time.LocalTime.now().hour) { in 5..8 -> "早安"; in 9..11 -> "上午好"; in 12..13 -> "中午好"; in 14..17 -> "下午好"; else -> "晚上好" }
    }

    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(top = 6.dp, bottom = 10.dp)) {
        // 顶部：左状态，右三个玻璃圆钮（问这一屏 / 模型设置 / 清空）
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(start = 6.dp)) {
                Text("小U", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = AgentInk)
                Text(
                    if (s.config.url() == null) "本机可查课表、公告和办事指南" else "已接 ${s.config.model}",
                    fontSize = 11.sp, color = AgentMuted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassCircleButton(Icons.Rounded.Screenshot, "问这一屏", enabled = !s.busy) { askScreen = true }
                GlassCircleButton(Icons.Rounded.PhoneInTalk, "语音通话", enabled = !s.busy, onClick = call)
                GlassCircleButton(Icons.Rounded.Tune, "模型设置", enabled = !s.busy, onClick = configure)
                GlassCircleButton(Icons.Rounded.DeleteOutline, "清空对话", enabled = s.lines.isNotEmpty() && !s.busy) { clearing = true }
            }
        }

        if (s.lines.isEmpty()) {
            Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 4.dp).padding(top = 18.dp)) {
                Text(greeting, fontSize = 32.sp, fontWeight = FontWeight.Bold, color = AgentInk)
                Spacer(Modifier.height(6.dp))
                Surface(shape = RoundedCornerShape(14.dp), color = Color.White.copy(alpha = 0.7f)) {
                    Text("我的电量永远满格，随时等你开口。", Modifier.padding(horizontal = 12.dp, vertical = 7.dp), fontSize = 13.sp, color = AgentMuted)
                }
                Spacer(Modifier.height(16.dp))
                // 蓝色渐变 hero 卡（没配模型=接模型引导；配了=已经就绪）
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
                        .background(Brush.linearGradient(listOf(Color(0xFF4C8DFF), Color(0xFF3B6EF5), Color(0xFF2F5BE0))))
                        .clickable(onClick = configure),
                ) {
                    Icon(Icons.Rounded.ChatBubble, null, Modifier.align(Alignment.BottomEnd).padding(end = 10.dp, bottom = 4.dp).size(84.dp), tint = Color.White.copy(alpha = 0.16f))
                    Column(Modifier.padding(18.dp)) {
                        Text(
                            if (s.config.url() == null) "先接一个模型" else "小U已就绪",
                            fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            if (s.config.url() == null) "填好 API Key 就能开聊，推荐 DeepSeek" else "${s.config.model} · 还能查课表、公告和办事指南",
                            fontSize = 13.sp, color = Color.White.copy(alpha = 0.88f),
                        )
                        Spacer(Modifier.height(14.dp))
                        Surface(shape = RoundedCornerShape(14.dp), color = Color.White.copy(alpha = 0.18f)) {
                            Text("去配置 →", Modifier.padding(horizontal = 14.dp, vertical = 8.dp), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
                Text("我能做什么", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = AgentInk)
                Spacer(Modifier.height(10.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val abilities = if (showAll) PRIMARY_ABILITIES + EXTRA_ABILITIES else PRIMARY_ABILITIES
                    abilities.forEach { a ->
                        Surface(
                            onClick = { s.ask(a.query) },
                            shape = CircleShape,
                            color = Color.White.copy(alpha = 0.85f),
                            border = BorderStroke(1.dp, Color.White),
                        ) {
                            Row(Modifier.padding(horizontal = 11.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(a.icon, null, Modifier.size(15.dp), tint = a.tint)
                                Spacer(Modifier.width(5.dp))
                                Text(a.label, fontSize = 13.sp, color = AgentInk)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                TextButton(onClick = { showAll = !showAll }, contentPadding = PaddingValues(0.dp)) {
                    Text(if (showAll) "收起能力" else "全部能力", color = AgentBlue, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        } else {
            LazyColumn(
                Modifier.fillMaxWidth().weight(1f, fill = false).padding(top = 10.dp), state = list,
                contentPadding = PaddingValues(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(s.lines) { line ->
                    val mine = line.role == "user" || line.role == "localUser"
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
                        if (!mine) Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(20.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Color(0xFF6FA0FF), Color(0xFF2F6BFF)))), contentAlignment = Alignment.Center) {
                                Text("U", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            Spacer(Modifier.width(6.dp))
                            Text(if (line.role == "local") "小U · 本机" else "小U · 联网", style = MaterialTheme.typography.labelMedium, color = AgentMuted)
                            IconButton({ readAloud(line.text) }, Modifier.size(32.dp)) { Icon(Icons.AutoMirrored.Rounded.VolumeUp, "朗读回答", Modifier.size(16.dp), tint = AgentMuted) }
                        }
                        Surface(
                            shape = if (mine) RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp) else RoundedCornerShape(20.dp, 20.dp, 20.dp, 6.dp),
                            color = if (mine) AgentBlue else Color.White.copy(alpha = 0.94f),
                            border = if (mine) null else BorderStroke(1.dp, Color.White),
                            shadowElevation = if (mine) 0.dp else 2.dp,
                        ) {
                            SelectionContainer {
                                Text(line.text, Modifier.padding(horizontal = 14.dp, vertical = 10.dp), fontSize = 15.sp,
                                    color = if (mine) Color.White else AgentInk, lineHeight = 22.sp)
                            }
                        }
                    }
                }
            }
        }

        if (s.busy) {
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(Modifier.fillMaxWidth(), color = AgentBlue, trackColor = Color(0x222F6BFF))
            if (s.liveText.isNotBlank()) {
                Text(s.liveText, Modifier.padding(top = 6.dp), fontSize = 12.sp, color = AgentMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        s.prompt?.let { prompt ->
            Spacer(Modifier.height(8.dp))
            AgentPromptCard(prompt, s)
        }
        if (s.failure.isNotEmpty()) Text(s.failure, Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
        if (s.photo != null) {
            Surface(shape = RoundedCornerShape(12.dp), color = Color.White.copy(alpha = 0.85f)) {
                TextButton({ s.clearPhoto() }, enabled = !s.busy) { Text("已选 1 张图片，将发送给模型 · 移除", fontSize = 13.sp) }
            }
        }
        Spacer(Modifier.height(8.dp))
        // 液态玻璃输入条：左图片 + 中间输入 + 右（语音 / 发送圆钮）
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = Color.White.copy(alpha = 0.92f),
            border = BorderStroke(1.dp, Color.White),
            shadowElevation = 6.dp,
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = { runCatching { picker.launch("image/*") }.onFailure { s.failure = "找不到图片选择器" } },
                    enabled = !s.busy, modifier = Modifier.size(40.dp),
                ) { Icon(Icons.Rounded.Image, "选择图片", tint = AgentInk) }
                Box(Modifier.weight(1f).padding(horizontal = 4.dp), contentAlignment = Alignment.CenterStart) {
                    if (s.draft.isEmpty()) Text(if (listening) "正在听，再点一次麦克风结束" else "帮我看看这页", fontSize = 15.sp, color = Color(0xFF9AA1AD), maxLines = 1)
                    BasicTextField(
                        value = s.draft,
                        onValueChange = { s.draft = it.take(6000); s.failure = "" },
                        modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                        enabled = !s.busy,
                        maxLines = 4,
                        textStyle = TextStyle(fontSize = 15.sp, color = AgentInk),
                        cursorBrush = SolidColor(AgentBlue),
                    )
                }
                IconButton(micClick, enabled = !s.busy, modifier = Modifier.size(38.dp)) {
                    Icon(Icons.Rounded.Mic, "语音输入", tint = if (listening) Color(0xFFE5484D) else AgentInk, modifier = Modifier.size(21.dp))
                }
                Surface(
                    onClick = send,
                    enabled = !s.busy && (s.draft.isNotBlank() || s.photo != null),
                    modifier = Modifier.size(40.dp),
                    shape = CircleShape,
                    color = if (!s.busy && (s.draft.isNotBlank() || s.photo != null)) AgentBlue else Color(0xFFB9C6E6),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.AutoMirrored.Rounded.Send, "发送", Modifier.size(19.dp), tint = Color.White)
                    }
                }
            }
        }
    }
    if (askScreen) AlertDialog(onDismissRequest = { askScreen = false }, title = { Text("问这一屏") },
        text = { Text("可在学堂本机识别可见入口。其他页面请手动选取已去除隐私的截图，点击发送才会把图片交给当前模型。") },
        confirmButton = { TextButton({
            askScreen = false
            runCatching { picker.launch("image/*") }.onFailure { s.failure = "找不到图片选择器" }
        }) { Text("选择截图") } },
        dismissButton = { TextButton({ askScreen = false; s.requestAccess("读屏") }) { Text("读学堂入口") } })
    if (clearing) AlertDialog(onDismissRequest = { clearing = false }, title = { Text("清空本机对话？") },
        text = { Text("已保存的偏好会保留。此操作无法撤销。") }, confirmButton = { TextButton({ s.clear(); clearing = false }) { Text("清空") } },
        dismissButton = { TextButton({ clearing = false }) { Text("取消") } })
}

/** 小U 执行中被 Mika 工具链拦住时的应用内交互卡：确认花钱/删除、回答问题、接手处理。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AgentPromptCard(prompt: AgentPrompt, s: AssistantState) {
    Surface(shape = RoundedCornerShape(16.dp), color = Color(0xFFFFFFFF), border = BorderStroke(1.dp, Color(0xFFD7E2FF)), shadowElevation = 2.dp) {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            when (prompt) {
                is AgentPrompt.Confirm -> {
                    Text("需要你确认", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = AgentInk)
                    Spacer(Modifier.height(4.dp))
                    Text(prompt.detail, fontSize = 13.sp, color = AgentInk, lineHeight = 19.sp)
                    Spacer(Modifier.height(8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(onClick = { s.confirmPrompt(AgentConfirmChoice.ONCE) }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) { Text("仅本次同意", fontSize = 13.sp) }
                        if (prompt.taskWide) TextButton(onClick = { s.confirmPrompt(AgentConfirmChoice.TASK) }) { Text("本任务同类都允许", fontSize = 13.sp) }
                        TextButton(onClick = { s.confirmPrompt(AgentConfirmChoice.DECLINE) }) { Text("拒绝", fontSize = 13.sp, color = Color(0xFFE5484D)) }
                    }
                }
                is AgentPrompt.Input -> {
                    var reply by remember(prompt) { mutableStateOf("") }
                    Text("小U 想问你", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = AgentInk)
                    Spacer(Modifier.height(4.dp))
                    Text(prompt.prompt, fontSize = 13.sp, color = AgentInk, lineHeight = 19.sp)
                    if (prompt.options.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            prompt.options.forEach { option ->
                                Surface(onClick = { s.answerPrompt(option) }, shape = CircleShape, color = Color(0xFFF2F6FF), border = BorderStroke(1.dp, Color(0xFFD7E2FF))) {
                                    Text(option, Modifier.padding(horizontal = 12.dp, vertical = 6.dp), fontSize = 13.sp, color = AgentBlue)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(Modifier.weight(1f), shape = RoundedCornerShape(12.dp), color = Color(0xFFF5F7FB), border = BorderStroke(1.dp, Color(0xFFE1E6F0))) {
                            Box(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                                if (reply.isEmpty()) Text("输入回答…", fontSize = 13.sp, color = Color(0xFF9AA1AD))
                                BasicTextField(reply, { reply = it.take(1000) }, Modifier.fillMaxWidth(), textStyle = TextStyle(fontSize = 14.sp, color = AgentInk), cursorBrush = SolidColor(AgentBlue))
                            }
                        }
                        Spacer(Modifier.width(6.dp))
                        TextButton(onClick = { s.answerPrompt(reply) }, enabled = reply.isNotBlank()) { Text("回答", fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
                    }
                }
                is AgentPrompt.Takeover -> {
                    Text("需要你接手一下", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = AgentInk)
                    Spacer(Modifier.height(4.dp))
                    Text(prompt.detail, fontSize = 13.sp, color = AgentInk, lineHeight = 19.sp)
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