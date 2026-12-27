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

    @Test fun correctedGradesAndAdditionalAttemptsStayUnread() {
        val next = listOf(a, b.copy(rawScore = "优秀"))
        assertTrue(first.refreshed(next, 2).refreshed(next, 3).unread)
        assertTrue(first.refreshed(listOf(a, b, a), 4).unread)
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
}
