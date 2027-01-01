package com.openschedule.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.openschedule.core.data.PrivacyDocs

/**
 * 首次启动隐私同意页：不点「同意并继续」就不进主界面，也不会有任何埋点/崩溃/故障上报。
 * 文案与 设置 → 隐私与合规 共用 [PrivacyDocs]。
 */
@Composable
internal fun PrivacyConsentScreen(onAgree: () -> Unit, onExit: () -> Unit) {
    var reading by remember { mutableStateOf<Pair<String, String>?>(null) }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .padding(horizontal = 24.dp, vertical = 20.dp),
        ) {
            Spacer(Modifier.height(24.dp))
            Text(
                "欢迎使用小U",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "请先阅读并同意《隐私政策》和《用户协议》",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(20.dp))
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
            ) {
                Text(
                    "小U 的课表、成绩、待办、资料等数据默认只保存在这台手机本地，登录校园系统的学号密码也只存本机。\n\n" +
                        "只有你同意后，才会发送不含学号、姓名、手机号和课表内容的匿名使用统计（随机设备 ID、版本号、功能名）与崩溃诊断信息，" +
                        "用于统计下载使用情况和定位故障，都可以在「设置 → 隐私与合规」里随时关闭。",
                    modifier = Modifier.padding(16.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { reading = "小U隐私政策" to PrivacyDocs.PRIVACY_POLICY }) {
                    Text("查看《隐私政策》")
                }
                TextButton(onClick = { reading = "小U用户协议" to PrivacyDocs.USER_AGREEMENT }) {
                    Text("查看《用户协议》")
                }
            }
            Spacer(Modifier.weight(1f))
            Button(
                onClick = onAgree,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text("同意并继续")
            }
            Spacer(Modifier.height(8.dp))
            TextButton(
                onClick = onExit,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("不同意并退出", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    reading?.let { (title, text) ->
        PolicyTextDialog(title = title, text = text, onDismiss = { reading = null })
    }
}

@Composable
internal fun PolicyTextDialog(title: String, text: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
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
            TextButton(onClick = onDismiss) { Text("知道了") }
        },
    )
}
