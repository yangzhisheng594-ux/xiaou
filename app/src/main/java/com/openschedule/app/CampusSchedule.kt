package com.openschedule.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import com.openschedule.core.model.*
import java.time.LocalDate

internal data class LessonQuery(val date: LocalDate, val wholeWeek: Boolean = false)

internal fun lessonQuery(question: String, today: LocalDate): LessonQuery? {
    if ("课" !in question || "课件" in question || "选课" in question || "蹭课" in question) return null
    val q = question.replace("星期", "周").replace("礼拜", "周").replace("个周", "周")
    val relative = when {
        "后天" in q -> 2L
        "明天" in q || "明日" in q -> 1L
        "昨天" in q -> -1L
        "今天" in q || "今日" in q -> 0L
        else -> null
    }
    if (relative != null) return LessonQuery(today.plusDays(relative))
    val match = Regex("(下下|下|上|本|这)?周([一二三四五六日天])?").find(q)
        ?: return if ("课表" in q) LessonQuery(today) else null
    val offset = when (match.groupValues[1]) { "下下" -> 2L; "下" -> 1L; "上" -> -1L; else -> 0L }
    val prefix = match.groupValues[1]
    val reference = today.plusWeeks(offset)
    val day = match.groupValues[2].replace("天", "日")
    if (day.isEmpty()) return LessonQuery(reference, wholeWeek = true)
    val target = reference.with(java.time.DayOfWeek.of("一二三四五六日".indexOf(day) + 1))
    // 没有“上/本/这/下”限定且该星期已过（如周六问“周一有课吗”）时，问的是下一次，顺延一周。
    // 显式说了“本周/这周”或“上周/下周”时保持字面周次，不改语义。
    return LessonQuery(if (prefix.isEmpty() && target.isBefore(today)) target.plusWeeks(1) else target)
}

internal data class Lesson(val course: Course, val slot: CourseSlot) {
    fun describe(table: Timetable): String {
        val first = table.period(slot.startPeriod)?.start.orEmpty()
        val end = table.period(slot.endPeriod)?.end.orEmpty()
        val time = if (first.isNotEmpty() && end.isNotEmpty()) "$first–$end" else "第${slot.startPeriod}–${slot.endPeriod}节"
        return listOf(WeekMath.dayLabel(slot.day), time, course.location, course.teacher).filter(String::isNotBlank).joinToString("  ")
    }
}

internal fun Timetable.lessons(week: Int?, day: Int? = null): List<Lesson> {
    if (week != null && week !in 1..totalWeeks) return emptyList()
    return courses.flatMap { course -> course.effectiveSlots.filter { slot ->
        (day == null || slot.day == day) && (week == null || slot.occursIn(week, course.weeks))
    }.map { Lesson(course, it) } }.sortedWith(compareBy({ it.slot.day }, { it.slot.startPeriod }, { it.course.name }))
}

@Composable
internal fun CampusSchedule(table: Timetable, manage: () -> Unit, login: () -> Unit, onImport: () -> Unit) {
    var today by remember { mutableStateOf(LocalDate.now()) }
    LaunchedEffect(Unit) { while (true) { today = LocalDate.now(); kotlinx.coroutines.delay(60_000) } }
    val current = WeekMath.parseDate(table.semesterStart)?.let { WeekMath.weekOf(today, it) }
    var mode by rememberSaveable(table.id) { mutableIntStateOf(0) }
    // 只按课表 id 保存翻到的周次：跨午夜时 current 变化不能把用户翻到的第 N 周重置回本周。
    var week by rememberSaveable(table.id) { mutableIntStateOf((current ?: 1).coerceIn(1, table.totalWeeks.coerceAtLeast(1))) }
    LaunchedEffect(table.totalWeeks) { week = week.coerceIn(1, table.totalWeeks.coerceAtLeast(1)) }
    val entries = when (mode) {
        0 -> if (current == null) emptyList() else table.lessons(current, today.dayOfWeek.value)
        1 -> table.lessons(week)
        else -> table.lessons(null)
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        Spacer(Modifier.height(12.dp))
        CampusTitle(table.name) { TextButton(manage) { Text("导入与编辑") } }
        Text("${today.monthValue}月${today.dayOfMonth}日  ${WeekMath.dayLabel(today.dayOfWeek.value)}", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("今日", "第 $week 周", "学期").forEachIndexed { index, label ->
                FilterChip(mode == index, { mode = index }, { Text(label) }, Modifier.weight(1f), shape = CircleShape)
            }
        }
        if (mode == 1) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton({ week-- }, enabled = week > 1) { Text("上一周") }
            TextButton({ current?.let { week = it } }, enabled = current != null && current in 1..table.totalWeeks) { Text("本周") }
            TextButton({ week++ }, enabled = week < table.totalWeeks) { Text("下一周") }
        }
        LazyColumn(contentPadding = PaddingValues(bottom = 140.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (entries.isEmpty()) item {
                ElevatedCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(when {
                        table.courses.isEmpty() -> "还没有课程"
                        mode == 0 && current == null -> "设置开学日期后，就能显示今天的课"
                        mode == 0 && current !in 1..table.totalWeeks -> "今天不在本学期内"
                        mode == 0 -> "今天一节课都没有"
                        else -> "这一周没有课"
                    }, style = MaterialTheme.typography.titleMedium)
                    if (table.courses.isEmpty()) {
                        Text("登录华农账号后从教务导入，也可以手动添加课程。校外请先连接 aTrust。")
                        Row { Button(onImport) { Text("导入课表") }; TextButton(login) { Text("去登录") } }
                    } else if (current == null) TextButton(manage) { Text("管理课表") }
                } }
            }
            items(entries) { lesson ->
                val ink = tone(lesson.course.id.hashCode())
                Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.width(4.dp).height(48.dp).background(ink, CircleShape))
                        Column(Modifier.padding(start = 14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(lesson.course.name, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                            Text(lesson.describe(table), style = MaterialTheme.typography.bodyMedium)
                            if (mode == 2) {
                                val weeks = lesson.slot.weeks.ifEmpty { lesson.course.weeks }
                                Text(if (weeks.isEmpty()) "每周" else "第 ${weeks.sorted().joinToString("、")} 周", color = ink)
                            }
                            if (lesson.course.note.isNotBlank()) Text(lesson.course.note)
                        }
                    }
                }
            }
        }
    }
}
