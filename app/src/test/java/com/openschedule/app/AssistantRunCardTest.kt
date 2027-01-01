package com.openschedule.app

import org.junit.Assert.assertEquals
import org.junit.Test

class AssistantRunCardTest {
    @Test fun elapsedShowsSecondsThenMinutes() {
        assertEquals("0 秒", formatAgentElapsed(0))
        assertEquals("12 秒", formatAgentElapsed(12))
        assertEquals("59 秒", formatAgentElapsed(59))
        assertEquals("1:00", formatAgentElapsed(60))
        assertEquals("2:05", formatAgentElapsed(125))
    }

    @Test fun doneSummaryIncludesStepCountAndElapsed() {
        assertEquals("已完成 · 用时 5 秒", agentDoneSummary(0, 5))
        assertEquals("已完成 · 3 步 · 用时 12 秒", agentDoneSummary(3, 12))
        assertEquals("已完成 · 2 步 · 用时 1:05", agentDoneSummary(2, 65))
    }
}
