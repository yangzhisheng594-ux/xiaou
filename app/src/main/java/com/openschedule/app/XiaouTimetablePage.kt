package com.openschedule.app

import android.app.DatePickerDialog
import android.content.Context
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openschedule.app.newyear.MomentShareDialog
import com.openschedule.app.newyear.MomentShareRequest
import com.openschedule.app.newyear.NEW_YEAR_FLIP_END
import com.openschedule.app.newyear.NEW_YEAR_FLIP_START
import com.openschedule.app.newyear.NewYearCards
import com.openschedule.app.newyear.NewYearShare
import com.openschedule.app.newyear.ShareCardDialog
import com.openschedule.app.newyear.buildBattle
import com.openschedule.app.newyear.continuationWeek
import com.openschedule.app.newyear.portraitOf
import com.openschedule.app.newyear.portraitVerdict
import com.openschedule.app.newyear.shouldAutoFlip
import com.openschedule.app.newyear.timetableMaxWeek
import com.openschedule.core.data.CampusAccountStore
import com.openschedule.core.data.TimetableStore
import com.openschedule.core.model.AppSettings
import com.openschedule.core.model.Course
import com.openschedule.core.model.CourseSlot
import com.openschedule.core.model.Timetable
import com.openschedule.core.model.TimetableExamDedup
import com.openschedule.core.model.WeekMath
import com.openschedule.core.ui.LiquidGlassTabBar
import com.openschedule.core.ui.CourseColors
import com.openschedule.core.ui.LocalBrandAccent
import com.openschedule.core.ui.LocalCourseColors
import com.openschedule.core.ui.LocalFloatingNavSpace
import com.openschedule.core.ui.LocalIsDarkTheme
import com.openschedule.core.ui.luminousGlassHalo
import io.github.dzhz.ui.surface.ContinuousCapsule
import io.github.dzhz.ui.surface.rememberRimTouch
import io.github.dzhz.ui.surface.softRim
import io.github.dzhz.ui.surface.trackRimTouch
import com.openschedule.feature.settings.CampusLoginSheet
import com.openschedule.feature.timetable.CourseEditorSheet
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

// ────────────────────────────────────────────── 课表首页（资料库课表样式迁移） ──

private fun contrastContent(bg: Color): Color {
    // 按 WCAG 对比度选黑/白字，而非固定亮度阈值
    val l = bg.luminance()
    val whiteContrast = 1.05f / (l + 0.05f)
    val inkContrast = (l + 0.05f) / 0.05f
    return if (whiteContrast >= inkContrast) Color.White else Color(0xFF17181B)
}

@Composable
private fun blockColors(course: Course): CourseColors {
    val palette = LocalCourseColors.current
    course.customColor?.let { argb ->
        val bg = Color(argb.toInt())
        return CourseColors(bg, contrastContent(bg))
    }
    val index = course.color.takeIf { it in palette.indices } ?: (course.id.hashCode().mod(palette.size))
    return palette[index]
}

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

