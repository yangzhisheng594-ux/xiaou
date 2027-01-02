package com.openschedule.app

import android.content.ClipData
import android.content.ClipboardManager
import android.os.PersistableBundle
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openschedule.core.ui.LiquidGlassIconButton
import com.openschedule.core.ui.LocalIsDarkTheme
import com.openschedule.core.ui.XiaouLoading
import io.github.dzhz.ui.surface.ContinuousCapsule
import io.github.dzhz.ui.surface.rememberRimTouch
import io.github.dzhz.ui.surface.softRim
import io.github.dzhz.ui.surface.trackRimTouch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 资料库配色对齐岱宗盒子：中性浅灰页面 + 纯白卡片，颜色只放在小图标块里。
 * 参考岱宗 Brights 那组鲜亮色，给科目图标做浅底彩字；不做整卡染色。
 */
private data class SubjectTone(val bg: Color, val ink: Color)

private val SubjectTones = listOf(
    SubjectTone(Color(0xFFEDE7FF), Color(0xFF7B5BF5)),
    SubjectTone(Color(0xFFFFEEDD), Color(0xFFE5862B)),
    SubjectTone(Color(0xFFDFF5F0), Color(0xFF17A697)),
    SubjectTone(Color(0xFFFDE7F1), Color(0xFFE75C9A)),
    SubjectTone(Color(0xFFE2F4E8), Color(0xFF3DAA68)),
    SubjectTone(Color(0xFFE4EEFF), Color(0xFF3D7BF7)),
    SubjectTone(Color(0xFFFFF3D1), Color(0xFFD99A1E)),
    SubjectTone(Color(0xFFFFE7E4), Color(0xFFE46052)),
)

private fun subjectTone(key: String): SubjectTone {
    // 名字往往只差一两个字，先搅匀再取，避免总落在那两三个颜色上
    var hash = -0x7ee3623b
    for (c in key) hash = (hash xor c.code) * 16777619
    hash = (hash xor (hash ushr 15)) * -0x7a143589
    return SubjectTones[((hash xor (hash ushr 13)) and 0x7fffffff) % SubjectTones.size]
}

private fun tileBg(tone: SubjectTone, dark: Boolean): Color = if (dark) tone.ink.copy(alpha = 0.22f) else tone.bg

private fun tileInk(tone: SubjectTone, dark: Boolean): Color = if (dark) androidx.compose.ui.graphics.lerp(tone.ink, Color.White, 0.30f) else tone.ink

/**
 * 岱宗盒子 SearchField / SearchCapsule 源码移植（MPL-2.0）：
 * 白实底连续胶囊 + softRim 上沿细光/顶部柔光/底沿微暗 + 浮起时的 FloatShade 投影（黑 30%）。
 */
@Composable
private fun GlassSearchField(query: String, onQueryChange: (String) -> Unit) {
    val dark = LocalIsDarkTheme.current
    val ink = if (dark) Color(0xFFF2F2F2) else Color(0xFF17181B)
    val muted = if (dark) Color(0xFF9A9AA2) else Color(0xFF8A8F98)
    val accent = if (dark) Color(0xFF6AA6FF) else Color(0xFF3482FF)
    val shape = ContinuousCapsule
    val fill = if (dark) Color(0xFF1C1C1E) else Color(0xFFF7F8F9)
    var focused by remember { mutableStateOf(false) }
    val raised by animateFloatAsState(
        targetValue = if (focused) 1f else 0.5f,
        animationSpec = spring(1f, 260f),
        label = "dzhzSearchRaised",
    )
    val rim = rememberRimTouch()
    Row(
        Modifier.fillMaxWidth().height(48.dp)
            .onFocusChanged { focused = it.hasFocus }
            .graphicsLayer {
                shadowElevation = if (dark) 0f else 12.dp.toPx() * raised
                ambientShadowColor = Color.Black.copy(alpha = 0.3f)
                spotShadowColor = Color.Black.copy(alpha = 0.3f)
                this.shape = shape
                clip = true
            }
            .softRim(shape, fill, solid = false, dark = dark, touch = rim)
            .trackRimTouch(rim, true)
            .padding(start = 16.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Rounded.Search, null, Modifier.size(20.dp), tint = ink.copy(alpha = 0.56f))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) {
                Text("搜课件、历年卷、笔记...", fontSize = 15.sp, color = muted.copy(alpha = 0.82f), maxLines = 1)
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                textStyle = TextStyle(fontSize = 15.sp, color = ink),
                cursorBrush = SolidColor(accent),
            )
        }
        if (query.isNotEmpty()) {
            Box(Modifier.size(32.dp).clip(CircleShape).clickable { onQueryChange("") }, contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Close, "清空", Modifier.size(17.dp), tint = muted)
            }
        }
    }
}

