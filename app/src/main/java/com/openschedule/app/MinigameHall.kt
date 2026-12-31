package com.openschedule.app

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openschedule.app.games.GameCloud
import com.openschedule.app.games.GamesApi
import com.openschedule.app.games.MinigameManifest
import com.openschedule.app.games.MinigameRules
import com.openschedule.app.games.MinigameStore
import com.openschedule.app.games.packSingleHtmlGame
import com.openschedule.app.games.sha256Hex
import com.openschedule.core.ui.LocalIsDarkTheme
import com.openschedule.core.ui.MorphingLoader
import com.openschedule.core.ui.MorphingLoading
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

private val MallGameColors = listOf(
    Color(0xFF1E8FD8),
    Color(0xFF7C3AED),
    Color(0xFFEA580C),
    Color(0xFF0F766E),
    Color(0xFFDB2777),
    Color(0xFF16A34A),
    Color(0xFFB91C1C),
    Color(0xFF4F46E5),
    Color(0xFFD97706),
)
private val CreatorColor = Color(0xFF7C3AED)

private data class MallGridEntry(
    val key: String,
    val title: String,
    val subtitle: String,
    val action: String,
    val icon: ImageVector,
    val color: Color,
    val loading: Boolean,
    val onClick: () -> Unit,
)

/**
 * 小游戏商城：官方模板 + 已安装作品 + 线上审核上架作品。
 * 卡片沿用小游戏大厅的彩色渐变材质与按压缩放；作者作品从「作者作品入驻」进入。
 */
