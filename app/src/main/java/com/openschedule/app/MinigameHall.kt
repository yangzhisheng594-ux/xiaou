package com.openschedule.app

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openschedule.core.ui.LocalIsDarkTheme
import com.openschedule.app.games.GameCloud
import com.openschedule.app.games.GamesApi
import com.openschedule.app.games.MinigameManifest
import com.openschedule.app.games.MinigameRules
import com.openschedule.app.games.MinigameStore
import com.openschedule.app.games.packSingleHtmlGame
import com.openschedule.app.games.sha256Hex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

private data class InstalledGame(val manifest: MinigameManifest, val dir: File)

private sealed interface PickedGame {
    data class Zip(val manifest: MinigameManifest, val bytes: ByteArray) : PickedGame
    data class Html(val name: String, val bytes: ByteArray) : PickedGame
}

/**
 * 小游戏大厅（玩家作品）：只列玩家已安装作品 / 线上投稿目录，不再摆官方模板。
 * 投稿只有一条路：上传 zip / 单个 HTML → 预检 → 试玩 / 提交审核；规则收进「投稿须知」。
 */
@Composable
internal fun MinigameHall(onBack: () -> Unit) {
    val context = LocalContext.current
    val store = remember { MinigameStore(context) }
    val scope = rememberCoroutineScope()
    val prefs = remember { gamePrefs(context) }
    val dark = LocalIsDarkTheme.current
    val blueText = if (dark) Color(0xFF38BDF8) else SubmissionBlueDeep

    var running by remember { mutableStateOf<InstalledGame?>(null) }
    var installed by remember { mutableStateOf<List<InstalledGame>>(emptyList()) }
    var catalog by remember { mutableStateOf<List<GamesApi.CatalogGame>>(emptyList()) }
    var catalogFailed by remember { mutableStateOf(false) }
    var downloading by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf<Pair<MinigameManifest, ByteArray>?>(null) }
    var submitOpen by remember { mutableStateOf(false) }
    var htmlBusy by remember { mutableStateOf(false) }
    var noticeOpen by remember { mutableStateOf(false) }
    var htmlPick by remember { mutableStateOf<Pair<String, ByteArray>?>(null) }

    suspend fun reload() {
        val list = withContext(Dispatchers.IO) {
            store.listInstalled()
                .filter { it.id != MinigameStore.BUILTIN_ID }
                .map { InstalledGame(it, store.dirOf(it.id, it.version)) }
        }
        installed = list
    }

    LaunchedEffect(Unit) {
        if (GameCloud.enabled) {
            val res = withContext(Dispatchers.IO) { GamesApi.minigameCatalog() }
            res.onSuccess { list ->
                catalog = list
                catalogFailed = false
            }.onFailure { catalogFailed = true }
        }
        reload()
    }

    val zipPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = readUriBytes(context, uri, MinigameRules.MAX_ZIP_BYTES)
                    val isZip = bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4b.toByte()
                    if (isZip) {
                        val (m, _) = store.installZipBytes(bytes)
                        PickedGame.Zip(m, bytes)
                    } else {
                        val head = String(bytes, Charsets.UTF_8).take(2048).lowercase()
                        if (!head.contains("<html") && !head.contains("<!doctype") && !head.contains("<script") && !head.contains("<canvas")) {
                            error("not_html")
                        }
                        PickedGame.Html(queryDisplayName(context, uri).substringBeforeLast('.').trim(), bytes)
                    }
                }
            }
            res.onSuccess { picked ->
                message = ""
                when (picked) {
                    is PickedGame.Zip -> {
                        htmlPick = null
                        pending = picked.manifest to picked.bytes
                        reload()
                    }
                    is PickedGame.Html -> {
                        pending = null
                        htmlPick = picked.name to picked.bytes
                    }
                }
            }.onFailure { e ->
                pending = null
                message = precheckError(e)
            }
        }
    }

    fun runRemote(c: GamesApi.CatalogGame) {
        if (downloading.isNotEmpty()) return
        downloading = c.id
        message = ""
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                GamesApi.downloadMinigame(c.downloadPath).mapCatching { bytes ->
                    if (c.sha256.isNotBlank() && sha256Hex(bytes) != c.sha256) error("文件校验失败（sha256 不匹配）")
                    store.installZipBytes(bytes)
                }
            }
            downloading = ""
            res.onSuccess { (m, dir) ->
                reload()
                running = InstalledGame(m, dir)
            }.onFailure { message = "下载失败：${it.message ?: "网络问题"}" }
        }
    }

    val current = running
    if (current != null) {
        MinigameHostScreen(current.manifest, current.dir, onBack = { running = null })
        return
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp).padding(top = 16.dp, bottom = 130.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CampusTitle("玩家小游戏", onBack)

        val catalogOnly = catalog.filter { c ->
            installed.find { it.manifest.id == c.id }?.manifest?.version != c.version
        }
        if (installed.isNotEmpty() || catalogOnly.isNotEmpty()) {
            HallSection("可玩的小游戏")
            installed.forEach { game ->
                HallRow(
                    title = game.manifest.name,
                    subtitle = "作者：${game.manifest.author} · v${game.manifest.version}",
                    action = "开始",
                    onClick = { running = game },
                )
            }
            catalogOnly.forEach { c ->
                val installedVersion = installed.find { it.manifest.id == c.id }?.manifest?.version
                HallRow(
                    title = c.name,
                    subtitle = buildString {
                        append("作者：${c.author} · ${formatKb(c.sizeBytes)}")
                        if (installedVersion != null) append(" · 已装 v$installedVersion → v${c.version}")
                        if (c.description.isNotBlank()) append(" · ${c.description}")
                    },
                    action = when {
                        downloading == c.id -> "下载中…"
                        installedVersion != null -> "更新并玩"
                        else -> "下载并玩"
                    },
                    enabled = downloading.isEmpty(),
                    onClick = { runRemote(c) },
                )
            }
            if (catalogFailed && catalog.isEmpty() && GameCloud.enabled) {
                HintText("在线小游戏大厅暂时连不上，稍后再试")
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(start = 2.dp, top = 16.dp, end = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "我要投稿",
                modifier = Modifier.weight(1f),
                fontWeight = FontWeight.Bold,
                fontSize = 20.sp,
                color = MaterialTheme.colorScheme.onBackground,
            )
            TextButton(
                onClick = { noticeOpen = true },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                colors = ButtonDefaults.textButtonColors(contentColor = blueText),
            ) { Text("投稿须知", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
        }

        val p = pending
        if (p == null) {
            UploadGameCard(onUpload = { zipPicker.launch(arrayOf("*/*")) })
        } else {
            PendingGameCard(
                manifest = p.first,
                onTry = { running = InstalledGame(p.first, store.dirOf(p.first.id, p.first.version)) },
                onChange = { pending = null; message = "" },
                onSubmit = {
                    if (GameCloud.enabled) {
                        submitOpen = true
                    } else {
                        message = "在线投稿暂未开通，先把文件发给小U管理员"
                    }
                },
            )
        }
        if (message.isNotBlank()) {
            val failed = message.startsWith("上传失败") || message.startsWith("提交失败") || message.startsWith("在线投稿暂未开通")
            Text(
                message,
                fontSize = 15.sp,
                color = if (failed) MaterialTheme.colorScheme.error else blueText,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }

    val p = pending
    if (submitOpen && p != null) {
        SubmitDialog(
            manifest = p.first,
            initialContact = prefs.getString("minigame_contact", "").orEmpty(),
            onDismiss = { submitOpen = false },
            onSubmit = { contact, done ->
                prefs.edit().putString("minigame_contact", contact).apply()
                scope.launch {
                    val res = withContext(Dispatchers.IO) { GamesApi.submitMinigame(p.first, contact, p.second) }
                    done(res.isSuccess)
                    submitOpen = false
                    if (res.isSuccess) {
                        pending = null
                        message = "已提交审核，通过后就上架"
                    } else {
                        message = "提交失败：${res.exceptionOrNull()?.message ?: "网络问题"}"
                    }
                }
            },
        )
    }

    val draft = htmlPick
    if (draft != null) {
        HtmlInfoDialog(
            defaultName = draft.first.ifBlank { "我的小游戏" },
            busy = htmlBusy,
            onDismiss = { if (!htmlBusy) htmlPick = null },
            onConfirm = { name, author ->
                if (htmlBusy) return@HtmlInfoDialog
                htmlBusy = true
                scope.launch {
                    try {
                        val res = withContext(Dispatchers.IO) {
                            runCatching {
                                val (m, zipBytes) = packSingleHtmlGame(draft.second, name, author)
                                MinigameRules.validateManifest(m)?.let { error(it) }
                                store.installZipBytes(zipBytes)
                                m to zipBytes
                            }
                        }
                        htmlPick = null
                        res.onSuccess { (m, zipBytes) ->
                            pending = m to zipBytes
                            message = ""
                            reload()
                        }.onFailure { e ->
                            message = precheckError(e)
                        }
                    } finally {
                        htmlBusy = false
                    }
                }
            },
        )
    }

    if (noticeOpen) {
        SubmissionNoticeDialog(onDismiss = { noticeOpen = false })
    }
}

private fun readUriBytes(context: Context, uri: Uri, maxBytes: Int): ByteArray {
    val input = context.contentResolver.openInputStream(uri) ?: error("empty")
    input.use { stream ->
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = stream.read(buf)
            if (n < 0) break
            if (n == 0) continue
            out.write(buf, 0, n)
            if (out.size() > maxBytes) error("zip_too_large")
        }
        return out.toByteArray()
    }
}

private fun queryDisplayName(context: Context, uri: Uri): String =
    runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0).orEmpty() else ""
        }.orEmpty()
    }.getOrDefault("")

