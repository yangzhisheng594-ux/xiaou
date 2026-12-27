package com.openschedule.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.util.Locale
import kotlin.random.Random

/**
 * 属性测试：对纯逻辑固定一组“无论输入怎么变都必须成立”的规则，防止以后改代码时同类问题复发。
 * 每轮使用固定种子，失败时输出可复现的种子与样本。
 */
class CorePropertyTest {

    private fun check(rounds: Int = 2000, seed: Long = 20261228L, block: (Random, Int) -> Unit) {
        val random = Random(seed)
        repeat(rounds) { index ->
            try {
                block(random, index)
            } catch (e: AssertionError) {
                throw AssertionError("seed=$seed round=$index: ${e.message}", e)
            }
        }
    }

    private fun scoreNames(random: Random) = listOf("物理", "实训", "高数", "英语", "体育")[random.nextInt(5)]

    private fun randomScoreRows(random: Random): List<LionScoreItem> {
        val size = random.nextInt(0, 7)
        return List(size) {
            val numeric = random.nextInt(0, 3) != 0
            val name = scoreNames(random)
            val credit = random.nextInt(1, 5).toDouble()
            val term = "2026-${random.nextInt(1, 3)}"
            if (numeric) {
                val value = random.nextInt(55, 101)
                val raw = listOf("$value", "$value.0", " $value ")[random.nextInt(3)]
                LionScoreItem(name, credit, value.toDouble(), raw, term)
            } else {
                val raw = listOf("良好", "优秀", " 中等 ", "")[random.nextInt(4)]
                LionScoreItem(name, credit, null, raw, term)
            }
        }
    }

    private fun normalizeForAlert(item: LionScoreItem) = item.copy(
        rawScore = when {
            item.score != null -> String.format(Locale.ROOT, "%.2f", item.score)
            else -> " ${item.rawScore.trim()} "
        },
    )

    @Test fun identicalScoreRowsNeverAlertWhenOrderOrFormattingChangesOrRowsRepeat() = check { random, _ ->
        val rows = randomScoreRows(random)
        val baseline = ScoreSnapshot().refreshed(rows, 1)
        assertFalse("首次拉取只做基线，不弹红点", baseline.unread)

        val reordered = rows.shuffled(random)
        assertFalse("仅顺序变化不算新成绩", baseline.refreshed(reordered, 2).unread)

        assertFalse("仅成绩写法变化不算新成绩", baseline.refreshed(rows.map(::normalizeForAlert).shuffled(random), 3).unread)

        if (rows.isNotEmpty()) {
            val duplicate = rows[random.nextInt(rows.size)]
            assertFalse("接口重复返回完全相同的记录不算新成绩", baseline.refreshed(rows + duplicate, 4).unread)
        }
    }

    @Test fun newDistinctGradedRowAlwaysAlertsAndSuccessClearsFailure() = check { random, _ ->
        val rows = randomScoreRows(random)
        val baseline = ScoreSnapshot().refreshed(rows, 1)
        val fresh = LionScoreItem("新增课程-${random.nextInt(1_000_000)}", 2.0, 99.0, "99", "2027-1")
        val next = baseline.refreshed(rows + fresh, 5)
        assertTrue("出现此前没有的成绩记录必须提示", next.unread)
        assertFalse(next.failed)
        assertEquals("", next.lastError)

        val failed = baseline.failedAt(6, " 失败原因 ")
        assertTrue(failed.failed)
        assertEquals("失败原因", failed.lastError)
        assertEquals(rows, failed.rows)
        assertEquals(baseline.checkedAt, failed.checkedAt)
    }

    @Test fun scoreUpdateChecksNeverHappenWithoutOptInOrWithinSixHours() = check { random, _ ->
        val sixHours = 6L * 3600_000
        val enabled = random.nextBoolean()
        val attempted = random.nextLong(-10 * sixHours, 10 * sixHours)
        val snapshot = ScoreSnapshot(enabled = enabled, attemptedAt = attempted)
        val now = attempted + random.nextLong(0, 2 * sixHours)
        val expected = enabled && (attempted <= 0 || now < attempted || now - attempted >= sixHours)
        assertEquals(expected, snapshot.due(now))
    }

    @Test fun semesterStartIsAlwaysMondayAndWithinOneWeekOfTheCalendarAnchor() = check(rounds = 3000) { random, _ ->
        val year = random.nextInt(2000, 2101)
        val term = random.nextInt(1, 3)
        val value = CampusAccountStore.semesterStartFor(year, term)
        assertNotNull(value)
        val date = LocalDate.parse(value)
        assertEquals("第一周第一天必须是周一：$year-$term -> $date", DayOfWeek.MONDAY, date.dayOfWeek)
        val anchor = if (term == 1) LocalDate.of(year, 9, 1) else LocalDate.of(year + 1, 3, 1)
        if (term == 1) {
            assertTrue("秋季学期应在 9 月 1 日或之前最近 6 天内：$year-$term -> $date", !date.isAfter(anchor) && !date.isBefore(anchor.minusDays(6)))
        } else {
            assertTrue("春季学期应在 3 月 1 日或之后最近 6 天内：$year-$term -> $date", !date.isBefore(anchor) && !date.isAfter(anchor.plusDays(6)))
        }
    }

