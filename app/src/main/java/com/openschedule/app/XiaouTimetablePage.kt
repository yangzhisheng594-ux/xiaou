package com.openschedule.app

import android.app.DatePickerDialog
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerSnapDistance
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openschedule.core.data.TimetableStore
import com.openschedule.core.model.AppSettings
import com.openschedule.core.model.Course
import com.openschedule.core.model.CourseSlot
import com.openschedule.core.model.Timetable
import com.openschedule.core.model.WeekMath
import com.openschedule.core.ui.LiquidGlassTabBar
import com.openschedule.core.ui.LocalFloatingNavSpace
import com.openschedule.feature.timetable.CourseEditorSheet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.temporal.ChronoUnit

// ────────────────────────────────────────────── 课表首页（资料库课表样式迁移） ──

private val BlockPalette = listOf(
    0xFF8C97D9, 0xFF7FB0DC, 0xFF7FC4A8, 0xFFE0A46A, 0xFFD88FA6, 0xFF9C8AD6,
    0xFF6FB7B4, 0xFFE28B6F, 0xFF84A6D8, 0xFFB294D8, 0xFF78B8CE, 0xFFD6A06A,
).map { Color(it) }

private fun blockColor(course: Course): Color =
    course.customColor?.let { Color(it.toInt()) }
        ?: BlockPalette[course.color.takeIf { it in BlockPalette.indices } ?: (course.id.hashCode().mod(BlockPalette.size))]

internal data class TimetableBlock(val course: Course, val slot: CourseSlot, val col: Int, val cols: Int)

/** 同一格里如果有多门课重叠，按列并排显示（资料库课表同款处理）。 */
internal fun layoutTimetableBlocks(courses: List<Course>, week: Int, day: Int): List<TimetableBlock> {
    data class Raw(val course: Course, val slot: CourseSlot, val col: Int)
    val raw = mutableListOf<Raw>()
    val colEnds = mutableListOf<Int>()
    val all = courses.flatMap { c -> c.effectiveSlots.filter { it.day == day && it.occursIn(week, c.weeks) }.map { c to it } }
        .sortedWith(compareBy({ it.second.startPeriod }, { it.second.endPeriod }))
    all.forEach { (course, slot) ->
        var placed = -1
        for (i in colEnds.indices) {
            if (colEnds[i] < slot.startPeriod) { placed = i; break }
        }
        if (placed < 0) { colEnds += slot.endPeriod; placed = colEnds.lastIndex } else colEnds[placed] = slot.endPeriod
        raw += Raw(course, slot, placed)
    }
    return raw.map { r ->
        val overlapping = raw.filter { o -> o.slot.startPeriod <= r.slot.endPeriod && r.slot.startPeriod <= o.slot.endPeriod }
        TimetableBlock(r.course, r.slot, r.col, (overlapping.maxOfOrNull { it.col } ?: 0) + 1)
    }
}

private fun mondayOf(date: LocalDate): LocalDate = date.minusDays((date.dayOfWeek.value - 1).toLong())

private fun compressWeeks(weeks: Set<Int>, totalWeeks: Int): String {
    if (weeks.isEmpty()) return "每周"
    val sorted = weeks.filter { it in 1..maxOf(totalWeeks, weeks.maxOrNull() ?: 0) }.sorted()
    if (sorted.isEmpty()) return "每周"
    val parts = mutableListOf<String>()
    var start = sorted.first(); var prev = start
    for (w in sorted.drop(1)) {
        if (w == prev + 1) { prev = w; continue }
        parts += if (start == prev) "$start" else "$start-$prev"
        start = w; prev = w
    }
    parts += if (start == prev) "$start" else "$start-$prev"
    return "第" + parts.joinToString("、") + "周"
}

