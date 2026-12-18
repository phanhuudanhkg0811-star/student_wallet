package com.example.student_wallet.feature.budget

import com.example.student_wallet.core.domain.repository.BudgetLimit
import com.example.student_wallet.core.domain.repository.BudgetMove
import com.example.student_wallet.core.domain.repository.BudgetPlan
import com.example.student_wallet.core.domain.repository.BudgetRepository
import com.example.student_wallet.core.domain.repository.SavingGoalRepository
import com.example.student_wallet.core.domain.repository.WalletSavingGoal
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BudgetViewModelTest {
    private lateinit var dispatcher: TestDispatcher

    @Before
    fun setup() {
        dispatcher = StandardTestDispatcher()
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun teardown() = Dispatchers.resetMain()

    @Test
    fun editReplacesExistingLimitAndRetainsAlertPreference() = runTest(dispatcher) {
        val repo = FakeBudgetRepository()
        val original = limit(id = 1, amount = 300, alerts = false, lastNotifiedTier = 90)
        repo.setLimit(original)
        val viewModel = viewModel(repo)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
        runCurrent()

        viewModel.allocate(original.categoryId, original.name, 500)
        advanceUntilIdle()

        assertEquals(1, repo.limits.value.size)
        assertEquals(500L, repo.limits.value.single().amount)
        assertFalse(repo.limits.value.single().alerts)
        assertEquals(90, repo.limits.value.single().lastNotifiedTier)
    }

    @Test
    fun removalCanBeUndoneBeforeDeadlineAndBlocksConflictingWrites() = runTest(dispatcher) {
        val repo = FakeBudgetRepository()
        val removed = limit(id = 1, amount = 300, alerts = false, lastNotifiedTier = 90)
        repo.setLimit(removed)
        val viewModel = viewModel(repo)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
        runCurrent()

        viewModel.removeLimit(removed.categoryId)
        runCurrent()
        viewModel.state.first { it.pendingRemoval == removed }
        assertTrue(repo.limits.value.isEmpty())
        assertEquals(removed, viewModel.state.value.pendingRemoval)

        viewModel.allocate(2, "Di chuyển", 100)
        runCurrent()
        assertTrue(repo.limits.value.isEmpty())

        advanceTimeBy(4_999)
        viewModel.undoRemoval()
        advanceUntilIdle()

        assertEquals(listOf(removed), repo.limits.value)
        assertNull(viewModel.state.value.pendingRemoval)
    }

    @Test
    fun expiredUndoClearsSnapshotAndAllowsLaterWrites() = runTest(dispatcher) {
        val repo = FakeBudgetRepository()
        val removed = limit(id = 1)
        repo.setLimit(removed)
        val viewModel = viewModel(repo)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
        runCurrent()

        viewModel.removeLimit(removed.categoryId)
        runCurrent()
        advanceTimeBy(5_000)
        runCurrent()

        assertNull(viewModel.state.value.pendingRemoval)
        assertTrue(repo.limits.value.isEmpty())

        viewModel.allocate(2, "Di chuyển", 100)
        advanceUntilIdle()
        assertEquals(listOf(limit(id = 2, name = "Di chuyển", amount = 100)), repo.limits.value)
    }

    @Test
    fun failedRemovalKeepsTheLimitAndShowsFeedback() = runTest(dispatcher) {
        val repo = FakeBudgetRepository().apply { failRemove = true }
        val saved = limit(id = 1)
        repo.setLimit(saved)
        val viewModel = viewModel(repo)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
        runCurrent()

        viewModel.removeLimit(saved.categoryId)
        advanceUntilIdle()

        assertEquals(listOf(saved), repo.limits.value)
        assertNull(viewModel.state.value.pendingRemoval)
        assertTrue(viewModel.state.value.message?.isNotBlank() == true)
    }

    @Test
    fun failedUndoKeepsRecoveryAvailableForRetry() = runTest(dispatcher) {
        val repo = FakeBudgetRepository()
        val removed = limit(id = 1, alerts = false, lastNotifiedTier = 90)
        repo.setLimit(removed)
        val viewModel = viewModel(repo)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
        runCurrent()

        viewModel.removeLimit(removed.categoryId)
        runCurrent()
        viewModel.state.first { it.pendingRemoval == removed }
        repo.failRestore = true
        viewModel.undoRemoval()
        runCurrent()

        assertEquals(removed, viewModel.state.value.pendingRemoval)
        assertTrue(viewModel.state.value.message?.isNotBlank() == true)

        repo.failRestore = false
        viewModel.undoRemoval()
        advanceUntilIdle()

        assertEquals(listOf(removed), repo.limits.value)
        assertNull(viewModel.state.value.pendingRemoval)
    }

    @Test
    fun editWithStalePeriodCannotWriteIntoAnotherPeriod() = runTest(dispatcher) {
        val repo = FakeBudgetRepository()
        val viewModel = viewModel(repo)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { viewModel.state.collect {} }
        runCurrent()

        val originalPeriod = viewModel.state.value.workspace.period
        val originalKey = "${originalPeriod.start}/${originalPeriod.end}"
        repo.plans.value = listOf(BudgetPlan(
            originalPeriod.start.minusMonths(1), originalPeriod.end.minusMonths(1), 5_000,
        ))
        runCurrent()

        viewModel.allocate(1, "Ăn uống", 999, expectedPeriodKey = originalKey)
        advanceUntilIdle()

        assertTrue(repo.limits.value.isEmpty())
        assertTrue(viewModel.state.value.message?.isNotBlank() == true)
    }

    private fun viewModel(repo: FakeBudgetRepository) = BudgetViewModel(repo, FakeSavingGoalRepository()).apply {
        monotonicTime = { 0L }
    }

    private fun limit(
        id: Long,
        name: String = "Ăn uống",
        amount: Long = 300,
        alerts: Boolean = true,
        lastNotifiedTier: Int = 0,
    ) = BudgetLimit(activePlan.key, id, name, amount, alerts, lastNotifiedTier)

    private class FakeBudgetRepository : BudgetRepository {
        val plans = MutableStateFlow(listOf(activePlan))
        val limits = MutableStateFlow(emptyList<BudgetLimit>())
        private val moves = MutableStateFlow(emptyList<BudgetMove>())
        var failRemove = false
        var failRestore = false

        override fun observePlans() = plans.asStateFlow()
        override fun observeBudgets() = limits.asStateFlow()
        override fun observeMoves() = moves.asStateFlow()
        override fun observeMonthlyTotalLimit(yearMonth: YearMonth) = MutableStateFlow<Long?>(null)
        override suspend fun savePlan(plan: BudgetPlan) { plans.value = (plans.value.filterNot { it.key == plan.key } + plan) }
        override suspend fun setLimit(limit: BudgetLimit) {
            check(!failRestore) { "restore failed" }
            val before = limits.value.find { it.periodKey == limit.periodKey && it.categoryId == limit.categoryId }
            limits.value = (limits.value.filterNot { it.periodKey == limit.periodKey && it.categoryId == limit.categoryId } +
                limit.copy(alerts = before?.alerts ?: limit.alerts, lastNotifiedTier = before?.lastNotifiedTier ?: limit.lastNotifiedTier))
        }
        override suspend fun removeLimit(periodKey: String, categoryId: Long): BudgetLimit? {
            check(!failRemove) { "remove failed" }
            val removed = limits.value.find { it.periodKey == periodKey && it.categoryId == categoryId }
            if (removed != null) limits.value = limits.value - removed
            return removed
        }
        override suspend fun toggleAlerts(periodKey: String, categoryId: Long) = Unit
        override suspend fun transfer(periodKey: String, from: Long, to: Long, amount: Long) = Unit
        override suspend fun markNotified(periodKey: String, categoryId: Long, tier: Int) = Unit
    }

    private class FakeSavingGoalRepository : SavingGoalRepository {
        override fun observeGoals() = MutableStateFlow(emptyList<WalletSavingGoal>())
        override fun observeTotalSavedAmount() = MutableStateFlow(0L)
        override suspend fun createGoal(name: String, target: Long, daily: Long) = Unit
        override suspend fun updateGoal(id: Long, name: String, target: Long, daily: Long) = Unit
        override suspend fun contribute(id: Long, amount: Long, note: String) = Unit
    }

    companion object {
        private val activePlan = BudgetPlan(
            LocalDate.now().withDayOfMonth(1),
            LocalDate.now().withDayOfMonth(1).plusMonths(1).minusDays(1),
            income = 5_000,
        )
    }
}
