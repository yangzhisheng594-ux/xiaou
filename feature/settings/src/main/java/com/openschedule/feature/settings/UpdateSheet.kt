package com.openschedule.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.openschedule.core.ui.LocalBrandAccent
import java.util.Locale

/**
 * 小U 更新弹层：居中白卡，一屏说完「标签 + 大小 / 发现新版本 / 旧 → 新 / 更新了哪些内容 / 一个主按钮」。
 * 与岱宗盒子一样多线路下载、SHA-256 校验、失败不关弹层可直接重试；视觉走小U 自己的白底墨黑主按钮，
 * 品牌蓝只做版本号和圆点的小面积强调。
 */
@Composable
fun UpdateSheet(
    state: UpdateState,
    currentVersion: String,
    onCheck: () -> Unit,
    onDownload: () -> Unit,
    onInstall: () -> Boolean,
    onCanInstall: () -> Boolean,
    onRequestInstallPermission: () -> Unit,
    onOpenRelease: () -> Unit,
    onDismiss: () -> Unit,
) {
    var pendingInstall by remember { mutableStateOf(false) }
    val info = when (val current = state) {
        is UpdateState.Available -> current.info
        is UpdateState.DownloadFailed -> current.info
        is UpdateState.Downloading -> current.info
        is UpdateState.Ready -> current.info
        else -> null
    }
    val forced = info?.forced == true

    LaunchedEffect(state, pendingInstall, forced) {
        if (!pendingInstall) return@LaunchedEffect
        when (state) {
            is UpdateState.Ready -> {
                pendingInstall = false
                if (onCanInstall()) {
                    if (onInstall()) onDismiss()
                } else {
                    onRequestInstallPermission()
                }
            }
            is UpdateState.DownloadFailed -> pendingInstall = false
            else -> Unit
        }
    }

    Dialog(
        onDismissRequest = { if (!forced) onDismiss() },
        properties = DialogProperties(
            dismissOnBackPress = !forced,
            dismissOnClickOutside = !forced,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(
            modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 24.dp,
                modifier = Modifier.widthIn(max = 400.dp).fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 22.dp, bottom = 14.dp),
                ) {
                    when (state) {
                        UpdateState.Idle -> IdleCard(
                            currentVersion = currentVersion,
                            onCheck = onCheck,
                            onDismiss = onDismiss,
                        )

                        UpdateState.Checking -> CheckingCard(currentVersion)

                        is UpdateState.UpToDate -> UpToDateCard(
                            currentVersion = currentVersion,
                            onCheck = onCheck,
                            onDismiss = onDismiss,
                        )

                        is UpdateState.Available -> UpdateCard(
                            info = state.info,
                            currentVersion = currentVersion,
                            errorMessage = null,
                            busy = false,
                            busyText = null,
                            onPrimary = {
                                pendingInstall = true
                                onDownload()
                            },
                            primaryText = "下载并安装",
                            onOpenRelease = onOpenRelease,
                            onDismiss = onDismiss,
                        )

                        is UpdateState.DownloadFailed -> UpdateCard(
                            info = state.info,
                            currentVersion = currentVersion,
                            errorMessage = state.message,
                            busy = false,
                            busyText = null,
                            onPrimary = {
                                pendingInstall = true
                                onDownload()
                            },
                            primaryText = "重试下载",
                            onOpenRelease = onOpenRelease,
                            onDismiss = onDismiss,
                        )

                        is UpdateState.Downloading -> {
                            val downloading = state.info
                            if (downloading != null) {
                                UpdateCard(
                                    info = downloading,
                                    currentVersion = currentVersion,
                                    errorMessage = null,
                                    busy = true,
                                    busyText = "正在下载 ${(state.progress.coerceIn(0f, 1f) * 100).toInt()}%",
                                    onPrimary = {},
                                    primaryText = "下载并安装",
                                    onOpenRelease = onOpenRelease,
                                    onDismiss = onDismiss,
                                )
                            } else {
                                CheckingCard(currentVersion, title = "正在下载更新", subtitle = "下载完会自动打开安装器，请稍候。")
                            }
                        }

                        is UpdateState.Ready -> UpdateCard(
                            info = state.info,
                            currentVersion = currentVersion,
                            errorMessage = null,
                            busy = pendingInstall,
                            busyText = "正在调起安装器…",
                            onPrimary = { pendingInstall = true },
                            primaryText = "继续安装",
                            onOpenRelease = onOpenRelease,
                            onDismiss = onDismiss,
                        )

                        is UpdateState.Failed -> FailedCard(
                            message = state.message,
                            onCheck = onCheck,
                            onOpenRelease = onOpenRelease,
                            onDismiss = onDismiss,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun UpdateCard(
    info: UpdateInfo,
    currentVersion: String,
    errorMessage: String?,
    busy: Boolean,
    busyText: String?,
    onPrimary: () -> Unit,
    primaryText: String,
    onOpenRelease: () -> Unit,
    onDismiss: () -> Unit,
) {
    val accent = LocalBrandAccent.current
    val lines = remember(info.notes) { parseUpdateNotes(info.notes) }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            shape = CircleShape,
            color = if (info.forced) {
                MaterialTheme.colorScheme.error.copy(alpha = 0.12f)
            } else {
                accent.copy(alpha = 0.12f)
            },
        ) {
            Text(
                text = if (info.forced) "必须更新" else "新版本",
                color = if (info.forced) MaterialTheme.colorScheme.error else accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
        if (info.sizeBytes > 0) {
            Text(
                text = formatUpdateSize(info.sizeBytes),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp,
            )
        }
    }
    Spacer(Modifier.height(14.dp))
    Text(
        text = "发现新版本",
        color = MaterialTheme.colorScheme.onSurface,
        fontSize = 22.sp,
        fontWeight = FontWeight.Bold,
        lineHeight = 28.sp,
    )
    Spacer(Modifier.height(8.dp))
    Row(verticalAlignment = Alignment.Bottom) {
        Text(
            text = "v${currentVersion.removePrefix("v")}",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 15.sp,
            modifier = Modifier.alignByBaseline(),
        )
        Text(
            text = "  →  ",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 15.sp,
            modifier = Modifier.alignByBaseline(),
        )
        Text(
            text = "v${info.version.removePrefix("v")}",
            color = accent,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.alignByBaseline(),
        )
    }
    if (lines.isNotEmpty()) {
        Spacer(Modifier.height(16.dp))
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                Text(
                    text = "更新了哪些内容",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.4.sp,
                )
                Spacer(Modifier.height(10.dp))
                Column(
                    modifier = Modifier
                        .heightIn(max = 244.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(9.dp),
                ) {
                    lines.forEach { line ->
                        Row(verticalAlignment = Alignment.Top) {
                            Box(
                                modifier = Modifier
                                    .padding(top = 8.dp)
                                    .size(5.dp)
                                    .clip(CircleShape)
                                    .background(accent),
                            )
                            Spacer(Modifier.width(9.dp))
                            Text(
                                text = line,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.86f),
                                fontSize = 14.sp,
                                lineHeight = 21.sp,
                            )
                        }
                    }
                }
            }
        }
    }
    if (!errorMessage.isNullOrBlank()) {
        Spacer(Modifier.height(12.dp))
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.error.copy(alpha = 0.10f),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = errorMessage,
                color = MaterialTheme.colorScheme.error,
                fontSize = 13.sp,
                lineHeight = 19.sp,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
            )
        }
    }
    Spacer(Modifier.height(18.dp))
    PrimaryButton(
        text = if (busy) busyText ?: primaryText else primaryText,
        onClick = onPrimary,
        busy = busy,
    )
    if (!info.forced) {
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onOpenRelease) {
                Text("浏览器打开", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
            }
            TextButton(onClick = onDismiss) {
                Text(if (busy) "后台下载" else "稍后提醒", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
            }
        }
    }
}

@Composable
private fun IdleCard(currentVersion: String, onCheck: () -> Unit, onDismiss: () -> Unit) {
    Text(
        text = "软件更新",
        color = MaterialTheme.colorScheme.onSurface,
        fontSize = 22.sp,
        fontWeight = FontWeight.Bold,
    )
    Spacer(Modifier.height(8.dp))
    Text(
        text = "当前版本 v${currentVersion.removePrefix("v")}",
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 14.sp,
    )
    Spacer(Modifier.height(20.dp))
    PrimaryButton(text = "检查更新", onClick = onCheck, busy = false)
    CenterTextActions {
        TextButton(onClick = onDismiss) {
            Text("稍后提醒", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
        }
    }
}

@Composable
private fun CheckingCard(
    currentVersion: String,
    title: String = "软件更新",
    subtitle: String? = null,
) {
    Text(
        text = title,
        color = MaterialTheme.colorScheme.onSurface,
        fontSize = 22.sp,
        fontWeight = FontWeight.Bold,
    )
    Spacer(Modifier.height(8.dp))
    Text(
        text = subtitle ?: "当前版本 v${currentVersion.removePrefix("v")}",
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 14.sp,
    )
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 26.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(20.dp),
            strokeWidth = 2.2.dp,
            color = LocalBrandAccent.current,
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = if (subtitle == null) "正在检查更新…" else "下载中…",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 14.sp,
        )
    }
}

