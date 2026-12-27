package com.openschedule.core.data

import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class ScoreSnapshotTest {
    private val a = LionScoreItem("物理", 3.0, 82.0, "82", "2026-1")
    private val b = LionScoreItem("实训", 1.0, null, "良好", "2026-1")
    private val first = ScoreSnapshot().refreshed(listOf(a, b), 1)

    @Test fun baselineOrderFormattingOrDeletionDoesNotAlert() {
        assertFalse(first.unread)
        assertFalse(first.refreshed(listOf(b, a.copy(rawScore = "82.00")), 2).unread)
        assertFalse(first.refreshed(listOf(a), 3).unread)
        assertFalse(first.refreshed(listOf(a, b, b.copy(rawScore = "")), 4).unread)
    }

    @Test fun correctedGradesAlertButIdenticalDuplicatesDoNot() {
        val next = listOf(a, b.copy(rawScore = "优秀"))
        assertTrue(first.refreshed(next, 2).refreshed(next, 3).unread)
        // 接口把同一门课的同一条记录重复返回（名称/学分/成绩/学期/备注完全相同）不算新成绩。
        assertFalse(first.refreshed(listOf(a, b, a), 4).unread)
        assertTrue(first.refreshed(listOf(a.copy(score = 83.0, rawScore = "83"), b), 5).unread)
        assertTrue(ScoreSnapshot().refreshed(emptyList(), 1).refreshed(listOf(a), 2).unread)
    }

    @Test fun checksRequireOptInAndAreThrottledAcrossRestartsAndErrors() {
        val sixHours = 6L * 3600_000
        assertFalse(first.due(100 * sixHours))
        val failed = first.copy(enabled = true, failed = true, attemptedAt = 123)
        val restored = Json.decodeFromString<ScoreSnapshot>(Json.encodeToString(failed))
        assertEquals(failed, restored)
        assertFalse(restored.due(122 + sixHours))
        assertTrue(restored.due(123 + sixHours))
        assertFalse(restored.refreshed(listOf(a), 124 + sixHours).failed)
    }

    @Test fun failureKeepsItsReasonUntilNextSuccess() {
        val failed = first.failedAt(10, "  教务直连需要学号密码授权，请在「设置」使用学号密码登录一次  ")
        assertTrue(failed.failed)
        assertEquals(10, failed.attemptedAt)
        assertEquals("教务直连需要学号密码授权，请在「设置」使用学号密码登录一次", failed.lastError)
        assertEquals("", failed.refreshed(listOf(a, b), 20).lastError)
        assertEquals(200, first.failedAt(10, "x".repeat(500)).lastError.length)
        // 旧版本持久化的 JSON 没有 lastError 字段，仍能正常读出。
        val legacy = Json.decodeFromString<ScoreSnapshot>("""{"rows":[],"checkedAt":1,"failed":true}""")
        assertEquals("", legacy.lastError)
    }
}