private fun periodNow(periods: List<com.openschedule.core.model.Period>, now: java.time.LocalTime): Int {
    val minutes = now.hour * 60 + now.minute
    val active = periods.firstOrNull { p ->
        val end = p.end.split(":").let { it.getOrNull(0)?.toIntOrNull()?.times(60)?.plus(it.getOrNull(1)?.toIntOrNull() ?: 0) ?: 0 }
        minutes <= end
    }
    return active?.index ?: periods.lastOrNull()?.index ?: 1
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun XiaouTimetablePage(
    table: Timetable,
    settings: AppSettings,
    store: TimetableStore,
    onOpenImport: () -> Unit,
    onLogin: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var now by remember { mutableStateOf(LocalDate.now()) }
    LaunchedEffect(Unit) { while (true) { now = LocalDate.now(); delay(30_000) } }

    val anchor = remember(table.semesterStart) { WeekMath.parseDate(table.semesterStart) }
    val baseMonday = remember(anchor, now) {
        anchor?.let { it.minusDays((it.dayOfWeek.value - 1).toLong()) } ?: mondayOf(now)
    }
    val maxWeek = remember(table) {
        val fromCourses = table.courses.flatMap { c -> c.effectiveSlots.flatMap { s -> s.weeks.ifEmpty { c.weeks } } }.maxOrNull() ?: 1
        maxOf(1, table.totalWeeks, fromCourses)
    }
    val currentWeek = remember(anchor, baseMonday, now, maxWeek) {
        (Math.floorDiv(ChronoUnit.DAYS.between(baseMonday, mondayOf(now)), 7L).toInt() + 1).coerceIn(1, maxWeek)
    }
    fun weekOfDate(date: LocalDate): Int =
        (Math.floorDiv(ChronoUnit.DAYS.between(baseMonday, mondayOf(date)), 7L).toInt() + 1).coerceIn(1, maxWeek)

    val pagerState = key(table.id) {
        rememberPagerState(initialPage = (currentWeek - 1).coerceIn(0, maxWeek - 1), pageCount = { maxWeek })
    }
    var selectedDayIso by rememberSaveable(table.id) { mutableIntStateOf(now.dayOfWeek.value) }
    LaunchedEffect(table.semesterStart, table.id) {
        if (anchor != null) {
            selectedDayIso = now.dayOfWeek.value
            pagerState.scrollToPage((currentWeek - 1).coerceIn(0, maxWeek - 1))
        }
    }
    val visibleWeek = (pagerState.currentPage + 1).coerceIn(1, maxWeek)
    val visibleMonday = baseMonday.plusWeeks((visibleWeek - 1).toLong())
    val selectedDate = visibleMonday.plusDays((selectedDayIso - 1).toLong())
    val isCurrentWeek = visibleWeek == currentWeek
    val periodHint = if (selectedDate == now) periodNow(table.periods, java.time.LocalTime.now()) else 1

    var editorOpen by rememberSaveable { mutableStateOf(false) }
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var detailId by rememberSaveable(table.id) { mutableStateOf<String?>(null) }

    // 左右滑切周：临界阻尼弹簧 + 最多一页，松手只轻轻落位，不回弹乱晃。
    val fling = PagerDefaults.flingBehavior(
        state = pagerState,
        pagerSnapDistance = PagerSnapDistance.atMost(1),
        snapAnimationSpec = spring(dampingRatio = 1f, stiffness = Spring.StiffnessMediumLow),
    )

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            // 顶栏：日期 + 周次切换 与 导入 / 查某天 / 加课（单行不挤、不换行）
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "%04d/%02d/%02d".format(selectedDate.year, selectedDate.monthValue, selectedDate.dayOfMonth),
                        fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color(0xFF15171A),
                        maxLines = 1, softWrap = false,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { scope.launch { pagerState.animateScrollToPage((pagerState.currentPage - 1).coerceAtLeast(0)) } },
                            enabled = visibleWeek > 1, modifier = Modifier.size(24.dp),
                        ) {
                            Icon(Icons.Rounded.ChevronLeft, "上一周", Modifier.size(16.dp),
                                tint = if (visibleWeek > 1) Color(0xFF5F6368) else Color(0xFFD0D3D8))
                        }
                        Text(
                            (if (isCurrentWeek) "" else "非本周 · ") + "第${visibleWeek}周 · ${periodHint}节",
                            fontSize = 12.sp, color = Color(0xFF8A9099), maxLines = 1, softWrap = false,
                        )
                        IconButton(
                            onClick = { scope.launch { pagerState.animateScrollToPage((pagerState.currentPage + 1).coerceAtMost(maxWeek - 1)) } },
                            enabled = visibleWeek < maxWeek, modifier = Modifier.size(24.dp),
                        ) {
                            Icon(Icons.Rounded.ChevronRight, "下一周", Modifier.size(16.dp),
                                tint = if (visibleWeek < maxWeek) Color(0xFF5F6368) else Color(0xFFD0D3D8))
                        }
                    }
                }
                IconButton(onClick = onOpenImport, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Rounded.FileUpload, "导入课表", Modifier.size(22.dp), tint = Color(0xFF5F6368))
                }
                IconButton(onClick = {
                    DatePickerDialog(context, { _, y, m, d ->
                        val picked = LocalDate.of(y, m + 1, d)
                        selectedDayIso = picked.dayOfWeek.value
                        scope.launch { pagerState.animateScrollToPage(weekOfDate(picked) - 1) }
                    }, selectedDate.year, selectedDate.monthValue - 1, selectedDate.dayOfMonth).show()
                }, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Rounded.CalendarMonth, "查询某一天", Modifier.size(22.dp), tint = Color(0xFF5F6368))
                }
                IconButton(onClick = { editingId = null; editorOpen = true }, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Rounded.Add, "手动添加课程", Modifier.size(24.dp), tint = Color(0xFF15171A))
                }
            }
            // 星期条 + 可左右滑的周网格
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxWidth().weight(1f),
                beyondViewportPageCount = 1,
                flingBehavior = fling,
                overscrollEffect = null,
                key = { it },
            ) { page ->
                val week = page + 1
                val monday = baseMonday.plusWeeks((week - 1).toLong())
                Column(Modifier.fillMaxSize()) {
                    WeekdayStrip(
                        week = week,
                        monday = monday,
                        selectedDayIso = selectedDayIso,
                        today = now,
                        onSelectDay = { selectedDayIso = it },
                    )
                    if (table.courses.isEmpty()) {
                        EmptyTimetable(onOpenImport = onOpenImport, onAdd = { editingId = null; editorOpen = true }, onLogin = onLogin)
                    } else {
                        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = LocalFloatingNavSpace.current + 24.dp)) {
                            WeekCanvas(
                                table = table,
                                week = week,
                                onCourseClick = { course -> detailId = course.id },
                            )
                            Spacer(Modifier.height(12.dp))
                        }
                    }
                }
            }
        }

        if (!isCurrentWeek && table.courses.isNotEmpty()) {
            Surface(
                onClick = {
                    selectedDayIso = now.dayOfWeek.value
                    scope.launch { pagerState.animateScrollToPage((currentWeek - 1).coerceIn(0, maxWeek - 1)) }
                },
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = LocalFloatingNavSpace.current + 4.dp),
                shape = CircleShape,
                color = Color(0xFF2563EB),
                shadowElevation = 6.dp,
            ) {
                Text("切回本周", Modifier.padding(horizontal = 18.dp, vertical = 10.dp), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }

    if (editorOpen) {
        CourseEditorSheet(
            timetable = table,
            settings = settings,
            initial = editingId?.let { id -> table.courses.firstOrNull { it.id == id } },
            defaultDay = selectedDayIso.coerceIn(1, 7),
            defaultPeriod = periodHint,
            onDismiss = { editorOpen = false; editingId = null },
            onSave = { course ->
                store.update { current ->
                    val exists = current.courses.any { it.id == course.id }
                    current.copy(courses = if (exists) current.courses.map { if (it.id == course.id) course else it } else current.courses + course)
                }
                editorOpen = false; editingId = null
            },
            onDelete = { course ->
                store.update { current -> current.copy(courses = current.courses.filterNot { it.id == course.id }) }
                CourseFiles.deleteAll(context, course.id)
                editorOpen = false; editingId = null
            },
        )
    }

    table.courses.firstOrNull { it.id == detailId }?.let { course ->
        CourseDetailSheet(
                course = course,
                table = table,
                onDismiss = { detailId = null },
                onEdit = { editingId = course.id; detailId = null; editorOpen = true },
                onDelete = {
                    store.update { current -> current.copy(courses = current.courses.filterNot { it.id == course.id }) }
                    CourseFiles.deleteAll(context, course.id)
                    detailId = null
                },
        )
    }
}

