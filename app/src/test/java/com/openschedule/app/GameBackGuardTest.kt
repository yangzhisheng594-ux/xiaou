package com.openschedule.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GameBackGuardTest {
    @Test
    fun firstBackOnlyArmsExit() {
        assertFalse(shouldExitOnDoubleBack(armedAt = 0L, now = 10_000L))
    }

    @Test
    fun secondBackInsideWindowExits() {
        assertTrue(shouldExitOnDoubleBack(armedAt = 10_000L, now = 10_000L))
        assertTrue(shouldExitOnDoubleBack(armedAt = 10_000L, now = 12_000L))
    }

    @Test
    fun secondBackAfterWindowOnlyReArms() {
        assertFalse(shouldExitOnDoubleBack(armedAt = 10_000L, now = 12_001L))
    }

    @Test
    fun clockGoingBackwardsDoesNotExit() {
        assertFalse(shouldExitOnDoubleBack(armedAt = 10_000L, now = 9_999L))
    }
}
