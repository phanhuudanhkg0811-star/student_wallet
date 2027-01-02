package com.example.student_wallet.feature.transaction.trends

import com.example.student_wallet.core.domain.model.*
import com.example.student_wallet.feature.transaction.recurring.MonthlyExpense
import java.time.LocalDate
import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Test

class PlanningTest {
    private val now = ZonedDateTime.parse("2028-02-20T10:00:00+07:00")
    private val today = now.toLocalDate()
    private val rent = MonthlyExpense("Rent", 200, 21, 1, PaymentMethod.CASH)
    private val periods = Periods.preset(RangeKind.MONTH, today)

    @Test fun yearAndWeeklyAnchorsSurviveLeapDays() {
        val yearly = rent.copy(day = 29, rule = Recurrence(PeriodUnit.YEAR)).start(now)
        assertEquals(LocalDate.of(2029, 2, 28), yearly.advance().date)
        assertEquals(LocalDate.of(2032, 2, 29), yearly.advance().advance().advance().advance().date)
        val weekly = rent.copy(rule = Recurrence(PeriodUnit.WEEK, 2, until = today.plusDays(15))).start(now)
        assertEquals(listOf(today.plusDays(1), today.plusDays(15)), weekly.dates(today.plusMonths(2)).toList())
        assertTrue(weekly.advance().advance().ended)
    }

    @Test fun pauseDoesNotBackfillSkippedDays() {
        val paused = rent.copy(rule = Recurrence(PeriodUnit.DAY)).start(now).togglePause(now)
        assertFalse(paused.active)
        assertEquals(today.plusDays(11), paused.togglePause(now.plusDays(10)).date)
        assertEquals(0, paused.dates(today.plusYears(1)).count())
    }

    @Test fun forecastSeparatesFixedVariableAndFutureEntries() {
        fun row(days: Long, amount: Long) = Transaction(amount = amount, type = TransactionType.EXPENSE,
            categoryId = 1, categoryName = "Home", categoryEmoji = "", note = "", paymentMethod = PaymentMethod.CASH,
            timestampEpochMillis = now.plusDays(days).toInstant().toEpochMilli())
        val bills = rent.copy(rule = Recurrence(PeriodUnit.WEEK)).start(now)
        val salary = rent.copy(amount = 700, day = 25, rule = Recurrence(type = TransactionType.INCOME)).start(now)
        val rows = listOf(row(-1, 300), row(-2, 100).copy(scheduleId = "old"), row(1, 40),
            row(-5, 20).copy(isDeleted = true), row(-32, 50))
        val result = analyze(rows, listOf(bills, salary), 200, periods, now)
        assertEquals(400L, result.a.expense)
        assertEquals(100L, result.a.fixed)
        assertEquals(50L, result.b.expense)
        assertEquals(90L, result.projection.estimated)
        assertEquals(440L, result.projection.upcoming)
        assertEquals(370L, result.projection.closing)
        assertEquals(result.projection.closing, result.projection.dailyBalances.last())
        assertEquals(today.plusDays(1), result.projection.shortage)
    }

    @Test fun scheduledExpenseAndPrepaidRowCountOncePerWalletAndOccurrence() {
        val plan = rent.start(now)
        val tx = plan.transaction(Category(1, "Home", "", TransactionType.EXPENSE, 0), now.zone)
            .copy(id = 10, scheduleId = null)
        fun forecast(row: Transaction, plans: List<com.example.student_wallet.feature.transaction.recurring.ExpenseSchedule> = listOf(plan)) =
            analyze(listOf(row), plans, 1000, periods, now).projection.upcoming
        assertEquals(200L, forecast(tx))
        assertEquals(400L, forecast(tx.copy(walletId = 2)))
        assertEquals(400L, forecast(tx.copy(note = "Other")))
        assertEquals(400L, forecast(tx.copy(paymentMethod = PaymentMethod.OTHER)))
        assertEquals(400L, forecast(tx, listOf(plan, plan.copy(id = "another"))))
        assertEquals(200L, forecast(tx.copy(scheduleId = plan.id)))
        assertFalse(plan.copy(pendingId = 10).ownsPending(tx))
        assertFalse(plan.copy(pendingId = 10).ownsPending(tx.copy(scheduleId = "another")))
        assertTrue(plan.copy(pendingId = 10).ownsPending(tx.copy(scheduleId = plan.id)))
    }

    @Test fun quarterCrossesYearBoundary() {
        val previous = Periods.preset(RangeKind.QUARTER, today).second
        assertEquals(Span(LocalDate.of(2027,10,1), LocalDate.of(2027,12,31)), previous)
    }
}
