package com.example.student_wallet.core.domain.budget

import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.repository.BudgetLimit
import com.example.student_wallet.core.domain.repository.BudgetMove
import com.example.student_wallet.core.domain.repository.BudgetPlan
import com.example.student_wallet.core.domain.repository.BudgetRepository
import com.example.student_wallet.core.domain.repository.TransactionRepository
import java.io.IOException
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BudgetAllowanceSnapshotTest {

    private val zone: ZoneId = ZoneId.of("Asia/Ho_Chi_Minh")
    private val aprilPlan = BudgetPlan(
        start = LocalDate.of(2026, 4, 11),
        end = LocalDate.of(2026, 4, 30),
        income = 6_000_000L,
    )
    private val aprilLimits = listOf(
        BudgetLimit(aprilPlan.key, 1L, "Ăn uống", 3_000_000L),
        BudgetLimit(aprilPlan.key, 2L, "Tiền trọ", 3_000_000L),
    )
    private val rentUnposted = RecurringCommitment(
        id = "rent",
        name = "Tiền trọ",
        amount = 3_000_000L,
        dayOfMonth = 11,
        categoryId = 2L,
        nextDueMonth = YearMonth.of(2026, 4),
    )

    private fun expense(
        id: Long,
        amount: Long,
        dateTime: String,
        categoryId: Long = 1L,
        isDeleted: Boolean = false,
        type: TransactionType = TransactionType.EXPENSE,
    ) = Transaction(
        id = id,
        amount = amount,
        type = type,
        categoryId = categoryId,
        categoryName = if (categoryId == 2L) "Tiền trọ" else "Ăn uống",
        categoryEmoji = "",
        note = "note-$id",
        paymentMethod = PaymentMethod.CASH,
        timestampEpochMillis = ZonedDateTime.parse(dateTime).toInstant().toEpochMilli(),
        isDeleted = isDeleted,
    )

    @Test
    fun cf01_unpostedRentReducesDailyAllowance() = runBlocking {
        val result = BudgetAllowanceSnapshotReader.readForToday(
            budgets = FakeBudgetRepo(listOf(aprilPlan), aprilLimits),
            transactions = FakeTxRepo(listOf(expense(1L, 1_000_000L, "2026-04-11T09:00:00+07:00"))),
            commitments = VerifiedObserver(listOf(rentUnposted)),
            zoneProvider = { zone },
            todayProvider = { LocalDate.of(2026, 4, 11) },
        )

        assertNotNull(result)
        val snapshot = result!!
        assertEquals(aprilPlan.key, snapshot.planKey)
        assertEquals(LocalDate.of(2026, 4, 11), snapshot.periodStart)
        assertEquals(LocalDate.of(2026, 4, 30), snapshot.periodEnd)
        assertEquals(20L, snapshot.base.daysLeft)
        assertEquals(1_000_000L, snapshot.base.spentSoFar)
        assertEquals(1_000_000L, snapshot.base.todaySpent)
        assertEquals(250_000L, snapshot.base.dailySafe)
        val forecast = (snapshot.commitmentForecast as CommitmentForecastResult.Available).forecast
        assertEquals(3_000_000L, forecast.committedUpcoming)
        assertEquals(100_000L, forecast.discretionaryDailySafe)
        assertFalse(snapshot.isClosedPeriod)
    }

    @Test
    fun cf02_phasedPostingNeverDoubleCountsRentAndHandlesRollbackRetry() = runBlocking {
        val baseSpend = expense(1L, 1_000_000L, "2026-04-11T09:00:00+07:00")
        val postedRent = expense(42L, 3_000_000L, "2026-04-11T00:01:00+07:00", categoryId = 2L)
        val retryRent = expense(43L, 3_000_000L, "2026-04-11T00:01:00+07:00", categoryId = 2L)
        val today = LocalDate.of(2026, 4, 11)

        // Phase 1: Journaled pendingTransactionId=42 written BEFORE Room commit -> rent NOT yet in ledger.
        val beforeCommit = BudgetAllowanceSnapshotReader.readForToday(
            budgets = FakeBudgetRepo(listOf(aprilPlan), aprilLimits),
            transactions = FakeTxRepo(listOf(baseSpend)),
            commitments = VerifiedObserver(listOf(rentUnposted.copy(pendingTransactionId = 42L))),
            zoneProvider = { zone },
            todayProvider = { today },
        )!!
        assertEquals(250_000L, beforeCommit.base.dailySafe)
        val beforeForecast = (beforeCommit.commitmentForecast as CommitmentForecastResult.Available).forecast
        assertEquals(3_000_000L, beforeForecast.committedUpcoming)
        assertEquals(100_000L, beforeForecast.discretionaryDailySafe)

        // Phase 2: Room committed id=42, BEFORE recurring store advances nextDueMonth (still 2026-04).
        val afterCommitBeforeAdvance = BudgetAllowanceSnapshotReader.readForToday(
            budgets = FakeBudgetRepo(listOf(aprilPlan), aprilLimits),
            transactions = FakeTxRepo(listOf(baseSpend, postedRent)),
            commitments = VerifiedObserver(listOf(rentUnposted.copy(pendingTransactionId = 42L))),
            zoneProvider = { zone },
            todayProvider = { today },
        )!!
        assertEquals(4_000_000L, afterCommitBeforeAdvance.base.spentSoFar)
        assertEquals(100_000L, afterCommitBeforeAdvance.base.dailySafe)
        val midForecast = (afterCommitBeforeAdvance.commitmentForecast as CommitmentForecastResult.Available).forecast
        assertEquals(0L, midForecast.committedUpcoming)
        assertEquals(100_000L, midForecast.discretionaryDailySafe)

        // Phase 3: Schedule advanced to 2026-05 and pendingId cleared.
        val afterAdvance = BudgetAllowanceSnapshotReader.readForToday(
            budgets = FakeBudgetRepo(listOf(aprilPlan), aprilLimits),
            transactions = FakeTxRepo(listOf(baseSpend, postedRent)),
            commitments = VerifiedObserver(listOf(rentUnposted.copy(nextDueMonth = YearMonth.of(2026, 5), pendingTransactionId = null))),
            zoneProvider = { zone },
            todayProvider = { today },
        )!!
        assertEquals(100_000L, afterAdvance.base.dailySafe)
        val afterForecast = (afterAdvance.commitmentForecast as CommitmentForecastResult.Available).forecast
        assertEquals(0L, afterForecast.committedUpcoming)
        assertEquals(100_000L, afterForecast.discretionaryDailySafe)

        // Rolled-back write: pendingId=42 in journal, Room rolled back (no row 42) -> stays in commitments.
        val rolledBack = BudgetAllowanceSnapshotReader.readForToday(
            budgets = FakeBudgetRepo(listOf(aprilPlan), aprilLimits),
            transactions = FakeTxRepo(listOf(baseSpend)),
            commitments = VerifiedObserver(listOf(rentUnposted.copy(pendingTransactionId = 42L))),
            zoneProvider = { zone },
            todayProvider = { today },
        )!!
        assertEquals(3_000_000L, (rolledBack.commitmentForecast as CommitmentForecastResult.Available).forecast.committedUpcoming)

        // Subsequent retry commits row 43 with pendingId=43 -> reconciled cleanly without double-counting.
        val retried = BudgetAllowanceSnapshotReader.readForToday(
            budgets = FakeBudgetRepo(listOf(aprilPlan), aprilLimits),
            transactions = FakeTxRepo(listOf(baseSpend, retryRent)),
            commitments = VerifiedObserver(listOf(rentUnposted.copy(pendingTransactionId = 43L))),
            zoneProvider = { zone },
            todayProvider = { today },
        )!!
        assertEquals(100_000L, retried.base.dailySafe)
        assertEquals(0L, (retried.commitmentForecast as CommitmentForecastResult.Available).forecast.committedUpcoming)
        assertEquals(100_000L, (retried.commitmentForecast as CommitmentForecastResult.Available).forecast.discretionaryDailySafe)
    }

    @Test
    fun reconciliationNeverMatchesManualExpenseByAmountCategoryOrDueDateAlone() {
        val manualSameFields = expense(99L, 3_000_000L, "2026-04-11T00:01:00+07:00", categoryId = 2L)
        val eval = BudgetAllowanceSnapshot.evaluatePeriod(
            planKey = aprilPlan.key,
            periodStart = aprilPlan.start,
            periodEnd = aprilPlan.end,
            budgetLimit = 6_000_000L,
            transactions = listOf(manualSameFields),
            commitments = RecurringCommitmentSnapshot.Verified(listOf(rentUnposted)),
            asOfDate = LocalDate.of(2026, 4, 11),
            zoneId = zone,
        )

        val forecast = (eval.commitmentForecast as CommitmentForecastResult.Available).forecast
        assertEquals(3_000_000L, eval.base.spentSoFar)
        assertEquals(3_000_000L, forecast.committedUpcoming)
        assertEquals(0L, forecast.discretionaryRemaining)
    }

    @Test
    fun cf03_verifiedEmptyCommitmentsEstablishesZeroInPeriodTotal() = runBlocking {
        val result = BudgetAllowanceSnapshotReader.readForToday(
            budgets = FakeBudgetRepo(listOf(aprilPlan), aprilLimits),
            transactions = FakeTxRepo(listOf(expense(1L, 1_000_000L, "2026-04-11T09:00:00+07:00"))),
            commitments = VerifiedObserver(emptyList()),
            zoneProvider = { zone },
            todayProvider = { LocalDate.of(2026, 4, 11) },
        )!!

        assertEquals(250_000L, result.base.dailySafe)
        val forecast = (result.commitmentForecast as CommitmentForecastResult.Available).forecast
        assertEquals(0L, forecast.committedUpcoming)
        assertEquals(250_000L, forecast.discretionaryDailySafe)
    }

    @Test
    fun cf04_missingPlanOrNonPositiveAllocationReturnsNull() = runBlocking {
        val noPlan = BudgetAllowanceSnapshotReader.readForToday(
            budgets = FakeBudgetRepo(emptyList(), emptyList()),
            transactions = FakeTxRepo(emptyList()),
            commitments = VerifiedObserver(emptyList()),
            zoneProvider = { zone },
            todayProvider = { LocalDate.of(2026, 4, 11) },
        )
        assertNull(noPlan)

        val zeroAllocated = BudgetAllowanceSnapshotReader.readForToday(
            budgets = FakeBudgetRepo(listOf(aprilPlan), listOf(BudgetLimit(aprilPlan.key, 1L, "Ăn uống", 0L))),
            transactions = FakeTxRepo(emptyList()),
            commitments = VerifiedObserver(emptyList()),
            zoneProvider = { zone },
            todayProvider = { LocalDate.of(2026, 4, 11) },
        )
        assertNull(zeroAllocated)
    }

    @Test
    fun cf05_closedPeriodSentinelAtEngineBoundaryAndNullOnLiveHost() = runBlocking {
        val closedEval = BudgetAllowanceSnapshot.evaluatePeriod(
            planKey = aprilPlan.key,
            periodStart = aprilPlan.start,
            periodEnd = aprilPlan.end,
            budgetLimit = 6_000_000L,
            transactions = listOf(expense(1L, 1_000_000L, "2026-04-11T09:00:00+07:00")),
            commitments = RecurringCommitmentSnapshot.Verified(listOf(rentUnposted)),
            asOfDate = LocalDate.of(2026, 5, 1),
            zoneId = zone,
        )
        assertTrue(closedEval.isClosedPeriod)
        assertEquals(0L, closedEval.base.daysLeft)
        assertEquals(0L, closedEval.base.dailySafe)
        val forecast = (closedEval.commitmentForecast as CommitmentForecastResult.Available).forecast
        assertEquals(0L, forecast.daysLeft)
        assertEquals(0L, forecast.committedUpcoming)
        assertEquals(0L, forecast.discretionaryDailySafe)

        val liveMay1 = BudgetAllowanceSnapshotReader.readForToday(
            budgets = FakeBudgetRepo(listOf(aprilPlan), aprilLimits),
            transactions = FakeTxRepo(listOf(expense(1L, 1_000_000L, "2026-04-11T09:00:00+07:00"))),
            commitments = VerifiedObserver(listOf(rentUnposted)),
            zoneProvider = { zone },
            todayProvider = { LocalDate.of(2026, 5, 1) },
        )
        assertNull(liveMay1)
    }

    @Test
    fun cf06_overcommittedPlanFloorsAdjustedDailyToZeroWithNegativeDiscretionaryRemaining() {
        val bigBills = listOf(
            rentUnposted.copy(id = "rent", amount = 3_500_000L),
            rentUnposted.copy(id = "tuition", name = "Học phí", amount = 2_000_000L, dayOfMonth = 20),
        )
        val eval = BudgetAllowanceSnapshot.evaluatePeriod(
            planKey = aprilPlan.key,
            periodStart = aprilPlan.start,
            periodEnd = aprilPlan.end,
            budgetLimit = 6_000_000L,
            transactions = listOf(expense(1L, 1_000_000L, "2026-04-11T09:00:00+07:00")),
            commitments = RecurringCommitmentSnapshot.Verified(bigBills),
            asOfDate = LocalDate.of(2026, 4, 11),
            zoneId = zone,
        )

        assertEquals(250_000L, eval.base.dailySafe)
        val forecast = (eval.commitmentForecast as CommitmentForecastResult.Available).forecast
        assertEquals(5_500_000L, forecast.committedUpcoming)
        assertEquals(-500_000L, forecast.discretionaryRemaining)
        assertEquals(0L, forecast.discretionaryDailySafe)
    }

    @Test
    fun cf07_missingAdapterLegacyEmptyFailedReadAndUnstableReadYieldUnavailableAndPreserveBase() = runBlocking {
        val txs = FakeTxRepo(listOf(expense(1L, 1_000_000L, "2026-04-11T09:00:00+07:00")))
        val budgets = FakeBudgetRepo(listOf(aprilPlan), aprilLimits)
        val today = LocalDate.of(2026, 4, 11)

        val legacyEmptyObserver = object : RecurringCommitmentObserver {
            override fun observeCommitments(): Flow<List<RecurringCommitment>> = flowOf(emptyList())
        }
        val failingObserver = object : RecurringCommitmentObserver {
            override fun observeCommitments(): Flow<List<RecurringCommitment>> = flowOf(emptyList())
            override fun observeCommitmentSnapshot(): Flow<RecurringCommitmentSnapshot> =
                flow { throw IOException("DataStore failed") }
        }
        val unavailableObserver = object : RecurringCommitmentObserver {
            override fun observeCommitments(): Flow<List<RecurringCommitment>> = flowOf(emptyList())
            override fun observeCommitmentSnapshot(): Flow<RecurringCommitmentSnapshot> =
                flowOf(RecurringCommitmentSnapshot.Unavailable)
        }
        var mutationCounter = 0L
        val unstableObserver = object : RecurringCommitmentObserver {
            override fun observeCommitments(): Flow<List<RecurringCommitment>> = flowOf(emptyList())
            override fun observeCommitmentSnapshot(): Flow<RecurringCommitmentSnapshot> = flow {
                mutationCounter++
                emit(RecurringCommitmentSnapshot.Verified(listOf(rentUnposted.copy(amount = 3_000_000L + mutationCounter))))
            }
        }

        val cases: List<RecurringCommitmentObserver?> = listOf(
            null,
            RecurringCommitmentObserver.Empty,
            legacyEmptyObserver,
            failingObserver,
            unavailableObserver,
            unstableObserver,
        )
        for (observer in cases) {
            val result = BudgetAllowanceSnapshotReader.readForToday(
                budgets = budgets,
                transactions = txs,
                commitments = observer,
                zoneProvider = { zone },
                todayProvider = { today },
            )!!
            assertEquals(250_000L, result.base.dailySafe)
            assertEquals(CommitmentForecastResult.Unavailable, result.commitmentForecast)
        }
    }

    @Test
    fun cf08_overdueInPeriodIncludedWhileBeforePeriodOverdueExcludedAndWholeUnitRounded() {
        val beforePeriodOverdue = RecurringCommitment(
            id = "early-water",
            name = "Nước",
            amount = 200_000L,
            dayOfMonth = 5,
            categoryId = 2L,
            nextDueMonth = YearMonth.of(2026, 4), // Apr 5 is before plan start Apr 11
        )
        val eval = BudgetAllowanceSnapshot.evaluatePeriod(
            planKey = aprilPlan.key,
            periodStart = aprilPlan.start,
            periodEnd = aprilPlan.end,
            budgetLimit = 6_000_000L,
            transactions = listOf(expense(1L, 1_000_000L, "2026-04-11T09:00:00+07:00")),
            commitments = RecurringCommitmentSnapshot.Verified(listOf(rentUnposted, beforePeriodOverdue)),
            asOfDate = LocalDate.of(2026, 4, 12),
            zoneId = zone,
        )

        assertEquals(19L, eval.base.daysLeft)
        assertEquals(263_157L, eval.base.dailySafe)
        val forecast = (eval.commitmentForecast as CommitmentForecastResult.Available).forecast
        assertEquals(3_000_000L, forecast.committedUpcoming)
        assertEquals(105_263L, forecast.discretionaryDailySafe)
        assertEquals(listOf("rent"), forecast.upcomingOccurrences.map { it.commitmentId })
    }

    @Test
    fun localMidnightBoundaryAndDeletedOrIncomeTransactionsAreHandledAccurately() {
        val txs = listOf(
            // 2026-04-10 23:59:59.999 +07:00 -> Apr 10 (before plan start) -> excluded
            expense(1L, 500_000L, "2026-04-10T23:59:59.999+07:00"),
            // 2026-04-11 00:00:00.000 +07:00 -> Apr 11 (local midnight) -> included in spentSoFar & todaySpent
            expense(2L, 400_000L, "2026-04-11T00:00:00+07:00"),
            // 2026-04-11 23:59:59.999 +07:00 -> Apr 11 -> included
            expense(3L, 600_000L, "2026-04-11T23:59:59.999+07:00"),
            // 2026-04-12 00:00:00.000 +07:00 -> Apr 12 (future relative to Apr 11) -> excluded
            expense(4L, 700_000L, "2026-04-12T00:00:00+07:00"),
            // Deleted expense on Apr 11 -> excluded
            expense(5L, 800_000L, "2026-04-11T12:00:00+07:00", isDeleted = true),
            // Income on Apr 11 -> excluded
            expense(6L, 5_000_000L, "2026-04-11T12:00:00+07:00", type = TransactionType.INCOME),
        )
        val eval = BudgetAllowanceSnapshot.evaluatePeriod(
            planKey = aprilPlan.key,
            periodStart = aprilPlan.start,
            periodEnd = aprilPlan.end,
            budgetLimit = 6_000_000L,
            transactions = txs,
            commitments = RecurringCommitmentSnapshot.Verified(emptyList()),
            asOfDate = LocalDate.of(2026, 4, 11),
            zoneId = zone,
        )

        assertEquals(1_000_000L, eval.base.spentSoFar)
        assertEquals(1_000_000L, eval.base.todaySpent)
        assertEquals(250_000L, eval.base.dailySafe)
    }

    @Test(expected = CancellationException::class)
    fun cancellationExceptionPropagatesFromCommitmentObserver(): Unit = runBlocking {
        val cancellingObserver = object : RecurringCommitmentObserver {
            override fun observeCommitments(): Flow<List<RecurringCommitment>> = flowOf(emptyList())
            override fun observeCommitmentSnapshot(): Flow<RecurringCommitmentSnapshot> =
                flow { throw CancellationException("cancelled") }
        }
        BudgetAllowanceSnapshotReader.readForToday(
            budgets = FakeBudgetRepo(listOf(aprilPlan), aprilLimits),
            transactions = FakeTxRepo(emptyList()),
            commitments = cancellingObserver,
            zoneProvider = { zone },
            todayProvider = { LocalDate.of(2026, 4, 11) },
        )
    }

    private class VerifiedObserver(
        private val items: List<RecurringCommitment>,
    ) : RecurringCommitmentObserver {
        override fun observeCommitments(): Flow<List<RecurringCommitment>> = flowOf(items)
        override fun observeCommitmentSnapshot(): Flow<RecurringCommitmentSnapshot> =
            flowOf(RecurringCommitmentSnapshot.Verified(items))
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

    private class FakeTxRepo(
        txs: List<Transaction>,
    ) : TransactionRepository {
        private val txsFlow = MutableStateFlow(txs)
        override fun observeTransactions(): Flow<List<Transaction>> = txsFlow
        override fun observeCategories(): Flow<List<Category>> = flowOf(emptyList())
        override suspend fun addTransaction(transaction: Transaction): Long = 1L
    }
}
