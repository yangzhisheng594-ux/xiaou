/*
 * 通知公告页：直接按岱宗盒子（XJTUToolbox）NotificationScreen.kt 及其主题/组件源码移植版式与色号（GPL-3.0）。
 * 对照来源（v6.6.7）：
 * - feature/notice/.../NotificationScreen.kt：列表间距 8dp/左右 16dp、卡片 16dp 内边距、标题 body1(16sp)、
 *   标签与相对日期 footnote1(13sp #99000000)、Miuix Card 16dp 圆角白底（surfaceVariant=#FFFFFF）。
 * - shared/designsystem/.../glass/PageScaffold.kt：展开大标题 40sp、110dp+24dp 副标题区、顶栏左右 12dp。
 * - shared/designsystem/.../glass/coui/CouiTopAppBarButton.kt：40dp 白色圆形顶栏按钮、48dp 触控区。
 * - shared/designsystem/.../glass/coui/CouiChipTabDefaults.kt：32dp 胶囊、14sp Medium、选中白玻璃/未选中半透明灰。
 * - miuix SearchBar/InputField：45dp 高、#F0F0F0 底、17sp Medium、占位 #A2A2A2、图标 20dp。
 * - shared/designsystem/.../theme/Theme.kt：页面底 #F0F1F2。
 * 本土化：来源为华农官网/小U公告，标签按华农公告标题自动归类，待办清单收进右上角「更多」。
 * 来源与许可见 third_party/dzhz/ 与 NOTICE。
 */
package com.openschedule.app

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openschedule.core.ui.luminousGlassHalo
import com.openschedule.core.ui.XiaouLoader
import com.openschedule.core.data.Announcement
import com.openschedule.core.data.NoticeCategory
import java.time.LocalDate
import java.time.temporal.ChronoUnit

private val NoticePageBg = Color(0xFFF0F1F2)
private val NoticeCardBg = Color(0xFFFFFFFF)
private val NoticeInk = Color(0xFF000000)
private val NoticeSummary = Color(0x99000000)
private val NoticePlaceholder = Color(0xFFA2A2A2)
private val NoticeSearchBg = Color(0xFFF0F0F0)
private val NoticeChipIdle = Color(0xFFE6E7E8)
private val NoticePrimary = Color(0xFF3482FF)
private val NoticeInfoBg = Color(0xFFEAF2FF)

private const val SOURCE_ALL = "全部"
private const val SOURCE_SCHOOL = "官方通知"
private const val SOURCE_LOCAL = "小U精选"

private fun noticeSource(item: Announcement): String =
    if (item.sourceUrl.isBlank()) SOURCE_LOCAL else SOURCE_SCHOOL

/** 华农本土化：按公告标题归到常用教务/校园分类，代替岱宗按来源配置的 tag。 */
private fun noticeTag(item: Announcement): String {
    if (item.category.isNotBlank()) return item.category
    if (item.pinned) return "置顶"
    val title = item.title
    val rules = listOf(
        "四六级" to "四六级", "六级" to "四六级", "四级" to "四六级",
        "保研" to "保研", "夏令营" to "保研", "推免" to "保研",
        "选课" to "选课", "考试" to "考试", "缓考" to "考试", "补考" to "考试",
        "成绩" to "成绩", "评教" to "评教", "转专业" to "转专业",
        "毕业" to "毕业", "学位" to "毕业",
        "竞赛" to "竞赛", "比赛" to "竞赛", "学籍" to "学籍", "注册" to "学籍",
        "培养" to "培养", "课程" to "课程", "缴费" to "缴费", "收费" to "缴费",
        "招聘" to "招聘", "实习" to "实践", "实践" to "实践", "交流" to "交流",
        "奖学金" to "奖助", "资助" to "奖助",
    )
    return rules.firstOrNull { it.first in title }?.second ?: "综合"
}

/**
 * 通知公告页（岱宗盒子 NotificationScreen 的同款结构，数据为小U真实公告）：
 * 展开大标题 40sp + 副标题 → 45dp 搜索胶囊 → 32dp 来源/分类胶囊 → 白卡列表（16dp 圆角/16dp 内边距/8dp 间距）。
 */
