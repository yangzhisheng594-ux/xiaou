package com.openschedule.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.automirrored.rounded.Assignment
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.activity.compose.BackHandler
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import com.openschedule.core.data.Announcement
import com.openschedule.core.data.NoticeCategory
import com.openschedule.core.ui.CardZoomHost
import com.openschedule.core.ui.CardZoomOrigins
import com.openschedule.core.ui.LiquidGlassSurface
import com.openschedule.core.ui.ZoomFace
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate

internal const val STUDY_URL = "https://jyjx.hzau.edu.cn/personal-center"
internal const val PORTAL_URL = "https://portal-paas.hzau.edu.cn/"
internal const val CARD_URL = "https://ykt.hzau.edu.cn/"
internal const val PHONE_URL = "https://www.hzau.edu.cn/info/1036/11994.htm"

/** 校外外链优先交给夸克；未安装夸克时再走系统默认浏览器；失败时返回 false 由调用方兜底。 */
internal fun openSchoolUrl(context: Context, url: String): Boolean {
    val uri = Uri.parse(url)
    val scheme = uri.scheme.orEmpty().lowercase()
    if (scheme != "https" && scheme != "http") return false
    val quark = runCatching {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, uri)
                .setPackage("com.quark.browser")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }.isSuccess
    if (quark) return true
    return runCatching {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }.isSuccess
}
internal data class CampusTool(val key: String, val title: String, val icon: ImageVector, val hint: String = "")
internal val sections = linkedMapOf(
    "教务与课程" to listOf(
        CampusTool("timetable", "我的课表", Icons.Rounded.CalendarMonth, "手动 添加"),
        CampusTool("scores", "成绩", Icons.Rounded.BarChart, "绩点 GPA 成绩查询"),
        CampusTool("hzau.exams", "考试安排", Icons.AutoMirrored.Rounded.Assignment, "考场 蹭课"),
        CampusTool("hzau.calendar", "校历", Icons.Rounded.DateRange),
        CampusTool("enroll", "选课入口", Icons.Rounded.Class, "教务系统"),
        CampusTool("evaluate", "评教", Icons.Rounded.RateReview),
    ),
    "学习资源" to listOf(
        CampusTool("hzau.freeroom", "空教室", Icons.Rounded.MeetingRoom, "自习 空闲教室"),
        CampusTool("hzau.library", "图书馆", Icons.Rounded.LocalLibrary, "借书 续借 座位"),
        CampusTool("materials", "资料库", Icons.Rounded.Folder, "课件 历年卷 笔记"),
        CampusTool("rain", "长江雨课堂", Icons.Rounded.Cloud, "作业"),
        CampusTool("guide", "办事指南", Icons.Rounded.Explore, "报修 请假 证明 转专业 毕业 奖学金"),
        CampusTool("portal", "校园门户", Icons.Rounded.Language),
    ),
    "校园生活" to listOf(
        CampusTool("card", "校园卡", Icons.Rounded.CreditCard, "一卡通 充值 挂失"),
        CampusTool("hzau.mobility", "校车", Icons.Rounded.DirectionsBus, "校巴 充电桩"),
        CampusTool("hzau.venues", "场馆预约", Icons.Rounded.SportsTennis),
        CampusTool("hzau.utilities", "水电缴费", Icons.Rounded.Bolt, "校园网 电费"),
        CampusTool("hzau.affairs", "请假报修", Icons.Rounded.Handyman, "后勤 社团"),
        CampusTool("hzau.health", "健康运动", Icons.AutoMirrored.Rounded.DirectionsRun, "体测 校园跑"),
        CampusTool("hotwater", "热水", Icons.Rounded.WaterDrop),
        CampusTool("phone", "校园黄页", Icons.Rounded.Call, "常用电话"),
        CampusTool("plugins", "插件管理", Icons.Rounded.Extension),
    ),
)
private val tools = sections.values.flatten()
private const val DEFAULT_PINS = "card,hzau.freeroom,scores,hzau.mobility"
internal fun pins(raw: String?): List<String> = (raw.orEmpty().split(',') + DEFAULT_PINS.split(','))
    .filter { key -> tools.any { it.key == key } }.distinct().take(4)

