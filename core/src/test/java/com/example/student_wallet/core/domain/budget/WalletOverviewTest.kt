package com.example.student_wallet.core.domain.budget

import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Test

class WalletOverviewTest {
    @Test fun savedMoneyReducesAvailableBalanceWithoutIncreasingSpending() {
        val now = Instant.parse("2026-12-09T12:00:00Z")
        fun row(id: Long, amount: Long, type: TransactionType, at: String, deleted: Boolean = false) = Transaction(
            id = id, amount = amount, type = type, categoryId = 1, categoryName = "Category",
            categoryEmoji = "", paymentMethod = PaymentMethod.CASH, note = "",
            timestampEpochMillis = Instant.parse(at).toEpochMilli(), isDeleted = deleted,
        )
        val rows = listOf(
            row(1, 1_000, TransactionType.INCOME, "2026-11-30T12:00:00Z"),
            row(2, 200, TransactionType.EXPENSE, "2026-12-09T08:00:00Z"),
            row(3, 500, TransactionType.EXPENSE, "2026-12-09T09:00:00Z", deleted = true),
            row(4, 900, TransactionType.EXPENSE, "2026-12-09T18:00:00Z"),
        )
        val totals = walletTotals(rows, 300, LocalDate.parse("2026-12-09"), ZoneOffset.UTC, now)
        assertEquals(500L, totals.available)
        assertEquals(0L, totals.monthlyIncome)
        assertEquals(200L, totals.monthlyExpense)
        assertEquals(200L, totals.todayExpense)
        assertEquals(mapOf(1L to 200L), totals.monthlyExpenseByCategory)
        assertEquals(listOf(2L, 1L), totals.recentTransactions.map { it.id })
    }

    @Test fun millisUntilNextMidnightHandlesMidDayNearMidnightAndDstSpringForward() {
        val midDay = Instant.parse("2026-12-09T12:00:00Z")
        assertEquals(12 * 60 * 60_000L, millisUntilNextMidnight(midDay, ZoneOffset.UTC))

        val halfSecondBeforeMidnight = Instant.parse("2026-12-09T23:59:59.500Z")
        assertEquals(1_000L, millisUntilNextMidnight(halfSecondBeforeMidnight, ZoneOffset.UTC))

        val newYork = ZoneId.of("America/New_York")
        val springForwardStart = Instant.parse("2026-03-08T05:00:00Z")
        assertEquals(23 * 60 * 60_000L, millisUntilNextMidnight(springForwardStart, newYork))
    }
}
