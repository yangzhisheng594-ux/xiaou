package com.openschedule.app

import java.time.*
import org.junit.Assert.assertEquals
import org.junit.Test

class TaskReminderTest {
    @Test fun selectedCalendarDayIncludesMidnightAndDstGaps() {
        val cn = ZoneId.of("Asia/Shanghai")
        val day = LocalDate.of(2027, 1, 1)
        assertEquals(Instant.parse("2026-12-31T16:00:00Z").toEpochMilli(), reminderAt(day, LocalTime.MIDNIGHT, cn))
        assertEquals(Instant.parse("2026-03-08T07:30:00Z").toEpochMilli(),
            reminderAt(LocalDate.of(2026, 3, 8), LocalTime.of(2, 30), ZoneId.of("America/New_York")))
    }
}
