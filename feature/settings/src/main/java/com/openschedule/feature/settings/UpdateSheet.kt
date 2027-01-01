package com.openschedule.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.openschedule.core.ui.LocalBrandAccent
import java.util.Locale

/**
 * 小U 更新面板：对齐岱宗盒子 AutoUpdateDialog / ElementSheet 的排版和字号。
 * 底部浮层卡片（38dp 上圆角 + 拖拽条）；标题 20sp 居中，正文 14sp / 行高 22sp，说明 12sp；
 * 版本号只进标题和一行说明里，不再横排拆成几段导致换行变竖条。
 * 下载线路、SHA-256 校验、失败重试逻辑保持不变。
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
        ),
    ) {
        BoxWithConstraints(
            modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 8.dp),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Surface(
                shape = RoundedCornerShape(
                    topStart = 38.dp,
                    topEnd = 38.dp,
                    bottomStart = 24.dp,
                    bottomEnd = 24.dp,
                ),
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 24.dp,
                modifier = Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
                    .heightIn(max = maxHeight * 0.9f),
            ) {
                Column(Modifier.fillMaxWidth()) {
                    SheetHandle()
                    SheetTitle(stateTitle(state, info, currentVersion))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 20.dp),
                    ) {
                        when (state) {
                            UpdateState.Idle -> IdleBody(
                                currentVersion = currentVersion,
                                onCheck = onCheck,
                                onDismiss = onDismiss,
                            )

                            UpdateState.Checking -> CheckingBody(currentVersion)

                            is UpdateState.UpToDate -> UpToDateBody(
                                currentVersion = currentVersion,
                                onCheck = onCheck,
                                onDismiss = onDismiss,
                            )

                            is UpdateState.Available -> UpdateBody(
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
                                showDownloadIcon = true,
                                onOpenRelease = onOpenRelease,
                                onDismiss = onDismiss,
                            )

                            is UpdateState.DownloadFailed -> UpdateBody(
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
                                showDownloadIcon = true,
                                onOpenRelease = onOpenRelease,
                                onDismiss = onDismiss,
                            )

                            is UpdateState.Downloading -> {
                                val downloading = state.info
                                if (downloading != null) {
                                    UpdateBody(
                                        info = downloading,
                                        currentVersion = currentVersion,
                                        errorMessage = null,
                                        busy = true,
                                        busyText = "正在下载 ${(state.progress.coerceIn(0f, 1f) * 100).toInt()}%",
                                        onPrimary = {},
                                        primaryText = "下载并安装",
                                        showDownloadIcon = false,
                                        onOpenRelease = onOpenRelease,
                                        onDismiss = onDismiss,
                                    )
                                } else {
                                    CheckingBody(currentVersion, subtitle = "下载完会自动打开安装器，请稍候。")
                                }
                            }

                            is UpdateState.Ready -> UpdateBody(
                                info = state.info,
                                currentVersion = currentVersion,
                                errorMessage = null,
                                busy = pendingInstall,
                                busyText = "正在调起安装器…",
                                onPrimary = { pendingInstall = true },
                                primaryText = "继续安装",
                                showDownloadIcon = false,
                                onOpenRelease = onOpenRelease,
                                onDismiss = onDismiss,
                            )

                            is UpdateState.Failed -> FailedBody(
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
}

private fun stateTitle(state: UpdateState, info: UpdateInfo?, currentVersion: String): String = when (state) {
    UpdateState.Idle -> "软件更新"
    UpdateState.Checking -> "软件更新"
    is UpdateState.UpToDate -> "已是最新版本"
    is UpdateState.Available,
    is UpdateState.DownloadFailed,
    is UpdateState.Downloading,
    is UpdateState.Ready -> {
        val version = versionLabel(info?.version ?: currentVersion)
        if (info?.forced == true) "必须更新 $version" else "发现新版本 $version"
    }
    is UpdateState.Failed -> "检查更新失败"
}

private fun versionLabel(raw: String): String = "v${raw.removePrefix("v")}"

@Composable
private fun SheetHandle() {
    Box(
        modifier = Modifier.fillMaxWidth().height(22.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .width(34.dp)
                .height(4.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.32f)),
        )
    }
}

@Composable
private fun SheetTitle(title: String) {
    Text(
        text = title,
        modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 2.dp, bottom = 6.dp),
        color = MaterialTheme.colorScheme.onSurface,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        fontWeight = FontWeight.Medium,
        textAlign = TextAlign.Center,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

/** 标题下方一行说清版本和大小；单行显示，放不下就省略，不再拆成竖排版本号。 */
@Composable
private fun SheetMeta(text: String) {
    Text(
        text = text,
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 12.sp,
        lineHeight = 18.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
    Spacer(Modifier.height(14.dp))
}

@Composable
private fun UpdateBody(
    info: UpdateInfo,
    currentVersion: String,
    errorMessage: String?,
    busy: Boolean,
    busyText: String?,
    onPrimary: () -> Unit,
    primaryText: String,
    showDownloadIcon: Boolean,
    onOpenRelease: () -> Unit,
    onDismiss: () -> Unit,
) {
    val lines = remember(info.notes) { parseUpdateNotes(info.notes) }
    val meta = buildList {
        add("当前 ${versionLabel(currentVersion)}")
        if (info.sizeBytes > 0) add("安装包 ${formatUpdateSize(info.sizeBytes)}")
    }.joinToString(" · ")
    SheetMeta(meta)
    if (lines.isNotEmpty()) {
        Column(Modifier.fillMaxWidth()) {
            lines.forEach { line -> ChangelogLine(line) }
        }
        Spacer(Modifier.height(18.dp))
    }
    if (!errorMessage.isNullOrBlank()) {
        Text(
            text = errorMessage,
            modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
            color = MaterialTheme.colorScheme.error,
            fontSize = 13.sp,
            lineHeight = 19.sp,
        )
    }
    PrimaryPillButton(
        text = if (busy) busyText ?: primaryText else primaryText,
        onClick = onPrimary,
        busy = busy,
        showDownloadIcon = showDownloadIcon && !busy,
    )
    if (!info.forced) {
        Spacer(Modifier.height(8.dp))
        SecondaryPillButton(
            text = if (busy) "后台下载" else "稍后提醒",
            onClick = onDismiss,
        )
        Spacer(Modifier.height(4.dp))
        CenterLink(text = "浏览器打开", onClick = onOpenRelease)
    }
}

/** 改动条目：32dp 淡色圆角图标底 + 14sp 正文，行高 22sp，对齐岱宗盒子 ChangelogLine。 */
@Composable
private fun ChangelogLine(text: String) {
    val accent = LocalBrandAccent.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(accent.copy(alpha = 0.11f), accent.copy(alpha = 0.24f)),
                    ),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(17.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(
            text = text,
            modifier = Modifier.weight(1f).padding(top = 5.dp),
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 14.sp,
            lineHeight = 22.sp,
        )
    }
}