@Composable
internal fun MinigameHall(onBack: () -> Unit, onOpenOfficial: (String) -> Unit = {}) {
    val context = LocalContext.current
    val store = remember { MinigameStore(context) }
    val scope = rememberCoroutineScope()
    val prefs = remember { gamePrefs(context) }
    val dark = LocalIsDarkTheme.current
    val pageBg = MaterialTheme.colorScheme.background
    val cardBg = if (dark) Color(0xFF1B1F26) else Color.White
    val primary = if (dark) Color.White else Color(0xFF17181B)
    val onPrimary = if (dark) Color(0xFF17181B) else Color.White
    val secondary = if (dark) Color(0xFF9A9AA0) else Color(0xFF6B7280)
    val link = if (dark) Color(0xFF0A84FF) else Color(0xFF007AFF)

    var running by remember { mutableStateOf<InstalledGame?>(null) }
    var installed by remember { mutableStateOf<List<InstalledGame>>(emptyList()) }
    var catalog by remember { mutableStateOf<List<GamesApi.CatalogGame>>(emptyList()) }
    var catalogFailed by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var downloading by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf<Pair<MinigameManifest, ByteArray>?>(null) }
    var submitOpen by remember { mutableStateOf(false) }
    var htmlBusy by remember { mutableStateOf(false) }
    var noticeOpen by remember { mutableStateOf(false) }
    var htmlPick by remember { mutableStateOf<Pair<String, ByteArray>?>(null) }
    var authorMode by remember { mutableStateOf(false) }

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
        loading = false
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

    Box(Modifier.fillMaxSize().background(pageBg)) {
        val current = running
        when {
            current != null -> MinigameHostScreen(current.manifest, current.dir, onBack = { running = null })

            authorMode -> {
                BackHandler { authorMode = false }
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp).padding(top = 16.dp, bottom = 130.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CampusTitle("作者作品入驻", back = { authorMode = false }, trailing = {
                        TextButton(
                            onClick = { noticeOpen = true },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        ) { Text("入驻须知", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = link) }
                    })

                    val p = pending
                    if (p == null) {
                        MallCard(cardBg) {
                            Column(
                                Modifier.fillMaxWidth().padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        Modifier.size(44.dp).clip(RoundedCornerShape(14.dp))
                                            .background(Brush.linearGradient(listOf(Color(0xFF8B5CF6), Color(0xFF6D28D9)))),
                                        contentAlignment = Alignment.Center,
                                    ) { Icon(Icons.Rounded.Add, null, Modifier.size(24.dp), tint = Color.White) }
                                    Spacer(Modifier.size(12.dp))
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text("上传作品", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
                                        Text("zip 或单个 HTML · 不超过 5MB", fontSize = 13.sp, color = secondary)
                                    }
                                }
                                Spacer(Modifier.height(4.dp))
                                PrimaryPillButton("选择文件", CreatorColor, Color.White) {
                                    zipPicker.launch(arrayOf("*/*"))
                                }
                            }
                        }
                    } else {
                        PendingGameCard(
                            manifest = p.first,
                            cardBg = cardBg,
                            secondary = secondary,
                            onTry = { running = InstalledGame(p.first, store.dirOf(p.first.id, p.first.version)) },
                            onChange = { pending = null; message = "" },
                            onSubmit = {
                                if (GameCloud.enabled) {
                                    submitOpen = true
                                } else {
                                    message = "在线入驻暂未开通，作品已保存在本机并可试玩"
                                }
                            },
                        )
                    }
                    if (message.isNotBlank()) {
                        val failed = message.startsWith("上传失败") || message.startsWith("提交失败") || message.startsWith("在线入驻暂未开通")
                        Text(
                            message,
                            fontSize = 14.sp,
                            color = if (failed) MaterialTheme.colorScheme.error else secondary,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                    }
                }
            }

            else -> {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp).padding(top = 16.dp, bottom = 130.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CampusTitle("小游戏商城", back = onBack)

                    if (loading && installed.isEmpty() && catalog.isEmpty()) {
                        MorphingLoading("正在加载…", Modifier.fillMaxWidth().padding(top = 36.dp))
                    } else {
                        val catalogOnly = catalog.filter { c ->
                            installed.find { it.manifest.id == c.id }?.manifest?.version != c.version
                        }

                        MallFeatureCard(
                            title = "跳一跳",
                            subtitle = "小U官方",
                            badge = "模板",
                            footer = "华农地标 · 蓄力起跳",
                            icon = Icons.Rounded.EmojiEvents,
                            color = MallGameColors[0],
                            onClick = { onOpenOfficial("hop") },
                        )

                        if (installed.isNotEmpty() || catalogOnly.isNotEmpty()) {
                            MallSectionLabel("全部小游戏")
                            val entries = buildList {
                                installed.forEachIndexed { index, game ->
                                    val color = MallGameColors[1 + index % (MallGameColors.size - 1)]
                                    add(
                                        MallGridEntry(
                                            key = game.manifest.id,
                                            title = game.manifest.name,
                                            subtitle = "作者：${game.manifest.author}",
                                            action = "开始",
                                            icon = Icons.Rounded.SportsEsports,
                                            color = color,
                                            loading = false,
                                            onClick = { running = game },
                                        )
                                    )
                                }
                                catalogOnly.forEachIndexed { index, c ->
                                    val installedVersion = installed.find { it.manifest.id == c.id }?.manifest?.version
                                    val colorIndex = 1 + (installed.size + index) % (MallGameColors.size - 1)
                                    add(
                                        MallGridEntry(
                                            key = c.id,
                                            title = c.name,
                                            subtitle = buildString {
                                                append("作者：${c.author}")
                                                if (installedVersion != null) append(" · 已装 v$installedVersion")
                                            },
                                            action = when {
                                                downloading == c.id -> "下载中…"
                                                installedVersion != null -> "更新"
                                                else -> "下载"
                                            },
                                            icon = Icons.Rounded.SportsEsports,
                                            color = MallGameColors[colorIndex],
                                            loading = downloading == c.id,
                                            onClick = { runRemote(c) },
                                        )
                                    )
                                }
                            }
                            entries.chunked(2).forEach { row ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    row.forEach { entry ->
                                        MallGameCard(entry, Modifier.weight(1f))
                                    }
                                    if (row.size == 1) Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                        if (catalogFailed && catalog.isEmpty() && GameCloud.enabled) {
                            HintText("在线商城暂时连不上", secondary)
                        }

                        MallSectionLabel("创作者")
                        MallCreatorCard(onClick = { authorMode = true })
                    }
                }
            }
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
                        message = "已提交审核，通过后上架"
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

@Composable
private fun MallFeatureCard(
    title: String,
    subtitle: String,
    badge: String,
    footer: String,
    icon: ImageVector,
    color: Color,
    onClick: () -> Unit,
) {
    val dark = LocalIsDarkTheme.current
    val shape = RoundedCornerShape(26.dp)
    val interaction = remember { MutableInteractionSource() }
    val press = rememberGameCardPress(interaction)
    val top = gameCardTop(color, dark)
    val bottom = gameCardBottom(color, dark)
    Box(
        Modifier.fillMaxWidth().height(150.dp)
            .graphicsLayer { scaleX = press.value; scaleY = press.value }
            .shadow(
                5.dp, shape, clip = false,
                ambientColor = Color.Black.copy(alpha = if (dark) 0.22f else 0.08f),
                spotColor = Color.Black.copy(alpha = if (dark) 0.26f else 0.12f),
            )
            .clip(shape)
            .background(Brush.linearGradient(listOf(top, color, bottom)))
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClickLabel = "打开$title",
                onClick = onClick,
            ),
    ) {
        Icon(
            icon, null,
            Modifier.align(Alignment.BottomEnd).offset(x = 18.dp, y = 16.dp).size(122.dp),
            tint = Color.White.copy(alpha = 0.18f),
        )
        Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(46.dp).clip(RoundedCornerShape(15.dp)).background(Color.White.copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center,
            ) { Icon(icon, null, Modifier.size(25.dp), tint = Color.White) }
            Spacer(Modifier.size(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text(subtitle, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.White.copy(alpha = 0.86f))
                    Text(
                        badge,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Color.White.copy(alpha = 0.22f))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = Color.White,
                    )
                }
                Text(title, fontSize = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp, color = Color.White)
                Spacer(Modifier.height(7.dp))
                Text(
                    footer,
                    modifier = Modifier.clip(RoundedCornerShape(9.dp)).background(Color.White.copy(alpha = 0.20f))
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                    fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.White,
                )
            }
            Box(
                Modifier.size(38.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.20f)),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.ChevronRight, null, Modifier.size(22.dp), tint = Color.White.copy(alpha = 0.92f)) }
        }
    }
}

