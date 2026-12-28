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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.openschedule.agent.SkillFlow
import com.openschedule.agent.SkillTeaching
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Demonstrations contain only route IDs and labels, never web actions or form input.
internal val learnable = sections.values.flatten().filterNot {
    it.key in setOf("phone", "card", "plugins") || it.key.startsWith("service")
}.associateBy { it.key }

/** 学堂路线界面状态：录制数据来自 [SkillTeaching] 端口，回放游标留在界面层。 */
internal class CampusSkills(private val port: SkillTeaching, scope: CoroutineScope) {
    var saved by mutableStateOf(port.saved.value)
        private set
    var recording by mutableStateOf(port.recording.value)
        private set
    var playing by mutableStateOf<SkillFlow?>(null)
    var position by mutableIntStateOf(0)
    var openedPosition = -1
    var pace by mutableIntStateOf(port.paceMs)
        private set
    val maxSteps: Int get() = port.maxSteps

    init {
        scope.launch { port.saved.collect { saved = it } }
        scope.launch { port.recording.collect { recording = it } }
    }

    fun acceptsGoal(goal: String) = port.acceptsGoal(goal)
    fun start(name: String) {
        playing = null
        port.startRecording(name)
    }
    fun observe(key: String) {
        val item = learnable[key] ?: return
        port.observeRoute(item.key, item.title)
    }
    fun removeStep(stepId: Int) = port.removeStep(stepId)
    fun finishRecording() = port.saveRecording()
    fun discardRecording() = port.discardRecording()
    fun delete(item: SkillFlow) = port.deleteFlow(item.id)
    fun play(item: SkillFlow) { openedPosition = -1; position = 0; playing = item }
    fun setSpeed(ms: Int) { pace = ms; port.setPace(ms) }
}

@Composable
internal fun SkillSettings(s: AssistantState, home: () -> Unit) {
    val skills = s.skills
    var goal by remember { mutableStateOf("") }
    var delete by remember { mutableStateOf<SkillFlow?>(null) }
    Text("给流程取名，然后依次打开学堂里的功能。只记录入口顺序，最多 ${skills.maxSteps} 步。登录、付款、提交等操作由你在页面内完成。")
    OutlinedTextField(goal, { goal = it.take(32) }, Modifier.fillMaxWidth(), label = { Text("例如：上课前准备") }, singleLine = true)
    val valid = skills.acceptsGoal(goal) && skills.saved.none { it.goal == goal.trim() }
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
        Text(item.steps.joinToString(" → ") { it.label })
        Row {
            OutlinedButton({ skills.play(item); s.panel = "" }, enabled = skills.recording == null) { Text("回放") }
            TextButton({ delete = item }) { Text("删除") }
        }
    }
    delete?.let { item -> AlertDialog(onDismissRequest = { delete = null }, title = { Text("删除「${item.goal}」？") },
        confirmButton = { TextButton({ skills.delete(item); delete = null }) { Text("删除") } },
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
            val key = playing.steps.getOrNull(skills.position)?.key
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
                Text("示范中 · ${recording.steps.size}/${skills.maxSteps}")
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
            if (recording.truncated) Text("达到上限，只保存前 ${skills.maxSteps} 步。")
            recording.steps.forEachIndexed { index, step ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${index + 1}. ${step.label}", Modifier.weight(1f))
                    IconButton({ skills.removeStep(step.id) }) { Icon(Icons.Rounded.Close, "移除步骤") }
                }
            }
        }
    }, confirmButton = { TextButton({
        skills.finishRecording(); review = false; s.panel = "skills"
    }, enabled = recording.steps.isNotEmpty()) { Text("保存") } }, dismissButton = {
        Row { TextButton({ skills.discardRecording(); review = false }) { Text("放弃") }; TextButton({ review = false }) { Text("继续录制") } }
    })
}