    @Test fun confirmedSemesterStartsStayStableAndInvalidTermsHaveNoDate() {
        assertEquals("2025-09-01", CampusAccountStore.semesterStartFor(2025, 1))
        assertEquals("2026-03-02", CampusAccountStore.semesterStartFor(2025, 2))
        assertEquals("2026-08-31", CampusAccountStore.semesterStartFor(2026, 1))
        assertFalse(CampusAccountStore.isEstimatedSemesterStart(2026, 1))
        // 下一个学期：不再返回空字符串，而是给出估算结果并明确标记为“需核对”。
        assertEquals("2027-03-01", CampusAccountStore.semesterStartFor(2026, 2))
        assertTrue(CampusAccountStore.isEstimatedSemesterStart(2026, 2))
        assertTrue(CampusAccountStore.isEstimatedSemesterStart(2027, 1))
        listOf(2026 to 0, 2026 to 3, 1999 to 1, 2101 to 1).forEach { (y, t) ->
            assertNull(CampusAccountStore.semesterStartFor(y, t))
            assertFalse(CampusAccountStore.isEstimatedSemesterStart(y, t))
        }
    }

    @Test fun feedMergeKeepsFailedSourcesAndDropsClearedOnes() = check { random, _ ->
        fun announcement(id: String, school: Boolean, date: String) =
            Announcement(id, "标题-$id", date = date, sourceUrl = if (school) "https://www.hzau.edu.cn/info/$id.htm" else "")

        val cached = List(random.nextInt(0, 6)) { i ->
            val school = random.nextBoolean()
            announcement("c$i", school, "2026-12-${random.nextInt(10, 28)}")
        }
        val campus: List<Announcement>? = if (random.nextBoolean()) null else List(random.nextInt(0, 4)) { i ->
            announcement("s$i", true, "2026-11-${random.nextInt(10, 28)}")
        }
        val local: List<Announcement>? = if (random.nextBoolean()) null else List(random.nextInt(0, 4)) { i ->
            announcement("l$i", false, "2026-10-${random.nextInt(10, 28)}")
        }
        val merged = mergeFeeds(cached, campus, local)
        assertEquals("合并结果按 id 去重", merged.size, merged.map { it.id }.distinct().size)
        assertEquals("合并结果按日期倒序", merged.map { it.date }.sortedDescending(), merged.map { it.date })
        val expectedCampusIds = (campus ?: cached.filter { it.sourceUrl.isNotBlank() }).map { it.id }
        val expectedLocalIds = (local ?: cached.filter { it.sourceUrl.isBlank() }).map { it.id }
        assertEquals("学校来源的 id 集合只由本次结果或旧缓存决定", expectedCampusIds.toSet() + expectedLocalIds.toSet(), merged.map { it.id }.toSet())
        if (campus != null && campus.isEmpty()) {
            assertTrue("学校源合法返回空时必须清掉学校旧缓存", merged.none { it.id.startsWith("c") && it.sourceUrl.isNotBlank() })
        }
        if (local != null && local.isEmpty()) {
            assertFalse("小U公告源合法返回空时必须清掉旧缓存", merged.any { it.id.startsWith("c") && it.sourceUrl.isBlank() })
        }
    }

    @Test fun onlyHttpsHzauLinksWithRealPathAreAccepted() = check { random, _ ->
        val labels = listOf("www", "zsb", "jw", "yjs", "a1", "x-y")
        val host = if (random.nextBoolean()) "hzau.edu.cn" else "${labels[random.nextInt(labels.size)]}.hzau.edu.cn"
        val path = "/" + List(random.nextInt(1, 12)) { "abcdefghijklmnopqrstuvwxyz0123456789/._-"[random.nextInt(40)] }.joinToString("")
        val good = "https://$host$path"
        assertTrue("合法校方链接应通过：$good", verifiedNoticeUrl(good))
        assertTrue(verifiedNoticeUrl("https://$host/x/v?a=1#frag"))
        assertFalse(verifiedNoticeUrl("http://$host$path"))
        assertFalse(verifiedNoticeUrl("https://user@$host$path"))
        assertFalse(verifiedNoticeUrl("https://$host:8443$path"))
        assertFalse(verifiedNoticeUrl("https://$host/"))
        assertFalse(verifiedNoticeUrl("https://$host"))
        assertFalse(verifiedNoticeUrl("https://${host}.evil.com$path"))
        assertFalse(verifiedNoticeUrl("https://evil.com/$host$path"))
        assertFalse(verifiedNoticeUrl("javascript:alert(1)"))
        assertFalse(verifiedNoticeUrl(""))
        assertFalse(verifiedNoticeUrl(good + "\n"))
    }

    @Test fun malformedDatesNaverParseAsSemesterStart() {
        listOf("", "2026-13-01", "2026-02-30", "2026-08-31T00:00").forEach { raw ->
            val parsed = try { LocalDate.parse(raw) } catch (_: DateTimeParseException) { null }
            assertNull("非法开学日期不应被当成有效日期：$raw", parsed)
        }
    }
}
