package com.example.student_wallet

import com.example.student_wallet.core.domain.budget.CommitmentForecastResult
import com.example.student_wallet.core.domain.budget.RecurringCommitment
import com.example.student_wallet.core.domain.budget.RecurringCommitmentObserver
import com.example.student_wallet.core.domain.budget.RecurringCommitmentSnapshot
import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.repository.BudgetLimit
import com.example.student_wallet.core.domain.repository.BudgetMove
import com.example.student_wallet.core.domain.repository.BudgetPlan
import com.example.student_wallet.core.domain.repository.BudgetRepository
import com.example.student_wallet.core.domain.repository.TransactionRepository
import com.example.student_wallet.feature.budget.BudgetEngine
import com.example.student_wallet.feature.budget.BudgetPeriod
import com.example.student_wallet.feature.budget.Spending
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Live host contract and Budget parity tests for ADR-009 (`dailySafe` & `dailySafeAfterBills`).
 */
class AssistantConnectionTest {

    private val zone: ZoneId = ZoneId.of("Asia/Ho_Chi_Minh")
    private val aprilPlan = BudgetPlan(
        start = LocalDate.of(2026, 4, 11),
        end = LocalDate.of(2026, 4, 30),
        income = 6_000_000L,
    )
    private val marchPlan = BudgetPlan(
        start = LocalDate.of(2026, 3, 1),
        end = LocalDate.of(2026, 3, 31),
        income = 5_000_000L,
    )
    private val aprilLimits = listOf(
        BudgetLimit(aprilPlan.key, 1L, "Ăn uống", 3_000_000L),
        BudgetLimit(aprilPlan.key, 2L, "Tiền trọ", 3_000_000L),
    )
    private val rent = RecurringCommitment(
        id = "rent",
        name = "Tiền trọ",
        amount = 3_000_000L,
        dayOfMonth = 11,
        categoryId = 2L,
        nextDueMonth = YearMonth.of(2026, 4),
    )

    private fun tx(id: Long, amount: Long, isoDateTime: String, categoryId: Long = 1L) = Transaction(
        id = id,
        amount = amount,
        type = TransactionType.EXPENSE,
        categoryId = categoryId,
        categoryName = if (categoryId == 2L) "Tiền trọ" else "Ăn uống",
        categoryEmoji = "",
        note = "tx-$id",
        paymentMethod = PaymentMethod.CASH,
        timestampEpochMillis = ZonedDateTime.parse(isoDateTime).toInstant().toEpochMilli(),
    )

    @Test
    fun hostBaseMatchesBudgetEngineAndAfterBillsMatchesForecastEvenWhenOtherPlansExist() = runBlocking {
        val today = LocalDate.of(2026, 4, 11)
        val txs = listOf(tx(1L, 1_000_000L, "2026-04-11T08:00:00+07:00"))
        val budgets = FakeBudgetRepo(listOf(marchPlan, aprilPlan), aprilLimits)
        val transactions = FakeTxRepo(txs)
        val observer = VerifiedObserver(listOf(rent))

        val baseOnly = dailySafe(budgets, transactions, zoneProvider = { zone }, todayProvider = { today })
        val afterBills = dailySafeAfterBills(budgets, transactions, observer, zoneProvider = { zone }, todayProvider = { today })

        val engineSummary = BudgetEngine.summary(
            period = BudgetPeriod(aprilPlan.start, aprilPlan.end),
            limit = 6_000_000L,
            spending = txs.map {
                Spending(it.id, it.categoryId, it.categoryName, it.amount, Instant.ofEpochMilli(it.timestampEpochMillis).atZone(zone).toLocalDate())
            },
            today = today,
        )

        assertNotNull(baseOnly)
        assertNotNull(afterBills)
        assertEquals(engineSummary.dailySafe, baseOnly!!.perDay)
        assertEquals(engineSummary.dailySafe, afterBills!!.base.perDay)
        assertEquals(engineSummary.remaining, afterBills.base.remaining)
        assertEquals(engineSummary.daysLeft, afterBills.base.daysLeft)
        assertEquals(aprilPlan.key, afterBills.planKey)
        assertEquals(aprilPlan.start, afterBills.periodStart)
        assertEquals(aprilPlan.end, afterBills.periodEnd)

        val forecast = (afterBills.commitments as CommitmentForecastResult.Available).forecast
        assertEquals(3_000_000L, forecast.committedUpcoming)
        assertEquals(100_000L, forecast.discretionaryDailySafe)
        assertEquals(1_000_000L, afterBills.todaySpent)
    }

