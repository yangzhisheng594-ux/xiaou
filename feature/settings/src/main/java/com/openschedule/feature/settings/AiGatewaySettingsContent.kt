package com.openschedule.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.openschedule.core.data.AiCapability
import com.openschedule.core.data.AiCredentialStore
import com.openschedule.core.data.AiGatewayConfig
import com.openschedule.core.data.maskAiKey
import com.openschedule.core.data.validateAiGatewayConfig
import com.openschedule.core.ui.SectionTitle
import com.openschedule.core.ui.SettingsCard

private fun aiCapabilityHint(capability: AiCapability): String = when (capability) {
    AiCapability.OCR -> "图片文字识别 · 需单独配置 OCR 提供方"
    AiCapability.ASR -> "语音转写 · 需单独配置 ASR 提供方"
    AiCapability.SUMMARY -> "课程内容摘要"
    AiCapability.SEARCH -> "检索关键词"
    AiCapability.RAG_QA -> "课件问答，带来源标注"
    AiCapability.NOTES -> "笔记整理"
    AiCapability.ASSIGNMENT_PARSE -> "作业题面解析"
}

/**
 * AI 模型服务设置页：用户自配 HTTPS 模型服务（地址 / API Key / 模型名 / 超时重试配额），
 * 以及 7 类 AI 能力开关。密钥只存本机加密偏好 [AiCredentialStore]，界面只显示掩码。
 */
@Composable
internal fun AiGatewaySettingsContent() {
    val context = LocalContext.current
    val store = remember { AiCredentialStore(context) }
    var config by remember { mutableStateOf(store.load()) }
    var disabled by remember { mutableStateOf(store.disabledCapabilities()) }
    var editing by remember { mutableStateOf(false) }
    val configured = validateAiGatewayConfig(config) == null

    SectionTitle("模型服务")
    SettingsCard {
        SettingsIconRow(
            icon = Icons.Rounded.AutoAwesome,
            tint = SettingsColors.Purple,
            title = "模型服务配置",
            subtitle = if (configured) {
                "模型 ${config.model} · ${config.baseUrl} · 密钥 ${maskAiKey(config.apiKey)}"
            } else {
                "填写 HTTPS 模型服务地址、API Key 与模型名称"
            },
            value = if (configured) "已配置" else "未配置",
            onClick = { editing = true },
        )
        if (configured) {
            SettingsDivider()
            SettingsIconRow(
                icon = Icons.Rounded.DeleteOutline,
                tint = SettingsColors.Pink,
                title = "清除配置",
                subtitle = "删除本机保存的服务地址与 API Key",
                value = "清除",
                showChevron = false,
                onClick = {
                    store.clear()
                    config = AiGatewayConfig()
                },
            )
        }
    }
    if (configured) {
        SectionTitle("调用参数")
        SettingsCard {
            Text(
                "超时 ${config.timeoutMs / 1000} 秒 · 失败重试 ${config.maxRetries} 次 · 每分钟最多 ${config.maxRequestsPerMinute} 次 · 单次最多 ${config.maxCharsPerRequest} 字",
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 14.dp),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }

    SectionTitle("能力开关")
    SettingsCard {
        AiCapability.entries.forEachIndexed { index, capability ->
            if (index > 0) SettingsDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        capability.label,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        aiCapabilityHint(capability),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = capability !in disabled,
                    onCheckedChange = { enabled ->
                        store.setCapabilityEnabled(capability, enabled)
                        disabled = store.disabledCapabilities()
                    },
                )
            }
        }
    }
    Text(
        "关闭的能力会在 AI Gateway 直接拒绝调用；API Key 只存本机加密偏好（AES256-GCM），不写日志、不上传。",
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 8.dp),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    if (editing) {
        AiGatewayConfigDialog(
            initial = config,
            onDismiss = { editing = false },
            onSave = { saved ->
                store.save(saved)
                config = store.load()
                editing = false
            },
        )
    }
}

@Composable
private fun AiGatewayConfigDialog(
    initial: AiGatewayConfig,
    onDismiss: () -> Unit,
    onSave: (AiGatewayConfig) -> Unit,
) {
    var baseUrl by remember { mutableStateOf(initial.baseUrl) }
    var apiKey by remember { mutableStateOf(initial.apiKey) }
    var model by remember { mutableStateOf(initial.model) }
    var timeoutSec by remember { mutableStateOf((initial.timeoutMs / 1000).toString()) }
    var maxRetries by remember { mutableStateOf(initial.maxRetries.toString()) }
    var rpm by remember { mutableStateOf(initial.maxRequestsPerMinute.toString()) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("模型服务配置") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it; error = null },
                    label = { Text("服务地址（HTTPS）") },
                    placeholder = { Text("https://api.openai.com/v1") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it; error = null },
                    label = { Text("API Key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = model,
                    onValueChange = { model = it; error = null },
                    label = { Text("模型名称") },
                    placeholder = { Text("如 deepseek-chat") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = timeoutSec,
                    onValueChange = { timeoutSec = it.filter(Char::isDigit).take(3); error = null },
                    label = { Text("超时（秒，5–180）") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = maxRetries,
                        onValueChange = { maxRetries = it.filter(Char::isDigit).take(1); error = null },
                        label = { Text("重试次数 0–4") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = rpm,
                        onValueChange = { rpm = it.filter(Char::isDigit).take(3); error = null },
                        label = { Text("每分钟上限") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                    )
                }
                error?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val candidate = AiGatewayConfig(
                    baseUrl = baseUrl.trim(),
                    apiKey = apiKey.trim(),
                    model = model.trim(),
                    timeoutMs = (timeoutSec.toLongOrNull() ?: 60L) * 1000L,
                    maxRetries = maxRetries.toIntOrNull() ?: 2,
                    maxCharsPerRequest = initial.maxCharsPerRequest,
                    maxRequestsPerMinute = rpm.toIntOrNull() ?: 20,
                )
                val msg = validateAiGatewayConfig(candidate)
                    ?: when {
                        candidate.maxRetries !in 0..4 -> "重试次数需在 0–4 之间"
                        candidate.maxRequestsPerMinute !in 1..120 -> "每分钟请求上限需在 1–120 之间"
                        else -> null
                    }
                if (msg != null) error = msg else onSave(candidate)
            }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