private fun precheckError(e: Throwable): String {
    val raw = e.message.orEmpty()
    return "上传失败：" + if (raw.isBlank() || raw.length > 30) "文件读取失败" else MinigameRules.humanError(raw)
}

private val SubmissionBlue = Color(0xFF0EA5E9)
private val SubmissionBlueDeep = Color(0xFF0284C7)

@Composable
private fun UploadGameCard(onUpload: () -> Unit) {
    val dark = LocalIsDarkTheme.current
    val shape = RoundedCornerShape(22.dp)
    Box(
        Modifier.fillMaxWidth()
            .shadow(
                4.dp, shape, clip = false,
                ambientColor = Color.Black.copy(alpha = if (dark) 0.20f else 0.06f),
                spotColor = Color.Black.copy(alpha = if (dark) 0.24f else 0.10f),
            )
            .clip(shape)
            .background(Brush.linearGradient(listOf(gameCardTop(SubmissionBlue, dark), SubmissionBlue, gameCardBottom(SubmissionBlue, dark)))),
    ) {
        Icon(
            Icons.Rounded.Extension,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.14f),
            modifier = Modifier.align(Alignment.BottomEnd).offset(x = 16.dp, y = 14.dp).size(98.dp),
        )
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("做好的小游戏，传上来", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Text("审核通过后署名上架", fontSize = 16.sp, color = Color.White.copy(alpha = 0.9f))
            Spacer(Modifier.height(6.dp))
            Button(
                onClick = onUpload,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF0369A1)),
                elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
            ) { Text("上传小游戏", fontSize = 17.sp, fontWeight = FontWeight.SemiBold) }
        }
    }
}

