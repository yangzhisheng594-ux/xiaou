package com.openschedule.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NoticeSyncTest {
    private fun item(id: String, title: String = "标题", fp: String = "fp1", notified: Boolean = false) = NoticeItem(
        id = id, sourceId = "hzau-www", sourceName = "学校官网", title = title, url = "https://www.hzau.edu.cn/info/$id.htm",
        summary = "", publishedAt = "2027-01-01", fetchedAt = 1L, fingerprint = fp, notified = notified,
    )

    @Test fun mergeSplitsAddedUpdatedUnchanged() {
        val existing = mapOf(
            "a" to item("a", fp = "fp1", notified = true),
            "b" to item("b", fp = "old"),
        )
        val result = mergeNotices(
            existing,
            listOf(item("a", fp = "fp1"), item("b", fp = "new"), item("c"), item("c", fp = "dup"), item("d", title = "  ")),
        )
        assertEquals(listOf("c"), result.added.map { it.id })
        assertEquals(listOf("b"), result.updated.map { it.id })
        assertEquals(listOf("a"), result.unchanged.map { it.id })
        assertTrue(result.unchanged[0].notified)
        assertTrue(result.updated[0].read.not())
    }

    @Test fun canonicalUrlIgnoresQueryAndCase() {
        assertEquals("https://www.hzau.edu.cn/info/1.htm", canonicalNoticeUrl("HTTPS://www.hzau.edu.cn/info/1.htm?from=x#top"))
    }

    @Test fun fingerprintChangesWithContent() {
        assertNotEquals(noticeFingerprint("t", "u", "a"), noticeFingerprint("t", "u", "b"))
        assertEquals(64, noticeFingerprint("t", "u", "a").length)
    }

    @Test fun pendingFilterKeepsOnlySubscribedCategories() {
        val pending = listOf(
            item("a").copy(category = NoticeCategory.EXAM),
            item("b").copy(category = NoticeCategory.GENERAL),
            item("c").copy(category = NoticeCategory.EXAM),
        )
        assertEquals(listOf("a", "c"), filterPendingForSubscribed(pending, setOf(NoticeCategory.EXAM)).map { it.id })
        assertTrue(filterPendingForSubscribed(pending, emptySet()).isEmpty())
        assertEquals(pending.size, filterPendingForSubscribed(pending, NoticeCategory.entries.toSet()).size)
    }
}
