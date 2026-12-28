package com.example.student_wallet.feature.assistant.domain

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

class PeriodRangesTest {

    private val zone: ZoneId = ZoneId.of("Asia/Ho_Chi_Minh")

    private fun at(dateTime: LocalDateTime, zoneId: ZoneId = zone): Long =
        dateTime.atZone(zoneId).toInstant().toEpochMilli()

    private fun midnight(date: LocalDate, zoneId: ZoneId = zone): Long =
        date.atStartOfDay(zoneId).toInstant().toEpochMilli()

    private fun range(from: LocalDate, to: LocalDate, zoneId: ZoneId = zone) =
        DateRange(midnight(from, zoneId), midnight(to, zoneId))

    // Wednesday 25 Nov 2026, 10:30 local.
    private val now = at(LocalDateTime.of(2026, 11, 25, 10, 30))

    @Test
    fun `today and yesterday use local midnights`() {
        assertEquals(
            range(LocalDate.of(2026, 11, 25), LocalDate.of(2026, 11, 26)),
            Period.Today.toDateRange(now, zone),
        )
        assertEquals(
            range(LocalDate.of(2026, 11, 24), LocalDate.of(2026, 11, 25)),
            Period.Yesterday.toDateRange(now, zone),
        )
    }

    @Test
    fun `this month and last month cover whole calendar months`() {
        assertEquals(
            range(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 1)),
            Period.ThisMonth.toDateRange(now, zone),
        )
        assertEquals(
            range(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 11, 1)),
            Period.LastMonth.toDateRange(now, zone),
        )
    }

    @Test
    fun `last month in January is December of previous year`() {
        val jan = at(LocalDateTime.of(2026, 1, 15, 9, 0))
        assertEquals(
            range(LocalDate.of(2025, 12, 1), LocalDate.of(2026, 1, 1)),
            Period.LastMonth.toDateRange(jan, zone),
        )
    }

    @Test
    fun `leap February has 29 days`() {
        val leap = at(LocalDateTime.of(2028, 2, 29, 23, 59))
        assertEquals(
            range(LocalDate.of(2028, 2, 1), LocalDate.of(2028, 3, 1)),
            Period.ThisMonth.toDateRange(leap, zone),
        )
        val march = at(LocalDateTime.of(2028, 3, 10, 8, 0))
        val lastMonth = Period.LastMonth.toDateRange(march, zone)
        assertEquals(29L * 24 * 60 * 60 * 1000, lastMonth.endExclusive - lastMonth.startInclusive)
    }

    @Test
    fun `comparison after February matches 28 days in March`() {
        val march = at(LocalDateTime.of(2026, 3, 31, 12, 0))
        assertEquals(
            ComparedRanges(
                range(LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 29)),
                range(LocalDate.of(2026, 2, 1), LocalDate.of(2026, 3, 1)),
                28,
            ),
            comparedRanges(Period.ThisMonth, march, zone),
        )
    }

    @Test
    fun `comparison after leap February matches 29 days in March`() {
        val march = at(LocalDateTime.of(2028, 3, 31, 12, 0))
        assertEquals(
            ComparedRanges(
                range(LocalDate.of(2028, 3, 1), LocalDate.of(2028, 3, 30)),
                range(LocalDate.of(2028, 2, 1), LocalDate.of(2028, 3, 1)),
                29,
            ),
            comparedRanges(Period.ThisMonth, march, zone),
        )
    }

    @Test
    fun `comparison after April matches 30 days in May`() {
        val may = at(LocalDateTime.of(2026, 5, 31, 12, 0))
        assertEquals(
            ComparedRanges(
                range(LocalDate.of(2026, 5, 1), LocalDate.of(2026, 5, 31)),
                range(LocalDate.of(2026, 4, 1), LocalDate.of(2026, 5, 1)),
                30,
            ),
            comparedRanges(Period.ThisMonth, may, zone),
        )
    }

    @Test
    fun `comparison honors a shorter requested window`() {
        val march = at(LocalDateTime.of(2026, 3, 31, 12, 0))
        assertEquals(
            ComparedRanges(
                range(LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 16)),
                range(LocalDate.of(2026, 2, 1), LocalDate.of(2026, 2, 16)),
                15,
            ),
            comparedRanges(Period.ThisMonth, march, zone, throughDay = 15),
        )
    }

    @Test
    fun `whole previous month leaves the current window uncapped`() {
        val march = at(LocalDateTime.of(2026, 3, 31, 12, 0))
        assertEquals(
            ComparedRanges(
                range(LocalDate.of(2026, 3, 1), LocalDate.of(2026, 4, 1)),
                range(LocalDate.of(2026, 2, 1), LocalDate.of(2026, 3, 1)),
                31,
            ),
            comparedRanges(Period.ThisMonth, march, zone, wholePrevious = true),
        )
    }

    @Test
    fun `week comparison uses the same days of the previous week`() {
        assertEquals(
            ComparedRanges(
                range(LocalDate.of(2026, 11, 23), LocalDate.of(2026, 11, 26)),
                range(LocalDate.of(2026, 11, 16), LocalDate.of(2026, 11, 19)),
                3,
            ),
            comparedRanges(Period.ThisWeek, now, zone),
        )
    }

    @Test
    fun `day comparison uses today and yesterday`() {
        assertEquals(
            ComparedRanges(
                range(LocalDate.of(2026, 11, 25), LocalDate.of(2026, 11, 26)),
                range(LocalDate.of(2026, 11, 24), LocalDate.of(2026, 11, 25)),
                1,
            ),
            comparedRanges(Period.Today, now, zone),
        )
    }

    @Test
    fun `week starts on Monday midweek`() {
        assertEquals(
            range(LocalDate.of(2026, 11, 23), LocalDate.of(2026, 11, 30)),
            Period.ThisWeek.toDateRange(now, zone),
        )
        assertEquals(
            range(LocalDate.of(2026, 11, 16), LocalDate.of(2026, 11, 23)),
            Period.LastWeek.toDateRange(now, zone),
        )
    }

    @Test
    fun `on Monday this week starts today`() {
        val monday = at(LocalDateTime.of(2026, 11, 23, 0, 0))
        assertEquals(
            range(LocalDate.of(2026, 11, 23), LocalDate.of(2026, 11, 30)),
            Period.ThisWeek.toDateRange(monday, zone),
        )
    }

    @Test
    fun `on Sunday this week still started the previous Monday`() {
        val sunday = at(LocalDateTime.of(2026, 11, 29, 23, 59, 59))
        assertEquals(
            range(LocalDate.of(2026, 11, 23), LocalDate.of(2026, 11, 30)),
            Period.ThisWeek.toDateRange(sunday, zone),
        )
        assertEquals(
            range(LocalDate.of(2026, 11, 16), LocalDate.of(2026, 11, 23)),
            Period.LastWeek.toDateRange(sunday, zone),
        )
    }

    @Test
    fun `week crossing month and year boundary`() {
        // Friday 1 Jan 2027 -> week started Monday 28 Dec 2026.
        val newYear = at(LocalDateTime.of(2027, 1, 1, 12, 0))
        assertEquals(
            range(LocalDate.of(2026, 12, 28), LocalDate.of(2027, 1, 4)),
            Period.ThisWeek.toDateRange(newYear, zone),
        )
    }

    @Test
    fun `last N days includes today`() {
        assertEquals(
            range(LocalDate.of(2026, 11, 19), LocalDate.of(2026, 11, 26)),
            Period.LastNDays(7).toDateRange(now, zone),
        )
        assertEquals(
            Period.Today.toDateRange(now, zone),
            Period.LastNDays(1).toDateRange(now, zone),
        )
    }

    @Test
    fun `local day depends on time zone`() {
        // 20:00 UTC on 24 Nov is already 03:00 on 25 Nov in Ho Chi Minh City (UTC+7).
        val instant = at(LocalDateTime.of(2026, 11, 24, 20, 0), ZoneOffset.UTC)
        val local = Period.Today.toDateRange(instant, zone)
        assertEquals(range(LocalDate.of(2026, 11, 25), LocalDate.of(2026, 11, 26)), local)
        assertEquals(at(LocalDateTime.of(2026, 11, 24, 17, 0), ZoneOffset.UTC), local.startInclusive)

        val utc = Period.Today.toDateRange(instant, ZoneOffset.UTC)
        assertEquals(range(LocalDate.of(2026, 11, 24), LocalDate.of(2026, 11, 25), ZoneOffset.UTC), utc)
    }

    @Test
    fun `labels are Vietnamese`() {
        assertEquals("hôm nay", Period.Today.label())
        assertEquals("hôm qua", Period.Yesterday.label())
        assertEquals("tuần này", Period.ThisWeek.label())
        assertEquals("tuần trước", Period.LastWeek.label())
        assertEquals("tháng này", Period.ThisMonth.label())
        assertEquals("tháng trước", Period.LastMonth.label())
        assertEquals("7 ngày qua", Period.LastNDays(7).label())
    }
}