@Composable
private fun UpToDateCard(currentVersion: String, onCheck: () -> Unit, onDismiss: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = Icons.Rounded.CheckCircle,
            contentDescription = null,
            tint = LocalBrandAccent.current,
            modifier = Modifier.size(42.dp),
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = "已是最新版本",
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "当前版本 v${currentVersion.removePrefix("v")}",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 14.sp,
        )
        Spacer(Modifier.height(20.dp))
        PrimaryButton(text = "重新检查", onClick = onCheck, busy = false)
        CenterTextActions {
            TextButton(onClick = onDismiss) {
                Text("关闭", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
            }
        }
    }
}

@Composable
private fun FailedCard(
    message: String,
    onCheck: () -> Unit,
    onOpenRelease: () -> Unit,
    onDismiss: () -> Unit,
) {
    Text(
        text = "检查更新失败",
        color = MaterialTheme.colorScheme.onSurface,
        fontSize = 22.sp,
        fontWeight = FontWeight.Bold,
    )
    Spacer(Modifier.height(12.dp))
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.error.copy(alpha = 0.10f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = message,
            color = MaterialTheme.colorScheme.error,
            fontSize = 13.sp,
            lineHeight = 19.sp,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
        )
    }
    Spacer(Modifier.height(18.dp))
    PrimaryButton(text = "重试", onClick = onCheck, busy = false)
    CenterTextActions {
        TextButton(onClick = onOpenRelease) {
            Text("浏览器打开", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
        }
        TextButton(onClick = onDismiss) {
            Text("稍后提醒", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
        }
    }
}

@Composable
private fun CenterTextActions(content: @Composable () -> Unit) {
    Spacer(Modifier.height(4.dp))
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

@Composable
private fun PrimaryButton(text: String, onClick: () -> Unit, busy: Boolean) {
    Button(
        onClick = onClick,
        enabled = !busy,
        modifier = Modifier.fillMaxWidth().height(52.dp),
        shape = RoundedCornerShape(18.dp),
        contentPadding = PaddingValues(horizontal = 16.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            disabledContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
            disabledContentColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f),
        ),
    ) {
        if (busy) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f),
            )
            Spacer(Modifier.width(8.dp))
        }
        Text(text = text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

internal fun parseUpdateNotes(raw: String): List<String> = raw.lines()
    .map { line ->
        line.trim()
            .trimStart('#')
            .trim()
            .removePrefix("- ")
            .removePrefix("* ")
            .removePrefix("• ")
            .trim()
    }
    .filter { it.isNotBlank() }
    .take(20)

private fun formatUpdateSize(bytes: Long): String = when {
    bytes >= 1024 * 1024 -> String.format(Locale.US, "%.1f MB", bytes / 1024.0 / 1024.0)
    bytes >= 1024 -> "${bytes / 1024} KB"
    else -> "${bytes.coerceAtLeast(1)} B"
}
