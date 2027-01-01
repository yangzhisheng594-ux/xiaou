package com.openschedule.feature.settings

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Policy
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.openschedule.core.data.PrivacyConsent
import com.openschedule.core.data.PrivacyDocs
import com.openschedule.core.ui.SectionTitle
import com.openschedule.core.ui.SettingsCard

/**
 * 设置 → 隐私与合规：隐私政策 / 用户协议 / 两个上报开关 / 撤回同意。
 * 开关直接读写 [PrivacyConsent]，改完立即生效，无需重启。
 */
@Composable
internal fun PrivacySettingsContent() {
    val context = LocalContext.current
    var analytics by remember { mutableStateOf(PrivacyConsent.isAnalyticsEnabled(context)) }
    var diagnostics by remember { mutableStateOf(PrivacyConsent.isDiagnosticsEnabled(context)) }
    var reading by remember { mutableStateOf<Pair<String, String>?>(null) }
    var confirmRevoke by remember { mutableStateOf(false) }

    SectionTitle("协议与政策")
    SettingsCard {
        SettingsIconRow(
            icon = Icons.Rounded.Policy,
            tint = SettingsColors.Blue,
            title = "隐私政策",
            subtitle = "收集哪些信息、怎么用、怎么删",
            value = "查看",
            onClick = { reading = "小U隐私政策" to PrivacyDocs.PRIVACY_POLICY },
        )
        SettingsDivider()
        SettingsIconRow(
            icon = Icons.Rounded.Description,
            tint = SettingsColors.Teal,
            title = "用户协议",
            subtitle = "服务说明、内容规范与开源许可",
            value = "查看",
            onClick = { reading = "小U用户协议" to PrivacyDocs.USER_AGREEMENT },
        )
    }

    SectionTitle("数据开关")
    SettingsCard {
        PrivacySwitchRow(
            title = "匿名使用统计",
            subtitle = "只上报随机设备 ID、版本号、功能名；不含学号、姓名、手机号和课表内容",
            checked = analytics,
            onCheckedChange = { enabled ->
                PrivacyConsent.setAnalyticsEnabled(context, enabled)
                analytics = enabled
            },
        )
        SettingsDivider()
        PrivacySwitchRow(
            title = "崩溃与故障诊断",
            subtitle = "闪退、热更新/检查更新失败时上报错误信息与脱敏堆栈，用于排查",
            checked = diagnostics,
            onCheckedChange = { enabled ->
                PrivacyConsent.setDiagnosticsEnabled(context, enabled)
                diagnostics = enabled
            },
        )
    }

    SectionTitle("同意管理")
    SettingsCard {
        SettingsIconRow(
            icon = Icons.Rounded.Lock,
            tint = SettingsColors.Orange,
            title = "撤回同意",
            subtitle = "立即停止全部上报，下次启动重新弹出隐私同意页",
            value = "撤回",
            onClick = { confirmRevoke = true },
        )
    }

    Spacer(Modifier.height(12.dp))
    Text(
        "服务提供：${PrivacyDocs.AUTHOR}\n联系渠道：${PrivacyDocs.CONTACT}\n政策生效日期：${PrivacyDocs.EFFECTIVE_DATE}（第 ${PrivacyConsent.POLICY_VERSION} 版）",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 4.dp),
    )

    reading?.let { (title, text) ->
        AlertDialog(
            onDismissRequest = { reading = null },
            title = { Text(title, fontWeight = FontWeight.SemiBold) },
            text = {
                Text(
                    text,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(360.dp)
                        .verticalScroll(rememberScrollState()),
                    style = MaterialTheme.typography.bodySmall,
                )
            },
            confirmButton = {
                TextButton(onClick = { reading = null }) { Text("知道了") }
            },
        )
    }

    if (confirmRevoke) {
        AlertDialog(
            onDismissRequest = { confirmRevoke = false },
            title = { Text("撤回同意？") },
            text = { Text("撤回后立即停止匿名使用统计和崩溃诊断上报；下次打开小U会重新弹出隐私同意页。本地数据不受影响。") },
            confirmButton = {
                TextButton(onClick = {
                    PrivacyConsent.revoke(context)
                    analytics = false
                    diagnostics = false
                    confirmRevoke = false
                    Toast.makeText(context, "已撤回同意，下次启动会重新弹出隐私同意页", Toast.LENGTH_LONG).show()
                }) { Text("撤回") }
            },
            dismissButton = {
                TextButton(onClick = { confirmRevoke = false }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun PrivacySwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Switch) { onCheckedChange(!checked) }
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SettingsIcon(Icons.Rounded.Lock, SettingsColors.Indigo)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(10.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