@Composable
private fun PendingGameCard(
    manifest: MinigameManifest,
    onTry: () -> Unit,
    onSubmit: () -> Unit,
    onChange: () -> Unit,
) {
    val dark = LocalIsDarkTheme.current
    val shape = RoundedCornerShape(22.dp)
    Box(
        Modifier.fillMaxWidth()
            .shadow(
                4.dp, shape, clip = false,
                ambientColor = Color.Black.copy(alpha = if (dark) 0.20f else 0.06f),
                spotColor = Color.Black.copy(alpha = if (dark) 0.24f else 0.10f),
            )
            .clip(shape)
            .background(Brush.linearGradient(listOf(gameCardTop(SubmissionBlue, dark), SubmissionBlue, gameCardBottom(SubmissionBlue, dark)))),
    ) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        manifest.name,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "${manifest.author} · v${manifest.version}",
                        fontSize = 15.sp,
                        color = Color.White.copy(alpha = 0.9f),
                    )
                }
                TextButton(
                    onClick = onChange,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = Color.White),
                ) { Text("换一个", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onTry,
                    modifier = Modifier.weight(1f).height(50.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.White.copy(alpha = 0.22f),
                        contentColor = Color.White,
                    ),
                    elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
                ) { Text("试玩", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
                Button(
                    onClick = onSubmit,
                    modifier = Modifier.weight(1f).height(50.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF0369A1)),
                    elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
                ) { Text("提交审核", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
            }
        }
    }
}