@Composable
internal fun NoticeCenter(
    announcements: List<Announcement>,
    readIds: Set<String>,
    show: (Announcement) -> Unit,
    refresh: () -> Unit,
    refreshing: Boolean,
    campusStatus: String,
    tasks: List<String>,
    onOpenTodo: () -> Unit,
    onBack: () -> Unit,
    subscribedCategories: Set<NoticeCategory> = NoticeCategory.entries.toSet(),
    onToggleCategory: (NoticeCategory) -> Unit = {},
) {
    var query by rememberSaveable { mutableStateOf("") }
    var source by rememberSaveable { mutableStateOf(SOURCE_ALL) }
    var tag by rememberSaveable { mutableStateOf("全部") }
    var menuOpen by remember { mutableStateOf(false) }
    var subsOpen by remember { mutableStateOf(false) }

    // 两个栏目固定常驻：官方通知 + 小U精选，没有精选内容时也保留入口。
    val sources = listOf(SOURCE_ALL, SOURCE_SCHOOL, SOURCE_LOCAL)
    val tagOptions = remember(announcements, source) {
        val counts = announcements
            .filter { source == SOURCE_ALL || noticeSource(it) == source }
            .map(::noticeTag)
            .groupingBy { it }
            .eachCount()
        listOf("全部") + counts.entries.sortedByDescending { it.value }.map { it.key }.take(10)
    }
    val activeTag = if (tag == "全部" || tag in tagOptions) tag else "全部"
    val subtitle = if (source == SOURCE_ALL) "$SOURCE_SCHOOL · $SOURCE_LOCAL" else source
    val q = query.trim()
    val filtered = remember(announcements, source, activeTag, q) {
        announcements
            .filter { source == SOURCE_ALL || noticeSource(it) == source }
            .filter { activeTag == "全部" || noticeTag(it) == activeTag }
            .filter { q.isEmpty() || it.title.contains(q, true) || it.content.contains(q, true) }
    }
    val statusText = campusStatus.takeIf { it.isNotBlank() && !it.startsWith("学校官网 ·") }

    Column(Modifier.fillMaxSize().background(NoticePageBg)) {
        NoticeTopBar(
            title = "通知公告",
            subtitle = subtitle,
            onBack = onBack,
            actions = {
                Box {
                    NoticeCircleButton(onClick = { menuOpen = true }) {
                        Icon(Icons.Rounded.MoreHoriz, "更多", modifier = Modifier.size(22.dp), tint = NoticeInk)
                    }
                    DropdownMenu(
                        expanded = menuOpen,
                        onDismissRequest = { menuOpen = false },
                        containerColor = Color.White,
                    ) {
                        DropdownMenuItem(
                            text = { Text("刷新公告", fontSize = 15.sp) },
                            leadingIcon = { Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(20.dp)) },
                            enabled = !refreshing,
                            onClick = {
                                menuOpen = false
                                refresh()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("公告订阅", fontSize = 15.sp) },
                            leadingIcon = { Icon(Icons.Rounded.NotificationsActive, null, modifier = Modifier.size(20.dp)) },
                            onClick = {
                                menuOpen = false
                                subsOpen = true
                            },
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    if (tasks.isEmpty()) "待办清单" else "待办清单 · ${tasks.size}",
                                    fontSize = 15.sp,
                                )
                            },
                            leadingIcon = { Icon(Icons.Rounded.CheckCircle, null, modifier = Modifier.size(20.dp)) },
                            onClick = {
                                menuOpen = false
                                onOpenTodo()
                            },
                        )
                    }
                }
            },
        )
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "search") {
                NoticeSearchField(
                    value = query,
                    onValueChange = { query = it.take(80) },
                    placeholder = "搜索已选来源的通知",
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
            if (refreshing) {
                item(key = "progress") {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        XiaouLoader(size = 16.dp, color = NoticePrimary)
                        Text("正在刷新通知…", fontSize = 12.sp, color = NoticePrimary)
                    }
                }
            }
            item(key = "sources") {
                NoticeChipRow(
                    options = sources,
                    selected = source,
                    onSelect = { source = it },
                    label = { it },
                )
            }
            item(key = "tags") {
                NoticeChipRow(
                    options = tagOptions,
                    selected = activeTag,
                    onSelect = { tag = it },
                    label = { it },
                )
            }
            if (statusText != null) {
                item(key = "banner") {
                    NoticeBanner(statusText, Modifier.padding(horizontal = 16.dp))
                }
            }
            if (filtered.isEmpty()) {
                item(key = "empty") {
                    NoticeEmpty(
                        when {
                            announcements.isEmpty() -> "暂无通知，点右上角「更多」刷新"
                            q.isNotEmpty() -> "没有匹配的通知"
                            activeTag != "全部" -> "当前栏目里没有这个分类"
                            source == SOURCE_LOCAL -> "「小U精选」还没有内容"
                            source == SOURCE_SCHOOL -> "暂无官方通知"
                            else -> "暂无通知"
                        },
                    )
                }
            } else {
                itemsIndexed(filtered, key = { _, item -> item.id }) { _, item ->
                    NoticeCard(
                        item = item,
                        tagLabel = if (source == SOURCE_ALL) "${noticeSource(item)} · ${noticeTag(item)}" else noticeTag(item),
                        onClick = { show(item) },
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
            }
        }
    }
    if (subsOpen) {
        NoticeSubscriptionDialog(subscribedCategories, onToggleCategory) { subsOpen = false }
    }
}

