package com.openschedule.plugin.hzau.calendar

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * 校历数据：华中农业大学 2026—2027 学年第一学期。
 * 学期第 1 周周一为 2026-08-31，共 20 个教学周；寒假 2027-01-16 至 2027-02-20。
 */
object CalendarData {

    const val TITLE = "2026—2027 学年 第一学期"
    const val SUBTITLE = "华农校历（2026-2027-1）"
    const val SEMESTER_START = "2026-08-31"
    const val SEMESTER_END = "2027-01-17"
    const val TOTAL_WEEKS = 20

    enum class EventType(val tag: String) {
        HOLIDAY("放假"),
        EXAM("考试"),
        TEACHING("教学"),
        ACTIVITY("校园"),
    }

    data class Event(
        val startDate: String,
        val endDate: String = startDate,
        val label: String,
        val detail: String = "",
        val type: EventType = EventType.TEACHING,
        val startTime: String = "",
        val endTime: String = "",
    ) {
        val start: LocalDate get() = LocalDate.parse(startDate)
        val end: LocalDate get() = LocalDate.parse(endDate)

        fun contains(date: LocalDate): Boolean =
            !date.isBefore(start) && !date.isAfter(end)
    }

    val events: List<Event> = listOf(
        Event("2026-08-31", "2026-08-31", "老生报到", "9 月 1—4 日学年鉴定", EventType.TEACHING),
        Event("2026-09-01", "2026-09-24", "迎新季", "两季三节 · 新生报到、入学教育与军训", EventType.ACTIVITY),
        Event("2026-09-01", "2026-09-04", "新生报到与入学教育", "9 月 2—4 日入学教育", EventType.TEACHING),
        Event("2026-09-05", "2026-09-24", "本科新生军训", "9 月 5—24 日", EventType.ACTIVITY),
        Event("2026-09-07", "2026-09-07", "老生正式上课", "第 2 周周一", EventType.TEACHING),
        Event("2026-09-23", "2026-09-23", "中国农民丰收节", "校园农耕文化活动", EventType.ACTIVITY),
        Event("2026-09-25", "2026-09-27", "中秋节放假", "9 月 25—27 日", EventType.HOLIDAY),
        Event("2026-09-28", "2026-09-28", "新生正式上课", "第 5 周周一", EventType.TEACHING),
        Event("2026-10-01", "2026-10-07", "国庆节放假", "10 月 2 日建校 128 周年纪念日", EventType.HOLIDAY),
        Event("2026-10-23", "2026-10-24", "第 65 届运动会", "10 月 23—24 日", EventType.ACTIVITY),
        Event("2026-10-31", "2026-10-31", "渔文化节", "水产学院特色节日 · 第十一届渔文化节 13:00—17:00，水产学院教学实习基地", EventType.ACTIVITY),
        Event("2026-11-21", "2026-11-21", "狮山园艺节", "园艺林学学院特色节日 · 果菜花茶药展示与学院嘉年华", EventType.ACTIVITY),
        Event(
            "2026-12-31",
            "2026-12-31",
            "狮山欢乐节",
            "两季三节 · 跨年狂欢会、新年巡游、新年庙会、创意之夜（12 月 31 日守岁迎新年）",
            EventType.ACTIVITY,
        ),
        Event("2027-01-01", "2027-01-03", "元旦放假", "1 月 1—3 日", EventType.HOLIDAY),
        Event("2027-01-16", "2027-02-20", "寒假放假", "腊月初九至正月十五", EventType.HOLIDAY),
        Event("2027-02-06", "2027-02-06", "春节", "农历正月初一", EventType.HOLIDAY),
    )

    /** 华农「两季三节」：学校官方文化品牌（https://www.hzau.edu.cn/info/1034/12594.htm）。 */
    val TWO_SEASONS_THREE_FESTIVALS: List<Triple<String, String, String>> = listOf(
        Triple("毕业季", "6 月", "毕业典礼、毕业巡游、荧光跑"),
        Triple("迎新季", "9 月", "新生报到、入学教育、军训"),
        Triple("狮山读书节", "4 月 23 日", "世界读书日，为期一个月的阅读推广"),
        Triple("狮山艺术节", "每年 5 月", "音乐、舞蹈、绘画、戏剧等艺术展演"),
        Triple("狮山欢乐节", "12 月 31 日", "跨年狂欢、新年巡游、庙会、创意之夜"),
    )

    /** 已核实的院系特色节日（日期为 2026 年实际举办日，其他年份以学院通知为准）。 */
    val COLLEGE_FESTIVALS: List<Triple<String, String, String>> = listOf(
        Triple("园艺林学学院", "狮山园艺节", "2026 年 11 月 21 日 · 园艺林学学院北楼及狮子山广场"),
        Triple("水产学院", "渔文化节", "2026 年 10 月 31 日 · 水产学院教学实习基地"),
    )

    fun eventsOn(date: LocalDate, extraEvents: List<Event> = emptyList()): List<Event> =
        (events + extraEvents).filter { it.contains(date) }

    /** 教学周次（1..20），非教学周返回 null。 */
    fun weekOf(date: LocalDate): Int? {
        val start = runCatching { LocalDate.parse(SEMESTER_START) }.getOrNull() ?: return null
        if (date.isBefore(start)) return null
        val week = (ChronoUnit.DAYS.between(start, date) / 7).toInt() + 1
        return week.takeIf { it in 1..TOTAL_WEEKS }
    }

    /** 距离今天最近的即将到来重要节点（优先考试/放假，或任意节点）。 */
    fun nextMilestone(
        today: LocalDate = LocalDate.now(),
        extraEvents: List<Event> = emptyList(),
    ): Pair<Event, Long>? {
        val upcoming = (events + extraEvents)
            .filter { !it.end.isBefore(today) }
            .sortedBy { it.start }
        val priority = upcoming.firstOrNull {
            it.type == EventType.EXAM || it.type == EventType.HOLIDAY ||
                it.label == "狮山欢乐节" || it.label == "迎新季"
        } ?: upcoming.firstOrNull() ?: return null
        val days = ChronoUnit.DAYS.between(today, priority.start).coerceAtLeast(0L)
        return priority to days
    }
}
