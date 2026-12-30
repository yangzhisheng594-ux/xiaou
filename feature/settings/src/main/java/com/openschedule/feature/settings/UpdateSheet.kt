package com.openschedule.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import java.util.Locale

/**
 * 小U 更新弹层：标题、版本说明、一个主按钮「下载并安装」，下载完直接拉起系统安装器。
 * 结构对齐岱宗盒子的 AutoUpdateDialog：多线路下载 + SHA-256 校验 + 失败不关弹层可直接重试。
 */
@OptIn(ExperimentalMaterial3Api::class)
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
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var pendingInstall by remember { mutableStateOf(false) }

    LaunchedEffect(state, pendingInstall) {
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

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (state) {
                UpdateState.Idle -> {
                    SheetTitle("软件更新")
                    BodyText("检查有没有新版本。")
                    PrimaryButton("检查更新", onClick = onCheck)
                }

                UpdateState.Checking -> {
                    SheetTitle("软件更新")
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("正在检查更新…", style = MaterialTheme.typography.bodyLarge)
                    }
                }

                is UpdateState.UpToDate -> {
                    SheetTitle("已是最新版本")
                    BodyText("当前版本 v$currentVersion")
                    TextButton(onClick = onCheck, modifier = Modifier.fillMaxWidth()) {
                        Text("重新检查", style = MaterialTheme.typography.bodyLarge)
                    }
                }

                is UpdateState.Available -> {
                    UpdateContent(
                        info = state.info,
                        currentVersion = currentVersion,
                        errorMessage = null,
                        onDownload = {
                            pendingInstall = true
                            onDownload()
                        },
                        onOpenRelease = onOpenRelease,
                    )
                }

                is UpdateState.DownloadFailed -> {
                    UpdateContent(
                        info = state.info,
                        currentVersion = currentVersion,
                        errorMessage = state.message,
                        onDownload = {
                            pendingInstall = true
                            onDownload()
                        },
                        onOpenRelease = onOpenRelease,
                    )
                }

                is UpdateState.Downloading -> {
                    SheetTitle("正在下载更新")
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center,
                    ) {
                        CircularProgressIndicator(
                            progress = { state.progress.coerceIn(0f, 1f) },
                            modifier = Modifier.size(28.dp),
                            strokeWidth = 3.dp,
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            "${(state.progress.coerceIn(0f, 1f) * 100).toInt()}%",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    BodyText("下载完会自动打开安装器，请稍候。")
                }

                is UpdateState.Ready -> {
                    SheetTitle("更新包已就绪")
                    BodyText("v${state.info.version} 已下载并通过校验。")
                    PrimaryButton(
                        text = "继续安装",
                        onClick = {
                            if (onCanInstall()) {
                                if (onInstall()) onDismiss()
                            } else {
                                onRequestInstallPermission()
                            }
                        },
                    )
                }

                is UpdateState.Failed -> {
                    SheetTitle("检查更新失败")
                    BodyText(state.message)
                    PrimaryButton("重试", onClick = onCheck)
                    TextButton(onClick = onOpenRelease, modifier = Modifier.fillMaxWidth()) {
                        Text("在浏览器打开", style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
            if (state !is UpdateState.Checking) {
                TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) {
                    Text("稍后提醒", style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

@Composable
private fun UpdateContent(
    info: UpdateInfo,
    currentVersion: String,
    errorMessage: String?,
    onDownload: () -> Unit,
    onOpenRelease: () -> Unit,
) {
    SheetTitle("发现新版本 ${info.version}")
    BodyText(
        "当前 v$currentVersion · 安装包 ${formatUpdateSize(info.sizeBytes)}",
        muted = true,
    )
    val lines = info.notes.lines()
        .map { it.trim().trimStart('-', '•', '*').trim() }
        .filter { it.isNotBlank() }
    if (lines.isNotEmpty()) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                lines.forEach { line ->
                    Row(verticalAlignment = Alignment.Top) {
                        Text(
                            "·",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = line,
                            style = MaterialTheme.typography.bodyLarge,
                            lineHeight = 24.sp,
                        )
                    }
                }
            }
        }
    }
    if (errorMessage != null) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.errorContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = errorMessage,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            )
        }
    }
    Spacer(Modifier.height(4.dp))
    PrimaryButton(
        text = if (errorMessage == null) "下载并安装" else "重试下载",
        onClick = onDownload,
        leadingDownloadIcon = true,
    )
    TextButton(onClick = onOpenRelease, modifier = Modifier.fillMaxWidth()) {
        Text("在浏览器打开", style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun SheetTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Bold,
    )
}

@Composable
private fun BodyText(text: String, muted: Boolean = false) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyLarge,
        lineHeight = 24.sp,
        color = if (muted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
    )
}

@Composable
private fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    leadingDownloadIcon: Boolean = false,
) {
    Button(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp),
        shape = RoundedCornerShape(16.dp),
    ) {
        if (leadingDownloadIcon) {
            Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    }
}

private fun formatUpdateSize(bytes: Long): String = when {
    bytes <= 0 -> "大小未知"
    bytes >= 1024 * 1024 -> String.format(Locale.US, "%.1f MB", bytes / 1024.0 / 1024.0)
    else -> "${bytes / 1024} KB"
}