/** 公告订阅：按分类开关，只影响新公告的系统提醒，不影响上方列表展示。 */
@Composable
private fun NoticeSubscriptionDialog(
    subscribed: Set<NoticeCategory>,
    onToggle: (NoticeCategory) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = NoticeCardBg,
        title = { Text("公告订阅", fontWeight = FontWeight.SemiBold, color = NoticeInk) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    "勾选的分类有新公告时会发系统提醒；通知中心列表始终显示全部。",
                    fontSize = 13.sp, lineHeight = 18.sp, color = NoticeSummary,
                )
                Spacer(Modifier.height(4.dp))
                NoticeCategory.entries.forEach { category ->
                    Row(
                        Modifier.fillMaxWidth().height(46.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(category.label, fontSize = 15.sp, color = NoticeInk, modifier = Modifier.weight(1f))
                        Switch(checked = category in subscribed, onCheckedChange = { onToggle(category) })
                    }
                }
                if (subscribed.isEmpty()) {
                    Text("未订阅任何分类，不会收到新公告提醒。", fontSize = 12.sp, color = NoticePrimary)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("完成") } },
    )
}

@Composable
internal fun NoticeTodoPage(
    tasks: List<String>,
    onSaveTasks: (List<String>) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    var draft by rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxSize().background(NoticePageBg)) {
        NoticeTopBar(
            title = "待办与提醒",
            subtitle = if (tasks.isEmpty()) "记下要做的事" else "共 ${tasks.size} 项",
            onBack = onBack,
        )
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "add") {
                NoticeSearchField(
                    value = draft,
                    onValueChange = { draft = it.lineSequence().firstOrNull().orEmpty().take(120) },
                    placeholder = "添加待办",
                    modifier = Modifier.padding(horizontal = 16.dp),
                    trailing = {
                        Box(
                            Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .clickable(
                                    enabled = draft.isNotBlank(),
                                    role = Role.Button,
                                    onClickLabel = "添加待办",
                                ) {
                                    val text = draft.trim()
                                    if (text.isNotEmpty()) {
                                        onSaveTasks((tasks + text).distinct())
                                        draft = ""
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(if (draft.isNotBlank()) NoticePrimary else Color(0xFFC2D9FF)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Rounded.Add, "添加", modifier = Modifier.size(20.dp), tint = Color.White)
                            }
                        }
                    },
                )
            }
            if (tasks.isEmpty()) {
                item(key = "empty") { NoticeEmpty("还没有待办，上面输入后点＋添加") }
            } else {
                itemsIndexed(tasks, key = { index, _ -> index }) { _, task ->
                    Box(
                        Modifier
                            .padding(horizontal = 16.dp)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(NoticeCardBg)
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                task,
                                fontSize = 16.sp,
                                lineHeight = 22.sp,
                                color = NoticeInk,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(8.dp))
                            Box(
                                Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .clickable(
                                        role = Role.Button,
                                        onClickLabel = "删除待办",
                                    ) { onSaveTasks(tasks - task) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Icons.Rounded.DeleteOutline,
                                    "删除待办",
                                    modifier = Modifier.size(20.dp),
                                    tint = NoticeSummary,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 对应岱宗 PageScaffold 展开态：40sp 大标题、13sp 副标题、40dp 白色圆钮（触控区 48dp）。 */
@Composable
private fun NoticeTopBar(
    title: String,
    subtitle: String,
    onBack: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NoticeCircleButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowBack,
                    "返回",
                    modifier = Modifier.size(22.dp),
                    tint = NoticeInk,
                )
            }
            Spacer(Modifier.weight(1f))
            actions()
        }
        Column(Modifier.padding(start = 36.dp, end = 16.dp, bottom = 12.dp)) {
            Text(
                title,
                fontSize = 40.sp,
                lineHeight = 46.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = (-0.8).sp,
                color = NoticeInk,
            )
            Text(
                subtitle,
                fontSize = 13.sp,
                lineHeight = 17.sp,
                color = NoticeSummary,
                modifier = Modifier.padding(top = 2.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun NoticeCircleButton(onClick: () -> Unit, content: @Composable () -> Unit) {
    com.openschedule.core.ui.DzhzGlassButton(
        onClick = onClick,
        contentColor = NoticeInk,
        content = { content() },
    )
}

/** 对应 Miuix SearchBar/InputField：45dp 胶囊、#F0F0F0 底、17sp Medium、占位 #A2A2A2、20dp 图标。 */
@Composable
private fun NoticeSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    val focusManager = LocalFocusManager.current
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth(),
        singleLine = true,
        textStyle = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Medium, color = NoticeInk),
        cursorBrush = SolidColor(NoticePrimary),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
        decorationBox = { innerTextField ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(45.dp)
                    .clip(CircleShape)
                    .background(NoticeSearchBg)
                    .padding(start = 16.dp, end = if (value.isEmpty() && trailing == null) 16.dp else 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Rounded.Search,
                    null,
                    tint = NoticePlaceholder,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) {
                        Text(
                            placeholder,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Medium,
                            color = NoticePlaceholder,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    innerTextField()
                }
                if (value.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .clickable(
                                role = Role.Button,
                                onClickLabel = "清空搜索",
                            ) { onValueChange("") },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Rounded.Close,
                            "清空搜索",
                            modifier = Modifier.size(20.dp),
                            tint = NoticePlaceholder,
                        )
                    }
                }
                trailing?.invoke()
            }
        },
    )
}

/** 对应 Coui ChipTabRow：32dp 高、最小 52dp、水平 12dp、14sp Medium；选中白玻璃、未选中半透明灰。 */
@Composable
private fun NoticeChipRow(
    options: List<String>,
    selected: String,
    onSelect: (String) -> Unit,
    label: (String) -> String,
) {
    val scroll = rememberScrollState()
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(scroll).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { option ->
            key(option) {
                NoticeChip(
                    text = label(option),
                    selected = option == selected,
                    onClick = { onSelect(option) },
                )
            }
        }
    }
}

