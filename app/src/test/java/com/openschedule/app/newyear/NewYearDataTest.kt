package com.openschedule.app.newyear

import com.openschedule.app.MaterialLink
import com.openschedule.core.model.Course
import com.openschedule.core.model.CourseSlot
import com.openschedule.core.model.Timetable
import java.io.File
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NewYearDataTest {

    private fun course(
        id: String,
        name: String,
        location: String = "",
        weeks: Set<Int> = emptySet(),
        vararg slots: CourseSlot,
    ) = Course(
        id = id, name = name, location = location,
        day = 1, startPeriod = 1, endPeriod = 1, weeks = weeks, slots = slots.toList(),
    )

    @Test
    fun portraitCountsRealTimetableNumbers() {
        val table = Timetable(
            totalWeeks = 4,
            courses = listOf(
                course(
                    "c1", "高等数学A", "三教 305", setOf(1, 2, 3, 4),
                    CourseSlot(1, 1, 2), CourseSlot(1, 3, 4), CourseSlot(3, 1, 2),
                ),
                course("c2", "中国近现代史纲要", "第四教学楼A101", setOf(1, 2), CourseSlot(2, 5, 6)),
            ),
        )
        val p = portraitOf(table)
        assertEquals(2, p.courseCount)
        assertEquals(28, p.totalPeriods) // (2+2+2)*4 + 2*2
        assertEquals(21, p.totalHours) // 28 节 × 45 分钟
        assertEquals(8, p.heaviestWeek) // 第 1、2 周各 8 节
        assertEquals(1, p.heaviestWeekNo)
        assertEquals(4, p.longestStreak) // 周一的 1-2 与 3-4 合并成 4 连堂
        assertEquals("08:00", p.earliestStart)
        assertEquals("15:40", p.latestEnd)
        assertEquals(2, p.buildingCount)
        assertEquals(4, p.earlyWeeks)
        assertEquals(1, p.busiestDay)
    }

    @Test
    fun portraitOfEmptyTimetableIsSafe() {
        val p = portraitOf(Timetable())
        assertFalse(p.hasData)
        assertEquals(0, p.totalPeriods)
        assertEquals("--:--", p.earliestStart)
        assertEquals(0, p.busiestDay)
        assertEquals("课表还是空的。2027 的第一件事：把课表导进来。", portraitVerdict(p))
    }

    @Test
    fun verdictFollowsPriorityRules() {
        val base = TimetablePortrait(
            courseCount = 6, totalPeriods = 100, totalHours = 75, heaviestWeekNo = 3, heaviestWeek = 20,
            longestStreak = 3, earliestStart = "08:00", latestEnd = "17:40",
            buildingCount = 3, earlyWeeks = 1, busiestDay = 2,
        )
        assertTrue(portraitVerdict(base.copy(courseCount = 2)).contains("只导入了 2 门课"))
        assertTrue(portraitVerdict(base.copy(longestStreak = 4)).contains("连上 4 节"))
        assertTrue(portraitVerdict(base.copy(longestStreak = 3, heaviestWeek = 30)).contains("最狠的一周 30 节"))
        assertTrue(portraitVerdict(base.copy(courseCount = 12)).contains("12 门课"))
        assertTrue(portraitVerdict(base.copy(buildingCount = 5)).contains("5 栋教学楼"))
        assertTrue(portraitVerdict(base.copy(earlyWeeks = 3)).contains("3 个早八"))
        assertTrue(portraitVerdict(base.copy(latestEnd = "21:35")).contains("21:35"))
        assertTrue(portraitVerdict(base).contains("6 门课、100 节"))
    }

    @Test
    fun buildingNameParsesLocation() {
        assertEquals("三教", buildingOf("三教 305"))
        assertEquals("第四教学楼", buildingOf("第四教学楼A101"))
        assertEquals("南湖体育馆", buildingOf("  南湖体育馆  "))
        assertNull(buildingOf("   "))
    }

    @Test
    fun autoFlipOnlyAroundNewYearMidnight() {
        assertFalse(shouldAutoFlip(LocalDateTime.of(2026, 12, 31, 23, 59, 59), false))
        assertTrue(shouldAutoFlip(LocalDateTime.of(2027, 1, 1, 0, 0, 0), false))
        assertTrue(shouldAutoFlip(LocalDateTime.of(2027, 1, 1, 0, 4, 59), false))
        assertFalse(shouldAutoFlip(LocalDateTime.of(2027, 1, 1, 0, 5, 1), false))
        assertFalse(shouldAutoFlip(LocalDateTime.of(2027, 1, 1, 0, 0, 0), true))
    }

    @Test
    fun fireworksAutoTriggerOnlyEveningAndMidnightWindows() {
        assertNull(fireworksAutoTrigger(LocalDateTime.of(2026, 12, 31, 18, 59, 59), false, false))
        assertEquals(
            FireworksAutoTrigger.EVENING,
            fireworksAutoTrigger(LocalDateTime.of(2026, 12, 31, 19, 0, 0), false, false),
        )
        assertNull(fireworksAutoTrigger(LocalDateTime.of(2026, 12, 31, 19, 1, 0), true, false))
        assertNull(fireworksAutoTrigger(LocalDateTime.of(2026, 12, 31, 23, 54, 59), true, false))
        assertEquals(
            FireworksAutoTrigger.MIDNIGHT,
            fireworksAutoTrigger(LocalDateTime.of(2026, 12, 31, 23, 55, 0), true, false),
        )
        assertEquals(
            FireworksAutoTrigger.MIDNIGHT,
            fireworksAutoTrigger(LocalDateTime.of(2027, 1, 1, 0, 5, 0), false, false),
        )
        assertNull(fireworksAutoTrigger(LocalDateTime.of(2027, 1, 1, 0, 5, 0), true, true))
        // 零点窗口已用掉后不再补晚间
        assertNull(fireworksAutoTrigger(LocalDateTime.of(2027, 1, 1, 0, 6, 0), false, true))
        // 零点窗口没打开过，凌晨打开仍可触发一次晚间烟花
        assertEquals(
            FireworksAutoTrigger.EVENING,
            fireworksAutoTrigger(LocalDateTime.of(2027, 1, 1, 0, 6, 0), false, false),
        )
        assertEquals(
            FireworksAutoTrigger.EVENING,
            fireworksAutoTrigger(LocalDateTime.of(2027, 1, 1, 1, 0, 0), false, false),
        )
        assertNull(fireworksAutoTrigger(LocalDateTime.of(2027, 1, 1, 1, 0, 1), false, false))
    }

    @Test
    fun continuationWeekKeeps2026TimetableRunningInto2027WithExams() {
        val table = Timetable(
            semesterStart = "2026-08-31",
            totalWeeks = 18,
            courses = listOf(
                course("c1", "旧课", "", setOf(1, 2, 16), CourseSlot(1, 1, 2)),
                course("exam1", "【考试】组织胚胎学", "", setOf(20), CourseSlot(1, 3, 4)),
            ),
        )
        assertEquals(20, timetableMaxWeek(table))
        assertEquals(20, continuationWeek(table))

        val noEventsAfterNewYear = Timetable(
            semesterStart = "2026-08-31",
            totalWeeks = 20,
            courses = listOf(course("c1", "旧课", "", setOf(1, 16), CourseSlot(1, 1, 2))),
        )
        assertEquals(18, continuationWeek(noEventsAfterNewYear))
        assertEquals(18, continuationWeek(Timetable(semesterStart = "2026-08-31", totalWeeks = 20)))
    }

    @Test
    fun subjectNormalizationAndMatching() {
        assertEquals("农业生态学", normalizeSubject("农业生态学（0802）"))
        assertEquals("高等数学a", normalizeSubject(" 高等数学A "))
        assertEquals("高等数学", subjectStem("高等数学a"))
        assertEquals("微积分", subjectStem("微积分b2"))

        val subjects = listOf("农业生态学", "农业生态学（0802）", "高等数学A", "高等数学", "微积分C", "微积分A", "习概", "毛概")
        assertEquals(listOf("农业生态学", "农业生态学（0802）"), matchSubjects("农业生态学", subjects))
        assertEquals(listOf("高等数学A"), matchSubjects("高等数学A", subjects))
        assertEquals(listOf("微积分C"), matchSubjects("微积分C", subjects))
        assertEquals(listOf("习概"), matchSubjects("习近平新时代中国特色社会主义思想概论", subjects))
        assertEquals(listOf("毛概"), matchSubjects("毛泽东思想和中国特色社会主义理论体系概论", subjects))
        assertTrue(matchSubjects("大学物理A", subjects).isEmpty())
        assertTrue(matchSubjects("", subjects).isEmpty())
    }

    @Test
    fun battleMatchesCourseNamesToMaterialsAndSorts() {
        val links = listOf(
            MaterialLink("农业生态学（0802）", "期末 · 2025 真题", "https://pan.baidu.com/s/a", "", "2026-12-28", 0),
            MaterialLink("农业生态学", "其他 · 笔记", "https://pan.baidu.com/s/b"),
            MaterialLink("高等数学A", "期末 · 2024 · 真题", "https://pan.baidu.com/s/c"),
            MaterialLink("高等数学A", "其他 · 习题", "https://pan.baidu.com/s/d"),
        )
        val s = buildBattle(listOf("农业生态学", "高等数学A", "农业生态学", "渔业发展史"), links)
        assertEquals(3, s.totalCourses)
        assertEquals(2, s.coveredCourses)
        assertEquals(4, s.totalLinks)
        assertEquals("农业生态学", s.rows[0].courseName)
        assertEquals(2, s.rows[0].links)
        assertEquals(1, s.rows[0].examLinks)
        assertEquals("高等数学A", s.rows[1].courseName)
        assertEquals(2, s.rows[1].links)
        assertEquals(1, s.rows[1].examLinks)
        assertEquals("渔业发展史", s.rows[2].courseName)
        assertFalse(s.rows[2].hasMaterials)
    }

    @Test
    fun bundledDrop2026ManifestIsValidAndRealMaterialsMatch() {
        val manifest = listOf(
            File("src/main/assets/minigames/drop2026/manifest.json"),
            File("app/src/main/assets/minigames/drop2026/manifest.json"),
        ).firstOrNull { it.isFile } ?: return
        val rules = com.openschedule.app.games.MinigameRules
        val m = rules.parseManifest(manifest.readText())
        assertEquals("youyou.newyear.drop2026", m?.id)
        assertNull(rules.validateManifest(m!!))
        assertTrue(File(manifest.parentFile, "index.html").isFile)

        // 用真实 materials.json 对真实课名做一遍匹配
        val mats = listOf(
            File("src/main/assets/materials.json"),
            File("app/src/main/assets/materials.json"),
        ).firstOrNull { it.isFile } ?: return
        val rows = com.openschedule.app.parseMaterials(mats.readText())
        val s = buildBattle(listOf("中国近现代史纲要", "高等数学A", "农业生态学", "水产养殖学概论"), rows)
        assertEquals(4, s.totalCourses)
        assertEquals(15, s.rows.first { it.courseName == "中国近现代史纲要" }.links)
        assertEquals(1, s.rows.first { it.courseName == "高等数学A" }.links)
        assertEquals(2, s.rows.first { it.courseName == "农业生态学" }.links)
        assertFalse(s.rows.first { it.courseName == "水产养殖学概论" }.hasMaterials)
    }
}
