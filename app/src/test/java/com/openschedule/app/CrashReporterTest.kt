package com.openschedule.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashReporterTest {

    @Test
    fun redactHidesSecretsQueryAndLongNumbers() {
        val raw = """
            java.lang.IllegalStateException: token=abc123&password=p@ss 学号 20241234567
                at com.openschedule.app.CampusBrowser.open(https://example.com/page?ticket=ST-123&x=1)
        """.trimIndent()
        val clean = CrashReporter.redact(raw)
        assertFalse(clean.contains("abc123"))
        assertFalse(clean.contains("p@ss"))
        assertFalse(clean.contains("20241234567"))
        assertFalse(clean.contains("ST-123"))
        assertTrue(clean.contains("IllegalStateException"))
        assertTrue(clean.contains("CampusBrowser.open"))
        assertTrue(clean.contains("token=***"))
    }

    @Test
    fun fingerprintIsStableForSameThrowSiteAndDiffersForAnother() {
        fun crashHere() = runCatching { throw NullPointerException("x") }.exceptionOrNull()!!
        fun anotherCrashHere() = runCatching { throw NullPointerException("x") }.exceptionOrNull()!!
        assertEquals(CrashReporter.fingerprint(crashHere()), CrashReporter.fingerprint(crashHere()))
        assertNotEquals(CrashReporter.fingerprint(crashHere()), CrashReporter.fingerprint(anotherCrashHere()))
        assertTrue(CrashReporter.fingerprint(crashHere()).matches(Regex("[0-9a-f]{16}")))
    }
}
