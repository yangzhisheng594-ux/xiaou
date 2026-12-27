package com.openschedule.core.data

import kotlinx.serialization.Serializable

@Serializable
data class ScoreSnapshot(
    val rows: List<LionScoreItem> = emptyList(),
    val checkedAt: Long = 0,
    val attemptedAt: Long = 0,
    val enabled: Boolean = false,
    val unread: Boolean = false,
    val failed: Boolean = false,
    val lastError: String = "",
) {
    internal fun due(now: Long) = enabled && (attemptedAt <= 0 || now < attemptedAt || now - attemptedAt >= 6 * 3600_000L)

    internal fun refreshed(next: List<LionScoreItem>, now: Long): ScoreSnapshot {
        // Compare sets of distinct graded rows. Reordered, reformatted, removed or duplicated identical rows do not alert.
        val before = gradedRows(rows)
        val after = gradedRows(next)
        val changed = checkedAt != 0L && after.any { it !in before }
        return copy(rows = next, checkedAt = now, attemptedAt = now, unread = unread || changed, failed = false, lastError = "")
    }

    internal fun failedAt(now: Long, reason: String) = copy(
        attemptedAt = now,
        failed = true,
        lastError = reason.trim().take(MAX_ERROR_LENGTH),
    )

    private companion object {
        const val MAX_ERROR_LENGTH = 200

        fun gradedRows(items: List<LionScoreItem>) = items
            .filter { it.rawScore.isNotBlank() }
            .mapTo(HashSet()) { it.copy(rawScore = it.score?.toString() ?: it.rawScore.trim()) }
    }
}