@Composable
private fun IdleBody(currentVersion: String, onCheck: () -> Unit, onDismiss: () -> Unit) {
    SheetMeta("当前 ${versionLabel(currentVersion)}")
    PrimaryPillButton(text = "检查更新", onClick = onCheck, busy = false, showDownloadIcon = false)
    Spacer(Modifier.height(4.dp))
    CenterLink(text = "稍后提醒", onClick = onDismiss)
}

@Composable
private fun CheckingBody(currentVersion: String, subtitle: String? = null) {
    SheetMeta(subtitle ?: "当前 ${versionLabel(currentVersion)}")
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(18.dp),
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
private fun UpToDateBody(currentVersion: String, onCheck: () -> Unit, onDismiss: () -> Unit) {
    SheetMeta("当前 ${versionLabel(currentVersion)}")
    Box(
        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(15.dp))
                .background(
                    Brush.verticalGradient(
                        listOf(
                            LocalBrandAccent.current.copy(alpha = 0.10f),
                            LocalBrandAccent.current.copy(alpha = 0.22f),
                        ),
                    ),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = null,
                tint = LocalBrandAccent.current,
                modifier = Modifier.size(24.dp),
            )
        }
    }
    Spacer(Modifier.height(12.dp))
    PrimaryPillButton(text = "重新检查", onClick = onCheck, busy = false, showDownloadIcon = false)
    Spacer(Modifier.height(4.dp))
    CenterLink(text = "关闭", onClick = onDismiss)
}

@Composable
private fun FailedBody(
    message: String,
    onCheck: () -> Unit,
    onOpenRelease: () -> Unit,
    onDismiss: () -> Unit,
) {
    Text(
        text = message,
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 14.dp),
        color = MaterialTheme.colorScheme.error,
        fontSize = 13.sp,
        lineHeight = 19.sp,
    )
    PrimaryPillButton(text = "重试", onClick = onCheck, busy = false, showDownloadIcon = false)
    Spacer(Modifier.height(8.dp))
    SecondaryPillButton(text = "稍后提醒", onClick = onDismiss)
    Spacer(Modifier.height(4.dp))
    CenterLink(text = "浏览器打开", onClick = onOpenRelease)
}

@Composable
private fun CenterLink(text: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(
            onClick = onClick,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
        ) {
            Text(
                text = text,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun PrimaryPillButton(
    text: String,
    onClick: () -> Unit,
    busy: Boolean,
    showDownloadIcon: Boolean,
) {
    Button(
        onClick = onClick,
        enabled = !busy,
        modifier = Modifier.fillMaxWidth().height(52.dp),
        shape = CircleShape,
        contentPadding = PaddingValues(horizontal = 20.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            disabledContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.42f),
            disabledContentColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.88f),
        ),
    ) {
        if (busy) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.88f),
            )
            Spacer(Modifier.width(8.dp))
        } else if (showDownloadIcon) {
            Icon(
                imageVector = Icons.Rounded.Download,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = text,
            fontSize = 16.sp,
            lineHeight = 22.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SecondaryPillButton(text: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().height(52.dp),
        shape = CircleShape,
        contentPadding = PaddingValues(horizontal = 20.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Text(
            text = text,
            fontSize = 16.sp,
            lineHeight = 22.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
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
