package com.openschedule.yuketang

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 雨课堂登录相关的纯逻辑单测：TOTP（RFC 6238 官方向量）、二维码密钥提取、OCR 文本合并来源。 */
class YuketangAuthTest {

    // RFC 6238 附录 B 的 SHA1 密钥："12345678901234567890" 的 Base32
    private val rfcSecret = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ"

    @Test fun totpMatchesRfc6238VectorsWith8Digits() {
        // (unix 秒, 期望 8 位码)，来自 RFC 6238 Appendix B
        val vectors = listOf(
            59L to "94287082",
            1111111109L to "07081804",
            1111111111L to "14050471",
            1234567890L to "89005924",
            2000000000L to "69279037",
            20000000000L to "65353130",
        )
        vectors.forEach { (sec, expected) ->
            assertEquals("T=$sec", expected, YktTotp.code(rfcSecret, sec * 1000L, digits = 8))
        }
    }

    @Test fun totpSixDigitsAreLastSixOfEightDigits() {
        assertEquals("287082", YktTotp.code(rfcSecret, 59_000L))
        assertEquals("081804", YktTotp.code(rfcSecret, 1111111109_000L))
        assertEquals("353130", YktTotp.code(rfcSecret, 20000000000_000L))
    }

    @Test fun totpUpdatesEveryThirtySecondsAndHonorsStepOffset() {
        // 1111111110s 正好是 30 秒步长的起点
        val base = 1_111_111_110_000L
        val cur = YktTotp.code(rfcSecret, base)
        assertEquals(cur, YktTotp.code(rfcSecret, base + 29_000L))
        assertEquals(YktTotp.code(rfcSecret, base + 30_000L), YktTotp.code(rfcSecret, base, stepOffset = 1))
        // 上个窗口（手机时钟偏慢时兜底）就是当前码往前一格
        assertEquals(YktTotp.code(rfcSecret, base - 1_000L), YktTotp.code(rfcSecret, base, stepOffset = -1))
    }

    @Test fun totpToleratesLowercaseSpacesAndPaddingInSecret() {
        val messy = "gezd gnbv gy3t qojq gezd gnbv gy3t qojq===="
        assertEquals("287082", YktTotp.code(messy, 59_000L))
    }

    @Test fun totpRejectsEmptySecret() {
        val failed = runCatching { YktTotp.code("", 59_000L) }.isFailure
        assertTrue(failed)
    }

    @Test fun secretFromQrExtractsSecretParameter() {
        assertEquals("JBSWY3DPEHPK3PXP", YktTotp.secretFromQr("otpauth://totp/yuketang:user?secret=JBSWY3DPEHPK3PXP&issuer=yuketang"))
        assertEquals("ABC", YktTotp.secretFromQr("otpauth://totp/x?issuer=y&secret=ABC&digits=6"))
        assertEquals("", YktTotp.secretFromQr("otpauth://totp/x?issuer=y&digits=6"))
        assertEquals("", YktTotp.secretFromQr(""))
        assertEquals("", YktTotp.secretFromQr("not a uri at all"))
    }

    @Test fun ocrTextIsSavedWithOcrSourceAndKeepsManualPages() {
        val first = mergeManualPageText(null, "slides:p1", "c1", "l1", "第一章", 1, "人工写的第 1 页")
        val second = mergeManualPageText(first, "slides:p1", "c1", "l1", "第一章", 2, "  第 2 页 OCR 文字  ", SlideTextSource.OCR)
        assertEquals(SlideTextSource.MANUAL, second.pages[0].source)
        assertEquals("第 2 页 OCR 文字", second.pages[1].text)
        assertEquals(SlideTextSource.OCR, second.pages[1].source)
        // OCR 结果清空时回退 NONE，不保留旧文字
        val cleared = mergeManualPageText(second, "slides:p1", "c1", "l1", "第一章", 2, "   ", SlideTextSource.OCR)
        assertEquals(SlideTextSource.NONE, cleared.pages[1].source)
        assertTrue(cleared.pages[1].text.isEmpty())
    }

    @Test fun ocrPageIsSearchableByLectureSearch() {
        val d = mergeManualPageText(null, "slides:p1", "c1", "l1", "植物生理学", 3, "光合作用光反应发生在类囊体膜上", SlideTextSource.OCR)
        val hits = searchDocuments(listOf(d), "光反应")
        assertEquals(1, hits.size)
        assertEquals(3, hits[0].pageIndex)
        assertEquals(SlideTextSource.OCR, hits[0].source)
        assertNull(searchDocuments(listOf(d), "不存在的词").firstOrNull())
    }
}