/** 岱宗实底胶囊：白底 + softRim 上沿柔光 + FloatShade(黑 30%) 柔影，替换旧毛玻璃。 */
@Composable
private fun Modifier.dzhzSoftCapsule(
    shape: Shape,
    fill: Color,
    dark: Boolean,
    elevation: Dp,
): Modifier {
    val rim = rememberRimTouch()
    return graphicsLayer {
        shadowElevation = if (dark) 0f else elevation.toPx()
        ambientShadowColor = Color.Black.copy(alpha = 0.3f)
        spotShadowColor = Color.Black.copy(alpha = 0.3f)
        this.shape = shape
        clip = true
    }
        .softRim(shape, fill, solid = false, dark = dark, touch = rim)
        .trackRimTouch(rim, true)
}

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
    fun minutesOf(text: String): Int? {
        val parts = text.split(":")
        val h = parts.getOrNull(0)?.toIntOrNull() ?: return null
        val m = parts.getOrNull(1)?.toIntOrNull() ?: return null
        return h * 60 + m
    }
    val minutes = now.hour * 60 + now.minute
    val sorted = periods.mapNotNull { p ->
        val start = minutesOf(p.start) ?: return@mapNotNull null
        val end = minutesOf(p.end) ?: return@mapNotNull null
        Triple(p.index, start, end)
    }
    sorted.firstOrNull { minutes in it.second..it.third }?.let { return it.first }
    return sorted.filter { it.second > minutes }.minByOrNull { it.second }?.first
        ?: sorted.maxByOrNull { it.third }?.first
        ?: periods.firstOrNull()?.index ?: 1
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun XiaouTimetablePage(
    table: Timetable,
    settings: AppSettings,
    store: TimetableStore,
    defaultShareName: String = "",
    campusAccountStore: CampusAccountStore? = null,
    onCampusLoggedIn: () -> Unit = {},
    onCampusSyncRequested: () -> Unit = {},
    timetableImporting: Boolean = false,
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

    val latestMaxWeek by rememberUpdatedState(maxWeek)
    val pagerState = key(table.id) {
        rememberPagerState(initialPage = (currentWeek - 1).coerceIn(0, maxWeek - 1), pageCount = { latestMaxWeek })
    }
    LaunchedEffect(maxWeek) {
        if (pagerState.currentPage > maxWeek - 1) pagerState.scrollToPage(maxWeek - 1)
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
    val currentWeekHasEvent = remember(table.courses, currentWeek) {
        table.courses.any { it.hasSlotIn(currentWeek) }
    }
    val nextExamWeek = remember(table.courses, currentWeek, maxWeek) {
        table.courses.asSequence()
            .filter { TimetableExamDedup.isExamCourse(it) }
            .flatMap { c -> (currentWeek..maxWeek).asSequence().filter { w -> c.hasSlotIn(w) } }
            .minOrNull()
    }
    val periodHint = if (selectedDate == now) periodNow(table.periods, java.time.LocalTime.now()) else 1

    var editorOpen by rememberSaveable { mutableStateOf(false) }
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    // 点课表空格「+」时记下点的是哪一天哪一大节，新建课程默认就填这一格的连堂两节
    var editorDay by rememberSaveable { mutableIntStateOf(0) }
    var editorPeriod by rememberSaveable { mutableIntStateOf(0) }
    val openEditorAt: (Int, Int) -> Unit = { day, start -> editorDay = day; editorPeriod = start; editingId = null; editorOpen = true }
    var detailId by rememberSaveable(table.id) { mutableStateOf<String?>(null) }
    var loginSheetOpen by rememberSaveable { mutableStateOf(false) }
    val campusAccount = campusAccountStore?.account?.collectAsStateWithLifecycle()?.value
    val campusAuthorized = campusAccount?.isAuthorized == true

    // ── 狮山欢乐节特别版：2026 翻成 2027 的整页 3D 翻面 + 跨年分享卡（烟花由 App 打开时自动触发） ──
    val newYearPrefs = remember { context.getSharedPreferences("xiaou_newyear", Context.MODE_PRIVATE) }
    val flipAngle = remember { Animatable(0f) }
    var shareCard by remember { mutableStateOf<Bitmap?>(null) }
    var shareCardName by remember { mutableStateOf("小U-分享卡.png") }
    var generatingCard by remember { mutableStateOf(false) }
    var momentShare by remember { mutableStateOf<MomentShareRequest?>(null) }
    suspend fun flipTo2027() {
        if (flipAngle.isRunning) return
        flipAngle.animateTo(180f, tween(680, easing = FastOutSlowInEasing))
    }
    suspend fun flipBackTo2026() {
        if (flipAngle.isRunning) return
        flipAngle.animateTo(0f, tween(600, easing = FastOutSlowInEasing))
    }
    // 元旦 00:00~00:05 之间在课表页自动翻一次（只翻一次，记在本地）
    LaunchedEffect(Unit) {
        while (true) {
            val now = LocalDateTime.now()
            if (shouldAutoFlip(now, newYearPrefs.getBoolean("auto_flip_2027", false))) {
                newYearPrefs.edit().putBoolean("auto_flip_2027", true).apply()
                if (flipAngle.value < 90f) flipTo2027()
                break
            }
            if (now.isAfter(NEW_YEAR_FLIP_END)) break
            val waitMs = if (now.isBefore(NEW_YEAR_FLIP_START)) {
                java.time.Duration.between(now, NEW_YEAR_FLIP_START).toMillis().coerceAtLeast(500L)
            } else {
                500L
            }
            delay(waitMs)
        }
    }

    // 左右滑切周：临界阻尼弹簧 + 最多一页，松手只轻轻落位，不回弹乱晃。
    val fling = PagerDefaults.flingBehavior(
        state = pagerState,
        pagerSnapDistance = PagerSnapDistance.atMost(1),
        snapAnimationSpec = spring(dampingRatio = 1f, stiffness = Spring.StiffnessMediumLow),
    )

    val showingBack by remember { derivedStateOf { flipAngle.value > 90f } }
    val darkPage = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val pageBg = if (darkPage) Color.Black else Color(0xFFF0F1F2)
    val gridCardBg = if (darkPage) MaterialTheme.colorScheme.surface else Color.White
    Box(Modifier.fillMaxSize().background(pageBg)) {
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                rotationY = flipAngle.value
                cameraDistance = 14f * density
            },
        ) {
            if (!showingBack) {
                Column(Modifier.fillMaxSize()) {
                    // 顶栏：第一行日期 + 查某天/跨年翻篇/加课，第二行周次切换；所有按钮保留 48dp 触控区
                    val toolbarInk = MaterialTheme.colorScheme.onBackground
                    val toolbarMuted = MaterialTheme.colorScheme.onSurfaceVariant
                    val toolbarSurface = MaterialTheme.colorScheme.surface
                    Column(Modifier.fillMaxWidth().padding(start = 18.dp, end = 8.dp, top = 6.dp, bottom = 2.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "%04d/%02d/%02d".format(selectedDate.year, selectedDate.monthValue, selectedDate.dayOfMonth),
                                fontSize = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp, color = toolbarInk,
                                maxLines = 1, softWrap = false, modifier = Modifier.weight(1f),
                            )
                            TimetableToolButton(
                                icon = Icons.Rounded.CalendarMonth, label = "查询某一天",
                                iconTint = Color(0xFF16B364), background = toolbarSurface,
                                onClick = {
                                    DatePickerDialog(context, { _, y, m, d ->
                                        val picked = LocalDate.of(y, m + 1, d)
                                        selectedDayIso = picked.dayOfWeek.value
                                        scope.launch { pagerState.animateScrollToPage(weekOfDate(picked) - 1) }
                                    }, selectedDate.year, selectedDate.monthValue - 1, selectedDate.dayOfMonth).show()
                                },
                            )
                            TimetableToolButton(
                                icon = Icons.Rounded.Celebration, label = "查看 2027 课表",
                                iconTint = Color(0xFFF59E0B), background = toolbarSurface,
                                onClick = { scope.launch { flipTo2027() } },
                            )
                            TimetableToolButton(
                                icon = Icons.Rounded.Add, label = "手动添加课程",
                                iconTint = Color(0xFF2F7CF6), background = MaterialTheme.colorScheme.primary,
                                onClick = { editingId = null; editorOpen = true },
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { scope.launch { pagerState.animateScrollToPage((pagerState.currentPage - 1).coerceAtLeast(0)) } },
                                enabled = visibleWeek > 1, modifier = Modifier.size(48.dp),
                            ) {
                                Icon(Icons.Rounded.ChevronLeft, "上一周", Modifier.size(20.dp),
                                    tint = if (visibleWeek > 1) toolbarInk.copy(alpha = 0.72f) else toolbarMuted.copy(alpha = 0.35f))
                            }
                            Box(
                                modifier = Modifier.dzhzSoftCapsule(
                                    shape = ContinuousCapsule,
                                    fill = if (darkPage) Color(0xFF1C1C1E) else Color.White,
                                    dark = darkPage,
                                    elevation = 6.dp,
                                ),
                            ) {
                                Text(
                                    (if (isCurrentWeek) "" else "非本周 · ") + "第${visibleWeek}周 · ${periodHint}节",
                                    Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    fontSize = 12.5.sp, fontWeight = FontWeight.Medium,
                                    color = if (isCurrentWeek) LocalBrandAccent.current else toolbarMuted,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(
                                onClick = { scope.launch { pagerState.animateScrollToPage((pagerState.currentPage + 1).coerceAtMost(maxWeek - 1)) } },
                                enabled = visibleWeek < maxWeek, modifier = Modifier.size(48.dp),
                            ) {
                                Icon(Icons.Rounded.ChevronRight, "下一周", Modifier.size(20.dp),
                                    tint = if (visibleWeek < maxWeek) toolbarInk.copy(alpha = 0.72f) else toolbarMuted.copy(alpha = 0.35f))
                            }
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
                                EmptyTimetable(
                                    campusAuthorized = campusAuthorized,
                                    importing = timetableImporting,
                                    onLoginOrSync = {
                                        if (campusAuthorized) onCampusSyncRequested() else loginSheetOpen = true
                                    },
                                    onAdd = { editingId = null; editorDay = 0; editorPeriod = 0; editorOpen = true },
                                )
                            } else {
                                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = LocalFloatingNavSpace.current + 24.dp)) {
                                    Surface(
                                        shape = RoundedCornerShape(26.dp),
                                        color = gridCardBg,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        WeekCanvas(
                                            table = table,
                                            week = week,
                                            onCourseClick = { course -> detailId = course.id },
                                            onEmptyClick = { day, start -> openEditorAt(day, start) },
                                        )
                                    }
                                    Spacer(Modifier.height(12.dp))
                                }
                            }
                        }
                    }
                }

                if (isCurrentWeek && !currentWeekHasEvent && nextExamWeek != null) {
                    Surface(
                        onClick = {
                            scope.launch {
                                pagerState.animateScrollToPage((nextExamWeek - 1).coerceIn(0, maxWeek - 1))
                            }
                        },
                        modifier = Modifier.align(Alignment.BottomStart)
                            .padding(start = 16.dp, bottom = LocalFloatingNavSpace.current + 4.dp),
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        shadowElevation = 6.dp,
                    ) {
                        Text(
                            "最近考试 · 第${nextExamWeek}周",
                            Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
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
                        color = MaterialTheme.colorScheme.primary,
                        shadowElevation = 6.dp,
                    ) {
                        Text("切回本周", Modifier.padding(horizontal = 18.dp, vertical = 10.dp), color = MaterialTheme.colorScheme.onPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            } else {
                NewYear2027Back(
                    table = table,
                    modifier = Modifier.fillMaxSize().graphicsLayer { rotationY = 180f },
                    onFlipBack = { scope.launch { flipBackTo2026() } },
                    onCourseClick = { course -> detailId = course.id },
                    onPortrait = {
                        if (!generatingCard) {
                            generatingCard = true
                            scope.launch {
                                try {
                                    val p = portraitOf(table)
                                    val v = portraitVerdict(p)
                                    val bmp = withContext(Dispatchers.Default) { NewYearCards.portraitCard(p, v) }
                                    shareCardName = "小U-2026课表画像.png"
                                    shareCard = bmp
                                } finally {
                                    generatingCard = false
                                }
                            }
                        }
                    },
                    onBattle = {
                        if (!generatingCard) {
                            generatingCard = true
                            scope.launch {
                                try {
                                    val rows = withContext(Dispatchers.IO) {
                                        runCatching { MaterialCatalog(context.applicationContext).load() }.getOrElse { emptyList() }
                                    }
                                    val summary = buildBattle(table.courses.map { it.name }, rows)
                                    val bmp = withContext(Dispatchers.Default) { NewYearCards.examBattleCard(summary) }
                                    shareCardName = "小U-期末作战图.png"
                                    shareCard = bmp
                                } finally {
                                    generatingCard = false
                                }
                            }
                        }
                    },
                    onShareMoment = {
                        val examCount = table.courses.count { TimetableExamDedup.isExamCourse(it) }
                        val courseCount = (table.courses.size - examCount).coerceAtLeast(0)
                        momentShare = MomentShareRequest(
                            fileName = "小U-2027课表翻转.png",
                            hint = "海报带你的署名和下载二维码，文案带官网链接；点按钮直接拉起微信发朋友圈",
                            makeCard = { nick -> NewYearCards.timetableFlipCard(context, nick, courseCount, examCount) },
                            makeCaption = { nick -> NewYearShare.captionForTimetableFlip(nick, courseCount, examCount) },
                        )
                    },
                )
            }
        }

        // 烟花已改由 App 打开时按跨年时间窗自动触发（AppShell 根层），此处只保留翻面与分享卡
    }

    shareCard?.let { bmp ->
        ShareCardDialog(
            bitmap = bmp,
            fileName = shareCardName,
            hint = "卡片带二维码，发朋友圈 / 群里，让同学扫码生成自己的",
            onDismiss = { shareCard = null },
        )
    }
    momentShare?.let { request ->
        MomentShareDialog(
            request = request,
            defaultNickname = NewYearShare.displayName(context),
            onDismiss = { momentShare = null },
        )
    }

    if (editorOpen) {
        CourseEditorSheet(
            timetable = table,
            settings = settings,
            initial = editingId?.let { id -> table.courses.firstOrNull { it.id == id } },
            defaultDay = if (editingId == null && editorDay in 1..7) editorDay else selectedDayIso.coerceIn(1, 7),
            defaultPeriod = if (editingId == null && editorPeriod > 0) editorPeriod else periodHint,
            onDismiss = { editorOpen = false; editingId = null; editorDay = 0; editorPeriod = 0 },
            onSave = { course ->
                store.update { current ->
                    val exists = current.courses.any { it.id == course.id }
                    current.copy(courses = if (exists) current.courses.map { if (it.id == course.id) course else it } else current.courses + course)
                }
                editorOpen = false; editingId = null; editorDay = 0; editorPeriod = 0
            },
            onDelete = { course ->
                store.update { current -> current.copy(courses = current.courses.filterNot { it.id == course.id }) }
                CourseFiles.deleteAll(context, course.id)
                editorOpen = false; editingId = null; editorDay = 0; editorPeriod = 0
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

    if (loginSheetOpen && campusAccountStore != null) {
        CampusLoginSheet(
            store = campusAccountStore,
            onDismiss = { loginSheetOpen = false },
            onChanged = {},
            onLoggedIn = onCampusLoggedIn,
        )
    }
}

@Composable
private fun TimetableToolButton(
    icon: ImageVector,
    label: String,
    iconTint: Color,
    background: Color,
    onClick: () -> Unit,
) {
    com.openschedule.core.ui.DzhzGlassIconButton(
        icon = icon,
        contentDescription = label,
        onClick = onClick,
        visualSize = 40.dp,
        iconSize = 20.dp,
        iconTint = iconTint,
    )
}

@Composable
private fun WeekdayStrip(week: Int, monday: LocalDate, selectedDayIso: Int, today: LocalDate, onSelectDay: (Int) -> Unit) {
    val dayInk = MaterialTheme.colorScheme.onSurface
    val dayMuted = MaterialTheme.colorScheme.onSurfaceVariant
    val dark = LocalIsDarkTheme.current
    Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(62.dp)
                .dzhzSoftCapsule(
                    shape = ContinuousCapsule,
                    fill = if (dark) Color(0xFF1C1C1E) else Color.White,
                    dark = dark,
                    elevation = 10.dp,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(56.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
                Text(
                    "${week}周",
                    color = LocalBrandAccent.current,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 19.sp,
                    letterSpacing = (-0.2).sp,
                    maxLines = 1,
                    textAlign = TextAlign.Center,
                )
            }
            Box(
                Modifier
                    .width(1.dp)
                    .height(24.dp)
                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
            )
            for (day in 1..7) {
                val date = monday.plusDays((day - 1).toLong())
                val selected = day == selectedDayIso
                val interaction = remember { MutableInteractionSource() }
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(vertical = 6.dp, horizontal = 1.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent)
                        .selectable(
                            selected = selected,
                            role = Role.Tab,
                            interactionSource = interaction,
                            indication = null,
                        ) { onSelectDay(day) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        WeekMath.dayLabel(day), fontSize = 13.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) MaterialTheme.colorScheme.onPrimary else dayInk.copy(alpha = 0.86f),
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "${date.monthValue}/${date.dayOfMonth}", fontSize = 10.5.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = when {
                            selected -> MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.74f)
                            date == today -> LocalBrandAccent.current
                            else -> dayMuted
                        },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EmptyTimetable(
    campusAuthorized: Boolean,
    importing: Boolean,
    onLoginOrSync: () -> Unit,
    onAdd: () -> Unit,
) {
    Column(
        Modifier.fillMaxSize().padding(horizontal = 24.dp).padding(bottom = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Rounded.CalendarMonth, null, Modifier.size(44.dp), tint = LocalBrandAccent.current.copy(alpha = 0.55f))
        Spacer(Modifier.height(10.dp))
        Text("还没有课程", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onBackground)
        Spacer(Modifier.height(6.dp))
        Text(
            if (campusAuthorized) "点一下直接导入教务课表，连堂两节自动并成一大节"
            else "点一下导入教务课表（首次需登录学号密码）；也可以手动添加",
            fontSize = 14.sp,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = onLoginOrSync,
            enabled = !importing,
            shape = CircleShape,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            if (importing) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
            } else {
                Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
            }
            Spacer(Modifier.width(6.dp))
            Text(if (importing) "正在导入课表…" else "可以导入课表", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(
            onClick = onAdd,
            shape = CircleShape,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("手动添加课表", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun WeekCanvas(
    table: Timetable,
    week: Int,
    onCourseClick: (Course) -> Unit,
    onEmptyClick: (day: Int, startPeriod: Int) -> Unit = { _, _ -> },
) {
    val periods = table.periods
    val ink = MaterialTheme.colorScheme.onBackground
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    // 大节视图：每 2 小节并成一大节（1-2、3-4…），6 行一屏放下，贴合教务连堂排课
    val bigCount = (periods.size + 1) / 2
    val rowHeight = 84.dp
    val timeColWidth = 44.dp
    val lineColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f)
    Box(
        Modifier.fillMaxWidth().height(rowHeight * bigCount).drawBehind {
            val rh = rowHeight.toPx(); val tw = timeColWidth.toPx(); val laneW = (size.width - tw) / 7f
            for (i in 0..bigCount) drawLine(lineColor, Offset(0f, i * rh), Offset(size.width, i * rh), 1.dp.toPx())
            for (i in 0..7) {
                val x = tw + i * laneW
                drawLine(lineColor, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
            }
        },
    ) {
        Row(Modifier.fillMaxSize()) {
            Column(Modifier.width(timeColWidth).fillMaxHeight()) {
                for (big in 0 until bigCount) {
                    val first = periods.getOrNull(big * 2)
                    val last = periods.getOrNull(big * 2 + 1) ?: first
                    Column(
                        Modifier.fillMaxWidth().height(rowHeight),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text("${big + 1}", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = ink.copy(alpha = 0.78f), lineHeight = 15.sp)
                        Text(first?.start.orEmpty(), fontSize = 10.sp, color = muted.copy(alpha = 0.86f), lineHeight = 11.sp)
                        Text(last?.end.orEmpty(), fontSize = 10.sp, color = muted.copy(alpha = 0.86f), lineHeight = 11.sp)
                    }
                }
            }
            for (day in 1..7) {
                val blocks = remember(table.courses, week, day) { layoutTimetableBlocks(table.courses, week, day) }
                BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
                    val laneW = maxWidth
                    // 空格「+」：点一下直接新建课程，默认填这一大节的两小节连堂
                    for (big in 0 until bigCount) {
                        val from = big * 2 + 1
                        val to = (from + 1).coerceAtMost(periods.size.coerceAtLeast(from))
                        val taken = blocks.any { it.slot.startPeriod <= to && from <= it.slot.endPeriod }
                        if (!taken) {
                            Box(
                                Modifier
                                    .offset(y = rowHeight * big)
                                    .width(laneW)
                                    .height(rowHeight)
                                    .clickable(role = Role.Button) { onEmptyClick(day, from) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Rounded.Add, "在第${big + 1}大节添加课程", Modifier.size(18.dp), tint = muted.copy(alpha = 0.28f))
                            }
                        }
                    }
                    blocks.forEach { block ->
                        val colors = blockColors(block.course)
                        val w = laneW / block.cols
                        val start = block.slot.startPeriod.coerceAtLeast(1)
                        val end = block.slot.endPeriod.coerceAtLeast(start)
                        val startBig = (start - 1) / 2
                        val span = ((end - 1) / 2 - startBig + 1).coerceAtLeast(1)
                        // 竖屏每列只有约 45dp：收紧字号换行，让课程全名和教室都能完整露出
                        val tight = w < 56.dp
                        val titleSize = if (tight) (if (span <= 1) 10.5.sp else 11.5.sp) else 12.5.sp
                        val titleLine = if (tight) (if (span <= 1) 12.sp else 13.sp) else 15.sp
                        val locSize = if (tight) 9.5.sp else 10.sp
                        val locLine = if (tight) 10.5.sp else 12.sp
                        val isExam = TimetableExamDedup.isExamCourse(block.course)
                        val baseTitleLines = when {
                            span <= 1 -> 2
                            tight -> if (span == 2) 3 else 4
                            span == 2 -> 2
                            else -> 3
                        }
                        val titleLines = if (isExam && span >= 2) (baseTitleLines + 1).coerceAtMost(4) else baseTitleLines
                        val examName = block.course.name
                            .removePrefix("【考试】").removePrefix("[考试]").trim()
                        val titleText = if (isExam) "考试\n${examName.ifBlank { "安排" }}" else block.course.name
                        val showLocation = block.course.location.isNotBlank()
                        val locLines = if (span <= 1) 2 else 3
                        Box(
                            Modifier
                                .offset(x = w * block.col, y = rowHeight * startBig)
                                .width(w)
                                .height(rowHeight * span - 1.dp)
                                .padding(horizontal = 1.5.dp, vertical = 1.5.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(colors.container)
                                .border(0.6.dp, colors.onContainer.copy(alpha = 0.10f), RoundedCornerShape(14.dp))
                                .clickable(role = Role.Button) { onCourseClick(block.course) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                Modifier.fillMaxSize().padding(horizontal = 1.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Text(
                                    titleText, color = colors.onContainer, fontWeight = FontWeight.Bold,
                                    fontSize = titleSize, lineHeight = titleLine, textAlign = TextAlign.Center,
                                    maxLines = titleLines, overflow = TextOverflow.Ellipsis,
                                )
                                if (showLocation) {
                                    Text(
                                        "@${block.course.location}", color = colors.onContainer.copy(alpha = 0.78f),
                                        fontSize = locSize, lineHeight = locLine, textAlign = TextAlign.Center,
                                        maxLines = locLines, overflow = TextOverflow.Ellipsis,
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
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
    val courseColors = blockColors(course)
    val sheetInk = MaterialTheme.colorScheme.onSurface
    val sheetMuted = MaterialTheme.colorScheme.onSurfaceVariant
    val sheetError = MaterialTheme.colorScheme.error

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 20.dp).navigationBarsPadding()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp, 34.dp).clip(RoundedCornerShape(5.dp)).background(courseColors.onContainer.copy(alpha = 0.62f)))
                Spacer(Modifier.width(10.dp))
                Text(course.name, Modifier.weight(1f), fontSize = 21.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, "关闭") }
            }
            Spacer(Modifier.height(8.dp))
            DetailRow(Icons.Rounded.LocationOn, course.location.ifBlank { "未填写教室" })
            DetailRow(Icons.Rounded.Person, course.teacher.ifBlank { "未填写教师" })
            DetailRow(Icons.Rounded.DateRange, compressWeeks(course.weeks, table.totalWeeks))
            DetailRow(Icons.Rounded.Schedule, "$slotsText · 共${totalPeriods}节")
            if (course.note.isNotBlank()) DetailRow(Icons.AutoMirrored.Rounded.Notes, course.note)

            Spacer(Modifier.height(12.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Button(
                    onClick = { runCatching { picker.launch(arrayOf("*/*")) }.onFailure { android.widget.Toast.makeText(context, "找不到文件选择器", android.widget.Toast.LENGTH_SHORT).show() } },
                    shape = CircleShape,
                ) {
                    Icon(Icons.Rounded.FileUpload, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("从手机导入文件")
                }
                OutlinedButton(onClick = onEdit, shape = CircleShape) { Text("编辑") }
                TextButton(onClick = { confirmDelete = true }) { Text("删除这门课", color = sheetError) }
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
                    Text("「$tab」里还没有文件，点上方「从手机导入文件」", fontSize = 13.sp, color = sheetMuted, textAlign = TextAlign.Center)
                }
            } else {
                Column(Modifier.fillMaxWidth().heightIn(max = 280.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    files.forEach { file ->
                        val category = file.parentFile?.name.orEmpty()
                        Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, onClick = {
                            if (!CourseFiles.open(context, file)) android.widget.Toast.makeText(context, "没有能打开这个文件的应用", android.widget.Toast.LENGTH_SHORT).show()
                        }) {
                            Row(Modifier.fillMaxWidth().padding(start = 12.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.AutoMirrored.Rounded.InsertDriveFile, null, Modifier.size(20.dp), tint = sheetMuted)
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(file.name, fontSize = 14.sp, color = sheetInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("$category · ${"%.1f".format(file.length() / 1024f / 1024f)} MB", fontSize = 11.sp, color = sheetMuted)
                                }
                                IconButton(onClick = { CourseFiles.delete(context, file); version += 1 }) {
                                    Icon(Icons.Rounded.DeleteOutline, "删除文件", tint = sheetMuted)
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
            confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete() }) { Text("删除", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun DetailRow(icon: ImageVector, text: String) {
    val ink = MaterialTheme.colorScheme.onSurface
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(18.dp), tint = muted)
        Spacer(Modifier.width(8.dp))
        Text(text, fontSize = 14.sp, color = ink)
    }
}

/** 翻面后的背面：2027 是 2026 课表的延续（课程 + 考试都在同一张周网格）+ 两张跨年分享卡入口。 */
@Composable
private fun NewYear2027Back(
    table: Timetable,
    modifier: Modifier = Modifier,
    onFlipBack: () -> Unit,
    onCourseClick: (Course) -> Unit,
    onPortrait: () -> Unit,
    onBattle: () -> Unit,
    onShareMoment: () -> Unit,
) {
    val ink = MaterialTheme.colorScheme.onBackground
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val dark = LocalIsDarkTheme.current
    val jan1 = remember { LocalDate.of(2027, 1, 1) }
    val anchor = remember(table.semesterStart) { WeekMath.parseDate(table.semesterStart) }
    val baseMonday = remember(anchor) {
        anchor?.minusDays((anchor.dayOfWeek.value - 1).toLong()) ?: mondayOf(jan1)
    }
    val maxWeek = remember(table) { timetableMaxWeek(table) }
    // 默认停在 2027 年里第一个有课/考试的周，避免翻开只看到空周。
    val preferredWeek = remember(table) { continuationWeek(table) }
    var chosenWeek by rememberSaveable(table.id) { mutableIntStateOf(0) }
    val week = if (chosenWeek in 1..maxWeek) chosenWeek else preferredWeek
    val monday = baseMonday.plusWeeks((week - 1).toLong())
    val sunday = monday.plusDays(6)
    val weekExamCount = remember(table.courses, week) {
        table.courses.count { it.hasSlotIn(week) && TimetableExamDedup.isExamCourse(it) }
    }
    Column(modifier) {
        Row(
            Modifier.fillMaxWidth().padding(start = 18.dp, end = 8.dp, top = 6.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("2027", fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.4).sp, color = ink)
                Text(
                    "2026-2027 学年继续 · 课程和考试同表",
                    fontSize = 12.5.sp, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            TextButton(onClick = onFlipBack) {
                Icon(Icons.Rounded.Undo, null, Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("翻回 2026")
            }
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(bottom = LocalFloatingNavSpace.current + 24.dp),
        ) {
            Spacer(Modifier.height(6.dp))
            Button(
                onClick = onShareMoment,
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            ) {
                Icon(Icons.Rounded.Share, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("分享到朋友圈 · 晒我的 2027 课表", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(onClick = onPortrait, shape = CircleShape, modifier = Modifier.weight(1f)) {
                    Text("2026 课表画像", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
                Button(onClick = onBattle, shape = CircleShape, modifier = Modifier.weight(1f)) {
                    Text("期末作战图", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = { chosenWeek = (week - 1).coerceAtLeast(1) },
                    enabled = week > 1, modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        Icons.Rounded.ChevronLeft, "上一周", Modifier.size(20.dp),
                        tint = if (week > 1) ink.copy(alpha = 0.72f) else muted.copy(alpha = 0.35f),
                    )
                }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        modifier = Modifier.dzhzSoftCapsule(
                            shape = ContinuousCapsule,
                            fill = if (dark) Color(0xFF1C1C1E) else Color.White,
                            dark = dark,
                            elevation = 6.dp,
                        ),
                    ) {
                        Text(
                            "第${week}周 · ${monday.monthValue}/${monday.dayOfMonth}–${sunday.monthValue}/${sunday.dayOfMonth}" +
                                if (weekExamCount > 0) " · 考试${weekExamCount}场" else "",
                            Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            fontSize = 12.5.sp, fontWeight = FontWeight.Medium,
                            color = if (weekExamCount > 0) LocalBrandAccent.current else muted,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                IconButton(
                    onClick = { chosenWeek = (week + 1).coerceAtMost(maxWeek) },
                    enabled = week < maxWeek, modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        Icons.Rounded.ChevronRight, "下一周", Modifier.size(20.dp),
                        tint = if (week < maxWeek) ink.copy(alpha = 0.72f) else muted.copy(alpha = 0.35f),
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            WeekCanvas(table = table, week = week, onCourseClick = onCourseClick)
            Spacer(Modifier.height(10.dp))
            Text(
                when {
                    table.courses.isEmpty() -> "课表里还没有课；登录教务同步后，考试也会自动出现在这里"
                    weekExamCount > 0 -> "考试已按日期排进课表，点卡片查看考场和座位 · 两侧箭头切周"
                    else -> "第${week}周没有考试 · 课程和考试按周延续，点两侧箭头查看其他周"
                },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                textAlign = TextAlign.Center, fontSize = 13.sp, color = muted,
            )
        }
    }
}