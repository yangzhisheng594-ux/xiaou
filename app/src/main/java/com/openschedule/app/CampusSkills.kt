package com.openschedule.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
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
import android.content.SharedPreferences
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.wangzan101.mika.core.learn.teach.*
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import java.util.UUID

// Demonstrations contain only route IDs and labels, never web actions or form input.
internal val learnable = sections.values.flatten().filterNot {
    it.key in setOf("phone", "card", "plugins") || it.key.startsWith("service")
}.associateBy { it.key }

internal class CampusSkills(private val prefs: SharedPreferences) {
    var saved by mutableStateOf(runCatching { Json.decodeFromString<List<TeachSession>>(prefs.getString("skills", "[]")!!) }.getOrDefault(emptyList()))
        private set
    var recording by mutableStateOf<TeachSession?>(null)
    var playing by mutableStateOf<TeachSession?>(null)
    var position by mutableIntStateOf(0)
    var openedPosition = -1
    var pace by mutableIntStateOf(prefs.getInt("pace", 0))
    fun start(name: String) {
        playing = null
        recording = TeachSession(UUID.randomUUID().toString(), name.trim(), TeachPhase.Recording)
    }
    fun observe(key: String) {
        val current = recording ?: return
        val item = learnable[key] ?: return
        val event = TeachObservation(System.currentTimeMillis(), TeachEventKind.Click, "campus", null, null,
            null, item.title, item.key, false, TEACH_MAIN_DISPLAY)
        recording = TeachTrace.reduce(current, event, "assistant")
    }
    fun save(list: List<TeachSession>) {
        prefs.edit().putString("skills", Json.encodeToString(list)).apply()
        saved = list
    }
    fun play(item: TeachSession) { openedPosition = -1; position = 0; playing = item }
    fun setSpeed(ms: Int) { pace = ms; prefs.edit().putInt("pace", ms).apply() }
}

@Composable
internal fun SkillSettings(s: AssistantState, home: () -> Unit) {
    val skills = s.skills
    var goal by remember { mutableStateOf("") }
    var delete by remember { mutableStateOf<TeachSession?>(null) }
    Text("给流程取名，然后依次打开学堂里的功能。只记录入口顺序，最多 24 步。登录、付款、提交等操作由你在页面内完成。")
    OutlinedTextField(goal, { goal = it.take(32) }, Modifier.fillMaxWidth(), label = { Text("例如：上课前准备") }, singleLine = true)
    val valid = teachGoalAccepted(goal) && skills.saved.none { it.goal == goal.trim() }
    Button({ skills.start(goal); s.panel = ""; home() }, enabled = valid && skills.recording == null) { Text("开始示范") }
    if (goal.isNotBlank() && !valid) Text("名称重复或可能含敏感信息，请换个名称。")
    Text("回放节奏", fontWeight = FontWeight.Bold)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        mapOf(0 to "手动下一步", 6000 to "6 秒", 12000 to "12 秒").forEach { (ms, label) ->
            FilterChip(skills.pace == ms, { skills.setSpeed(ms) }, { Text(label) })
        }
    }
    skills.saved.forEach { item ->
        Text(item.goal, style = MaterialTheme.typography.titleMedium)
        Text(item.steps.joinToString(" → ") { it.nodeName.orEmpty() })
        Row {
            OutlinedButton({ skills.play(item); s.panel = "" }, enabled = skills.recording == null) { Text("回放") }
            TextButton({ delete = item }) { Text("删除") }
        }
    }
    delete?.let { item -> AlertDialog(onDismissRequest = { delete = null }, title = { Text("删除「${item.goal}」？") },
        confirmButton = { TextButton({ skills.save(skills.saved - item); delete = null }) { Text("删除") } },
        dismissButton = { TextButton({ delete = null }) { Text("取消") } }) }
}

@Composable
internal fun SkillControls(s: AssistantState, launch: (String) -> Unit, modifier: Modifier) {
    val skills = s.skills
    val recording = skills.recording
    val playing = skills.playing
    if (recording == null && playing == null) return
    var review by remember { mutableStateOf(false) }
    val latest by rememberUpdatedState(launch)
    val state by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    if (playing != null) {
        LaunchedEffect(playing.id, skills.position, state, s.panel) {
            if (state != Lifecycle.State.RESUMED || s.panel.isNotEmpty()) return@LaunchedEffect
            val key = playing.steps.getOrNull(skills.position)?.viewId
            if (key == null || key !in learnable) { skills.playing = null; return@LaunchedEffect }
            if (skills.position != skills.openedPosition) {
                latest(key)
                skills.openedPosition = skills.position
            }
            if (skills.pace > 0) { delay(skills.pace.toLong()); skills.position++ }
        }
    }
    Surface(modifier.statusBarsPadding().padding(top = 4.dp), shape = CircleShape, color = MaterialTheme.colorScheme.inverseSurface) {
        Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (recording != null) {
                Text("示范中 · ${recording.steps.size}/24")
                TextButton({ review = true }) { Text("结束并检查", color = MaterialTheme.colorScheme.inversePrimary) }
            } else if (playing != null) {
                Text("回放 ${skills.position + 1}/${playing.steps.size}")
                if (skills.position < playing.steps.lastIndex) TextButton({ skills.position++ }) { Text("下一步", color = MaterialTheme.colorScheme.inversePrimary) }
                TextButton({ skills.playing = null }) { Text("停止", color = MaterialTheme.colorScheme.inversePrimary) }
            }
        }
    }
    if (review && recording != null) AlertDialog(onDismissRequest = { review = false }, title = { Text(recording.goal) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            if (recording.steps.isEmpty()) Text("还没有步骤。请从学堂打开一个功能。")
            if (recording.truncated) Text("达到上限，只保存前 24 步。")
            recording.steps.forEachIndexed { index, step ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${index + 1}. ${step.nodeName}", Modifier.weight(1f))
                    IconButton({ skills.recording = TeachTrace.remove(recording, step.id) }) { Icon(Icons.Rounded.Close, "移除步骤") }
                }
            }
        }
    }, confirmButton = { TextButton({
        skills.save(skills.saved + recording.copy(phase = TeachPhase.Saved)); skills.recording = null; s.panel = "skills"
    }, enabled = recording.steps.isNotEmpty()) { Text("保存") } }, dismissButton = {
        Row { TextButton({ skills.recording = null }) { Text("放弃") }; TextButton({ review = false }) { Text("继续录制") } }
    })
}
