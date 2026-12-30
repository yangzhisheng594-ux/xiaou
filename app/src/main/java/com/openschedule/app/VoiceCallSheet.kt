package com.openschedule.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.openschedule.agent.AgentHost
import com.openschedule.agent.AgentVoiceSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

private enum class CallPhase { IDLE, LISTENING, THINKING, SPEAKING }

/**
 * 小U 自己的语音通话页：听（Mika 语音输入）→ 想（Mika Agent 任务链）→ 说（本机 TTS）循环。
 * 不跳 Mika 的通话页面；确认/提问直接复用小U 的 AgentPromptCard。
 */
@Composable
internal fun VoiceCallSheet(s: AssistantState, graph: AppGraph, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val agentVoice = remember { AgentHost.of(context.applicationContext).voice }
    val alive = remember { AtomicBoolean(true) }
    var phase by remember { mutableStateOf(CallPhase.IDLE) }
    var status by remember { mutableStateOf("正在准备…") }
    var partial by remember { mutableStateOf("") }
    var lastUser by remember { mutableStateOf("") }
    var lastReply by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var session by remember { mutableStateOf<AgentVoiceSession?>(null) }
    var ttsReady by remember { mutableStateOf(false) }
    var speechToken by remember { mutableIntStateOf(0) }
    val ttsRef = remember { mutableStateOf<TextToSpeech?>(null) }
    val startListeningRef = remember { mutableStateOf<(() -> Unit)?>(null) }

    val endSession: () -> Unit = {
        session?.cancel()
        session = null
    }

    val speakReply: (String) -> Unit = { text ->
        val tts = ttsRef.value
        if (ttsReady && tts != null) {
            val ok = runCatching {
                tts.speak(text.take(TextToSpeech.getMaxSpeechInputLength()), TextToSpeech.QUEUE_FLUSH, null, "xiaou-voice-reply")
            }.getOrDefault(TextToSpeech.ERROR)
            if (ok == TextToSpeech.ERROR) {
                phase = CallPhase.IDLE
                status = "朗读不可用，点麦克风继续"
            } else {
                val token = ++speechToken
                scope.launch {
                    delay(15_000)
                    if (alive.get() && phase == CallPhase.SPEAKING && speechToken == token) {
                        speechToken++
                        runCatching { tts.stop() }
                        phase = CallPhase.IDLE
                        status = "点麦克风继续"
                    }
                }
            }
        } else {
            // 系统 TTS 还没就绪或不可用：短暂停顿后回到听话，不让通话卡死。
            scope.launch {
                delay(1200)
                if (alive.get() && phase == CallPhase.SPEAKING) {
                    phase = CallPhase.IDLE
                    status = "请说话，说完再点一下"
                    startListeningRef.value?.invoke()
                }
            }
        }
    }

    val askAndSpeak: (String) -> Unit = { said ->
        status = "思考中…"
        phase = CallPhase.THINKING
        partial = ""
        scope.launch {
            val reply = runCatching { s.voiceTurn(said, graph) }.getOrElse { err ->
                if (alive.get()) {
                    phase = CallPhase.IDLE
                    status = "刚才没想出来，点麦克风重试"
                    error = err.message ?: "语音助手暂时不可用"
                }
                return@launch
            }
            lastReply = reply
            if (!alive.get()) return@launch
            phase = CallPhase.SPEAKING
            status = "正在说…"
            speakReply(reply)
        }
    }

    val startListening: () -> Unit = {
        if (alive.get() && phase != CallPhase.THINKING && phase != CallPhase.SPEAKING) {
        endSession()
        val next = runCatching { agentVoice.start(context.applicationContext, "zh-CN") }.getOrNull()
        if (next == null) {
            phase = CallPhase.IDLE
            status = "语音识别启动失败"
            error = "语音引擎不可用，请先到小U 语音输入里确认可用。"
        } else {
            session = next
            phase = CallPhase.LISTENING
            status = "正在听，说完再点一下"
            error = ""
            partial = ""
            scope.launch {
                next.events.collect { ev ->
                    if (!alive.get()) return@collect
                    when (ev.kind) {
                        "partial" -> {
                            partial = (ev.stable + ev.tail).take(6000)
                            if (phase == CallPhase.LISTENING) status = "正在听…"
                        }
                        "converting" -> status = "正在转成文字…"
                        "final" -> {
                            if (session === next) session = null
                            val said = ev.text.trim()
                            if (said.isBlank()) {
                                phase = CallPhase.IDLE
                                status = "没听清，点一下重说"
                            } else {
                                lastUser = said
                                askAndSpeak(said)
                            }
                        }
                        "failed" -> {
                            if (session === next) session = null
                            phase = CallPhase.IDLE
                            status = "语音输入不可用"
                            error = ev.reason.ifBlank { "语音输入失败，点麦克风重试。" }
                        }
                    }
                }
                if (session === next) {
                    session = null
                    if (alive.get() && phase == CallPhase.LISTENING) {
                        phase = CallPhase.IDLE
                        status = "点一下麦克风继续"
                    }
                }
            }
        }
        }
    }
    startListeningRef.value = startListening

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startListeningRef.value?.invoke()
        else {
            phase = CallPhase.IDLE
            status = "需要麦克风权限"
            error = "允许麦克风权限后才能语音通话。"
        }
    }

    DisposableEffect(Unit) {
        val tts = TextToSpeech(context.applicationContext) { state ->
            if (state == TextToSpeech.SUCCESS) {
                Handler(Looper.getMainLooper()).post {
                    val engine = ttsRef.value ?: return@post
                    val lang = runCatching { engine.setLanguage(Locale.SIMPLIFIED_CHINESE) }
                        .getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
                    if (lang == TextToSpeech.LANG_MISSING_DATA || lang == TextToSpeech.LANG_NOT_SUPPORTED) {
                        ttsReady = false
                        return@post
                    }
                    engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) = Unit
                        override fun onDone(utteranceId: String?) {
                            Handler(Looper.getMainLooper()).post {
                                if (alive.get() && phase == CallPhase.SPEAKING) {
                                    phase = CallPhase.IDLE
                                    status = "正在听…"
                                    startListeningRef.value?.invoke()
                                }
                            }
                        }
                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            Handler(Looper.getMainLooper()).post {
                                if (alive.get() && phase == CallPhase.SPEAKING) {
                                    phase = CallPhase.IDLE
                                    status = "点一下麦克风继续"
                                }
                            }
                        }
                    })
                    ttsReady = true
                }
            }
        }
        ttsRef.value = tts
        onDispose {
            alive.set(false)
            session?.cancel()
            session = null
            runCatching { tts.stop() }
            runCatching { tts.shutdown() }
            ttsRef.value = null
        }
    }

    LaunchedEffect(Unit) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            startListeningRef.value?.invoke()
        } else {
            status = "先允许麦克风权限"
            permission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    fun hangUp() {
        endSession()
        runCatching { ttsRef.value?.stop() }
        onClose()
    }

    Dialog(onDismissRequest = { hangUp() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            Modifier.fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0xFF101216), Color(0xFF171B22), Color(0xFF101216))))
                .statusBarsPadding().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 18.dp),
        ) {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("小U 语音通话", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text(
                    if (s.prompt != null) "需要你确认一下" else status,
                    color = Color.White.copy(alpha = 0.72f), fontSize = 13.sp,
                )

                Spacer(Modifier.weight(1f))
                Box(
                    Modifier.size(150.dp).clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                when (phase) {
                                    CallPhase.LISTENING -> listOf(Color(0xFF8CC0FF), Color(0xFF4E8FE8), Color(0xFF1B3D78))
                                    CallPhase.SPEAKING -> listOf(Color(0xFFB9D8FF), Color(0xFF6DAFFD), Color(0xFF2F5F9E))
                                    CallPhase.THINKING -> listOf(Color(0xFF9CC4FF), Color(0xFF4F7FC7), Color(0xFF1E3866))
                                    else -> listOf(Color(0xFF3B4657), Color(0xFF242C3A), Color(0xFF12161D))
                                },
                            ),
                        )
                        .border(1.dp, Color.White.copy(alpha = 0.25f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        when (phase) {
                            CallPhase.LISTENING -> Icons.Rounded.Mic
                            CallPhase.THINKING -> Icons.Rounded.GraphicEq
                            CallPhase.SPEAKING -> Icons.Rounded.GraphicEq
                            else -> Icons.Rounded.PhoneInTalk
                        },
                        contentDescription = null,
                        tint = if (phase == CallPhase.IDLE) Color.White else Color(0xFF102542),
                        modifier = Modifier.size(58.dp),
                    )
                }
                Spacer(Modifier.height(16.dp))
                if (partial.isNotBlank()) {
                    Text(partial, color = Color.White, fontSize = 16.sp, textAlign = TextAlign.Center, maxLines = 3)
                    Spacer(Modifier.height(8.dp))
                }
                if (lastUser.isNotBlank()) {
                    Text("你：$lastUser", color = Color.White.copy(alpha = 0.62f), fontSize = 13.sp, textAlign = TextAlign.Center, maxLines = 2)
                    Spacer(Modifier.height(6.dp))
                }
                if (lastReply.isNotBlank()) {
                    Text(lastReply, color = Color.White.copy(alpha = 0.94f), fontSize = 15.sp, lineHeight = 22.sp, textAlign = TextAlign.Center, maxLines = 8)
                }
                if (error.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(error, color = Color(0xFFFF9A9E), fontSize = 13.sp, textAlign = TextAlign.Center)
                }

                Spacer(Modifier.weight(1f))
                s.prompt?.let { prompt ->
                    AgentPromptCard(prompt, s)
                    Spacer(Modifier.height(12.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Surface(
                            onClick = {
                                when (phase) {
                                    CallPhase.LISTENING -> { session?.release(); status = "正在识别…" }
                                    CallPhase.IDLE -> startListening()
                                    CallPhase.SPEAKING -> {
                                        runCatching { ttsRef.value?.stop() }
                                        phase = CallPhase.IDLE
                                        startListening()
                                    }
                                    CallPhase.THINKING -> Unit
                                }
                            },
                            enabled = phase != CallPhase.THINKING && s.prompt == null,
                            modifier = Modifier.size(64.dp),
                            shape = CircleShape,
                            color = Color.White.copy(alpha = if (phase == CallPhase.LISTENING) 0.95f else 0.16f),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Rounded.Mic, "说话",
                                    tint = if (phase == CallPhase.LISTENING) Color(0xFF102542) else Color.White,
                                    modifier = Modifier.size(28.dp),
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            when (phase) {
                                CallPhase.LISTENING -> "说完了"
                                CallPhase.THINKING -> "思考中"
                                CallPhase.SPEAKING -> "打断"
                                else -> "说话"
                            },
                            color = Color.White.copy(alpha = 0.72f), fontSize = 12.sp,
                        )
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Surface(
                            onClick = { hangUp() },
                            modifier = Modifier.size(64.dp),
                            shape = CircleShape,
                            color = Color(0xFFE5484D),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.CallEnd, "挂断", tint = Color.White, modifier = Modifier.size(28.dp))
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text("挂断", color = Color.White.copy(alpha = 0.72f), fontSize = 12.sp)
                    }
                }
                Spacer(Modifier.height(6.dp))
            }
        }
    }
}