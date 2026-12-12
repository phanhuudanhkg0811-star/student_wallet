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
}
