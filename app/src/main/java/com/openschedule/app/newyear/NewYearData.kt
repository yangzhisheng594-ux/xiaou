package com.openschedule.app.newyear

import com.openschedule.app.MaterialLink
import com.openschedule.core.model.Timetable
import com.openschedule.core.model.WeekMath
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

// ─────────────────────────── 2026 课表画像（只依据真实课表数据，不编） ───────────────────────────

data class TimetablePortrait(
    val courseCount: Int,
    val totalPeriods: Int,
    val totalHours: Int,
    val heaviestWeekNo: Int,
    val heaviestWeek: Int,
    val longestStreak: Int,
    val earliestStart: String,
    val latestEnd: String,
    val buildingCount: Int,
    val earlyWeeks: Int,
    val busiestDay: Int,
) {
    val hasData: Boolean get() = courseCount > 0
}

/** 教学楼名：取地点里第一个数字/字母前的部分（「三教 305」→ 三教，「第四教学楼A101」→ 第四教学楼）。 */
internal fun buildingOf(location: String): String? {
    val t = location.trim()
    if (t.isEmpty()) return null
    val head = Regex("^([^\\d\\sA-Za-z\\-—_（(]+)").find(t)?.groupValues?.getOrNull(1)?.trim()
    return head?.takeIf { it.isNotEmpty() } ?: t.take(12)
}

fun portraitOf(table: Timetable): TimetablePortrait {
    val courses = table.courses
    val maxWeek = maxOf(
        1,
        table.totalWeeks,
        courses.flatMap { c -> c.effectiveSlots.flatMap { s -> s.weeks.ifEmpty { c.weeks } } }.maxOrNull() ?: 1,
    )
    val weekly = IntArray(maxWeek + 1)
    val earlyWeeks = HashSet<Int>()
    val buildings = HashSet<String>()
    val dayPeriods = IntArray(8)
    var total = 0
    var longestStreak = 0
    var earliest: String? = null
    var latest: String? = null

    for (c in courses) {
        // 同一门课同一天、同一周内相邻/重叠的节次合并成一段连堂；跨周分开的课不能算进同一次连堂
        c.effectiveSlots.groupBy { it.day }.values.forEach { slots ->
            for (w in 1..maxWeek) {
                val active = slots.filter { it.occursIn(w, c.weeks) }.sortedWith(compareBy({ it.startPeriod }, { it.endPeriod }))
                var start = -1
                var end = -1
                for (s in active) {
                    if (start < 0) {
                        start = s.startPeriod; end = s.endPeriod
                    } else if (s.startPeriod <= end + 1) {
                        end = maxOf(end, s.endPeriod)
                    } else {
                        longestStreak = maxOf(longestStreak, end - start + 1)
                        start = s.startPeriod; end = s.endPeriod
                    }
                }
                if (start > 0) longestStreak = maxOf(longestStreak, end - start + 1)
            }
        }
        for (s in c.effectiveSlots) {
            table.periods.firstOrNull { it.index == s.startPeriod }?.start?.let { t ->
                if (earliest == null || t < earliest!!) earliest = t
            }
            table.periods.firstOrNull { it.index == s.endPeriod }?.end?.let { t ->
                if (latest == null || t > latest!!) latest = t
            }
            if (s.day in 1..7) dayPeriods[s.day] += s.periodSpan
        }
        buildingOf(c.location)?.let { buildings += it }
        for (w in 1..maxWeek) {
            var add = 0
            for (s in c.effectiveSlots) {
                if (s.occursIn(w, c.weeks)) {
                    add += s.periodSpan
                    if (s.startPeriod == 1) earlyWeeks += w
                }
            }
            if (add > 0) {
                weekly[w] += add
                total += add
            }
        }
    }

    var heaviestWeek = 0
    var heaviestWeekNo = 0
    for (w in 1..maxWeek) {
        if (weekly[w] > heaviestWeek) { heaviestWeek = weekly[w]; heaviestWeekNo = w }
    }
    val busiestDay = (1..7).maxByOrNull { dayPeriods[it] }?.takeIf { dayPeriods[it] > 0 } ?: 0

    return TimetablePortrait(
        courseCount = courses.size,
        totalPeriods = total,
        totalHours = (total * 45 + 30) / 60,
        heaviestWeekNo = heaviestWeekNo,
        heaviestWeek = heaviestWeek,
        longestStreak = longestStreak,
        earliestStart = earliest ?: "--:--",
        latestEnd = latest ?: "--:--",
        buildingCount = buildings.size,
        earlyWeeks = earlyWeeks.size,
        busiestDay = busiestDay,
    )
}

