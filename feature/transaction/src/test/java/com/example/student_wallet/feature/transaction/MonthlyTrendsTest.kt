package com.example.student_wallet.feature.transaction

import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.feature.transaction.trends.MetricChange
import com.example.student_wallet.feature.transaction.trends.MonthlyTotals
import com.example.student_wallet.feature.transaction.trends.MonthlyTrendIndex
import java.math.BigDecimal
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class MonthlyTrendsTest {
    private val zone = ZoneId.of("Asia/Ho_Chi_Minh")

    @Test fun comparesIncomeExpenseNetAndSavingsAgainstTheImmediatelyPreviousMonth() {
        val comparison = MonthlyTrendIndex.from(listOf(
            row(10_000_000, "2026-11-10T00:00:00Z", income = true),
            row(6_000_000, "2026-11-10T00:00:00Z"),
            row(12_000_000, "2026-12-10T00:00:00Z", income = true),
            row(7_500_000, "2026-12-10T00:00:00Z"),
        ), zone).compare(YearMonth.of(2026, 12))
        assertEquals(2, comparison.current.count)
        assertEquals(4_500_000L, comparison.current.net)
        assertEquals(2_000_000L, comparison.incomeChange.difference)
        assertEquals(BigDecimal("20.0"), comparison.incomeChange.percent)
        assertEquals(BigDecimal("25.0"), comparison.expenseChange.percent)
        assertEquals(BigDecimal("37.5"), comparison.current.savingsRate)
        assertEquals(BigDecimal("40.0"), comparison.previous.savingsRate)
    }

    @Test fun zeroBaselineNeverGeneratesInfinityNaNOrInventedGrowthPercentages() {
        assertNull(MetricChange(100, 0).percent)
        assertNull(MetricChange(0, 0).percent)
        assertEquals(BigDecimal("0.0"), MetricChange(100, 100).percent)
        assertEquals(BigDecimal("-100.0"), MetricChange(0, 100).percent)
    }

    @Test fun savingsRateSupportsDeficitsAndDistinguishesNoIncomeFromZeroSavings() {
        assertEquals(BigDecimal("-50.0"), MonthlyTotals(100, 150).savingsRate)
        assertEquals(BigDecimal("0.0"), MonthlyTotals(100, 100).savingsRate)
        assertEquals(BigDecimal("100.0"), MonthlyTotals(100, 0).savingsRate)
        assertNull(MonthlyTotals(0, 100).savingsRate)
        assertNull(MonthlyTotals().savingsRate)
    }

    @Test fun groupsUsingLocalCalendarWithInclusiveStartAndExclusiveEnd() {
        val comparison = MonthlyTrendIndex.from(listOf(
            row(1, "2026-11-30T16:59:59.999Z"), // November in Vietnam.
            row(2, "2026-11-30T17:00:00Z"),
            row(4, "2026-12-31T16:59:59.999Z"),
            row(8, "2026-12-31T17:00:00Z"), // January in Vietnam.
        ), zone).compare(YearMonth.of(2026, 12))
        assertEquals(6L, comparison.current.expense)
        assertEquals(1L, comparison.previous.expense)
        assertEquals(2, comparison.current.count)
    }

    @Test fun januaryUsesDecemberOfThePreviousYear() {
        val comparison = MonthlyTrendIndex.from(listOf(
            row(100, "2025-12-10T00:00:00Z"),
            row(50, "2026-01-10T00:00:00Z"),
        ), zone).compare(YearMonth.of(2026, 1))
        assertEquals(BigDecimal("-50.0"), comparison.expenseChange.percent)
    }

    @Test fun leapDayAndShortMonthsAreIncluded() {
        val comparison = MonthlyTrendIndex.from(listOf(
            row(100, "2024-02-29T12:00:00Z"),
            row(50, "2024-03-31T12:00:00Z"),
        ), zone).compare(YearMonth.of(2024, 3))
        assertEquals(100L, comparison.previous.expense)
        assertEquals(50L, comparison.current.expense)
    }

    @Test fun missingPreviousMonthIsNotReplacedWithTheLastMonthThatHasData() {
        val comparison = MonthlyTrendIndex.from(listOf(
            row(100, "2026-10-10T00:00:00Z"),
            row(50, "2026-12-10T00:00:00Z"),
        ), zone).compare(YearMonth.of(2026, 12))
        assertEquals(MonthlyTotals(), comparison.previous)
        assertNull(comparison.expenseChange.percent)
    }

    @Test fun softDeletedRowsDoNotAffectTotalsCountsOrMonthNavigation() {
        val index = MonthlyTrendIndex.from(listOf(
            row(100, "2020-10-10T00:00:00Z").copy(isDeleted = true),
            row(50, "2026-12-10T00:00:00Z"),
            row(200, "2030-12-10T00:00:00Z", income = true).copy(isDeleted = true),
        ), zone)
        assertEquals(YearMonth.of(2026, 12), index.earliest)
        assertEquals(index.earliest, index.latest)
        assertEquals(MonthlyTotals(0, 50, 1), index.compare(YearMonth.of(2026, 12)).current)
    }

    @Test fun emptyDataHasZeroTotalsAndUndefinedRates() {
        val index = MonthlyTrendIndex.from(emptyList(), zone)
        val comparison = index.compare(YearMonth.of(2026, 12))
        assertNull(index.earliest)
        assertNull(index.latest)
        assertEquals(MonthlyTotals(), comparison.current)
        assertEquals(MonthlyTotals(), comparison.previous)
        assertNull(comparison.current.savingsRate)
    }

    @Test fun largeTotalsAndRoundingUseExactDecimalArithmetic() {
        assertEquals(BigDecimal("33.3"), MetricChange(4, 3).percent)
        assertEquals(BigDecimal("-33.3"), MetricChange(2, 3).percent)
        assertEquals(BigDecimal("16.7"), MonthlyTotals(6, 5).savingsRate)
        assertEquals(BigDecimal("100.0"), MetricChange(Long.MAX_VALUE - 1, Long.MAX_VALUE / 2).percent)
        val index = MonthlyTrendIndex.from(List(10) { row(999_000_000, "2026-12-10T00:00:00Z") }, zone)
        assertEquals(9_990_000_000L, index.compare(YearMonth.of(2026, 12)).current.expense)
    }

    @Test fun timeZoneChangesCanMoveATransactionAcrossTheMonthBoundary() {
        val rows = listOf(row(100, "2026-11-30T17:00:00Z"))
        val month = YearMonth.of(2026, 12)
        assertEquals(100L, MonthlyTrendIndex.from(rows, zone).compare(month).current.expense)
        assertEquals(0L, MonthlyTrendIndex.from(rows, ZoneId.of("UTC")).compare(month).current.expense)
    }

    private fun row(amount: Long, time: String, income: Boolean = false) = Transaction(
        amount = amount, type = if (income) TransactionType.INCOME else TransactionType.EXPENSE,
        categoryId = 1, categoryName = "Test", categoryEmoji = "", note = "",
        paymentMethod = PaymentMethod.CASH, timestampEpochMillis = Instant.parse(time).toEpochMilli(),
    )
}
