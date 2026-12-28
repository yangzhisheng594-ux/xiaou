package com.openschedule.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openschedule.core.data.CampusAccount
import com.openschedule.core.data.CampusAccountStore
import com.openschedule.core.data.CampusLoginResult
import com.openschedule.core.ui.SectionTitle
import com.openschedule.core.ui.SettingsCard
import kotlinx.coroutines.launch

private fun accountStatus(account: CampusAccount): String = when {
    account.portalToken.isNotBlank() || account.casTgc.isNotBlank() -> "已授权"
    else -> "待验证"
}

/** 「我的」页账号摘要：未登录时只是一个入口，登录后只展示账号，不再放退出滑块。 */
@Composable
internal fun CampusAccountSection(
    store: CampusAccountStore,
    onLoginRequest: () -> Unit,
) {
    val account by store.account.collectAsStateWithLifecycle()
    SectionTitle("华农统一账号")
    SettingsCard {
        Column(modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
            if (account.isConfigured) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onLoginRequest)
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Filled.Person,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                    Column(modifier = Modifier.weight(1f).padding(start = 10.dp)) {
                        Text(
                            text = account.displayName.ifBlank { account.username },
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = "学号 ${account.username} · ${accountStatus(account)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(
                        Icons.Filled.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onLoginRequest)
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Filled.Person,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp),
                    )
                    Column(modifier = Modifier.weight(1f).padding(start = 10.dp)) {
                        Text("登录华农统一账号", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "用于导入课表、成绩、考试与校园服务",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(
                        Icons.Filled.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** 「设置」子页账号管理：普通按钮 + 二次确认退出，移除滑动退出。 */
@Composable
internal fun CampusAccountSettingsCard(
    store: CampusAccountStore,
    onChanged: () -> Unit,
    onOpenLogin: () -> Unit,
) {
    val account by store.account.collectAsStateWithLifecycle()
    var confirmLogout by remember { mutableStateOf(false) }
    SectionTitle("华农统一账号")
    SettingsCard {
        Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenLogin)
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Filled.Person,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
                Column(modifier = Modifier.weight(1f).padding(start = 10.dp)) {
                    Text(
                        text = if (account.isConfigured) {
                            account.displayName.ifBlank { account.username }
                        } else {
                            "未登录校园账号"
                        },
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    if (account.isConfigured) {
                        Text(
                            text = "学号 ${account.username} · ${accountStatus(account)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Text(
                            text = "点击登录华农统一账号",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Icon(
                    Icons.Filled.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (account.isConfigured) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                TextButton(
                    onClick = { confirmLogout = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("退出校园账号", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
    if (confirmLogout) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            title = { Text("退出校园账号？") },
            text = { Text("退出后需要重新输入学号密码，才能继续使用课表、成绩等校园服务。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmLogout = false
                    store.clear()
                    onChanged()
                }) {
                    Text("退出", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmLogout = false }) { Text("取消") }
            },
        )
    }
}

/** 华农统一登录只支持学号密码；短信仅在密码登录触发二次验证时出现。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CampusLoginSheet(
    store: CampusAccountStore,
    onDismiss: () -> Unit,
    onChanged: () -> Unit,
    onLoggedIn: () -> Unit,
) {
    val account by store.account.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var studentId by remember(account.username) { mutableStateOf(account.username) }
    var password by remember(account.password) { mutableStateOf(account.password) }
    var loading by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf<String?>(null) }
    var mfaSessionId by remember { mutableStateOf<String?>(null) }
    var mfaPhone by remember { mutableStateOf("") }
    var smsCode by remember { mutableStateOf("") }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = if (account.isConfigured) "重新登录校园账号" else "登录华农统一账号",
                style = MaterialTheme.typography.titleLarge,
            )
            Text(
                text = "使用学号和统一身份认证密码登录。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = studentId,
                onValueChange = { studentId = it; statusText = null },
                label = { Text("学号") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = password,
                onValueChange = { password = it; statusText = null },
                label = { Text("统一身份认证密码") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            if (mfaSessionId != null) {
                Text(
                    text = "需要短信验证（$mfaPhone）",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = smsCode,
                        onValueChange = { smsCode = it },
                        label = { Text("短信验证码") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        enabled = !loading,
                        onClick = {
                            val sid = mfaSessionId ?: return@TextButton
                            loading = true
                            scope.launch {
                                val r = store.sendSmsCode(sid)
                                statusText = if (r.isSuccess) "验证码已发送" else "发送失败：${r.exceptionOrNull()?.message}"
                                loading = false
                            }
                        },
                    ) {
                        Text("发送验证码")
                    }
                }
            }

            statusText?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (it.startsWith("登录失败") || it.startsWith("发送失败") || it.startsWith("验证失败")) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    enabled = !loading && studentId.isNotBlank() && password.isNotBlank(),
                    onClick = {
                        loading = true
                        statusText = null
                        scope.launch {
                            val sid = mfaSessionId
                            val res = if (sid != null && smsCode.isNotBlank()) {
                                store.submitSmsCode(studentId.trim(), password, sid, smsCode)
                            } else {
                                store.loginAndVerify(studentId.trim(), password)
                            }
                            loading = false
                            when (res) {
                                is CampusLoginResult.Success -> {
                                    mfaSessionId = null
                                    smsCode = ""
                                    onLoggedIn()
                                    onDismiss()
                                }
                                is CampusLoginResult.MfaRequired -> {
                                    mfaSessionId = res.sessionId
                                    mfaPhone = res.phone
                                    statusText = "请获取并填写短信验证码"
                                }
                                is CampusLoginResult.Error -> {
                                    statusText = "登录失败：${res.message}"
                                }
                            }
                        }
                    },
                ) {
                    Text(if (loading) "登录中..." else if (mfaSessionId != null) "验证并登录" else "登录")
                }
                TextButton(
                    enabled = !loading && studentId.isNotBlank() && password.isNotBlank(),
                    onClick = {
                        store.save(username = studentId.trim(), password = password)
                        onChanged()
                        onDismiss()
                    },
                ) {
                    Text("仅保存")
                }
            }
        }
    }
}