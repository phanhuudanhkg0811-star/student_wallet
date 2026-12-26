package com.example.student_wallet.core.domain.budget

import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Test

class CashflowForecastCalculatorTest {

    @Test
    fun upcomingRentReducesDiscretionaryRemainingAndDailySafe() {
        val rent = RecurringCommitment(
            id = "rent",
            name = "Rent",
            amount = 3_000_000L,
            dayOfMonth = 25,
            categoryId = 10L,
            nextDueMonth = YearMonth.of(2026, 4),
        )

        val forecast = CashflowForecastCalculator.compute(
            periodStart = LocalDate.of(2026, 4, 1),
            periodEnd = LocalDate.of(2026, 4, 30),
            budgetLimit = 6_000_000L,
            spentSoFar = 1_000_000L,
            commitments = listOf(rent),
            today = LocalDate.of(2026, 4, 11), // 20 days left inclusive (11..30)
        )

        assertEquals(20L, forecast.daysLeft)
        assertEquals(3_000_000L, forecast.committedUpcoming)
        assertEquals(4_000_000L, forecast.projectedTotalSpend)
        assertEquals(2_000_000L, forecast.discretionaryRemaining)
        assertEquals(100_000L, forecast.discretionaryDailySafe)
        assertEquals(mapOf(10L to 3_000_000L), forecast.committedByCategory)
        assertEquals(listOf(LocalDate.of(2026, 4, 25)), forecast.upcomingOccurrences.map { it.dueDate })
    }

    @Test
    fun alreadyPostedCommitmentWithAdvancedNextDueMonthIsNotDoubleCounted() {
        val internet = RecurringCommitment(
            id = "internet",
            name = "Internet",
            amount = 200_000L,
            dayOfMonth = 5,
            categoryId = 11L,
            nextDueMonth = YearMonth.of(2026, 5), // April already posted and advanced
        )

        val forecast = CashflowForecastCalculator.compute(
            periodStart = LocalDate.of(2026, 4, 1),
            periodEnd = LocalDate.of(2026, 4, 30),
            budgetLimit = 3_200_000L,
            spentSoFar = 200_000L,
            commitments = listOf(internet),
            today = LocalDate.of(2026, 4, 11),
        )

        assertEquals(0L, forecast.committedUpcoming)
        assertEquals(200_000L, forecast.projectedTotalSpend)
        assertEquals(3_000_000L, forecast.discretionaryRemaining)
        assertEquals(150_000L, forecast.discretionaryDailySafe)
        assertEquals(emptyList<ScheduledOccurrence>(), forecast.upcomingOccurrences)
        assertEquals(emptyMap<Long, Long>(), forecast.committedByCategory)
    }

    @Test
    fun unpostedOverdueBillEarlierInCurrentPeriodIsIncluded() {
        val overdueWaterBill = RecurringCommitment(
            id = "water",
            name = "Water",
            amount = 150_000L,
            dayOfMonth = 3,
            categoryId = 12L,
            nextDueMonth = YearMonth.of(2026, 4), // Worker has not flushed April 3 yet
        )

        val forecast = CashflowForecastCalculator.compute(
            periodStart = LocalDate.of(2026, 4, 1),
            periodEnd = LocalDate.of(2026, 4, 30),
            budgetLimit = 2_150_000L,
            spentSoFar = 0L,
            commitments = listOf(overdueWaterBill),
            today = LocalDate.of(2026, 4, 11),
        )

        assertEquals(150_000L, forecast.committedUpcoming)
        assertEquals(2_000_000L, forecast.discretionaryRemaining)
        assertEquals(100_000L, forecast.discretionaryDailySafe)
        assertEquals(listOf(LocalDate.of(2026, 4, 3)), forecast.upcomingOccurrences.map { it.dueDate })
    }

