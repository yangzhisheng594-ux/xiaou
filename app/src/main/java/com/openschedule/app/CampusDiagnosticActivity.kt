package com.openschedule.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openschedule.core.ui.XiaouLoader
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.openschedule.core.model.ThemeMode
import com.openschedule.core.ui.OpenScheduleTheme
import java.util.concurrent.atomic.AtomicReference

/** App 内校园网络诊断页：一键实测全部服务，展示分项结果、耗时、错误码、脱敏日志，可复制报告。 */
class CampusDiagnosticActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val graph = (application as OpenScheduleApp).graph
        val initial = graph.settingsStore.settings.value
        val darkNow = when (initial.themeMode) {
            ThemeMode.SYSTEM -> resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            ThemeMode.LIGHT -> false
            ThemeMode.DARK -> true
        }
        window.setBackgroundDrawable(ColorDrawable(if (darkNow) 0xFF000000.toInt() else 0xFFF7F7F7.toInt()))

        setContent {
            val settings by graph.settingsStore.settings.collectAsStateWithLifecycle()
            val dark = when (settings.themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            OpenScheduleTheme(
                themeMode = settings.themeMode,
                accentLightHex = settings.customAccentLight,
                accentDarkHex = settings.customAccentDark,
                reducedEffects = settings.reducedEffects,
                flatSurface = settings.flatSurface,
            ) {
                val repository = remember {
                    CampusDiagnosticRepository(
                        applicationContext,
                        tgcProvider = { graph.campusAccountStore.current.casTgc },
                    )
                }
                LaunchedEffect(Unit) { repository.runCheck() }
                CampusDiagnosticScreen(
                    repository = repository,
                    onBack = { finish() },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CampusDiagnosticScreen(
    repository: CampusDiagnosticRepository,
    onBack: () -> Unit,
) {
    val state by repository.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val reportRef = remember { AtomicReference("") }
    reportRef.set(
        buildDiagnosticReport(
            state.results,
            generatedAt = if (state.finishedAt > 0L) state.finishedAt else System.currentTimeMillis(),
        ),
    )

    Scaffold(
        topBar = {
            TopAppBar(
                modifier = Modifier.statusBarsPadding(),
                title = { Text("校园网络诊断", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Rounded.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            text = if (state.checking) "正在逐项检测…" else summarizeCampusDiagnosis(state.results),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (state.finishedAt > 0L) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "检测完成于 ${formatDiagnosticTime(state.finishedAt)}",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = { repository.runCheck() },
                                enabled = !state.checking,
                                shape = CircleShape,
                            ) {
                                if (state.checking) {
                                    XiaouLoader(
                                        size = 16.dp,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                    )
                                    Spacer(Modifier.width(8.dp))
                                } else {
                                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                }
                                Text(if (state.checking) "检测中" else "一键检测", fontSize = 14.sp)
                            }
                            TextButton(
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("校园网络诊断报告", reportRef.get()))
                                },
                                enabled = state.results.isNotEmpty(),
                                shape = CircleShape,
                                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.primary),
                            ) {
                                Text("复制诊断报告", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            }
            items(state.results, key = { it.service.id }) { r ->
                DiagnosticServiceCard(r)
            }
            if (state.results.isEmpty() && state.checking) {
                item {
                    Row(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalArrangement = Arrangement.Center) {
                        XiaouLoader(size = 20.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("正在检测 DNS / HTTPS / CAS…", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagnosticServiceCard(r: CampusServiceResult) {
    val stateColor = when {
        r.usable -> 0xFF2E7D32.toInt()
        r.businessAvailable == null && r.dnsOk && r.httpsOk -> 0xFFF9A825.toInt()
        else -> 0xFFC62828.toInt()
    }
    val stateText = when {
        r.usable -> "可用"
        r.businessAvailable == null && r.dnsOk && r.httpsOk -> "需 CAS 登录"
        else -> "不可用"
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = r.service.name,
                    modifier = Modifier.weight(1f),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stateText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = androidx.compose.ui.graphics.Color(stateColor),
                )
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = "${sanitizeDiagnosticUrl(r.service.url)} · ${r.service.requirement.label}",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "DNS ${if (r.dnsOk) "OK(${r.resolvedAddresses} 地址/${r.dnsMs}ms)" else "失败"} · HTTPS ${if (r.httpsOk) "连通" else "不可达"} · HTTP ${r.httpStatus ?: "无"}",
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "CAS：${r.casState.label} · 业务页：${
                    when (r.businessAvailable) { true -> "可达"; false -> "不可达"; null -> "需登录后验证" }
                } · 耗时 ${r.elapsedMs}ms · 错误码 ${r.errorCode}",
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "最近一次成功：${formatDiagnosticTime(r.lastSuccessAt)}",
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            r.failureReason?.let { reason ->
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "原因：$reason",
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = androidx.compose.ui.graphics.Color(0xFFB26A00.toInt()),
                )
            }
        }
    }
}

/** 供 AppShell / CampusNetDialog 打开诊断页（ctx 可为任意 Context，需 Activity 栈时请传 Activity 上下文）。 */
internal fun Context.openCampusDiagnostics() {
    startActivity(android.content.Intent(this, CampusDiagnosticActivity::class.java))
}