@Composable
private fun SortChip(label: String, active: Boolean, dark: Boolean, onClick: () -> Unit) {
    val shape = ContinuousCapsule
    val ink = if (dark) Color(0xFFF2F2F2) else Color(0xFF2E3135)
    val fill = when {
        active -> if (dark) Color(0xFF2C2C2E) else Color.White
        dark -> Color(0xFF232325)
        else -> Color(0xFFE6E8EA)
    }
    val rim = rememberRimTouch()
    val modifier = if (active) {
        Modifier
            .graphicsLayer {
                shadowElevation = if (dark) 0f else 4.dp.toPx()
                ambientShadowColor = Color.Black.copy(alpha = 0.3f)
                spotShadowColor = Color.Black.copy(alpha = 0.3f)
                this.shape = shape
                clip = true
            }
            .softRim(shape, fill, solid = false, dark = dark, touch = rim)
            .trackRimTouch(rim, true)
    } else {
        Modifier.clip(shape).background(fill)
    }
    Box(modifier.clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 8.dp)) {
        Text(
            label,
            fontSize = 13.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            color = if (active) ink else ink.copy(alpha = 0.82f),
        )
    }
}

@Composable
private fun SubjectCell(title: String, dark: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val tone = subjectTone(title)
    val ink = if (dark) Color(0xFFF2F2F2) else Color(0xFF17181B)
    Row(
        modifier.clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier.size(46.dp).clip(RoundedCornerShape(15.dp)).background(tileBg(tone, dark)),
            contentAlignment = Alignment.Center,
        ) {
            Text(title.take(1), color = tileInk(tone, dark), fontWeight = FontWeight.Bold, fontSize = 20.sp)
        }
        Text(
            title,
            fontSize = 16.sp,
            lineHeight = 21.sp,
            fontWeight = FontWeight.Medium,
            color = ink,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun SubjectCard(
    subjects: List<String>,
    grid: Boolean,
    dark: Boolean,
    cardBg: Color,
    divider: Color,
    onOpen: (String) -> Unit,
) {
    val shape = RoundedCornerShape(26.dp)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = shape,
        color = cardBg,
    ) {
        if (grid) {
            val rows = subjects.chunked(2)
            Column {
                rows.forEachIndexed { index, row ->
                    Row(Modifier.fillMaxWidth()) {
                        row.forEach { title -> SubjectCell(title, dark, Modifier.weight(1f)) { onOpen(title) } }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                    if (index != rows.lastIndex) HorizontalDivider(Modifier.padding(horizontal = 16.dp), thickness = 0.6.dp, color = divider)
                }
            }
        } else {
            Column {
                subjects.forEachIndexed { index, title ->
                    SubjectCell(title, dark, Modifier.fillMaxWidth()) { onOpen(title) }
                    if (index != subjects.lastIndex) HorizontalDivider(Modifier.padding(horizontal = 16.dp), thickness = 0.6.dp, color = divider)
                }
            }
        }
    }
}

@Composable
private fun MaterialFileRow(file: MaterialLink, dark: Boolean, modifier: Modifier = Modifier, showSubject: Boolean = false) {
    val context = LocalContext.current
    val tone = subjectTone(file.subject)
    val ink = if (dark) Color(0xFFF2F2F2) else Color(0xFF17181B)
    val secondary = if (dark) Color(0xFF8E8E93) else Color(0xFF8A8F98)
    val accentBlue = if (dark) Color(0xFF6AA6FF) else Color(0xFF3482FF)
    val kind = file.name.substringBefore(" ·").ifBlank { "资料" }
    val subtitle = listOfNotNull(
        file.subject.takeIf { showSubject && it.isNotEmpty() },
        file.date.takeIf { it.isNotEmpty() },
    ).joinToString(" · ")
    Row(
        modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(tileBg(tone, dark)),
            contentAlignment = Alignment.Center,
        ) {
            Text(kind.take(1), color = tileInk(tone, dark), fontWeight = FontWeight.Bold, fontSize = 19.sp)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                file.name,
                fontSize = 15.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Medium,
                color = ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotEmpty()) {
                Text(subtitle, fontSize = 12.sp, color = secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        TextButton(
            onClick = {
                val clip = ClipData.newPlainText(file.name, file.clipboard)
                clip.description.extras = PersistableBundle().apply {
                    putBoolean("android.content.extra.IS_SENSITIVE", true)
                }
                context.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
                Toast.makeText(context, if (file.code.isBlank()) "链接已复制" else "链接和提取码已复制", Toast.LENGTH_SHORT).show()
            },
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
        ) {
            Text("复制链接", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = accentBlue)
        }
    }
}

@Composable
private fun LocalMaterialFileRow(file: LocalMaterial, dark: Boolean) {
    val context = LocalContext.current
    val tone = subjectTone(file.subject)
    val ink = if (dark) Color(0xFFF2F2F2) else Color(0xFF17181B)
    val secondary = if (dark) Color(0xFF8E8E93) else Color(0xFF8A8F98)
    val accentBlue = if (dark) Color(0xFF6AA6FF) else Color(0xFF3482FF)
    val kind = file.name.substringBefore(" ·").ifBlank { "PDF" }
    val subtitle = listOf(file.subject, file.date).filter { it.isNotBlank() }.joinToString(" · ")
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(tileBg(tone, dark)),
            contentAlignment = Alignment.Center,
        ) {
            Text(kind.take(1), color = tileInk(tone, dark), fontWeight = FontWeight.Bold, fontSize = 19.sp)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                file.name,
                fontSize = 15.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Medium,
                color = ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(subtitle, fontSize = 12.sp, color = secondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        TextButton(
            onClick = {
                if (!CourseFiles.open(context, file.file)) {
                    Toast.makeText(context, "没有能打开 PDF 的应用", Toast.LENGTH_SHORT).show()
                }
            },
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
        ) {
            Text("打开", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = accentBlue)
        }
    }
}

/** 搜索结果里的一行资料。 */
@Composable
internal fun MaterialRow(file: MaterialLink) {
    val dark = LocalIsDarkTheme.current
    val shape = RoundedCornerShape(20.dp)
    Surface(shape = shape, color = if (dark) Color(0xFF1C1C1E) else Color.White, modifier = Modifier.fillMaxWidth()) {
        MaterialFileRow(file, dark, showSubject = true)
    }
}

@Composable
internal fun Materials(back: () -> Unit) {
    val context = LocalContext.current
    var catalog by remember { mutableStateOf(emptyList<MaterialLink>()) }
    var localCatalog by remember { mutableStateOf(emptyList<LocalMaterial>()) }
    var query by rememberSaveable { mutableStateOf("") }
    var sort by rememberSaveable { mutableIntStateOf(0) }
    var grid by rememberSaveable { mutableStateOf(true) }
    var selected by rememberSaveable { mutableStateOf("") }
    var feedbackCategory by rememberSaveable { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    val dark = LocalIsDarkTheme.current
    val pageBrush = if (dark) Brush.verticalGradient(listOf(Color.Black, Color(0xFF0C0E13)))
    else SolidColor(Color(0xFFF0F1F2))
    val cardBg = if (dark) Color(0xFF1C1C1E) else Color.White
    val secondary = if (dark) Color(0xFF8E8E93) else Color(0xFF8A8F98)
    val accentBlue = if (dark) Color(0xFF6AA6FF) else Color(0xFF3482FF)
    val divider = if (dark) Color.White.copy(alpha = 0.08f) else Color(0xFFE8EAEE)
    val shapeCard = RoundedCornerShape(26.dp)
    val close = { if (selected.isEmpty()) back() else selected = "" }
    BackHandler(onBack = close)
    if (feedbackCategory.isNotBlank()) {
        val upload = feedbackCategory == "资料投稿"
        com.openschedule.feature.settings.FeedbackDialog(
            subject = if (upload) "资料库投稿" else "资料库勘误",
            initialCategory = feedbackCategory,
        ) { feedbackCategory = "" }
    }
    val results = remember(catalog, query) { catalog.filter { it.matches(query.trim()) } }
    val localResults = remember(localCatalog, query) {
        val q = query.trim()
        localCatalog.filter { it.subject.contains(q, true) || it.name.contains(q, true) }
    }
    val groups = results.groupBy { it.subject }.entries.toList()
    val ordered = when (sort) {
        1 -> groups.sortedBy { it.key }
        2 -> groups.sortedByDescending { it.value.maxOf(MaterialLink::date) }
        3 -> groups.sortedByDescending { it.value.sumOf(MaterialLink::bytes) }
        else -> groups
    }
    val subjects = buildList {
        if (localResults.isNotEmpty()) add(CoursewareMaterials.SUBJECT)
        addAll(ordered.map { it.key })
    }
    LaunchedEffect(Unit) {
        localCatalog = withContext(Dispatchers.IO) { CoursewareMaterials.list(context) }
    }
    Column(
        Modifier.fillMaxSize().background(pageBrush).verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp).padding(top = 14.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            LiquidGlassIconButton(Icons.Rounded.ChevronLeft, "返回", close, size = 42.dp, iconSize = 20.dp, iconTint = Color(0xFF2F7CF6), glow = true)
            Spacer(Modifier.width(10.dp))
            Text(
                selected.ifEmpty { "资料库" },
                fontSize = if (selected.isEmpty()) 30.sp else 26.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = (-0.5).sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (selected.isEmpty()) {
                LiquidGlassIconButton(Icons.Rounded.Add, "投稿资料", { feedbackCategory = "资料投稿" }, size = 42.dp, iconSize = 20.dp, iconTint = Color(0xFFF59E0B), glow = true)
                Spacer(Modifier.width(8.dp))
                LiquidGlassIconButton(Icons.Rounded.Edit, "资料纠错", { feedbackCategory = "内容纠错" }, size = 42.dp, iconSize = 20.dp, iconTint = Color(0xFF7C5CFF), glow = true)
            }
        }
        GlassSearchField(query, { query = it })
        if (selected.isEmpty() && loading) {
            XiaouLoading("正在读取资料…", loaderColor = accentBlue)
        } else if (selected.isEmpty()) {
            if (!loading && catalog.isEmpty() && localCatalog.isEmpty()) {
                Surface(shape = shapeCard, color = cardBg, modifier = Modifier.fillMaxWidth()) {
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 26.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("暂无资料", fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = if (dark) Color(0xFFF2F2F2) else Color(0xFF17181B))
                    }
                }
            } else if (!loading) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("默认", "名称", "时间", "大小").forEachIndexed { i, label ->
                        SortChip(label, sort == i, dark) { sort = i }
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "科目 ${subjects.size} · 资料 ${results.size + localResults.size}",
                        fontSize = 13.sp,
                        color = secondary,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        if (grid) "列表视图" else "网格视图",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = accentBlue,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { grid = !grid }.padding(horizontal = 4.dp, vertical = 4.dp),
                    )
                }
                if (subjects.isEmpty()) {
                    Surface(shape = shapeCard, color = cardBg, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "没有匹配的资料",
                            fontSize = 14.sp,
                            color = secondary,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 26.dp),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                    }
                } else {
                    SubjectCard(subjects, grid, dark, cardBg, divider) { selected = it }
                }
            }
        } else {
            val isLocal = selected == CoursewareMaterials.SUBJECT
            val files = if (isLocal) emptyList() else results.filter { it.subject == selected }
            val localFiles = if (isLocal) localResults else emptyList()
            val total = files.size + localFiles.size
            Text("$total 条资料", fontSize = 13.sp, color = secondary, modifier = Modifier.padding(start = 4.dp))
            if (total == 0) {
                Surface(shape = shapeCard, color = cardBg, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "没有匹配的资料",
                        fontSize = 14.sp,
                        color = secondary,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 26.dp),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                }
            } else {
                Surface(
                    shape = shapeCard,
                    color = cardBg,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column {
                        localFiles.forEachIndexed { index, file ->
                            LocalMaterialFileRow(file, dark)
                            if (index != localFiles.lastIndex) HorizontalDivider(Modifier.padding(horizontal = 16.dp), thickness = 0.6.dp, color = divider)
                        }
                        files.forEachIndexed { index, file ->
                            MaterialFileRow(file, dark)
                            if (index != files.lastIndex) HorizontalDivider(Modifier.padding(horizontal = 16.dp), thickness = 0.6.dp, color = divider)
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                TextButton({ feedbackCategory = "内容纠错" }) { Text("报错", fontSize = 13.sp, color = secondary) }
                Text("·", color = secondary, fontSize = 13.sp)
                TextButton({ feedbackCategory = "资料投稿" }) { Text("补充资料", fontSize = 13.sp, color = secondary) }
            }
        }
        MaterialImport(selected.isEmpty(), catalog.isNotEmpty(), onLoading = { loading = it }) { catalog = it }
    }
}
