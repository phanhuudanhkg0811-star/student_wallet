package com.example.student_wallet.feature.budget

import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.repository.BudgetLimit
import com.example.student_wallet.core.domain.repository.BudgetMove
import com.example.student_wallet.core.domain.repository.BudgetPlan
import com.example.student_wallet.core.domain.repository.BudgetRepository
import com.example.student_wallet.core.domain.repository.TransactionRepository
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneOffset
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BudgetAlertMonitorTest {

    private val now = Instant.parse("2026-12-09T12:00:00Z")
    private val budget = BudgetLimit("2026-12-01/2026-12-31", 1L, "Ăn uống", 100L)
    private val expense = Transaction(
        amount = 85L,
        type = TransactionType.EXPENSE,
        categoryId = 1L,
        categoryName = "Ăn uống",
        categoryEmoji = "",
        note = "",
        paymentMethod = PaymentMethod.CASH,
        timestampEpochMillis = now.toEpochMilli(),
    )

    @Test
    fun `marks notified only when notification delivery succeeds`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val delivered = mutableListOf<Pair<BudgetLimit, Int>>()
        var allowDelivery = false

        val budgetRepo = FakeBudgetRepo(listOf(budget))
        val txRepo = FakeTxRepo(listOf(expense))

        val monitor = BudgetAlertMonitor(
            context = null,
            budgets = budgetRepo,
            transactions = txRepo,
            dispatcher = dispatcher,
            sendNotification = { limit, tier ->
                delivered.add(limit to tier)
                allowDelivery
            },
            nowProvider = { now },
            zoneProvider = { ZoneOffset.UTC },
        )

        try {
            monitor.start()
            runCurrent()
            assertEquals(1, delivered.size)
            assertEquals(80, delivered.single().second)
            assertTrue("markNotified must NOT be called when delivery returns false", budgetRepo.notified.isEmpty())

            allowDelivery = true
            monitor.checkNow()
            runCurrent()
            assertEquals(listOf(Triple(budget.periodKey, budget.categoryId, 80)), budgetRepo.notified)
        } finally {
            monitor.stop()
        }
    }

    private class FakeBudgetRepo(initial: List<BudgetLimit>) : BudgetRepository {
        private val budgetsFlow = MutableStateFlow(initial)
        val notified = mutableListOf<Triple<String, Long, Int>>()

        override fun observePlans(): Flow<List<BudgetPlan>> = flowOf(emptyList())
        override fun observeBudgets(): Flow<List<BudgetLimit>> = budgetsFlow
        override fun observeMoves(): Flow<List<BudgetMove>> = flowOf(emptyList())
        override fun observeMonthlyTotalLimit(yearMonth: YearMonth): Flow<Long?> = flowOf(null)
        override suspend fun savePlan(plan: BudgetPlan) = Unit
        override suspend fun setLimit(limit: BudgetLimit) = Unit
        override suspend fun removeLimit(periodKey: String, categoryId: Long): BudgetLimit? = null
        override suspend fun toggleAlerts(periodKey: String, categoryId: Long) = Unit
        override suspend fun markNotified(periodKey: String, categoryId: Long, tier: Int) {
            notified.add(Triple(periodKey, categoryId, tier))
        }
        override suspend fun transfer(periodKey: String, from: Long, to: Long, amount: Long) = Unit
    }

    private class FakeTxRepo(initial: List<Transaction>) : TransactionRepository {
        private val txFlow = MutableStateFlow(initial)
        override fun observeTransactions(): Flow<List<Transaction>> = txFlow
        override fun observeCategories(): Flow<List<Category>> = flowOf(emptyList())
        override suspend fun addTransaction(transaction: Transaction): Long = 0L
    }
}
