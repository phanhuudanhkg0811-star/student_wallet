package com.example.student_wallet.feature.transaction.wallet

import com.example.student_wallet.core.domain.model.*
import com.example.student_wallet.feature.transaction.entry.TransactionDraft
import com.example.student_wallet.feature.transaction.recurring.MonthlyExpense
import com.example.student_wallet.feature.transaction.search.LedgerSearch
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class WalletIntegrationTest {
    private val category = Category(1, "Food", "", TransactionType.EXPENSE, 0)
    private val row = Transaction(1, 100, TransactionType.EXPENSE, 1, "Food", "", "Rice", PaymentMethod.CASH, 123, walletId = 5)

    @Test fun editingWalletOnlyIsDirtyAndPreservesPaymentMethod() {
        val draft = TransactionDraft.from(row)
        assertFalse(draft.hasUnsavedChanges)
        val moved = draft.copy(walletId = 6)
        assertTrue(moved.hasUnsavedChanges)
        assertEquals(row.copy(walletId = 6), moved.transaction(listOf(category)))
    }

    @Test fun recurringExpensePostsToConfiguredWallet() {
        val schedule = MonthlyExpense("Rent", 100, 1, 1, PaymentMethod.CASH, 6)
            .start(Instant.EPOCH.atZone(ZoneOffset.UTC))
        assertEquals(6L, schedule.transaction(category, ZoneOffset.UTC).walletId)
    }

    @Test fun walletFilterCombinesWithOtherCriteria() {
        val query = LedgerSearch(walletId = 5, minimum = 50)
        assertTrue(query.active)
        assertEquals(listOf(row), query.select(listOf(row, row.copy(walletId = 6), row.copy(amount = 10)), null, ZoneOffset.UTC))
    }

    @Test fun sevenDaySeriesCountsFeesOnceAndExcludesFutureRows() {
        val transfer = WalletMovement(1, 5, 6, 20, 100, 1, "", 123, 1000)
        val correction = WalletMovement(2, 5, null, 60, 0, null, "Change", 124, 880)
        val trend = assetTrend(960, listOf(row, row.copy(timestampEpochMillis = 456)), listOf(transfer, correction),
            Instant.ofEpochMilli(300), ZoneOffset.UTC)
        assertEquals(List(6) { 1000L } + 960L, trend)
    }
}