/** 本地判词库：按数据命中第一条，不联网、不随机。 */
fun portraitVerdict(p: TimetablePortrait): String = when {
    p.courseCount == 0 -> "课表还是空的。2027 的第一件事：把课表导进来。"
    p.courseCount <= 2 -> "你只导入了 ${p.courseCount} 门课。2027 别再这样。"
    p.longestStreak >= 4 -> "你最长一口气连上 ${p.longestStreak} 节，第 ${p.longestStreak} 节你在，人不在。"
    p.heaviestWeek >= 30 -> "最狠的一周 ${p.heaviestWeek} 节，那一周你只洗了一次头。"
    p.courseCount >= 12 -> "${p.courseCount} 门课，你记住了 4 个老师的脸，和全部 6 个外卖柜的位置。"
    p.buildingCount >= 4 -> "这一年你跑过 ${p.buildingCount} 栋教学楼，微信步数却总在 8000 停住。"
    p.earlyWeeks >= 3 -> "${p.earlyWeeks} 个早八，你成功了 0 次。"
    p.latestEnd >= "21:00" -> "你有课到 ${p.latestEnd}，那之后才是你每天效率最高的时候。"
    else -> "${p.courseCount} 门课、${p.totalPeriods} 节。2027 的课表，还是空的。"
}

// ─────────────────────────── 0 点自动翻页：2027-01-01 00:00~00:05 之间自动触发一次 ───────────────────────────

val NEW_YEAR_FLIP_START: LocalDateTime = LocalDateTime.of(2027, 1, 1, 0, 0, 0)
val NEW_YEAR_FLIP_END: LocalDateTime = LocalDateTime.of(2027, 1, 1, 0, 5, 0)

fun shouldAutoFlip(now: LocalDateTime, alreadyDone: Boolean): Boolean =
    !alreadyDone && !now.isBefore(NEW_YEAR_FLIP_START) && !now.isAfter(NEW_YEAR_FLIP_END)

// ─────────────────────────── 烟花自动触发：19:00–01:00，最多两次（晚间一次 + 零点窗口一次） ───────────────────────────

enum class FireworksAutoTrigger { EVENING, MIDNIGHT }

val NEW_YEAR_FIREWORKS_START: LocalDateTime = LocalDateTime.of(2026, 12, 31, 19, 0, 0)
val NEW_YEAR_FIREWORKS_END: LocalDateTime = LocalDateTime.of(2027, 1, 1, 1, 0, 0)
val NEW_YEAR_MIDNIGHT_START: LocalDateTime = LocalDateTime.of(2026, 12, 31, 23, 55, 0)
val NEW_YEAR_MIDNIGHT_END: LocalDateTime = LocalDateTime.of(2027, 1, 1, 0, 5, 0)

/**
 * 只在跨年窗口内响应「打开 App」：
 * - 23:55–00:05 打开：触发一次零点烟花（即使晚间已经触发过）；
 * - 其余 19:00–01:00 打开：晚间烟花只触发一次；若先触发了零点烟花，不再补晚间。
 */
fun fireworksAutoTrigger(
    now: LocalDateTime,
    eveningDone: Boolean,
    midnightDone: Boolean,
): FireworksAutoTrigger? {
    if (now.isBefore(NEW_YEAR_FIREWORKS_START) || now.isAfter(NEW_YEAR_FIREWORKS_END)) return null
    val inMidnightWindow = !now.isBefore(NEW_YEAR_MIDNIGHT_START) && !now.isAfter(NEW_YEAR_MIDNIGHT_END)
    if (inMidnightWindow) {
        return if (midnightDone) null else FireworksAutoTrigger.MIDNIGHT
    }
    return if (!eveningDone && !midnightDone) FireworksAutoTrigger.EVENING else null
}

/** 课表最大周次（含考试等单周课程）。 */
fun timetableMaxWeek(table: Timetable): Int {
    val fromCourses = table.courses
        .flatMap { c -> c.effectiveSlots.flatMap { s -> s.weeks.ifEmpty { c.weeks } } }
        .maxOrNull() ?: 1
    return maxOf(1, table.totalWeeks, fromCourses)
}