@Composable
private fun WeekdayStrip(week: Int, monday: LocalDate, selectedDayIso: Int, today: LocalDate, onSelectDay: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(58.dp).background(Color(0xFFEDF0EF)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 左上角（「周一」旁边）显示当前第几周
        Box(Modifier.width(44.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
            Text("第${week}周", color = Color(0xFF1D7AF2), fontSize = 11.sp, fontWeight = FontWeight.Bold, lineHeight = 13.sp, textAlign = TextAlign.Center)
        }
        for (day in 1..7) {
            val date = monday.plusDays((day - 1).toLong())
            val selected = day == selectedDayIso
            val interaction = remember { MutableInteractionSource() }
            Column(
                Modifier.weight(1f).fillMaxHeight().clickable(interactionSource = interaction, indication = null) { onSelectDay(day) },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    WeekMath.dayLabel(day), fontSize = 13.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = if (selected) Color(0xFF1D7AF2) else Color(0xFF3C4043),
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    "${date.monthValue}/${date.dayOfMonth}", fontSize = 11.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (selected) Color(0xFF1D7AF2) else if (date == today) Color(0xFF1D7AF2) else Color(0xFF8A9099),
                )
            }
        }
    }
}

@Composable
private fun EmptyTimetable(onOpenImport: () -> Unit, onAdd: () -> Unit, onLogin: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(horizontal = 24.dp).padding(bottom = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Rounded.CalendarMonth, null, Modifier.size(44.dp), tint = Color(0xFFB6C0CE))
        Spacer(Modifier.height(10.dp))
        Text("还没有课程", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF1F2329))
        Spacer(Modifier.height(4.dp))
        Text("登录华农账号从教务导入，或手动添加一门课。", fontSize = 12.sp, color = Color(0xFF8A9099), textAlign = TextAlign.Center)
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(
                onClick = onOpenImport, shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 0.dp),
                modifier = Modifier.height(40.dp),
            ) { Text("导入课表", fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
            OutlinedButton(
                onClick = onAdd, shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                modifier = Modifier.height(40.dp),
            ) { Text("手动添加", fontSize = 14.sp) }
            TextButton(onClick = onLogin, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("去登录", fontSize = 14.sp) }
        }
    }
}

