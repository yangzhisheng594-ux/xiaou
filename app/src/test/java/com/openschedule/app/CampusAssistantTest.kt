package com.openschedule.app

import com.openschedule.core.model.*
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test

class CampusAssistantTest {
    @Test fun timetableQuestionsDistinguishWeekAndWeekday() {
        val sunday = java.time.LocalDate.of(2026, 12, 27)
        assertEquals(LessonQuery(sunday.plusDays(3)), lessonQuery("下周三有什么课", sunday))
        assertEquals(LessonQuery(sunday.plusDays(1)), lessonQuery("明天的课表", sunday))
        assertEquals(LessonQuery(sunday.plusWeeks(1), true), lessonQuery("下星期课表", sunday))
        assertEquals(LessonQuery(sunday), lessonQuery("星期天上课吗", sunday))
        assertEquals(LessonQuery(sunday.plusDays(5)), lessonQuery("下个星期五有课吗", sunday))
        assertNull(lessonQuery("下周如何选课", sunday))
        assertNull(lessonQuery("今天上传课件", sunday))
    }

    @Test fun pinsRecoverWithoutDuplicates() {
        assertEquals(listOf("guide", "scores", "card", "hzau.freeroom"), pins("unknown,guide,guide,scores"))
        assertEquals(4, pins(null).distinct().size)
    }

    @Test fun perSlotWeeksOverrideCourseWeeksAndRespectTerm() {
        val course = Course("1", "数学", day = 1, startPeriod = 2, endPeriod = 3, weeks = setOf(1, 3),
            slots = listOf(CourseSlot(4, 2, 3), CourseSlot(2, 1, 2, setOf(2))))
        val table = Timetable(totalWeeks = 3, courses = listOf(course))
        assertEquals(listOf(2, 4), table.lessons(null).map { it.slot.day })
        assertEquals(1, table.lessons(2, 2).size)
        assertTrue(table.lessons(2, 4).isEmpty())
        assertEquals(1, table.lessons(3, 4).size)
        assertTrue(table.lessons(0).isEmpty() && table.lessons(4).isEmpty())
    }

    private val sensitive: (String) -> String? = { if (it.contains("密码") || Regex("\\d{6,}").containsMatchIn(it)) "隐私" else null }

    @Test fun campusActionScopeIsExplicit() {
        assertEquals("campus_hzau.freeroom", campusAction("点击空教室", sensitive)?.tag)
        assertEquals("campus_search_field", campusAction("输入高数", sensitive)?.tag)
        listOf("点击付款", "点击登录", "输入密码是12345678", "点击发送", "点击插件管理", "输入").forEach {
            assertNull(campusAction(it, sensitive))
        }
    }

    @Test fun expiryAndSensitiveText() {
        val now = 2 * HISTORY_TTL
        val lines = listOf(now - HISTORY_TTL, now - 1, now, now + 1).map { ChatLine("user", "x", it) }
        assertEquals(lines.slice(1..2), retained(lines, now))
    }

    private fun config(p: Provider, url: String, name: String = "m") = ModelConfig(p, url, name, "test-only")

    @Test fun rejectsAmbiguousUrlsAndInvalidGeminiModel() {
        listOf("http://example.org", "https://a@b.org", "https://a.org/v1?x=y", "https://a.org/#user").forEach {
            assertNull(config(Provider.OPENAI, it).url())
        }
        assertNull(config(Provider.GEMINI, Provider.GEMINI.base, "../bad").url())
        val full = "https://example.org/v1/chat/completions"
        assertEquals(full, config(Provider.OPENAI, "$full/").url())
        assertNotEquals(problemFor(401), problemFor(429))
        assertTrue(problemFor(307).contains("跳转"))
    }

    @Test fun protocolRequestsAttachOnlyLastImageAndKeepAuthOutOfUrl() {
        val messages = listOf(ChatLine("user", "q"), ChatLine("assistant", "a"), ChatLine("user", "picture"))
        Provider.entries.forEach { p ->
            val req = AssistantApi.request(config(p, p.base), "sys", messages, "photo-data")
            assertFalse(req.url.toString().contains("test-only"))
            val body = Buffer().also { req.body!!.writeTo(it) }.readUtf8()
            assertEquals(1, "photo-data".toRegex().findAll(body).count())
            assertNotNull(req.header(listOf("Authorization", "x-api-key", "x-goog-api-key")[p.ordinal]))
        }
    }

    @Test fun readsNativeResponsesAndRejectsEmptyAnswers() {
        assertEquals("ok", AssistantApi.decode(Provider.OPENAI, """{"choices":[{"message":{"content":"ok"}}]}"""))
        assertEquals("ok", AssistantApi.decode(Provider.CLAUDE, """{"content":[{"text":"o"},{"text":"k"}]}"""))
        assertEquals("ok", AssistantApi.decode(Provider.GEMINI, """{"candidates":[{"content":{"parts":[{"text":"ok"}]}}]}"""))
        assertThrows(ChatProblem::class.java) { AssistantApi.decode(Provider.CLAUDE, """{"content":[]}""") }
    }

    @Test fun sharedRulesKeepCampusIdentityAndFactBoundary() {
        val rules = xiaouAssistantRules(java.time.LocalDate.of(2027, 1, 2))
        assertTrue(rules.contains("华中农业大学"))
        assertTrue(rules.contains("2027-01-02"))
        assertTrue(rules.contains("熟悉的朋友"))
        assertTrue(rules.contains("依据"))
        assertTrue(rules.contains("拿不准"))
        assertTrue(rules.contains("不编造"))
    }

    @Test fun appContextOnlyLoadsSectionsQuestionNeeds() {
        assertFalse(needsTimetableContext("你知道我是谁吗"))
        assertFalse(needsAnnouncementContext("你知道我是谁吗"))
        assertFalse(needsMaterialsContext("你知道我是谁吗"))
        assertFalse(needsCoursewareContext("你知道我是谁吗"))
        assertFalse(needsAnnouncementContext("你现在能回复我消息吗"))

        assertTrue(needsTimetableContext("明天有课吗"))
        assertTrue(needsAnnouncementContext("最近有什么通知"))
        assertTrue(needsMaterialsContext("资料库里有高数真题吗"))
        assertTrue(needsCoursewareContext("帮我总结这份雨课堂课件"))
    }

    @Test fun preferenceBlockKeepsLatestTenAndSkipsEmptyNotes() {
        assertEquals("", preferenceBlock(emptyList()))
        assertEquals("", preferenceBlock(listOf(" ", "")))
        val block = preferenceBlock((1..12).map { "偏好$it" })
        assertTrue(block.contains("偏好3"))
        assertTrue(block.contains("偏好12"))
        assertFalse(block.contains("偏好1\n"))
        assertFalse(block.contains("偏好2\n"))
        assertEquals(10, block.lines().count { it.startsWith("· ") })
    }
}
