package com.openschedule.app

import android.util.Base64
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openschedule.core.data.CampusAccountStore
import com.openschedule.core.ui.XiaouLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder

internal data class CampusCardInfo(
    val balance: String,
    val status: String,
)

private const val PORTAL_HOME = "https://portal-paas.hzau.edu.cn/"
private const val CARD_API = "https://portal-service.hzau.edu.cn/v2/personalData/getMyECard"

/**
 * 一卡通服务大厅 ykt.hzau.edu.cn 在校外/aTrust 未连时不可达。
 * 信息门户聚合接口在校外可直连，用同一张 CAS 票据里的 idToken 查余额与卡状态。
 */
internal suspend fun fetchCampusCardInfo(store: CampusAccountStore): CampusCardInfo = withContext(Dispatchers.IO) {
    val ticketUrl = store.casSsoUrl(PORTAL_HOME) ?: error("统一认证未登录或已失效")
    val ticket = Regex("[?&]ticket=([^&#]+)").find(ticketUrl)?.groupValues?.getOrNull(1)
        ?.let { URLDecoder.decode(it, "UTF-8") }
        ?.takeIf { it.isNotBlank() }
        ?: error("未拿到门户票据")
    val payload = ticket.split('.').getOrNull(1) ?: error("门户票据格式异常")
    val decoded = String(Base64.decode(payload, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP))
    val idToken = JSONObject(decoded).optString("idToken")
    if (idToken.isBlank()) error("门户票据缺少身份令牌")
    val conn = (URL(CARD_API).openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        connectTimeout = 8_000
        readTimeout = 8_000
        setRequestProperty("Accept", "application/json")
        setRequestProperty("X-Id-Token", idToken)
        setRequestProperty("X-Device-Info", "PC")
        setRequestProperty("X-Terminal-Info", "PC")
        setRequestProperty("Origin", "https://portal-paas.hzau.edu.cn")
        setRequestProperty("Referer", "https://portal-paas.hzau.edu.cn/")
        setRequestProperty("User-Agent", "Mozilla/5.0")
    }
    try {
        val code = conn.responseCode
        val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader()?.use { it.readText() }.orEmpty()
        if (code !in 200..299) error("接口返回 HTTP $code")
        val root = JSONObject(text)
        if (root.optInt("code", -1) != 0) {
            error(root.optString("message").ifBlank { "校园卡接口暂不可用" })
        }
        val data = root.optJSONObject("data") ?: error("未返回校园卡数据")
        CampusCardInfo(
            balance = data.optString("balance").ifBlank { "0" },
            status = data.optString("cardStatus").ifBlank { "—" },
        )
    } finally {
        conn.disconnect()
    }
}

@Composable
internal fun CampusCardDialog(
    store: CampusAccountStore,
    onDismiss: () -> Unit,
    onOpenWeb: () -> Unit,
) {
    var result by remember { mutableStateOf<Result<CampusCardInfo>?>(null) }
    LaunchedEffect(Unit) {
        result = runCatching { fetchCampusCardInfo(store) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("校园卡") },
        text = {
            when (val r = result) {
                null -> Row(verticalAlignment = Alignment.CenterVertically) {
                    XiaouLoader(size = 20.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("正在查询校园卡余额…")
                }
                else -> if (r.isSuccess) {
                    val info = r.getOrThrow()
                    Column {
                        Text(
                            "¥${formatCardBalance(info.balance)}",
                            fontSize = 30.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text("余额 · 状态 ${info.status}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "数据来自学校信息门户。充值、挂失、消费明细请用支付宝「慧新云校」或华中农大企业微信；也可打开一卡通服务大厅。",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("没查到余额：${r.exceptionOrNull()?.message.orEmpty().ifBlank { "请稍后重试" }}")
                        Text(
                            "可以打开一卡通服务大厅重试；校外打不开时请连校园网或 aTrust，或改用支付宝「慧新云校」。",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onDismiss(); onOpenWeb() }) { Text("打开一卡通大厅") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        },
    )
}

private fun formatCardBalance(raw: String): String {
    val value = raw.trim().ifBlank { "0" }
    if (value.contains('.')) return value
    return "$value.00"
}
