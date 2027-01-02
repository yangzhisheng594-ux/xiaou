package com.openschedule.yuketang

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LecturePipelineTest {

    private fun doc(id: String, pages: List<DocumentPage>) = LectureDocument(
        id = id, courseId = "c1", lessonId = "l1", title = "课件$id", kind = "SLIDES",
        sha256 = "sha-$id", pageCount = pages.size, pages = pages, createdAtMs = 1L,
    )

    @Test fun manualTextCreatesDocumentWithGapsAsNone() {
        val d = mergeManualPageText(null, "slides:p1", "c1", "l1", "第一章", 2, "  绪论 植物细胞  ")
        assertEquals("slides:p1", d.id)
        assertEquals(2, d.pageCount)
        assertEquals(2, d.pages.size)
        assertEquals("绪论 植物细胞", d.pages[1].text)
        assertEquals(SlideTextSource.MANUAL, d.pages[1].source)
        assertEquals(SlideTextSource.NONE, d.pages[0].source)
        assertTrue(d.pages[0].text.isEmpty())
    }

    @Test fun manualTextUpdatesOnePageAndKeepsOthers() {
        val existing = doc(
            "slides:p1",
            listOf(
                DocumentPage(1, "光合作用", SlideTextSource.MANUAL),
                DocumentPage(2, "呼吸作用", SlideTextSource.MANUAL),
            ),
        )
        val d = mergeManualPageText(existing, "slides:p1", "c1", "l1", "第一章", 1, "光反应与暗反应")
        assertEquals("光反应与暗反应", d.pages[0].text)
        assertEquals("呼吸作用", d.pages[1].text)
        assertEquals(2, d.pageCount)
        // 清空某页文字 → 回退 NONE，不再参与检索
        val cleared = mergeManualPageText(d, "slides:p1", "c1", "l1", "第一章", 2, "   ")
        assertEquals(SlideTextSource.NONE, cleared.pages[1].source)
        assertTrue(cleared.pages[1].text.isEmpty())
    }

    @Test fun queryTermsSplitsChineseBigramsAndEnglishWords() {
        assertEquals(listOf("植物", "物学"), queryTerms("植物学"))
        assertEquals(listOf("rna", "转录"), queryTerms("RNA 转录"))
        assertTrue(queryTerms("  ").isEmpty())
        assertTrue(queryTerms("a").isEmpty())
    }

    @Test fun searchDocumentsRanksAndSkipsPagesWithoutText() {
        val docs = listOf(
            doc("a", listOf(
                DocumentPage(1, "植物细胞的结构与功能", SlideTextSource.MANUAL),
                DocumentPage(2, "", SlideTextSource.NONE),
            )),
            doc("b", listOf(DocumentPage(1, "动物细胞的结构", SlideTextSource.MANUAL))),
        )
        val hits = searchDocuments(docs, "细胞结构", 5)
        assertEquals(2, hits.size)
        assertEquals("a", hits.first().documentId)
        assertEquals(1, hits.first().pageIndex)
        assertTrue(hits.none { it.documentId == "a" && it.pageIndex == 2 })
        assertEquals(1, searchDocuments(docs, "细胞", 1).size)
        assertTrue(searchDocuments(docs, "光合作用").isEmpty())
    }

    @Test fun timelineMapsTimeToSlide() {
        val timeline = LectureTimeline("l1", 60_000, listOf(
            TimelineAnchor(0, 1, "REPLAY_OFFICIAL"),
            TimelineAnchor(10_000, 2, "REPLAY_OFFICIAL"),
        ))
        assertEquals(1, timeline.slideAt(5_000))
        assertEquals(2, timeline.slideAt(10_000))
        assertNull(timeline.slideAt(-1))
        assertEquals(10_000L, timeline.seekTimeForSlide(2))
    }

    @Test fun slideDocIdIsPerPresentation() {
        assertEquals("slides:p123", LecturePipeline.slideDocId("p123"))
    }
}
