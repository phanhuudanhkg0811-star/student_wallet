package com.example.student_wallet.feature.assistant.domain

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/**
 * Converts a [Period] into a half-open epoch range whose boundaries fall on local midnights
 * in [zoneId]. Weeks start on Monday; [Period.LastNDays] covers today plus the `n - 1` previous days.
 */
fun Period.toDateRange(nowEpochMillis: Long, zoneId: ZoneId): DateRange {
    val today = Instant.ofEpochMilli(nowEpochMillis).atZone(zoneId).toLocalDate()
    val (start, endExclusive) = when (this) {
        Period.Today -> today to today.plusDays(1)
        Period.Yesterday -> today.minusDays(1) to today
        Period.ThisWeek -> {
            val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            monday to monday.plusWeeks(1)
        }
        Period.LastWeek -> {
            val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            monday.minusWeeks(1) to monday
        }
        Period.ThisMonth -> {
            val first = today.withDayOfMonth(1)
            first to first.plusMonths(1)
        }
        Period.LastMonth -> {
            val first = today.withDayOfMonth(1)
            first.minusMonths(1) to first
        }
        is Period.LastNDays -> {
            val n = days.coerceAtLeast(1).toLong()
            today.minusDays(n - 1) to today.plusDays(1)
        }
    }
    return DateRange(start.startOfDayMillis(zoneId), endExclusive.startOfDayMillis(zoneId))
}

/** Lower-case Vietnamese label used inside sentences, e.g. "tháng này". */
fun Period.label(): String = when (this) {
    Period.Today -> "hôm nay"
    Period.Yesterday -> "hôm qua"
    Period.ThisWeek -> "tuần này"
    Period.LastWeek -> "tuần trước"
    Period.ThisMonth -> "tháng này"
    Period.LastMonth -> "tháng trước"
    is Period.LastNDays -> "${days.coerceAtLeast(1)} ngày qua"
}

private fun LocalDate.startOfDayMillis(zoneId: ZoneId): Long =
    atStartOfDay(zoneId).toInstant().toEpochMilli()
