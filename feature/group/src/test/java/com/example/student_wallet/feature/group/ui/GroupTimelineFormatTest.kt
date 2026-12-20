package com.example.student_wallet.feature.group.ui

import java.time.ZoneOffset
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class GroupTimelineFormatTest {

    @Test
    fun formatTimelineTimestamp_omitsYearInCurrentYearAndIncludesYearForOtherYears() {
        val currentYearEvent = ZonedDateTime.of(2026, 12, 20, 14, 30, 0, 0, ZoneOffset.UTC)
            .toInstant()
            .toEpochMilli()
        val previousYearEvent = ZonedDateTime.of(2025, 11, 5, 9, 15, 0, 0, ZoneOffset.UTC)
            .toInstant()
            .toEpochMilli()

        assertEquals(
            "20/12 · 14:30",
            formatTimelineTimestamp(currentYearEvent, currentYear = 2026, zoneId = ZoneOffset.UTC),
        )
        assertEquals(
            "05/11/2025 · 09:15",
            formatTimelineTimestamp(previousYearEvent, currentYear = 2026, zoneId = ZoneOffset.UTC),
        )
    }
}
