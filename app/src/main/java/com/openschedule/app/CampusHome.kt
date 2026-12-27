package com.openschedule.app

import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import com.openschedule.core.data.Announcement
import com.openschedule.core.ui.LiquidGlassSurface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate

internal const val STUDY_URL = "https://jyjx.hzau.edu.cn/personal-center"
internal const val PORTAL_URL = "https://portal-paas.hzau.edu.cn/main.html"
internal data class CampusTool(val key: String, val title: String, val icon: ImageVector, val hint: String = "")
internal val sections = linkedMapOf(
    "教务与课程" to listOf(
        CampusTool("timetable", "我的课表", Icons.Rounded.CalendarMonth, "导入 课程"),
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
        CampusTool("rain", "雨课堂", Icons.Rounded.Cloud, "作业"),
        CampusTool("guide", "办事指南", Icons.Rounded.Explore, "报修 请假 证明 转专业 毕业 奖学金"),
        CampusTool("portal", "校园门户", Icons.Rounded.Language),
    ),
    "校园生活" to listOf(
        CampusTool("card", "校园卡", Icons.Rounded.CreditCard, "一卡通 充值 付款码"),
        CampusTool("hzau.mobility", "校车", Icons.Rounded.DirectionsBus, "校巴 充电桩"),
        CampusTool("hzau.venues", "场馆预约", Icons.Rounded.SportsTennis),
        CampusTool("hzau.utilities", "水电缴费", Icons.Rounded.Bolt, "校园网 电费"),
        CampusTool("hzau.affairs", "请假报修", Icons.Rounded.Handyman, "后勤 社团"),
        CampusTool("hzau.health", "健康运动", Icons.AutoMirrored.Rounded.DirectionsRun, "体测 校园跑"),
        CampusTool("hotwater", "热水", Icons.Rounded.WaterDrop),
        CampusTool("phone", "校园黄页", Icons.Rounded.Call, "电话"),
        CampusTool("plugins", "插件管理", Icons.Rounded.Extension),
    ),
    "友友服务" to listOf("校园兼职", "买资料", "二手书", "跑腿", "驾校").mapIndexed { i, name ->
        CampusTool("service$i", name, listOf(Icons.Rounded.Work, Icons.Rounded.Store, Icons.AutoMirrored.Rounded.MenuBook,
            Icons.Rounded.LocalShipping, Icons.Rounded.DirectionsCar)[i], "维护中")
    },
)
private val tools = sections.values.flatten()
private const val DEFAULT_PINS = "card,hzau.freeroom,scores,hzau.mobility"
internal fun pins(raw: String?): List<String> = (raw.orEmpty().split(',') + DEFAULT_PINS.split(','))
    .filter { key -> tools.any { it.key == key } }.distinct().take(4)

@Composable
internal fun tone(index: Int): Color {
    val hues = listOf(0xFF3273D9, 0xFF009978, 0xFF9460D6, 0xFFE58132, 0xFFD95378, 0xFF108DA9)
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
                val color = tone(tools.indexOf(item))
                Box(Modifier.weight(1f).testTag("campus_${item.key}").height(if (columns == 4) 84.dp else 76.dp)
                    .clip(RoundedCornerShape(18.dp)).background(lerp(MaterialTheme.colorScheme.surface, color, 0.115f))
                    .clickable { click(item) }.padding(10.dp)) {
                    Text(item.title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 2, lineHeight = 18.sp)
                    if (item.key == "scores" && unreadScores) {
                        Badge(Modifier.align(Alignment.TopEnd).semantics { contentDescription = "有新成绩" })
                    }
                    if (item.hint == "维护中" || item.key in listOf("phone", "card")) Text("维护中", Modifier.align(Alignment.BottomStart), fontSize = 11.sp)
                    Icon(item.icon, null, Modifier.align(Alignment.BottomEnd).size(25.dp), tint = color)
                }
            }
            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