/** 2027 背面默认停在哪一周：从 2027-01-01 所在周起，第一周有课或考试的周。 */
fun continuationWeek(
    table: Timetable,
    fromDate: LocalDate = LocalDate.of(2027, 1, 1),
): Int {
    val maxWeek = timetableMaxWeek(table)
    val anchor = WeekMath.parseDate(table.semesterStart)
    val fromMonday = fromDate.minusDays((fromDate.dayOfWeek.value - 1).toLong())
    val baseMonday = anchor?.minusDays((anchor.dayOfWeek.value - 1).toLong()) ?: fromMonday
    val fromWeek = (Math.floorDiv(ChronoUnit.DAYS.between(baseMonday, fromMonday), 7L).toInt() + 1)
        .coerceIn(1, maxWeek)
    return (fromWeek..maxWeek).firstOrNull { w -> table.courses.any { it.hasSlotIn(w) } } ?: fromWeek
}

// ─────────────────────────── 课表课程名 × materials.json：期末作战图 ───────────────────────────

private val PAREN_RE = Regex("[（(][^）)]*[）)]")
private val SPACE_RE = Regex("\\s+")
private val TAIL_VARIANT_RE = Regex("[a-z0-9]+$")
private val EXAM_RE = Regex("期末|真题")

/** 全角/半角括号、空格、大小写归一：「农业生态学（0802）」→「农业生态学」。 */
internal fun normalizeSubject(raw: String): String {
    var t = raw.trim().lowercase()
    t = PAREN_RE.replace(t, "")
    t = SPACE_RE.replace(t, "")
    return t
}

/** 去掉末尾字母/数字变体：「高等数学a」→「高等数学」，「微积分b2」→「微积分」。 */
internal fun subjectStem(normalized: String): String = TAIL_VARIANT_RE.replace(normalized, "").ifEmpty { normalized }

/** 常见课程全称 → 资料库里的简称（只收确有对应资料的缩写，不乱配）。 */
private val COURSE_ALIASES: Map<String, String> = mapOf(
    "习近平新时代中国特色社会主义思想概论" to "习概",
    "毛泽东思想和中国特色社会主义理论体系概论" to "毛概",
    "马克思主义基本原理" to "马原",
    "马克思主义基本原理概论" to "马原",
)

/** 用一门课的名字去资料库科目里找命中项：全等 → 别名 → 去掉 A/B 变体后全等 → 互相包含（≥2 字）。前一轮命中就不再往后扩。 */
internal fun matchSubjects(courseName: String, subjects: List<String>): List<String> {
    val nc = normalizeSubject(courseName)
    if (nc.isEmpty()) return emptyList()
    val sc = subjectStem(nc)
    val alias = COURSE_ALIASES[nc] ?: COURSE_ALIASES[sc]
    val exact = subjects.filter { normalizeSubject(it) == nc }
    if (exact.isNotEmpty()) return exact
    if (alias != null) {
        val byAlias = subjects.filter {
            val ns = normalizeSubject(it)
            ns == alias || subjectStem(ns) == alias
        }
        if (byAlias.isNotEmpty()) return byAlias
    }
    if (sc.isNotEmpty()) {
        val stemExact = subjects.filter { subjectStem(normalizeSubject(it)) == sc }
        if (stemExact.isNotEmpty()) return stemExact
    }
    if (sc.length < 2) return emptyList()
    return subjects.filter { raw ->
        val ss = subjectStem(normalizeSubject(raw))
        ss.length >= 2 && (ss.contains(sc) || sc.contains(ss))
    }
}

data class CourseBattleRow(
    val courseName: String,
    val subjects: List<String>,
    val links: Int,
    val examLinks: Int,
) {
    val hasMaterials: Boolean get() = links > 0
}

data class BattleSummary(val rows: List<CourseBattleRow>) {
    val totalCourses: Int get() = rows.size
    val coveredCourses: Int get() = rows.count { it.hasMaterials }
    val totalLinks: Int get() = rows.sumOf { it.links }
}

/** 把课表课程名和资料库逐条对上；有资料的排前面，没有的按原顺序排后面。 */
internal fun buildBattle(courseNames: List<String>, rows: List<MaterialLink>): BattleSummary {
    val subjects = rows.map { it.subject }.distinct()
    val seen = HashSet<String>()
    val out = mutableListOf<CourseBattleRow>()
    for (raw in courseNames) {
        val name = raw.trim()
        val key = normalizeSubject(name)
        if (name.isEmpty() || !seen.add(key)) continue
        val matched = matchSubjects(name, subjects)
        val hits = rows.filter { it.subject in matched }
        out += CourseBattleRow(
            courseName = name,
            subjects = matched,
            links = hits.size,
            examLinks = hits.count { EXAM_RE.containsMatchIn(it.name) },
        )
    }
    return BattleSummary(out.sortedWith(compareByDescending<CourseBattleRow> { it.links }.thenByDescending { it.examLinks }))
}