@Composable
private fun WeekCanvas(table: Timetable, week: Int, onCourseClick: (Course) -> Unit) {
    val periods = table.periods
    val rowHeight = 58.dp
    val timeColWidth = 44.dp
    val lineColor = Color(0xFFEFF0F2)
    Box(
        Modifier.fillMaxWidth().height(rowHeight * periods.size).drawBehind {
            val rh = rowHeight.toPx(); val tw = timeColWidth.toPx(); val laneW = (size.width - tw) / 7f
            for (i in 0..periods.size) drawLine(lineColor, Offset(0f, i * rh), Offset(size.width, i * rh), 1.dp.toPx())
            for (i in 0..7) {
                val x = tw + i * laneW
                drawLine(lineColor, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
            }
        },
    ) {
        Row(Modifier.fillMaxSize()) {
            Column(Modifier.width(timeColWidth).fillMaxHeight()) {
                periods.forEach { p ->
                    Column(
                        Modifier.fillMaxWidth().height(rowHeight),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text("${p.index}", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF3C4043), lineHeight = 15.sp)
                        Text(p.start, fontSize = 10.sp, color = Color(0xFF9AA0A6), lineHeight = 11.sp)
                        Text(p.end, fontSize = 10.sp, color = Color(0xFF9AA0A6), lineHeight = 11.sp)
                    }
                }
            }
            for (day in 1..7) {
                val blocks = remember(table.courses, week, day) { layoutTimetableBlocks(table.courses, week, day) }
                BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
                    val laneW = maxWidth
                    blocks.forEach { block ->
                        val w = laneW / block.cols
                        val span = (block.slot.endPeriod - block.slot.startPeriod + 1).coerceAtLeast(1)
                        Box(
                            Modifier
                                .offset(x = w * block.col, y = rowHeight * (block.slot.startPeriod - 1))
                                .width(w)
                                .height(rowHeight * span - 1.dp)
                                .padding(horizontal = 1.dp, vertical = 1.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(blockColor(block.course))
                                .clickable { onCourseClick(block.course) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(Modifier.padding(horizontal = 2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    block.course.name, color = Color.White, fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp, lineHeight = 15.sp, textAlign = TextAlign.Center,
                                    maxLines = 3, overflow = TextOverflow.Ellipsis,
                                )
                                if (block.course.location.isNotBlank()) {
                                    Text(
                                        "@${block.course.location}", color = Color.White.copy(alpha = 0.92f),
                                        fontSize = 10.sp, lineHeight = 12.sp, textAlign = TextAlign.Center,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CourseDetailSheet(
    course: Course,
    table: Timetable,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by remember(course.id) { mutableStateOf("全部") }
    var version by remember(course.id) { mutableIntStateOf(0) }
    var confirmDelete by remember { mutableStateOf(false) }
    val tabs = remember { listOf("全部") + CourseFiles.CATEGORIES }
    val targetCategory = if (tab == "全部") "课件" else tab
    val files: List<File> = remember(course.id, tab, version) {
        if (tab == "全部") CourseFiles.CATEGORIES.flatMap { c -> CourseFiles.list(context, course.id, c).map { c to it } }.map { it.second }
        else CourseFiles.list(context, course.id, tab)
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                val copied = withContext(Dispatchers.IO) { CourseFiles.import(context, course.id, targetCategory, uris) }
                version += 1
                android.widget.Toast.makeText(context, if (copied > 0) "已导入 $copied 个文件到「$targetCategory」" else "导入失败，请重试", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }
    val slotsText = course.effectiveSlots.joinToString("、") { s ->
        "${WeekMath.dayLabel(s.day)} 第${s.startPeriod}-${s.endPeriod}节"
    }
    val totalPeriods = course.effectiveSlots.sumOf { it.periodSpan }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFFF7F8FA),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 20.dp).navigationBarsPadding()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp, 34.dp).clip(RoundedCornerShape(5.dp)).background(blockColor(course)))
                Spacer(Modifier.width(10.dp))
                Text(course.name, Modifier.weight(1f), fontSize = 21.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, "关闭") }
            }
            Spacer(Modifier.height(8.dp))
            DetailRow(Icons.Rounded.LocationOn, course.location.ifBlank { "未填写教室" })
            DetailRow(Icons.Rounded.Person, course.teacher.ifBlank { "未填写教师" })
            DetailRow(Icons.Rounded.DateRange, compressWeeks(course.weeks, table.totalWeeks))
            DetailRow(Icons.Rounded.Schedule, "$slotsText · 共${totalPeriods}节")
            if (course.note.isNotBlank()) DetailRow(Icons.Rounded.Notes, course.note)

            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { runCatching { picker.launch(arrayOf("*/*")) }.onFailure { android.widget.Toast.makeText(context, "找不到文件选择器", android.widget.Toast.LENGTH_SHORT).show() } },
                    shape = CircleShape,
                ) {
                    Icon(Icons.Rounded.FileUpload, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("从手机导入文件")
                }
                OutlinedButton(onClick = onEdit, shape = CircleShape) { Text("编辑") }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { confirmDelete = true }) { Text("删除这门课", color = Color(0xFFE5484D)) }
            }

            Spacer(Modifier.height(10.dp))
            val tabTitles = tabs.map { name ->
                val count = if (name == "全部") CourseFiles.CATEGORIES.sumOf { CourseFiles.count(context, course.id, it) } else CourseFiles.count(context, course.id, name)
                if (name == "全部") "全部 ${count}" else "$name${if (count > 0) " $count" else ""}"
            }
            LiquidGlassTabBar(
                titles = tabTitles,
                selectedIndex = tabs.indexOf(tab).coerceAtLeast(0),
                onSelect = { tab = tabs[it] },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(6.dp))
            if (files.isEmpty()) {
                Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                    Text("「$tab」里还没有文件，点上方「从手机导入文件」", fontSize = 13.sp, color = Color(0xFF8A9099), textAlign = TextAlign.Center)
                }
            } else {
                Column(Modifier.fillMaxWidth().heightIn(max = 280.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    files.forEach { file ->
                        val category = file.parentFile?.name.orEmpty()
                        Surface(shape = RoundedCornerShape(14.dp), color = Color.White, onClick = {
                            if (!CourseFiles.open(context, file)) android.widget.Toast.makeText(context, "没有能打开这个文件的应用", android.widget.Toast.LENGTH_SHORT).show()
                        }) {
                            Row(Modifier.fillMaxWidth().padding(start = 12.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.InsertDriveFile, null, Modifier.size(20.dp), tint = Color(0xFF6B7280))
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(file.name, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("$category · ${"%.1f".format(file.length() / 1024f / 1024f)} MB", fontSize = 11.sp, color = Color(0xFF8A9099))
                                }
                                IconButton(onClick = { CourseFiles.delete(context, file); version += 1 }) {
                                    Icon(Icons.Rounded.DeleteOutline, "删除文件", tint = Color(0xFF9AA0A6))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除「${course.name}」？") },
            text = { Text("这门课会从课表移除，已导入的课件、教材、真题和录音也会一起删除。") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete() }) { Text("删除", color = Color(0xFFE5484D)) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun DetailRow(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(18.dp), tint = Color(0xFF6B7280))
        Spacer(Modifier.width(8.dp))
        Text(text, fontSize = 14.sp, color = Color(0xFF303540))
    }
}