@Composable
private fun MallGameCard(entry: MallGridEntry, modifier: Modifier = Modifier) {
    val dark = LocalIsDarkTheme.current
    val shape = RoundedCornerShape(22.dp)
    val interaction = remember { MutableInteractionSource() }
    val press = rememberGameCardPress(interaction)
    val top = gameCardTop(entry.color, dark)
    val bottom = gameCardBottom(entry.color, dark)
    Box(
        modifier.height(146.dp)
            .graphicsLayer { scaleX = press.value; scaleY = press.value }
            .shadow(
                4.dp, shape, clip = false,
                ambientColor = Color.Black.copy(alpha = if (dark) 0.20f else 0.06f),
                spotColor = Color.Black.copy(alpha = if (dark) 0.24f else 0.10f),
            )
            .clip(shape)
            .background(Brush.linearGradient(listOf(top, entry.color, bottom)))
            .clickable(
                enabled = !entry.loading,
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClickLabel = "${entry.action}${entry.title}",
                onClick = entry.onClick,
            ),
    ) {
        Icon(
            entry.icon, null,
            Modifier.align(Alignment.BottomEnd).offset(x = 16.dp, y = 14.dp).size(92.dp),
            tint = Color.White.copy(alpha = 0.16f),
        )
        Column(Modifier.fillMaxSize().padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.22f)),
                    contentAlignment = Alignment.Center,
                ) { Icon(entry.icon, null, Modifier.size(19.dp), tint = Color.White) }
                Spacer(Modifier.weight(1f))
                if (entry.loading) {
                    MorphingLoader(size = 20.dp, color = Color.White, morphDurationMs = 240, pauseDurationMs = 320)
                }
            }
            Spacer(Modifier.weight(1f))
            Text(
                entry.title, fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold,
                color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                entry.subtitle, fontSize = 11.sp, color = Color.White.copy(alpha = 0.84f),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(7.dp))
            Text(
                entry.action,
                modifier = Modifier.clip(RoundedCornerShape(7.dp)).background(Color.White.copy(alpha = 0.20f))
                    .padding(horizontal = 8.dp, vertical = 3.dp),
                fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Color.White,
            )
        }
    }
}

