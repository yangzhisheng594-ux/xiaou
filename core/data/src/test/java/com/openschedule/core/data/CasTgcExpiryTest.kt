package com.openschedule.core.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CasTgcExpiryTest {

    @Test fun maxAgeWinsOverExpires() {
        val now = 1_700_000_000_000L
        val raw = "TGC=abc123; Path=/cas/; Max-Age=7200; Expires=Wed, 21 Oct 2015 07:28:00 GMT; HttpOnly"
        assertEquals(now + 7_200_000L, parseCookieExpiresAt(raw, now))
    }

    @Test fun expiresParsedWhenNoMaxAge() {
        val raw = "TGC=abc; expires=Wed, 21 Oct 2015 07:28:00 GMT; path=/"
        val parsed = parseCookieExpiresAt(raw, 0L)
        assertTrue(parsed != null && parsed > 0L)
    }

    @Test fun noExpiryAttributesIsUnknown() {
        assertNull(parseCookieExpiresAt("TGC=abc; Path=/; HttpOnly", 1L))
    }

    @Test fun nonPositiveMaxAgeMeansExpired() {
        val now = 1000L
        val parsed = parseCookieExpiresAt("TGC=; Path=/; Max-Age=0", now)
        assertTrue(parsed != null && isTgcExpired(parsed, now))
    }

    @Test fun unknownExpiryTreatedAsNotExpired() {
        assertFalse(isTgcExpired(0L, System.currentTimeMillis()))
        assertTrue(isTgcExpired(1000L, 1000L))
        assertFalse(isTgcExpired(1001L, 1000L))
    }
}