private val toolHues = listOf(
    0xFF2563EB, 0xFF0891B2, 0xFF16A34A, 0xFFF59E0B, 0xFF9333EA, 0xFFF97316,
    0xFF4F46E5, 0xFF0EA5E9, 0xFFEF4444, 0xFF0D9488, 0xFF65A30D, 0xFF2563EB,
)
private const val TOOL_TINT = 0.14f

@Composable
private fun toolTone(index: Int): Color {
    val base = Color(toolHues[index.mod(toolHues.size)])
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.45f
    return if (dark) lerp(base, Color.White, 0.42f) else base
}

@Composable
internal fun tone(index: Int): Color {
    val hues = listOf(0xFF2F6FD6, 0xFF4F6B8A, 0xFF5B6B82, 0xFF3F6E8A, 0xFF5A6B9A, 0xFF4E7C8A)
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.45f
    return lerp(Color(hues[index.mod(hues.size)]), if (dark) Color.White else Color.Black, if (dark) 0.42f else 0.12f)
}

@Composable
internal fun CampusTitle(text: String, back: (() -> Unit)? = null, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (back != null) IconButton(onClick = back) { Icon(Icons.Rounded.ChevronLeft, "返回") }
        Text(text, Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 21.sp)
        trailing()
    }
}

@Composable
private fun ToolTiles(entries: List<CampusTool>, columns: Int, unreadScores: Boolean, click: (CampusTool) -> Unit) {
    entries.chunked(columns).forEach { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            row.forEach { item ->
                ToolTile(item, columns, unreadScores, click)
            }
            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun RowScope.ToolTile(item: CampusTool, columns: Int, unreadScores: Boolean, click: (CampusTool) -> Unit) {
    val color = toolTone(tools.indexOf(item))
    var bounds by remember { mutableStateOf<Rect?>(null) }
    val density = LocalDensity.current
    val cornerPx = with(density) { 18.dp.toPx() }
    val showBadge = item.key == "scores" && unreadScores
    val zoomKey = "campus_tool:${item.key}"
    Box(Modifier.weight(1f).testTag("campus_${item.key}").height(if (columns == 4) 84.dp else 76.dp)
        .onGloballyPositioned { bounds = it.boundsInRoot() }
        .graphicsLayer {
            alpha = if (CardZoomOrigins.hiddenKey == zoomKey) 0f else 1f
        }
        .clip(RoundedCornerShape(18.dp)).background(lerp(MaterialTheme.colorScheme.surface, color, TOOL_TINT))
        .clickable(role = androidx.compose.ui.semantics.Role.Button) {
            bounds?.let { bounds ->
                val contentWidth = with(density) { bounds.width.toDp() }
                val contentHeight = with(density) { bounds.height.toDp() }
                CardZoomOrigins.arm(
                    bounds = bounds,
                    cornerPx = cornerPx,
                    insetFraction = 0.02f,
                    face = ZoomFace { m ->
                        ToolTileFaceBox(color, item.title, item.icon, showBadge, contentWidth, contentHeight, m)
                    },
                    key = zoomKey,
                )
            }
            click(item)
        }.padding(10.dp)) {
        Text(item.title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 2, lineHeight = 18.sp)
        if (showBadge) {
            Badge(Modifier.align(Alignment.TopEnd).semantics { contentDescription = "有新成绩" })
        }
        Icon(item.icon, null, Modifier.align(Alignment.BottomEnd).size(25.dp), tint = color)
    }
}

/** 转场里的自绘工具卡：底色铺满窗口，标题保持原尺寸排在左上，图标留在右下。 */
@Composable
private fun ToolTileFaceBox(
    color: Color,
    title: String,
    icon: ImageVector,
    showBadge: Boolean,
    contentWidth: Dp,
    contentHeight: Dp,
    modifier: Modifier,
) {
    val bg = lerp(MaterialTheme.colorScheme.surface, color, TOOL_TINT)
    Box(modifier.fillMaxSize().background(bg)) {
        Box(
            Modifier
                .width(contentWidth.coerceAtLeast(1.dp))
                .height(contentHeight.coerceAtLeast(1.dp))
                .padding(10.dp),
        ) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 2, lineHeight = 18.sp)
            if (showBadge) {
                Badge(Modifier.align(Alignment.TopEnd).semantics { contentDescription = "有新成绩" })
            }
            Icon(icon, null, Modifier.align(Alignment.BottomEnd).size(25.dp), tint = color)
        }
    }
}