@Composable
private fun HtmlInfoDialog(defaultName: String, busy: Boolean, onDismiss: () -> Unit, onConfirm: (String, String) -> Unit) {
    var name by remember { mutableStateOf(defaultName.take(16)) }
    var author by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("确认游戏信息", fontSize = 20.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(16) },
                    singleLine = true,
                    label = { Text("游戏名", fontSize = 15.sp) },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = author,
                    onValueChange = { author = it.take(16) },
                    singleLine = true,
                    label = { Text("作者署名", fontSize = 15.sp) },
                    placeholder = { Text("匿名玩家", fontSize = 16.sp) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                enabled = !busy && name.trim().isNotBlank(),
                onClick = { onConfirm(name.trim(), author.trim()) },
                colors = ButtonDefaults.buttonColors(containerColor = SubmissionBlue, contentColor = Color.White),
            ) { Text(if (busy) "处理中…" else "下一步", fontSize = 16.sp) }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !busy,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
            ) { Text("取消", fontSize = 16.sp) }
        },
    )
}

@Composable
private fun SubmissionNoticeDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("投稿须知", fontSize = 20.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("能投什么", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text("能离线玩的 H5 小游戏，zip 或单个 HTML 都行。", fontSize = 15.sp)
                Text("要求", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text("竖屏能玩 · 不联网 · 不收集信息 · 文件不超过 5MB", fontSize = 15.sp)
                Text("审核与收益", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text("人工审核通过后署名上架；接入广告后按广告净收入的 50% 分成、月结（草案）。", fontSize = 15.sp)
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = SubmissionBlue, contentColor = Color.White),
            ) { Text("知道了", fontSize = 16.sp) }
        },
    )
}

@Composable
private fun HallSection(text: String) {
    Text(
        text,
        fontSize = 18.sp,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onBackground,
        modifier = Modifier.padding(start = 2.dp, top = 4.dp),
    )
}

@Composable
private fun HintText(text: String) {
    Text(text, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun HallRow(title: String, subtitle: String, action: String, enabled: Boolean = true, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                Text(subtitle, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
            }
            val blueText = if (LocalIsDarkTheme.current) Color(0xFF38BDF8) else SubmissionBlueDeep
            TextButton(
                onClick = onClick,
                enabled = enabled,
                colors = ButtonDefaults.textButtonColors(contentColor = blueText),
            ) { Text(action, fontSize = 16.sp) }
        }
    }
}

@Composable
private fun SubmitDialog(
    manifest: MinigameManifest,
    initialContact: String,
    onDismiss: () -> Unit,
    onSubmit: (String, (Boolean) -> Unit) -> Unit,
) {
    var contact by remember { mutableStateOf(initialContact) }
    var submitting by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!submitting) onDismiss() },
        title = { Text("提交《${manifest.name}》", fontSize = 19.sp, fontWeight = FontWeight.Bold) },
        text = {
            OutlinedTextField(
                value = contact,
                onValueChange = { contact = it.take(40) },
                singleLine = true,
                label = { Text("联系方式", fontSize = 15.sp) },
                placeholder = { Text("微信 / QQ", fontSize = 16.sp) },
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            Button(
                enabled = !submitting && contact.isNotBlank(),
                onClick = {
                    submitting = true
                    onSubmit(contact.trim()) { submitting = false }
                },
                colors = ButtonDefaults.buttonColors(containerColor = SubmissionBlue, contentColor = Color.White),
            ) { Text(if (submitting) "提交中…" else "提交", fontSize = 16.sp) }
        },
        dismissButton = {
            TextButton(
                onClick = { if (!submitting) onDismiss() },
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
            ) { Text("取消", fontSize = 16.sp) }
        },
    )
}

private fun formatKb(bytes: Int): String = if (bytes < 1024) "${bytes}B" else "%.1fKB".format(bytes / 1024.0)
