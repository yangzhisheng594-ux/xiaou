package com.openschedule.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.window.SecureFlagPolicy
import com.wangzan101.mika.capsule.CapsuleDocking
import com.wangzan101.mika.capsule.DockArea
import java.util.Locale
import kotlin.math.roundToInt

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
            val area = DockArea(w, 0, 0, w, h, 0, w)
            val range = (w - d).coerceAtLeast(1)
            Surface(
                modifier = Modifier.offset { IntOffset((range * s.x).roundToInt(), CapsuleDocking.y(s.y, area, d)) }
                    .size(s.size.dp).pointerInput(area, d) {
                        detectDragGestures(onDragEnd = s::saveBall, onDragCancel = s::saveBall) { change, delta ->
                            change.consume()
                            s.x = CapsuleDocking.dragX((range * s.x + delta.x).roundToInt(), area, d).toFloat() / range
                            val next = CapsuleDocking.y(s.y, area, d) + delta.y.roundToInt()
                            s.y = CapsuleDocking.fraction(CapsuleDocking.fitY(next, area, d), area, d)
                        }
                    }, shape = CircleShape, shadowElevation = 5.dp, color = MaterialTheme.colorScheme.primary,
            ) {
                Box(Modifier.combinedClickable(onClickLabel = "问小U", onLongClickLabel = "说话",
                    onLongClick = { if (!s.busy) speak() }, onClick = { s.ask() }), contentAlignment = Alignment.Center) {
                    Text("小U", fontWeight = FontWeight.Bold, fontSize = (s.size / 3).sp)
                }
            }
        }
    }
    if (s.panel.isEmpty()) return
    var fromChat by remember { mutableStateOf(false) }
    val close = {
        if (fromChat && s.panel != "chat") { fromChat = false; s.panel = "chat" }
        else s.panel = ""
    }
    val chat = s.panel == "chat"
    ModalBottomSheet(onDismissRequest = { s.panel = "" }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        properties = ModalBottomSheetProperties(securePolicy = if (s.panel in setOf("model", "memory", "skills")) SecureFlagPolicy.SecureOn else SecureFlagPolicy.Inherit)) {
        if (chat) AccessConfirmation(s)
        if (chat) Chat(s, {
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
        }, speak) { fromChat = true; s.panel = "model" }
        else Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp),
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
                "device" -> DeviceSettings()
                "role" -> AssistantRoleSettings()
                "workspace" -> Workspace(graph)
            }
        }
    }
}

@Composable
private fun Chat(s: AssistantState, send: () -> Unit, voice: () -> Unit, configure: () -> Unit) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { if (it != null) s.replacePhoto(it) }
    val list = rememberLazyListState()
    var askScreen by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }
    val context = LocalContext.current
    var speaker by remember { mutableStateOf<TextToSpeech?>(null) }
    DisposableEffect(Unit) { onDispose { speaker?.shutdown(); speaker = null } }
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
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(bottom = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("问小U", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            IconButton({ askScreen = true }, enabled = !s.busy) { Icon(Icons.Rounded.Screenshot, "问这一屏") }
            TextButton(onClick = configure, enabled = !s.busy) { Text("模型设置") }
            IconButton({ clearing = true }, enabled = s.lines.isNotEmpty() && !s.busy) { Icon(Icons.Rounded.DeleteOutline, "清空对话") }
        }
        Text(if (s.config.url() == null) "本机可查课表、公告和办事指南。对话保留 30 天。"
            else "${s.config.model} · 联网时发送问题、所选图片和最近 10 条联网消息。对话保留 30 天。",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (s.lines.isEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("今天有课吗", "宿舍报修", "查空教室").forEach { q -> SuggestionChip({ s.ask(q) }, { Text(q) }) }
            }
        } else LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), state = list,
            contentPadding = PaddingValues(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(s.lines) { line ->
                val mine = line.role == "user" || line.role == "localUser"
                Column(Modifier.fillMaxWidth(), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
                    if (!mine) Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (line.role == "local") "小U · 本机" else "小U · 联网", style = MaterialTheme.typography.labelMedium)
                        IconButton({ readAloud(line.text) }, Modifier.size(36.dp)) { Icon(Icons.AutoMirrored.Rounded.VolumeUp, "朗读回答", Modifier.size(18.dp)) }
                    }
                    Surface(shape = RoundedCornerShape(16.dp), color = if (mine) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface) {
                        SelectionContainer { Text(line.text, Modifier.padding(12.dp)) }
                    }
                }
            }
        }
        if (s.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (s.failure.isNotEmpty()) Text(s.failure, Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.error)
        if (s.photo != null) TextButton({ s.clearPhoto() }, enabled = !s.busy) { Text("已选 1 张图片，将发送给模型 · 移除") }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ runCatching { picker.launch("image/*") }.onFailure { s.failure = "找不到图片选择器" } }, enabled = !s.busy) { Icon(Icons.Rounded.Image, "选择图片") }
            OutlinedTextField(s.draft, { s.draft = it.take(6000); s.failure = "" }, Modifier.weight(1f), enabled = !s.busy,
                shape = RoundedCornerShape(26.dp), maxLines = 4, placeholder = { Text("问课表、查空教室", fontSize = 14.sp) },
                trailingIcon = { IconButton(voice, enabled = !s.busy) { Icon(Icons.Rounded.Mic, "语音输入") } })
            FilledIconButton(send, enabled = !s.busy && (s.draft.isNotBlank() || s.photo != null),
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(0xff2365cb))) { Icon(Icons.Rounded.ArrowUpward, "发送") }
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
