package com.openschedule.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.random.Random

/**
 * 属性测试：把“课表问答/提醒/固定入口/图片与密钥处理”这类纯逻辑的硬规则固定下来。
 * 每轮使用固定种子，失败时输出可复现的种子与样本。
 */
class AppPropertyTest {

    private fun check(rounds: Int = 1500, seed: Long = 20261228L, block: (Random, Int) -> Unit) {
        val random = Random(seed)
        repeat(rounds) { index ->
            try {
                block(random, index)
            } catch (e: AssertionError) {
                throw AssertionError("seed=$seed round=$index: ${e.message}", e)
            }
        }
    }

    private fun mondayOf(date: LocalDate) = date.minusDays((date.dayOfWeek.value - 1).toLong())

    private val letters = charArrayOf('一', '二', '三', '四', '五', '六', '日', '天')
    private val prefixes = arrayOf("", "本", "这", "下", "下下", "上")

    @Test fun weekdayQuestionsAlwaysResolveToTheAskedWeekdayAndSensibleWeek() = check { random, _ ->
        val today = LocalDate.of(2024, 1, 1).plusDays(random.nextInt(0, 3000).toLong())
        val prefix = prefixes[random.nextInt(prefixes.size)]
        val letter = letters[random.nextInt(letters.size)]
        val expectedDay = when (letter) { '天' -> DayOfWeek.SUNDAY; else -> DayOfWeek.of("一二三四五六日".indexOf(letter) + 1) }
        val result = lessonQuery("${prefix}周$letter 有什么课", today)
        assertNotNull("应识别：$prefix 周$letter", result)
        val date = result!!.date
        assertEquals("星期几不能被算错：$prefix 周$letter (today=$today)", expectedDay, date.dayOfWeek)
        when (prefix) {
            "" -> {
                assertFalse("不带限定时不能答成过去的日期：周$letter today=$today -> $date", date.isBefore(today))
                assertTrue("不带限定时应是最近的一次：today=$today -> $date", Duration.between(today.atStartOfDay(), date.atStartOfDay()).toDays() <= 6)
            }
            "本", "这" -> assertEquals("说了本周就按本周：today=$today", mondayOf(today), mondayOf(date))
            "下" -> assertEquals("下周应落在一个 ISO 周之后", mondayOf(today).plusWeeks(1), mondayOf(date))
            "下下" -> assertEquals("下下周应落在两个 ISO 周之后", mondayOf(today).plusWeeks(2), mondayOf(date))
            "上" -> assertEquals("上周应落在前一个 ISO 周", mondayOf(today).minusWeeks(1), mondayOf(date))
        }
    }

    @Test fun wholeWeekAndRelativeDayQuestionsKeepTheirOffset() = check { random, _ ->
        val today = LocalDate.of(2024, 1, 1).plusDays(random.nextInt(0, 3000).toLong())
        val prefix = prefixes[random.nextInt(prefixes.size)]
        val offset = when (prefix) { "下下" -> 2L; "下" -> 1L; "上" -> -1L; else -> 0L }
        val whole = lessonQuery("${prefix}周有什么课", today)
        assertNotNull(whole)
        assertTrue("无具体星期应标记为全周", whole!!.wholeWeek)
        assertEquals("整周查询的基准日期偏移错误", today.plusWeeks(offset), whole.date)

        assertEquals(LessonQuery(today.plusDays(1)), lessonQuery("明天的课表", today))
        assertEquals(LessonQuery(today.plusDays(2)), lessonQuery("后天有什么课", today))
        assertEquals(LessonQuery(today.plusDays(-1)), lessonQuery("昨天有课吗", today))
        assertEquals(LessonQuery(today), lessonQuery("今天有课吗", today))
        assertEquals(LessonQuery(today), lessonQuery("今日课表", today))
        // 不是问上课的问题不能误触发课表查询
        listOf("今天上传课件", "下周如何选课", "蹭课是什么意思", "帮我写作业").forEach { assertNull(lessonQuery(it, today)) }
    }

    @Test fun pinnedEntriesAreAlwaysFourDistinctValidKeysAndStable() = check { random, _ ->
        val validKeys = sections.values.flatten().map { it.key }.toSet()
        val defaults = listOf("card", "hzau.freeroom", "scores", "hzau.mobility")
        val pool = validKeys.toList() + listOf("unknown", "", "service0", "  ", "scores")
        val raw = List(random.nextInt(0, 12)) { pool[random.nextInt(pool.size)] }.joinToString(",")
        val tokens = raw.split(',').filter { it.isNotEmpty() }
        val expected = (tokens + defaults).filter { it in validKeys }.distinct().take(4)
        val result = pins(raw)
        assertEquals("固定入口解析结果不符合规则：raw=$raw", expected, result)
        assertEquals(4, result.size)
        assertEquals(result.size, result.distinct().size)
        assertTrue(result.all { it in validKeys })
        assertEquals("再次保存读取必须幂等", result, pins(result.joinToString(",")))
        assertEquals("null 也必须恢复默认四个", defaults, pins(null))
    }

    @Test fun retainedHistoryOnlyKeepsLinesInsideTtlWindowAndPreservesOrder() = check { random, _ ->
        val now = 1_800_000_000_000L + random.nextLong(0, 10_000_000_000L)
        val lines = List(random.nextInt(0, 20)) { i ->
            ChatLine("user", "m$i", now + random.nextLong(-2 * HISTORY_TTL, 2 * HISTORY_TTL))
        }
        val expected = lines.filter { it.at > now - HISTORY_TTL && it.at <= now }
        assertEquals(expected, retained(lines, now))
        assertTrue(retained(lines, now).all { it.at > now - HISTORY_TTL && it.at <= now })
    }

