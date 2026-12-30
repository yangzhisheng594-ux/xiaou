package com.openschedule.feature.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateManifestTest {

    @Test
    fun parsesForcedFlagAndMirrors() {
        val raw = """
            {
              "version": "0.1.0-alpha59",
              "notes": "- 更新页重新设计\n- 加入崩溃预警",
              "apkUrl": "https://gh-proxy.com/https://github.com/a/b/releases/download/v1/app.apk",
              "fallbackApkUrl": "https://github.com/a/b/releases/download/v1/app.apk",
              "sha256": "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
              "sizeBytes": 50821935,
              "forced": true
            }
        """.trimIndent()
        val info = parseUpdateInfo(raw)
        assertEquals("0.1.0-alpha59", info.version)
        assertTrue(info.forced)
        assertEquals(1, info.mirrors.size)
        assertEquals("https://github.com/a/b/releases/download/v1/app.apk", info.mirrors.single())
        assertEquals(50821935L, info.sizeBytes)
        assertEquals(listOf("更新页重新设计", "加入崩溃预警"), parseUpdateNotes(info.notes))
    }

    @Test
    fun normalUpdateIsNotForcedAndDefaultsApply() {
        val info = parseUpdateInfo(
            """{"version":"0.1.0-alpha60","apkUrl":"https://example.com/a.apk","sha256":"abc"}""",
        )
        assertFalse(info.forced)
        assertTrue(info.mirrors.isEmpty())
        assertTrue(info.pageUrl.startsWith("https://github.com/yangzhisheng594-ux/xiaou/releases"))
    }

    @Test
    fun legacyForceKeyAndUnsafeApkUrl() {
        assertTrue(parseUpdateInfo("""{"version":"1","force":true}""").forced)
        assertTrue(
            runCatching { parseUpdateInfo("""{"version":"1","apkUrl":"http://insecure.example/a.apk"}""") }.isFailure,
        )
    }
}
