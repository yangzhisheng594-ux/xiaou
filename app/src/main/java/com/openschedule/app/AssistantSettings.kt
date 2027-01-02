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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.openschedule.agent.MemoryNote

internal val panelNames = linkedMapOf("chat" to "问小U", "model" to "模型设置", "memory" to "记忆管理", "persona" to "回复风格", "ball" to "小人偶",
    "skills" to "教小U", "access" to "无障碍辅助", "automation" to "权限与自动化", "system" to "系统与开发",
    "workspace" to "校园小窗", "device" to "无线调试", "role" to "系统数字助理")

@Composable
internal fun AssistantSettings(s: AssistantState, open: (String) -> Unit, quickOnly: Boolean = false) {
    val notes by s.memory.items.collectAsState()
    val active by s.personas.activeId.collectAsState()
    Text(if (quickOnly) "小U 助手" else "小U 助手与扩展", Modifier.padding(start = 4.dp, top = 20.dp, bottom = 6.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface) {
        Column {
            val rows = if (quickOnly) {
                listOf("model" to "模型设置", "persona" to "回复风格")
            } else {
                panelNames.toList() + listOf("portal" to "校园门户", "plugins" to "插件管理")
            }
            rows.forEachIndexed { index, (id, label) ->
                if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(Modifier.fillMaxWidth().clickable { if (id in panelNames) s.panel = id else open(id) }
                    .padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(label, Modifier.weight(1f))
                    Text(when (id) {
                        "chat" -> "查看对话"
                        "model" -> if (s.config.url() == null) "未配置" else s.config.model
                        "memory" -> "${notes.size} 条"
                        "persona" -> s.personas.get(active)?.name ?: "默认"
                        "skills" -> "${s.skills.saved.size} 个流程"
                        "workspace" -> "虚拟屏 · 实验"
                        "device" -> "Shizuku 连接检查"
                        "access" -> "仅限学堂"
                        "automation" -> "手机自动化 · 沙箱"
                        "system" -> "终端 · 按需运行环境"
                        "role" -> "唤起方式"
                        "ball" -> if (s.visible) "显示" else "已隐藏"
                        "portal" -> "内置浏览器"
                        else -> ""
                    }, Modifier.widthIn(max = 150.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                    Icon(Icons.Rounded.ChevronRight, null)
                }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun ModelSettings(s: AssistantState, close: () -> Unit) {
    val current = s.config
    val context = LocalContext.current
    var provider by remember { mutableStateOf(current.provider) }
    var base by remember { mutableStateOf(current.base) }
    var name by remember { mutableStateOf(current.model) }
    var secret by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var removing by remember { mutableStateOf(false) }
    val reuse = current.key.isNotEmpty() && current.base == base.trim() && provider == current.provider
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Provider.entries.forEach { option ->
            FilterChip(provider == option, {
                if (provider != option) { provider = option; base = option.base; name = option.defaultModel; secret = ""; error = "" }
            }, { Text(option.label) })
        }
    }
    OutlinedTextField(base, { base = it; secret = ""; error = "" }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("HTTPS 服务地址（含版本）") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), shape = RoundedCornerShape(12.dp))
    OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("模型名") }, shape = RoundedCornerShape(12.dp))
    OutlinedTextField(secret, { secret = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(if (reuse) "留空沿用当前密钥" else "API Key") },
        visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), shape = RoundedCornerShape(12.dp))
    if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
    Button({
        val next = ModelConfig(provider, base.trim(), name.trim(), if (secret.isEmpty() && reuse) current.key else secret.trim())
        if (next.url() == null) error = "请检查 HTTPS 地址、模型名和密钥。更换地址时请重新填密钥。"
        else { s.configure(next); secret = ""; s.failure = ""; close() }
    }, Modifier.fillMaxWidth(), enabled = !s.busy) { Text("保存配置") }
    if (current.key.isNotBlank()) TextButton({ removing = true }, enabled = !s.busy) { Text("删除模型配置") }
    if (removing) AlertDialog(onDismissRequest = { removing = false }, title = { Text("删除本机密钥和配置？") },
        confirmButton = { TextButton({ s.configure(ModelConfig(Provider.OPENAI, Provider.OPENAI.base, Provider.OPENAI.defaultModel, "")); close() }) { Text("删除") } },
        dismissButton = { TextButton({ removing = false }) { Text("取消") } })
}

@Composable
internal fun MemorySettings(s: AssistantState) {
    val notes by s.memory.items.collectAsState()
    var editing by remember { mutableStateOf<String?>(null) }
    var input by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<MemoryNote?>(null) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("向当前模型发送最近 10 条偏好", Modifier.weight(1f))
        Switch(s.sharePrefs, { s.sharePrefs = it; s.saveBall() }, enabled = s.config.url() != null)
    }
    OutlinedTextField(input, { input = it.take(200); error = null }, Modifier.fillMaxWidth(), label = { Text(if (editing == null) "新增偏好" else "编辑偏好") }, maxLines = 4, shape = RoundedCornerShape(12.dp))
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    Row {
        Button({
            error = s.rememberPreference(input, editing)
            if (error == null) { editing = null; input = "" }
        }, enabled = input.isNotBlank()) { Text("保存偏好") }
        if (editing != null) TextButton({ editing = null; input = ""; error = null }) { Text("取消编辑") }
    }
    if (notes.isEmpty()) Text("还没有保存的偏好。")
    notes.asReversed().forEach { note ->
        Row(Modifier.semantics { isTraversalGroup = true }, verticalAlignment = Alignment.CenterVertically) {
            Text(note.content, Modifier.weight(1f))
            IconButton({ editing = note.id; input = note.content }) { Icon(Icons.Rounded.Edit, "编辑偏好") }
            IconButton({ deleting = note }) { Icon(Icons.Rounded.DeleteOutline, "删除偏好") }
        }
    }
    deleting?.let { item ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text("删除这条偏好？") },
            confirmButton = { TextButton({
                if (s.memory.forget(item.id).isFailure) error = "删除失败，请稍后重试。"
                if (editing == item.id) { editing = null; input = "" }
                deleting = null
            }) { Text("删除") } }, dismissButton = { TextButton({ deleting = null }) { Text("取消") } })
    }
}

@Composable
internal fun PersonaSettings(s: AssistantState) {
    val choices by s.personas.personas.collectAsState()
    val active by s.personas.activeId.collectAsState()
    (listOf(null) + choices).forEach { choice ->
        Row(Modifier.fillMaxWidth().clickable { s.personas.setActive(choice?.id) }, verticalAlignment = Alignment.CenterVertically) {
            RadioButton(active == choice?.id, { s.personas.setActive(choice?.id) })
            Text(choice?.let { "${it.name} · ${it.description}" } ?: "默认")
        }
    }
}

@Composable
internal fun BallSettings(s: AssistantState) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("在小U内显示", Modifier.weight(1f))
        Switch(s.visible, { s.visible = it; s.saveBall() })
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        mapOf(72 to "小", 92 to "中", 112 to "大").forEach { (dp, text) ->
            FilterChip(s.size == dp, { s.size = dp; s.saveBall() }, { Text(text) })
        }
    }
    Text(
        "点小人偶展开对话，长按说话；拖动可停靠屏幕边缘，展开时它会收起，合上后回到页面待命，静置一会儿会盘腿打坐。",
        color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp, lineHeight = 17.sp,
    )
    OutsideBallSetting(s.outside)
    OutlinedButton({ s.x = .96f; s.y = .93f; s.size = 92; s.visible = true; s.saveBall() }) { Text("恢复默认位置和大小") }
}
