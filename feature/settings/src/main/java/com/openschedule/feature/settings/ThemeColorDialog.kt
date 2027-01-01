package com.openschedule.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.openschedule.core.ui.XiaouAccent
import com.openschedule.core.ui.XiaouAccentDark
import com.openschedule.core.ui.ensureAccentContrast
import com.openschedule.core.ui.onAccentColor
import com.openschedule.core.ui.parseHexColor
import com.openschedule.core.ui.toHexColor

private val ThemeColorPresets = listOf(
    "#2F6FD6", "#7E57C2", "#26A69A", "#42A5F5", "#EC407A", "#FFA726",
    "#66BB6A", "#5C6BC0", "#EF5350", "#AB47BC", "#26C6DA", "#8D6E63",
)

/** 岱宗盒子同款思路：浅色/深色分段，色板 + Hex 输入，底部按当前档位实时预览。 */
@Composable
internal fun ThemeColorDialog(
    initialLightHex: String?,
    initialDarkHex: String?,
    onDismiss: () -> Unit,
    onConfirm: (lightHex: String, darkHex: String) -> Unit,
    onReset: () -> Unit,
) {
    var darkTab by remember { mutableStateOf(false) }
    var lightInput by remember { mutableStateOf(initialLightHex ?: toHexColor(XiaouAccent)) }
    var darkInput by remember { mutableStateOf(initialDarkHex ?: toHexColor(XiaouAccentDark)) }
    val currentInput = if (darkTab) darkInput else lightInput
    val currentParsed = parseHexColor(currentInput)
    val previewBackground = if (darkTab) Color(0xFF0E1014) else Color(0xFFF7F7F7)
    val previewAccent = ensureAccentContrast(
        currentParsed ?: if (darkTab) XiaouAccentDark else XiaouAccent,
        previewBackground,
    )

    fun setCurrentHex(hex: String) {
        if (darkTab) darkInput = hex else lightInput = hex
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
        ) {
            Column(Modifier.padding(22.dp)) {
                Text(
                    "主题取色",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "浅色、深色分别保存；自动校正对比度，保证按钮和文字看得清",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp, bottom = 14.dp),
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemeTab(
                        label = "浅色",
                        selected = !darkTab,
                        onClick = { darkTab = false },
                    )
                    ThemeTab(
                        label = "深色",
                        selected = darkTab,
                        onClick = { darkTab = true },
                    )
                }

                Spacer(Modifier.height(14.dp))
                ThemeColorPresets.chunked(6).forEach { rowColors ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 5.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        rowColors.forEach { hex ->
                            val selected = parseHexColor(currentInput) == parseHexColor(hex)
                            val color = parseHexColor(hex) ?: Color.Gray
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .clickable(role = Role.Button) {
                                        setCurrentHex(hex)
                                    }
                                    .border(
                                        width = if (selected) 2.dp else 0.dp,
                                        color = if (selected) MaterialTheme.colorScheme.onSurface else Color.Transparent,
                                        shape = CircleShape,
                                    )
                                    .padding(4.dp)
                                    .clip(CircleShape)
                                    .background(color),
                            )
                        }
                        repeat(6 - rowColors.size) {
                            Spacer(Modifier.size(38.dp))
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = currentInput,
                    onValueChange = { raw ->
                        val filtered = raw.uppercase().filter { it == '#' || it in "0123456789ABCDEF" }.take(7)
                        setCurrentHex(if (filtered.startsWith("#")) filtered else "#$filtered")
                    },
                    label = { Text(if (darkTab) "深色主题色 Hex" else "浅色主题色 Hex") },
                    singleLine = true,
                    isError = currentParsed == null,
                    supportingText = {
                        if (currentParsed == null) Text("格式示例：#2F6FD6")
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(Modifier.height(12.dp))
                // 按当前浅/深档位套真实底色与真实主题色显示预览
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(previewBackground)
                        .border(
                            1.dp,
                            if (darkTab) Color.White.copy(alpha = 0.10f) else Color(0xFFE2E6EC),
                            RoundedCornerShape(18.dp),
                        )
                        .padding(16.dp),
                ) {
                    Text(
                        if (darkTab) "深色模式预览" else "浅色模式预览",
                        color = if (darkTab) Color.White.copy(alpha = 0.86f) else Color(0xFF17181B),
                        fontWeight = FontWeight.Medium,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(previewAccent)
                                .padding(horizontal = 16.dp, vertical = 9.dp),
                        ) {
                            Text(
                                "强调色按钮",
                                color = onAccentColor(previewAccent),
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp,
                            )
                        }
                        Spacer(Modifier.size(12.dp))
                        Text(
                            toHexColor(previewAccent),
                            color = previewAccent,
                            fontWeight = FontWeight.Medium,
                            fontSize = 13.sp,
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = {
                            onReset()
                            onDismiss()
                        },
                    ) { Text("恢复默认") }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text("取消") }
                    Spacer(Modifier.size(4.dp))
                    Button(
                        onClick = {
                            val light = parseHexColor(lightInput) ?: XiaouAccent
                            val dark = parseHexColor(darkInput) ?: XiaouAccentDark
                            onConfirm(toHexColor(light), toHexColor(dark))
                            onDismiss()
                        },
                        enabled = parseHexColor(lightInput) != null && parseHexColor(darkInput) != null,
                    ) { Text("应用") }
                }
            }
        }
    }
}

@Composable
private fun ThemeTab(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(
                if (selected) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
            )
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 8.dp),
    ) {
        Text(
            label,
            color = if (selected) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            fontSize = 14.sp,
        )
    }
}
