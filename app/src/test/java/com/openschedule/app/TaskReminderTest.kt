package com.openschedule.app

import java.time.*
import org.junit.Assert.assertEquals
import org.junit.Test

class TaskReminderTest {
    @Test fun delayedWeeklyAlarmSkipsMissedDaysAndKeepsOriginalWeekday() {
        val zone = ZoneId.of("Asia/Shanghai")
        val first = Instant.parse("2026-12-25T00:00:00Z").toEpochMilli()
        val now = Instant.parse("2027-01-02T00:05:00Z").toEpochMilli()
        assertEquals(null, Repeat.ONCE.next(first, zone, now))
        assertEquals(Instant.parse("2027-01-03T00:00:00Z").toEpochMilli(), Repeat.DAILY.next(first, zone, now))
        assertEquals(Instant.parse("2027-01-08T00:00:00Z").toEpochMilli(), Repeat.WEEKLY.next(first, zone, now))
    }

    @Test fun dailyReminderFollowsWallClockAcrossDaylightSaving() {
        val zone = ZoneId.of("America/New_York")
        val first = Instant.parse("2026-03-07T13:30:00Z").toEpochMilli()
        assertEquals(Instant.parse("2026-03-08T12:30:00Z").toEpochMilli(), Repeat.DAILY.next(first, zone, first))
    }

    @Test fun selectedCalendarDayIncludesMidnightAndDstGaps() {
        val cn = ZoneId.of("Asia/Shanghai")
        val day = LocalDate.of(2027, 1, 1)
        assertEquals(Instant.parse("2026-12-31T16:00:00Z").toEpochMilli(), reminderAt(day, LocalTime.MIDNIGHT, cn))
        assertEquals(Instant.parse("2026-03-08T07:30:00Z").toEpochMilli(),
            reminderAt(LocalDate.of(2026, 3, 8), LocalTime.of(2, 30), ZoneId.of("America/New_York")))
    }
}