    @Test
    fun liveHostOnMay1WithNoCoveringPlanReturnsNullLikeCf04() = runBlocking {
        val may1 = LocalDate.of(2026, 5, 1)
        val budgets = FakeBudgetRepo(listOf(aprilPlan), aprilLimits)
        val transactions = FakeTxRepo(listOf(tx(1L, 1_000_000L, "2026-04-11T08:00:00+07:00")))

        assertNull(dailySafe(budgets, transactions, zoneProvider = { zone }, todayProvider = { may1 }))
        assertNull(dailySafeAfterBills(budgets, transactions, VerifiedObserver(listOf(rent)), zoneProvider = { zone }, todayProvider = { may1 }))
    }

    @Test
    fun missingAdapterOrEmptyStandInReturnsBaseWithUnavailableForecast() = runBlocking {
        val today = LocalDate.of(2026, 4, 11)
        val budgets = FakeBudgetRepo(listOf(aprilPlan), aprilLimits)
        val transactions = FakeTxRepo(listOf(tx(1L, 1_000_000L, "2026-04-11T08:00:00+07:00")))

        for (observer in listOf(null, RecurringCommitmentObserver.Empty)) {
            val snapshot = dailySafeAfterBills(budgets, transactions, observer, zoneProvider = { zone }, todayProvider = { today })!!
            assertEquals(250_000L, snapshot.base.perDay)
            assertEquals(CommitmentForecastResult.Unavailable, snapshot.commitments)
        }
    }

    @Test
    fun phasedPostingOnLiveHostCountsRentOnce() = runBlocking {
        val today = LocalDate.of(2026, 4, 11)
        val budgets = FakeBudgetRepo(listOf(aprilPlan), aprilLimits)
        val baseTx = tx(1L, 1_000_000L, "2026-04-11T08:00:00+07:00")
        val postedRent = tx(42L, 3_000_000L, "2026-04-11T00:01:00+07:00", categoryId = 2L)

        val midPosting = dailySafeAfterBills(
            budgets = budgets,
            transactions = FakeTxRepo(listOf(baseTx, postedRent)),
            commitments = VerifiedObserver(listOf(rent.copy(pendingTransactionId = 42L))),
            zoneProvider = { zone },
            todayProvider = { today },
        )!!
        assertEquals(100_000L, midPosting.base.perDay)
        val forecast = (midPosting.commitments as CommitmentForecastResult.Available).forecast
        assertEquals(0L, forecast.committedUpcoming)
        assertEquals(100_000L, forecast.discretionaryDailySafe)
    }

    private class VerifiedObserver(private val list: List<RecurringCommitment>) : RecurringCommitmentObserver {
        override fun observeCommitments(): Flow<List<RecurringCommitment>> = flowOf(list)
        override fun observeCommitmentSnapshot(): Flow<RecurringCommitmentSnapshot> =
            flowOf(RecurringCommitmentSnapshot.Verified(list))
    }

    private class FakeBudgetRepo(
        plans: List<BudgetPlan>,
        limits: List<BudgetLimit>,
    ) : BudgetRepository {
        private val plansFlow = MutableStateFlow(plans)
        private val limitsFlow = MutableStateFlow(limits)
        override fun observePlans(): Flow<List<BudgetPlan>> = plansFlow
        override fun observeBudgets(): Flow<List<BudgetLimit>> = limitsFlow
        override fun observeMoves(): Flow<List<BudgetMove>> = flowOf(emptyList())
        override fun observeMonthlyTotalLimit(yearMonth: YearMonth): Flow<Long?> = flowOf(null)
        override suspend fun savePlan(plan: BudgetPlan) = Unit
        override suspend fun setLimit(limit: BudgetLimit) = Unit
        override suspend fun removeLimit(periodKey: String, categoryId: Long): BudgetLimit? = null
        override suspend fun toggleAlerts(periodKey: String, categoryId: Long) = Unit
        override suspend fun transfer(periodKey: String, from: Long, to: Long, amount: Long) = Unit
        override suspend fun markNotified(periodKey: String, categoryId: Long, tier: Int) = Unit
    }

    private class FakeTxRepo(txs: List<Transaction>) : TransactionRepository {
        private val txsFlow = MutableStateFlow(txs)
        override fun observeTransactions(): Flow<List<Transaction>> = txsFlow
        override fun observeCategories(): Flow<List<Category>> = flowOf(emptyList())
        override suspend fun addTransaction(transaction: Transaction): Long = 1L
    }
}