    @Test
    fun monthEndDay31ClampsInNonLeapLeapFebAndMarch() {
        val subscription = RecurringCommitment(
            id = "sub",
            name = "Subscription",
            amount = 100_000L,
            dayOfMonth = 31,
            categoryId = 13L,
            nextDueMonth = YearMonth.of(2026, 2),
        )

        val nonLeap = CashflowForecastCalculator.compute(
            periodStart = LocalDate.of(2026, 2, 1),
            periodEnd = LocalDate.of(2026, 3, 31),
            budgetLimit = 1_000_000L,
            spentSoFar = 0L,
            commitments = listOf(subscription),
            today = LocalDate.of(2026, 2, 1),
        )
        assertEquals(
            listOf(LocalDate.of(2026, 2, 28), LocalDate.of(2026, 3, 31)),
            nonLeap.upcomingOccurrences.map { it.dueDate },
        )

        val leapFeb = CashflowForecastCalculator.compute(
            periodStart = LocalDate.of(2028, 2, 1),
            periodEnd = LocalDate.of(2028, 2, 29),
            budgetLimit = 1_000_000L,
            spentSoFar = 0L,
            commitments = listOf(subscription.copy(nextDueMonth = YearMonth.of(2028, 2))),
            today = LocalDate.of(2028, 2, 1),
        )
        assertEquals(
            listOf(LocalDate.of(2028, 2, 29)),
            leapFeb.upcomingOccurrences.map { it.dueDate },
        )
    }

    @Test
    fun multiMonthCustomPeriodEmitsMultipleOccurrences() {
        val rent = RecurringCommitment(
            id = "rent",
            name = "Rent",
            amount = 2_500_000L,
            dayOfMonth = 15,
            categoryId = 10L,
            nextDueMonth = YearMonth.of(2026, 5),
        )

        val forecast = CashflowForecastCalculator.compute(
            periodStart = LocalDate.of(2026, 5, 1),
            periodEnd = LocalDate.of(2026, 6, 30),
            budgetLimit = 10_000_000L,
            spentSoFar = 500_000L,
            commitments = listOf(rent),
            today = LocalDate.of(2026, 5, 1),
        )

        assertEquals(
            listOf(LocalDate.of(2026, 5, 15), LocalDate.of(2026, 6, 15)),
            forecast.upcomingOccurrences.map { it.dueDate },
        )
        assertEquals(5_000_000L, forecast.committedUpcoming)
        assertEquals(5_500_000L, forecast.projectedTotalSpend)
        assertEquals(4_500_000L, forecast.discretionaryRemaining)
        assertEquals(mapOf(10L to 5_000_000L), forecast.committedByCategory)
    }

    @Test
    fun endedPeriodReturnsZeroDaysLeftCommittedAndDailySafe() {
        val rent = RecurringCommitment(
            id = "rent",
            name = "Rent",
            amount = 2_000_000L,
            dayOfMonth = 25,
            categoryId = 10L,
            nextDueMonth = YearMonth.of(2026, 3),
        )

        val forecast = CashflowForecastCalculator.compute(
            periodStart = LocalDate.of(2026, 3, 1),
            periodEnd = LocalDate.of(2026, 3, 31),
            budgetLimit = 5_000_000L,
            spentSoFar = 3_200_000L,
            commitments = listOf(rent),
            today = LocalDate.of(2026, 4, 2),
        )

        assertEquals(0L, forecast.daysLeft)
        assertEquals(0L, forecast.committedUpcoming)
        assertEquals(3_200_000L, forecast.projectedTotalSpend)
        assertEquals(1_800_000L, forecast.discretionaryRemaining)
        assertEquals(0L, forecast.discretionaryDailySafe)
        assertEquals(emptyList<ScheduledOccurrence>(), forecast.upcomingOccurrences)
        assertEquals(emptyMap<Long, Long>(), forecast.committedByCategory)
    }

    @Test
    fun projectedSpendExceedingLimitProducesNegativeRemainingAndZeroDailySafe() {
        val rent = RecurringCommitment(
            id = "rent",
            name = "Rent",
            amount = 3_500_000L,
            dayOfMonth = 25,
            categoryId = 10L,
            nextDueMonth = YearMonth.of(2026, 4),
        )

        val forecast = CashflowForecastCalculator.compute(
            periodStart = LocalDate.of(2026, 4, 1),
            periodEnd = LocalDate.of(2026, 4, 30),
            budgetLimit = 4_000_000L,
            spentSoFar = 1_200_000L,
            commitments = listOf(rent),
            today = LocalDate.of(2026, 4, 11),
        )

        assertEquals(3_500_000L, forecast.committedUpcoming)
        assertEquals(4_700_000L, forecast.projectedTotalSpend)
        assertEquals(-700_000L, forecast.discretionaryRemaining)
        assertEquals(0L, forecast.discretionaryDailySafe)
    }
}