internal fun CampusHome(
    announcements: List<Announcement>, readIds: Set<String>,
    show: (Announcement) -> Unit, launch: (String) -> Unit, ask: (String) -> Unit,
    refresh: () -> Unit, refreshing: Boolean, campusStatus: String, showTasks: Boolean, unreadScores: Boolean,
    open: (String) -> Unit, consumed: () -> Unit,
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("campus", 0) }
    var pinned by remember { mutableStateOf(pins(prefs.getString("pins", null))) }
    var page by rememberSaveable { mutableStateOf("") }
    var keyword by rememberSaveable { mutableStateOf("") }
    var todo by rememberSaveable { mutableStateOf(false) }
    var guide by rememberSaveable { mutableIntStateOf(-1) }
    LaunchedEffect(showTasks) {
        if (showTasks) { guide = -1; page = "消息"; todo = true; keyword = ""; consumed() }
    }
    var tasks by remember { mutableStateOf(prefs.getString("tasks", "").orEmpty().lines().filter { it.isNotBlank() }) }
    fun saveTasks(next: List<String>) { tasks = next; prefs.edit().putString("tasks", tasks.joinToString("\n")).apply() }
    val back = { page = ""; keyword = "" }
    BackHandler(page.isNotEmpty(), back)
    val featured = announcements.firstOrNull { it.pinned } ?: announcements.firstOrNull()
    val select: (CampusTool) -> Unit = { item -> launch(item.key) }
    val scroll = rememberScrollState()
    val pageScroll = rememberScrollState()
    LaunchedEffect(page) { pageScroll.scrollTo(0) }
    if (guide >= 0) {
        GuideList({ guide = -1 }, open, ask, guide)
        return
    }
    Column(Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }.verticalScroll(if (page.isEmpty()) scroll else pageScroll)
        .padding(start = 18.dp, top = 16.dp, end = 18.dp, bottom = 138.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        when (page) {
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
                FilledTonalButton({ ask(keyword) }, Modifier.fillMaxWidth()) { Text("问小U") }
                val query = keyword.trim()
                val results = tools.filter { (it.title + it.hint).contains(query, true) }
                if (query.isNotEmpty()) ResourceResults(query, results.isEmpty(), announcements, show) { guide = it }
                ToolTiles(results, 3, unreadScores, select)
            }
            "消息" -> {
                CampusTitle("通知中心", back) { IconButton(refresh, enabled = !refreshing) { Icon(Icons.Rounded.Refresh, "刷新公告") } }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FilterChip(!todo, { todo = false }, { Text("公告") })
                    FilterChip(todo, { todo = true }, { Text("待办 · ${tasks.size}") })
                }
                if (todo) {
                    OutlinedTextField(keyword, { keyword = it.lineSequence().first().take(120) }, Modifier.fillMaxWidth(), singleLine = true,
                        placeholder = { Text("添加待办") }, trailingIcon = {
                            IconButton({ saveTasks((tasks + keyword.trim()).distinct()); keyword = "" }, enabled = keyword.isNotBlank()) {
                                Icon(Icons.Rounded.Add, "添加")
                            }
                        })
                    if (tasks.isEmpty()) Text("还没有待办")
                    tasks.forEach { task -> key(task) { TaskItem(task) { saveTasks(tasks - task) } } }
                } else {
                    if (refreshing) LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(campusStatus.ifBlank { "网络不可用时保留最近一次公告。" }, style = MaterialTheme.typography.bodySmall)
                    announcements.forEach { item -> ListItem(
                        headlineContent = { Text(item.title, fontWeight = if (item.id in readIds) FontWeight.Normal else FontWeight.Bold) },
                        supportingContent = { Text((if (item.sourceUrl.isEmpty()) "小U" else "华农官网") + " · " + item.date) }, modifier = Modifier.clickable { show(item) }) }
                }
            }
            "编辑" -> {
                CampusTitle("常用功能", back)
                Text("选择四个入口，按勾选顺序排列。")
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
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Surface({ page = "查找" }, Modifier.weight(1f).testTag("campus_search"), shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Row(Modifier.padding(15.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Icons.Rounded.Search, null); Text("搜索校园服务，或问小U", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    IconButton({ page = "消息" }) { BadgedBox(badge = { if (announcements.any { it.id !in readIds } || tasks.isNotEmpty()) Badge() }) {
                        Icon(Icons.Rounded.NotificationsNone, "通知中心")
                    } }
                }
                Spacer(Modifier.height(3.dp))
                LiquidGlassSurface(Modifier.fillMaxWidth().clickable { if (featured != null) show(featured) else page = "消息" }, cornerRadius = 24.dp) {
                    Box(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(tone(0).copy(0.16f), tone(1).copy(0.06f))))) {
                        Icon(Icons.Rounded.Campaign, null, Modifier.align(Alignment.BottomEnd).size(90.dp), tint = tone(0).copy(0.12f))
                        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                            Text("学堂公告    ${featured?.date.orEmpty()}", color = tone(0), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            Text(featured?.title ?: "暂无公告", fontSize = 20.sp, lineHeight = 27.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                CampusTitle("常用功能") { TextButton({ page = "编辑" }) { Text("编辑") } }
                ToolTiles(pinned.map { key -> tools.first { it.key == key } }, 4, unreadScores, select)
                sections.forEach { (name, group) ->
                    Spacer(Modifier.height(6.dp)); CampusTitle(name); ToolTiles(group, 3, unreadScores, select)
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
        Text("没有匹配的内容，可以换个词或问小U。")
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
        if (links.size > 5) Text("仅列出前 5 条，输入更完整的名称可缩小范围。")
    }
    if (!noTools) Text("校园服务", fontWeight = FontWeight.Bold)
}