    @Test fun repeatRemindersAlwaysMoveForwardAndKeepWallClock() = check { random, _ ->
        val zones = listOf("Asia/Shanghai", "America/New_York", "Europe/Berlin", "Australia/Sydney")
        val zone = ZoneId.of(zones[random.nextInt(zones.size)])
        val month = listOf(1, 3, 6, 10, 11)[random.nextInt(5)]
        val day = random.nextInt(1, 28)
        val hour = random.nextInt(4, 22) // 避开各时区 02:00–03:00 的夏令时跳变缺口
        val minute = random.nextInt(0, 60)
        val first = ZonedDateTime.of(2026, month, day, hour, minute, 0, 0, zone).toInstant().toEpochMilli()
        val now = first + random.nextLong(0, 40L * 24 * 3600_000)

        assertNull(Repeat.ONCE.next(first, zone, now))

        val original = Instant.ofEpochMilli(first).atZone(zone)
        val nextDaily = Repeat.DAILY.next(first, zone, now)
        assertNotNull(nextDaily)
        assertTrue("每天的提醒必须晚于当前时间", nextDaily!! > now)
        val daily = Instant.ofEpochMilli(nextDaily).atZone(zone)
        assertEquals("重复提醒要保持同一钟点", original.toLocalTime(), daily.toLocalTime())
        assertTrue("每天的下一次不应超过约一天", nextDaily - now <= 26L * 3600_000)

        val nextWeekly = Repeat.WEEKLY.next(first, zone, now)
        assertNotNull(nextWeekly)
        assertTrue("每周的提醒必须晚于当前时间", nextWeekly!! > now)
        val weekly = Instant.ofEpochMilli(nextWeekly).atZone(zone)
        assertEquals("每周的提醒要保持原星期几", original.dayOfWeek, weekly.dayOfWeek)
        assertEquals("每周的提醒要保持同一钟点", original.toLocalTime(), weekly.toLocalTime())
        assertTrue("每周的下一次不应超过约一周", nextWeekly - now <= 8L * 24 * 3600_000)

        // 触发后再排下一次必须继续向后走，不能原地重复触发
        val following = Repeat.DAILY.next(first, zone, nextDaily)
        assertNotNull(following)
        assertTrue(following!! > nextDaily)
    }

    @Test fun reminderAtKeepsSelectedCalendarDayAndTime() = check { random, _ ->
        val zones = listOf("Asia/Shanghai", "America/New_York", "Europe/Berlin")
        val zone = ZoneId.of(zones[random.nextInt(zones.size)])
        val date = LocalDate.of(2026, 1, 1).plusDays(random.nextInt(0, 1500).toLong())
        val time = LocalTime.of(random.nextInt(4, 22), random.nextInt(0, 60))
        val at = reminderAt(date, time, zone)
        val back = Instant.ofEpochMilli(at).atZone(zone)
        assertEquals("提醒应落在所选日期", date, back.toLocalDate())
        assertEquals("提醒应落在所选时间", time, back.toLocalTime())
        assertTrue(at >= date.atStartOfDay(zone).toInstant().toEpochMilli())
        assertTrue(at < date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
    }

    @Test fun modelUrlNeverLeaksKeyAndRejectsUnsafeShapes() = check(rounds = 800) { random, _ ->
        val host = listOf("api.example.org", "llm.test.dev", "gateway.school.edu.cn")[random.nextInt(3)]
        val path = listOf("", "/v1", "/openai/v1/")[random.nextInt(3)]
        val base = "https://$host$path"
        val model = "m-${random.nextInt(1000)}"
        val key = "sk-test-${random.nextInt(100000, 999999)}"
        Provider.entries.forEach { provider ->
            val config = ModelConfig(provider, base, model, key)
            val url = config.url()
            assertNotNull("合法配置应生成地址：$provider $base", url)
            assertTrue(url!!.startsWith("https://"))
            assertFalse("密钥绝不能出现在 URL 里", url.contains(key))
            val suffix = when (provider) {
                Provider.OPENAI -> "chat/completions"
                Provider.CLAUDE -> "messages"
                Provider.GEMINI -> "models/$model:generateContent"
            }
            assertTrue("地址应以 $suffix 结尾：$url", url.endsWith("/$suffix"))
            assertEquals("已经包含完整路径时不应重复拼接", url, ModelConfig(provider, url, model, key).url())
        }
        assertNull(ModelConfig(Provider.OPENAI, "http://$host$path", model, key).url())
        assertNull(ModelConfig(Provider.OPENAI, "$base?x=1", model, key).url())
        assertNull(ModelConfig(Provider.OPENAI, "$base#frag", model, key).url())
        assertNull(ModelConfig(Provider.OPENAI, "https://user:pass@$host$path", model, key).url())
        assertNull(ModelConfig(Provider.CLAUDE, base, "", key).url())
        assertNull(ModelConfig(Provider.CLAUDE, base, model, "").url())
        assertNull(ModelConfig(Provider.GEMINI, base, "../$model", key).url())
        assertNotEquals(problemFor(401), problemFor(429))
        assertTrue(problemFor(307).contains("跳转"))
    }
}
