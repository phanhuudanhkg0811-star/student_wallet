package com.example.student_wallet.feature.budget

import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.repository.BudgetLimit
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BudgetAlertEvaluatorTest {
    private val now = Instant.parse("2026-12-09T12:00:00Z")
    private val budget = BudgetLimit("2026-12-01/2026-12-31", 1, "Ăn uống", 101)
    private fun expense(amount: Long) = Transaction(
        amount = amount, type = TransactionType.EXPENSE, categoryId = 1, categoryName = "Ăn uống",
        categoryEmoji = "", note = "", paymentMethod = PaymentMethod.CASH,
        timestampEpochMillis = now.toEpochMilli(),
    )

    @Test fun thresholdRoundsUpAndOnlyAdvances() {
        assertTrue(BudgetAlertEvaluator.evaluate(listOf(budget), listOf(expense(80)), now, ZoneOffset.UTC).isEmpty())
        assertEquals(80, BudgetAlertEvaluator.evaluate(listOf(budget), listOf(expense(81)), now, ZoneOffset.UTC).single().second)
        val notified = budget.copy(lastNotifiedTier = 90)
        assertTrue(BudgetAlertEvaluator.evaluate(listOf(notified), listOf(expense(91)), now, ZoneOffset.UTC).isEmpty())
        assertEquals(100, BudgetAlertEvaluator.evaluate(listOf(notified), listOf(expense(101)), now, ZoneOffset.UTC).single().second)
    }

    @Test fun deletedFutureAndDisabledEntriesDoNotTrigger() {
        val rows = listOf(expense(200).copy(isDeleted = true), expense(200).copy(timestampEpochMillis = now.toEpochMilli() + 1))
        assertTrue(BudgetAlertEvaluator.evaluate(listOf(budget), rows, now, ZoneOffset.UTC).isEmpty())
        assertTrue(BudgetAlertEvaluator.evaluate(listOf(budget.copy(alerts = false)), listOf(expense(200)), now, ZoneOffset.UTC).isEmpty())
    }

    @Test fun nextEvaluationDelaySchedulesSoonestActiveExpenseOrCapsAtMax() {
        val soonExpense = expense(50).copy(timestampEpochMillis = now.toEpochMilli() + 15 * 60_000L)
        assertEquals(
            15 * 60_000L,
            BudgetAlertEvaluator.nextEvaluationDelayMillis(listOf(budget), listOf(soonExpense), now, ZoneOffset.UTC),
        )

        val ignoredRows = listOf(
            expense(50).copy(isDeleted = true, timestampEpochMillis = now.toEpochMilli() + 5_000L),
            expense(50).copy(type = TransactionType.INCOME, timestampEpochMillis = now.toEpochMilli() + 5_000L),
            expense(50).copy(categoryId = 999L, timestampEpochMillis = now.toEpochMilli() + 5_000L),
        )
        assertEquals(
            60 * 60_000L,
            BudgetAlertEvaluator.nextEvaluationDelayMillis(listOf(budget), ignoredRows, now, ZoneOffset.UTC),
        )
        assertEquals(
            60 * 60_000L,
            BudgetAlertEvaluator.nextEvaluationDelayMillis(listOf(budget.copy(alerts = false)), listOf(soonExpense), now, ZoneOffset.UTC),
        )

        val nearMidnight = Instant.parse("2026-12-09T23:40:00Z")
        val nextDayExpense = expense(50).copy(timestampEpochMillis = Instant.parse("2026-12-10T01:00:00Z").toEpochMilli())
        assertEquals(
            20 * 60_000L,
            BudgetAlertEvaluator.nextEvaluationDelayMillis(listOf(budget), listOf(nextDayExpense), nearMidnight, ZoneOffset.UTC),
        )

        val immediateFuture = expense(50).copy(timestampEpochMillis = now.toEpochMilli() + 100L)
        assertEquals(
            1_000L,
            BudgetAlertEvaluator.nextEvaluationDelayMillis(listOf(budget), listOf(immediateFuture), now, ZoneOffset.UTC),
        )
    }

    @Test fun malformedOrReversedPeriodKeysAreSafelySkipped() {
        val badBudgets = listOf(
            budget.copy(periodKey = ""),
            budget.copy(periodKey = "bad-key"),
            budget.copy(periodKey = "2026-13-40/2026-12-31"),
            budget.copy(periodKey = "2026-12-31/2026-12-01"),
        )
        assertTrue(BudgetAlertEvaluator.evaluate(badBudgets, listOf(expense(200)), now, ZoneOffset.UTC).isEmpty())
    }
}
