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
        is Period.Days -> today.minusDays(from.toLong()) to today.minusDays(to.toLong()).plusDays(1)
    }
    return DateRange(start.startOfDayMillis(zoneId), endExclusive.startOfDayMillis(zoneId))
}

/** Two equally long windows so an unfinished month is never compared with a finished one. */
internal data class ComparedRanges(val current: DateRange, val previous: DateRange, val days: Int)

internal fun comparedRanges(
    current: Period, nowEpochMillis: Long, zoneId: ZoneId, throughDay: Int? = null, wholePrevious: Boolean = false,
): ComparedRanges {
    val today = Instant.ofEpochMilli(nowEpochMillis).atZone(zoneId).toLocalDate()
    val (start, before) = when (current) {
        Period.ThisWeek -> today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).let { it to it.minusWeeks(1) }
        Period.Today -> today to today.minusDays(1)
        else -> today.withDayOfMonth(1).let { it to it.minusMonths(1) }
    }
    val elapsed = (today.toEpochDay() - start.toEpochDay() + 1).toInt()
    val requestedDays = if (current == Period.ThisMonth && throughDay != null) minOf(elapsed, throughDay) else elapsed
    val days = if (current == Period.ThisMonth && !wholePrevious) minOf(requestedDays, before.lengthOfMonth()) else requestedDays
    val previousEnd = if (wholePrevious) start else minOf(before.plusDays(days.toLong()), start)
    return ComparedRanges(
        DateRange(start.startOfDayMillis(zoneId), start.plusDays(days.toLong()).startOfDayMillis(zoneId)),
        DateRange(before.startOfDayMillis(zoneId), previousEnd.startOfDayMillis(zoneId)),
        days,
    )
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
    is Period.Days -> name
}

private fun LocalDate.startOfDayMillis(zoneId: ZoneId): Long =
    atStartOfDay(zoneId).toInstant().toEpochMilli()