@Composable
private fun NoticeChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = 700f),
        label = "noticeChipPress",
    )
    val shape = CircleShape
    val base = Modifier
        .semantics { this.selected = selected }
        .height(32.dp)
        .widthIn(min = 52.dp)
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .then(
            if (selected) {
                Modifier.shadow(
                    elevation = 4.dp,
                    shape = shape,
                    clip = false,
                    ambientColor = Color.Black.copy(alpha = 0.08f),
                    spotColor = Color.Black.copy(alpha = 0.12f),
                )
            } else {
                Modifier
            },
        )
        .clip(shape)
        .background(
            if (selected) Brush.verticalGradient(listOf(Color(0xFFFFFFFF), Color(0xFFF7F7F7)))
            else SolidColor(NoticeChipIdle),
            shape,
        )
        .then(if (selected) Modifier.border(0.8.dp, Color.White, shape) else Modifier)
        .clickable(
            interactionSource = interaction,
            indication = null,
            role = Role.Tab,
            onClick = onClick,
        )
        .padding(horizontal = 12.dp)
    Box(base, contentAlignment = Alignment.Center) {
        Text(
            text,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = Color(0xE6000000),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 对应岱宗 NotificationCardBody + Miuix Card：16dp 圆角白卡、16dp 内边距、标题 16sp、底行 13sp #99000000。 */
@Composable
private fun NoticeCard(
    item: Announcement,
    tagLabel: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.975f else 1f,
        animationSpec = spring(dampingRatio = 0.75f, stiffness = 650f),
        label = "noticeCardPress",
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(16.dp))
            .background(NoticeCardBg)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClickLabel = "查看通知",
                onClick = onClick,
            ),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                item.title,
                fontSize = 16.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.Normal,
                color = NoticeInk,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f, fill = false).padding(end = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        tagLabel,
                        fontSize = 13.sp,
                        color = NoticeSummary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    relativeNoticeDate(item.date),
                    fontSize = 13.sp,
                    color = NoticeSummary,
                    maxLines = 1,
                )
            }
        }
    }
}

/** 对应岱宗 SkippedNoticeBanner：16dp 圆角浅主题色底、18dp 警示图标、13sp 说明。 */
@Composable
private fun NoticeBanner(message: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(NoticeInfoBg)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Outlined.WarningAmber,
            "通知源不可达",
            tint = NoticeSummary,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            message,
            fontSize = 13.sp,
            lineHeight = 18.sp,
            color = NoticeSummary,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun NoticeEmpty(message: String) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 56.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            Icons.Rounded.NotificationsNone,
            null,
            tint = Color(0x80000000),
            modifier = Modifier.size(32.dp),
        )
        Spacer(Modifier.height(8.dp))
        Text(message, fontSize = 15.sp, color = NoticeSummary)
    }
}

/** 与岱宗 NotificationScreen.kt 的 formatRelativeDate 逐条一致（7–13 天「上周」、14–30 天「N周前」等）。 */
private fun relativeNoticeDate(raw: String): String {
    val date = runCatching { LocalDate.parse(raw.trim().take(10)) }.getOrNull() ?: return raw
    val today = LocalDate.now()
    val days = ChronoUnit.DAYS.between(date, today)
    return when {
        days < -1L -> "${-days}天后"
        days == -1L -> "明日"
        days == 0L -> "今日"
        days == 1L -> "昨日"
        days in 2L..6L -> "${days}天前"
        days in 7L..13L -> "上周"
        days in 14L..30L -> "${days / 7}周前"
        days in 31L..365L -> "${days / 30}个月前"
        else -> date.toString()
    }
}