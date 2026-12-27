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
) {
    internal fun due(now: Long) = enabled && (attemptedAt <= 0 || now < attemptedAt || now - attemptedAt >= 6 * 3600_000L)

    internal fun refreshed(next: List<LionScoreItem>, now: Long): ScoreSnapshot {
        // Compare multisets. A reordered or removed row alone is not a new result.
        fun counts(items: List<LionScoreItem>) = items.filter { it.rawScore.isNotBlank() }
            .groupingBy { it.copy(rawScore = it.score?.toString() ?: it.rawScore.trim()) }.eachCount()
        val before = counts(rows)
        val changed = checkedAt != 0L && counts(next).any { (row, count) -> count > before.getOrDefault(row, 0) }
        return copy(rows = next, checkedAt = now, attemptedAt = now, unread = unread || changed, failed = false)
    }
}