@Composable
internal fun CampusHome(
    timetable: com.openschedule.core.model.Timetable,
    announcements: List<Announcement>, readIds: Set<String>,
    show: (Announcement) -> Unit, launch: (String) -> Unit, ask: (String) -> Unit,
    refresh: () -> Unit, refreshing: Boolean, campusStatus: String, showTasks: Boolean, unreadScores: Boolean,
    open: (String) -> Unit, consumed: () -> Unit, onImmersiveChange: (Boolean) -> Unit = {},
    pageBackground: Color = Color.White,
    homeScroll: ScrollState = rememberScrollState(),
    noticeSubscriptions: Set<NoticeCategory> = NoticeCategory.entries.toSet(),
    onToggleNoticeCategory: (NoticeCategory) -> Unit = {},
    showNotices: Boolean = false,
    onNoticesConsumed: () -> Unit = {},
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("campus", 0) }
    var pinned by remember { mutableStateOf(pins(prefs.getString("pins", null))) }
    var page by rememberSaveable { mutableStateOf("") }
    var keyword by rememberSaveable { mutableStateOf("") }
    var todoReturn by rememberSaveable { mutableStateOf("") }
    var guide by rememberSaveable { mutableIntStateOf(-1) }
    LaunchedEffect(showTasks) {
        if (showTasks) { guide = -1; todoReturn = ""; page = "待办"; keyword = ""; consumed() }
    }
    LaunchedEffect(showNotices) {
        if (showNotices) { guide = -1; todoReturn = ""; page = "消息"; keyword = ""; onNoticesConsumed() }
    }
    var tasks by remember { mutableStateOf(prefs.getString("tasks", "").orEmpty().lines().filter { it.isNotBlank() }) }
    fun saveTasks(next: List<String>) { tasks = next; prefs.edit().putString("tasks", tasks.joinToString("\n")).apply() }
    val back = { page = ""; keyword = "" }
    BackHandler(page.isNotEmpty() || guide >= 0) { if (guide >= 0) guide = -1 else back() }
    LaunchedEffect(page == "消息" || page == "待办") { onImmersiveChange(page == "消息" || page == "待办") }
    DisposableEffect(Unit) { onDispose { onImmersiveChange(false) } }
    val featured = announcements.firstOrNull { it.pinned } ?: announcements.firstOrNull()
    val select: (CampusTool) -> Unit = { item -> launch(item.key) }
    val scroll = homeScroll
    val pageScroll = rememberScrollState()
    LaunchedEffect(page) { pageScroll.scrollTo(0) }
    val routeKey = when {
        guide >= 0 -> "guide:$guide"
        page == "消息" -> "消息"
        page == "待办" -> "待办"
        else -> page
    }
    // 页内二级页（搜索/编辑/通知/指南详情）也按岱宗式「卡片 → 整页」形变，返回时缩回原处。
    CardZoomHost(
        targetState = routeKey,
        stateKey = { it },
        depthOf = { key ->
            when {
                key.startsWith("guide:") -> 2
                key.isNotEmpty() -> 1
                else -> 0
            }
        },
        modifier = Modifier.fillMaxSize(),
        pageBackground = pageBackground,
        pageBackgroundOf = { route -> if (route == "消息" || route == "待办") Color(0xFFF0F1F2) else pageBackground },
    ) { route ->
        when {
            route.startsWith("guide:") -> GuideList({ guide = -1 }, open, ask, route.removePrefix("guide:").toIntOrNull() ?: 0)
            route == "消息" -> Box(Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }) {
                NoticeCenter(
                    announcements = announcements,
                    readIds = readIds,
                    show = show,
                    refresh = refresh,
                    refreshing = refreshing,
                    campusStatus = campusStatus,
                    tasks = tasks,
                    onOpenTodo = { todoReturn = "消息"; page = "待办" },
                    onBack = back,
                    subscribedCategories = noticeSubscriptions,
                    onToggleCategory = onToggleNoticeCategory,
                )
            }
            route == "待办" -> NoticeTodoPage(
                tasks = tasks,
                onSaveTasks = ::saveTasks,
                onBack = { val target = todoReturn; todoReturn = ""; page = target },
            )
            else -> Column(Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }.verticalScroll(if (route.isEmpty()) scroll else pageScroll)
                .padding(start = 18.dp, top = 16.dp, end = 18.dp, bottom = 138.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when (route) {
                    "查找" -> {
                        CampusTitle("搜索学堂", back)
                        OutlinedTextField(keyword, { keyword = it.take(120) }, Modifier.fillMaxWidth().testTag("campus_search_field"), singleLine = true,
                            placeholder = { Text("搜服务、指南、公告和资料") }, shape = CircleShape)
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            pinned.forEach { id ->
                                val item = tools.first { it.key == id }
                                AssistChip({ select(item) }, { Text(item.title) })
                            }
                        }
                        FilledTonalButton({ ask(keyword) }, Modifier.fillMaxWidth(), enabled = keyword.isNotBlank()) { Text("问小U") }
                        val query = keyword.trim()
                        val results = tools.filter { (it.title + it.hint).contains(query, true) }
                        if (query.isNotEmpty()) ResourceResults(query, results.isEmpty(), announcements, show) { guide = it }
                        ToolTiles(results, 3, unreadScores, select)
                    }
                    "编辑" -> {
                        CampusTitle("常用功能", back)
                        var draft by remember { mutableStateOf(pinned) }
                        Button({ pinned = draft; prefs.edit().putString("pins", draft.joinToString(",")).apply(); back() },
                            enabled = draft.size == 4) { Text("保存（${draft.size}/4）") }
                        tools.forEach { item ->
                            val selected = item.key in draft
                            FilterChip(selected, { draft = if (selected) draft - item.key else draft + item.key },
                                label = { Text(if (selected) "${draft.indexOf(item.key) + 1}  ${item.title}" else item.title) },
                                enabled = selected || draft.size < 4, modifier = Modifier.fillMaxWidth())
                        }
                    }
                    else -> {
                        SchoolHome(
                            announcements = announcements, readIds = readIds, timetable = timetable,
                            unreadScores = unreadScores, tasks = tasks,
                            onSearch = { page = "查找" },
                            onMessages = { page = "消息" },
                            onOpenTodo = { todoReturn = ""; page = "待办" },
                            onOpenTimetable = { launch("timetable") },
                            launch = launch, show = show, onAsk = ask,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ResourceResults(query: String, noTools: Boolean, announcements: List<Announcement>,
                            show: (Announcement) -> Unit, guide: (Int) -> Unit) {
    val context = LocalContext.current.applicationContext
    var materials by remember { mutableStateOf<List<MaterialLink>?>(null) }
    var error by remember { mutableStateOf(false) }
    LaunchedEffect(context) {
        withContext(Dispatchers.IO) { runCatching { MaterialCatalog(context).load() } }
            .onSuccess { materials = it }.onFailure { error = true }
    }
    val articles = guides.withIndex().filter { (_, it) -> it.title.contains(query, true) || it.audience.contains(query, true) }
    val notices = announcements.filter { it.title.contains(query, true) }
    val links = remember(materials, query) { materials.orEmpty().filter { it.matches(query) } }
    if (error) Text("无法读取本机资料，请到资料库重新导入清单。")
    if (noTools && articles.isEmpty() && notices.isEmpty() && links.isEmpty() && materials != null) {
        Text("没有匹配的内容")
    }
    if (articles.isNotEmpty()) {
        Text("办事指南", fontWeight = FontWeight.Bold)
        articles.forEach { (index, item) ->
            ListItem(headlineContent = { Text(item.title) }, supportingContent = { Text(item.audience) },
                modifier = Modifier.clickable { guide(index) })
        }
    }
    if (notices.isNotEmpty()) {
        Text("公告", fontWeight = FontWeight.Bold)
        notices.take(5).forEach { item -> ListItem(headlineContent = { Text(item.title) },
            supportingContent = { Text(item.date) }, modifier = Modifier.clickable { show(item) }) }
    }
    if (links.isNotEmpty()) {
        Text("本机资料 · ${links.size} 条", fontWeight = FontWeight.Bold)
        links.take(5).forEach { MaterialRow(it) }
    }
    if (!noTools) Text("校园服务", fontWeight = FontWeight.Bold)
}
