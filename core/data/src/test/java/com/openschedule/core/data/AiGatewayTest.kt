package com.openschedule.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AiGatewayTest {
    private val valid = AiGatewayConfig(
        baseUrl = "https://api.example.com/v1", apiKey = "sk-secret-123456", model = "deepseek-chat",
    )

    @Test fun configRequiresHttpsKeyAndModel() {
        assertNull(validateAiGatewayConfig(valid))
        assertTrue(validateAiGatewayConfig(valid.copy(baseUrl = "http://api.example.com/v1"))!!.contains("HTTPS"))
        assertTrue(validateAiGatewayConfig(valid.copy(apiKey = " "))!!.contains("API Key"))
        assertTrue(validateAiGatewayConfig(valid.copy(model = ""))!!.contains("模型"))
        assertTrue(validateAiGatewayConfig(valid.copy(baseUrl = "https://localhost"))!!.contains("格式"))
        assertTrue(validateAiGatewayConfig(valid.copy(timeoutMs = 1_000)) != null)
    }

    @Test fun redactRemovesKeyAndAuthHeaders() {
        val text = "Authorization: Bearer sk-secret-123456 api_key=abc123 token: zzz"
        val out = redactAiSecrets(text, "sk-secret-123456")
        assertFalse(out.contains("sk-secret-123456"))
        assertFalse(out.contains("abc123"))
        assertFalse(out.contains("zzz"))
        assertTrue(out.contains("***"))
    }

    @Test fun maskOnlyShowsTail() {
        assertEquals("", maskAiKey(""))
        assertEquals("****", maskAiKey("abcd"))
        assertEquals("****3456", maskAiKey("sk-secret-123456"))
    }

    @Test fun retryOnlyForTransientErrors() {
        assertTrue(AiRetryPolicy.shouldRetry(null, 1, 2))
        assertTrue(AiRetryPolicy.shouldRetry(503, 1, 2))
        assertTrue(AiRetryPolicy.shouldRetry(429, 2, 2))
        assertTrue(AiRetryPolicy.shouldRetry(200, 1, 2, timedOut = true))
        assertFalse(AiRetryPolicy.shouldRetry(401, 1, 2))
        assertFalse(AiRetryPolicy.shouldRetry(429, 3, 2))
        assertEquals(500L, AiRetryPolicy.backoffMs(1))
        assertEquals(1_000L, AiRetryPolicy.backoffMs(2))
        assertEquals(4_000L, AiRetryPolicy.backoffMs(9))
    }

    @Test fun quotaSlidingWindow() {
        val guard = AiQuotaGuard(2, windowMs = 60_000)
        assertTrue(guard.tryAcquire(0))
        assertTrue(guard.tryAcquire(10))
        assertFalse(guard.tryAcquire(20))
        assertTrue(guard.tryAcquire(60_001))
    }

    @Test fun idempotencyReturnsSameSuccessAndCapsSize() {
        val cache = AiIdempotencyCache(maxEntries = 2)
        val s = AiResult.Success("k1", AiCapability.SUMMARY, "ok", "m", 1, 1)
        cache.put("k1", s)
        assertEquals("ok", cache.get("k1")!!.text)
        cache.put("k2", s.copy(taskId = "k2"))
        cache.put("k3", s.copy(taskId = "k3"))
        assertNull(cache.get("k1"))
        assertEquals("k3", cache.get("k3")!!.taskId)
    }

    @Test fun tempFilesCleanedAfterTtl() {
        val dir = File(System.getProperty("java.io.tmpdir"), "ai-gateway-test-" + System.nanoTime())
        val mgr = AiTempFileManager(dir, ttlMs = 1_000)
        val f = mgr.newFile("audio", "wav")
        f.writeText("x")
        assertTrue(f.exists())
        assertEquals(0, mgr.cleanupExpired(System.currentTimeMillis()))
        assertEquals(1, mgr.cleanupExpired(System.currentTimeMillis() + 10_000))
        assertFalse(f.exists())
        dir.deleteRecursively()
    }

    @Test fun everyCapabilityHasPromptExceptOcrAsr() {
        for (c in AiCapability.entries) {
            if (c == AiCapability.OCR || c == AiCapability.ASR) assertEquals("", aiSystemPrompt(c))
            else assertTrue(c.label.isNotBlank() && aiSystemPrompt(c).isNotBlank())
        }
        assertTrue(aiSystemPrompt(AiCapability.RAG_QA).contains("来源"))
    }

    @Test fun noticeCategoryClassification() {
        assertEquals(NoticeCategory.COURSE_SELECTION, classifyNotice("关于做好2026-2027-1学期本科生选课选教材工作的通知"))
        assertEquals(NoticeCategory.EXAM, classifyNotice("关于2026年下半年全国大学英语四六级考试报名的通知"))
        assertEquals(NoticeCategory.SCHOLARSHIP, classifyNotice("关于表彰奖励2026年学科竞赛优秀指导教师的通知"))
        assertEquals(NoticeCategory.ACTIVITY, classifyNotice("关于举办大学生创新创业大赛的通知"))
        assertEquals(NoticeCategory.ACADEMIC, classifyNotice("关于调整本科课程教学安排的通知"))
        assertEquals(NoticeCategory.GENERAL, classifyNotice("关于寒假放假安排的通知"))
    }

    @Test fun capabilitySwitchParsesKnownNamesOnly() {
        assertEquals(emptySet<AiCapability>(), parseDisabledCapabilities(emptySet()))
        assertEquals(
            setOf(AiCapability.OCR, AiCapability.ASR),
            parseDisabledCapabilities(setOf("OCR", "ASR", "BOGUS", "ocr")),
        )
    }
}
