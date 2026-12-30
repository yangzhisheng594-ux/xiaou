package com.openschedule.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openschedule.app.games.GameCloud
import com.openschedule.app.games.GamesApi
import com.openschedule.app.games.MinigameManifest
import com.openschedule.app.games.MinigameRules
import com.openschedule.app.games.MinigameStore
import com.openschedule.app.games.sha256Hex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private data class InstalledGame(val manifest: MinigameManifest, val dir: File)

/**
 * 小游戏大厅（玩家作品）：可玩内置模板与已安装作品；联网时可拉线上已上架目录（校验 sha256 后安装）；
 * 「我要投稿」支持选 zip 预检 → 本机试玩 → 填联系方式提交审核。
 */
@Composable
internal fun MinigameHall(onBack: () -> Unit) {
    val context = LocalContext.current
    val store = remember { MinigameStore(context) }
    val scope = rememberCoroutineScope()

    var running by remember { mutableStateOf<InstalledGame?>(null) }
    var installed by remember { mutableStateOf<List<InstalledGame>>(emptyList()) }
    var catalog by remember { mutableStateOf<List<GamesApi.CatalogGame>>(emptyList()) }
    var catalogFailed by remember { mutableStateOf(false) }
    var downloading by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf<Pair<MinigameManifest, ByteArray>?>(null) }
    var submitOpen by remember { mutableStateOf(false) }

    fun reload() {
        installed = store.listInstalled().map { InstalledGame(it, store.dirOf(it.id, it.version)) }
    }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            store.installBuiltin()
            if (GameCloud.enabled) {
                GamesApi.minigameCatalog().onSuccess { list ->
                    catalog = list
                    catalogFailed = false
                }.onFailure { catalogFailed = true }
            }
        }
        reload()
    }

    val zipPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("empty")
                    if (bytes.size > MinigameRules.MAX_ZIP_BYTES) error("zip_too_large")
                    store.installZipBytes(bytes) to bytes
                }
            }
            res.onSuccess { (installedPair, bytes) ->
                val (m, _) = installedPair
                pending = m to bytes
                message = "预检通过：${m.name}（作者 ${m.author} · v${m.version}）已装到本机，可直接试玩"
                reload()
            }.onFailure { e ->
                val raw = e.message.orEmpty()
                message = "预检未通过：" + (if (raw.isBlank() || raw.length > 30) "读取失败" else MinigameRules.humanError(raw))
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
        Text(
            "开放投稿：用豆包写的小游戏也能投 · 人工审核上架 · 标注作者 · 有广告收入后按规则分成",
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp),
        )

        HallSection("可玩的小游戏")
        installed.forEach { game ->
            val tag = if (game.manifest.id == MinigameStore.BUILTIN_ID) " · 官方模板" else ""
            HallRow(
                title = game.manifest.name,
                subtitle = "作者：${game.manifest.author} · v${game.manifest.version}$tag",
                action = "开始",
                onClick = { running = game },
            )
        }
        catalog.filter { c -> installed.none { it.manifest.id == c.id } }.forEach { c ->
            HallRow(
                title = c.name,
                subtitle = buildString {
                    append("作者：${c.author} · ${formatKb(c.sizeBytes)}")
                    if (c.description.isNotBlank()) append(" · ${c.description}")
                },
                action = if (downloading == c.id) "下载中…" else "下载并玩",
                onClick = { runRemote(c) },
            )
        }
        if (catalogFailed && catalog.isEmpty()) {
            HintText("在线小游戏大厅暂时连不上，本机已安装的作品照常可玩")
        } else if (!GameCloud.enabled) {
            HintText("在线大厅上线中：当前可玩内置模板与本地导入的作品")
        }

        HallSection("我要投稿")
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("① 照模板做：仓库 minigames-sdk/template，一个 index.html 就能跑", fontSize = 13.sp)
                Text("② 打成 zip：根目录放 manifest.json + index.html + 素材，整包 ≤5MB、不联网", fontSize = 13.sp)
                Text("③ 在这里选 zip 预检 → 本机试玩 → 提交审核，通过后署名上架", fontSize = 13.sp)
                Text(
                    "收益：上架即署名 + 推荐位；接入广告后按广告净收入 50% 分成、月结（细则见 minigames-sdk/投稿说明.md）",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = { zipPicker.launch(arrayOf("*/*")) }) { Text("选择 zip 预检") }
                    val p = pending
                    if (p != null) {
                        OutlinedButton(onClick = { running = InstalledGame(p.first, store.dirOf(p.first.id, p.first.version)) }) { Text("试玩这个包") }
                    }
                }
                if (message.isNotBlank()) {
                    Text(message, fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                }
                val p = pending
                if (p != null) {
                    if (GameCloud.enabled) {
                        TextButton({ submitOpen = true }) { Text("填写联系方式，提交审核（${p.first.name}）") }
                    } else {
                        HintText("投稿上传服务暂未开通：把 zip 发给小U管理员（微信/QQ 群）人工审核上架，同样署名并参与分成")
                    }
                }
            }
        }
    }

    val p = pending
    if (submitOpen && p != null) {
        SubmitDialog(
            manifest = p.first,
            onDismiss = { submitOpen = false },
            onSubmit = { contact, done ->
                scope.launch {
                    val res = withContext(Dispatchers.IO) { GamesApi.submitMinigame(p.first, contact, p.second) }
                    done(res.isSuccess)
                    submitOpen = false
                    message = if (res.isSuccess) "已提交审核：${p.first.name}，管理员通过后就会出现在小游戏大厅" else "提交失败：${res.exceptionOrNull()?.message ?: "网络问题"}"
                }
            },
        )
    }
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
    Text(text, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun HallRow(title: String, subtitle: String, action: String, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                Text(subtitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
            }
            TextButton(onClick = onClick) { Text(action) }
        }
    }
}

@Composable
private fun SubmitDialog(manifest: MinigameManifest, onDismiss: () -> Unit, onSubmit: (String, (Boolean) -> Unit) -> Unit) {
    var contact by remember { mutableStateOf("") }
    var submitting by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!submitting) onDismiss() },
        title = { Text("投稿：${manifest.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("作者：${manifest.author}（来自 manifest.json） · v${manifest.version}", fontSize = 13.sp)
                OutlinedTextField(
                    value = contact,
                    onValueChange = { contact = it.take(40) },
                    singleLine = true,
                    label = { Text("联系方式（微信 / QQ）") },
                )
                Text(
                    "提交后进入人工审核，通过后上架并在游戏页标注作者；广告分成细则见投稿说明。",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = !submitting && contact.isNotBlank(),
                onClick = {
                    submitting = true
                    onSubmit(contact.trim()) { submitting = false }
                },
            ) { Text(if (submitting) "提交中…" else "提交审核") }
        },
        dismissButton = { TextButton({ if (!submitting) onDismiss() }) { Text("取消") } },
    )
}

private fun formatKb(bytes: Int): String = if (bytes < 1024) "${bytes}B" else "%.1fKB".format(bytes / 1024.0)