@Composable
private fun MallCreatorCard(onClick: () -> Unit) {
    val dark = LocalIsDarkTheme.current
    val shape = RoundedCornerShape(24.dp)
    val interaction = remember { MutableInteractionSource() }
    val press = rememberGameCardPress(interaction)
    val top = gameCardTop(CreatorColor, dark)
    val bottom = gameCardBottom(CreatorColor, dark)
    Box(
        Modifier.fillMaxWidth().height(102.dp)
            .graphicsLayer { scaleX = press.value; scaleY = press.value }
            .shadow(
                4.dp, shape, clip = false,
                ambientColor = Color.Black.copy(alpha = if (dark) 0.20f else 0.06f),
                spotColor = Color.Black.copy(alpha = if (dark) 0.24f else 0.10f),
            )
            .clip(shape)
            .background(Brush.linearGradient(listOf(top, CreatorColor, bottom)))
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClickLabel = "作者作品入驻",
                onClick = onClick,
            ),
    ) {
        Icon(
            Icons.Rounded.Add, null,
            Modifier.align(Alignment.BottomEnd).offset(x = 12.dp, y = 10.dp).size(84.dp),
            tint = Color.White.copy(alpha = 0.16f),
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Add, null, Modifier.size(24.dp), tint = Color.White) }
            Spacer(Modifier.size(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("作者作品入驻", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Text("上传作品 · 审核上架", fontSize = 12.sp, color = Color.White.copy(alpha = 0.84f))
            }
            Text(
                "入驻",
                modifier = Modifier.clip(RoundedCornerShape(9.dp)).background(Color.White.copy(alpha = 0.22f))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.White,
            )
            Spacer(Modifier.size(4.dp))
            Icon(Icons.Rounded.ChevronRight, null, Modifier.size(22.dp), tint = Color.White.copy(alpha = 0.92f))
        }
    }
}

@Composable
private fun MallCard(cardBg: Color, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(cardBg),
        content = content,
    )
}

@Composable
private fun MallSectionLabel(text: String) {
    val dark = LocalIsDarkTheme.current
    Text(
        text,
        modifier = Modifier.padding(start = 4.dp, top = 8.dp),
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
        color = if (dark) Color(0xFF9A9AA0) else Color(0xFF6B7280),
    )
}

@Composable
private fun PrimaryPillButton(text: String, background: Color, foreground: Color, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().height(50.dp),
        shape = RoundedCornerShape(25.dp),
        colors = ButtonDefaults.buttonColors(containerColor = background, contentColor = foreground),
        elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
        contentPadding = PaddingValues(horizontal = 20.dp),
    ) { Text(text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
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

@Composable
private fun PendingGameCard(
    manifest: MinigameManifest,
    cardBg: Color,
    secondary: Color,
    onTry: () -> Unit,
    onSubmit: () -> Unit,
    onChange: () -> Unit,
) {
    val dark = LocalIsDarkTheme.current
    MallCard(cardBg) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(44.dp).clip(RoundedCornerShape(14.dp))
                        .background(Brush.linearGradient(listOf(Color(0xFF8B5CF6), Color(0xFF6D28D9)))),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.SportsEsports, null, Modifier.size(23.dp), tint = Color.White) }
                Spacer(Modifier.size(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        manifest.name,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text("${manifest.author} · v${manifest.version}", fontSize = 13.sp, color = secondary)
                }
                TextButton(
                    onClick = onChange,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = if (dark) Color(0xFF0A84FF) else Color(0xFF007AFF)),
                ) { Text("换一个", fontSize = 14.sp, fontWeight = FontWeight.Medium) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onTry,
                    modifier = Modifier.weight(1f).height(48.dp),
                    shape = RoundedCornerShape(24.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (dark) Color.White.copy(alpha = 0.12f) else Color(0xFFF2F2F7),
                        contentColor = MaterialTheme.colorScheme.onBackground,
                    ),
                    elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                ) { Text("试玩", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
                Button(
                    onClick = onSubmit,
                    modifier = Modifier.weight(1f).height(48.dp),
                    shape = RoundedCornerShape(24.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = CreatorColor, contentColor = Color.White),
                    elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp),
                ) { Text("提交审核", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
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
                colors = ButtonDefaults.buttonColors(containerColor = CreatorColor, contentColor = Color.White),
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
        title = { Text("入驻须知", fontSize = 20.sp, fontWeight = FontWeight.Bold) },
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
                colors = ButtonDefaults.buttonColors(containerColor = CreatorColor, contentColor = Color.White),
            ) { Text("知道了", fontSize = 16.sp) }
        },
    )
}

@Composable
private fun HintText(text: String, color: Color) {
    Text(text, fontSize = 13.sp, color = color, modifier = Modifier.padding(horizontal = 4.dp))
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
                colors = ButtonDefaults.buttonColors(containerColor = CreatorColor, contentColor = Color.White),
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
