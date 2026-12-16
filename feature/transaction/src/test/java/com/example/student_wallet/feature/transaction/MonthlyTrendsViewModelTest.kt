package com.example.student_wallet.feature.transaction

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.ThemeMode
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.model.UserSettings
import com.example.student_wallet.core.domain.repository.SettingsRepository
import com.example.student_wallet.core.domain.repository.TransactionRepository
import com.example.student_wallet.feature.transaction.trends.MonthlyTrendsViewModel
import java.io.IOException
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MonthlyTrendsViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val stores = mutableListOf<ViewModelStore>()
    private var clock = Instant.parse("2026-12-11T03:00:00Z").toEpochMilli()
    private var timeZone = ZoneId.of("Asia/Ho_Chi_Minh")

    @Before fun setup() { Dispatchers.setMain(dispatcher) }
    @After fun teardown() {
        stores.forEach { it.clear() }
        Dispatchers.resetMain()
    }

    private fun TestScope.model(repository: FakeRepository = FakeRepository(), settings: FakeSettings = FakeSettings()): MonthlyTrendsViewModel {
        val store = ViewModelStore().also(stores::add)
        val vm = ViewModelProvider(store, object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = MonthlyTrendsViewModel(
                repository, settings, now = { clock }, zone = { timeZone }, dispatcher = dispatcher,
            ) as T
        })[MonthlyTrendsViewModel::class.java]
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect() }
        runCurrent()
        return vm
    }

    @Test fun defaultsToCurrentMonthAndNavigatesAcrossGapsAndYearBoundaries() = runTest(dispatcher) {
        val vm = model(FakeRepository(listOf(row(100, "2025-12-10T00:00:00Z"))))
        assertEquals(YearMonth.of(2026, 12), vm.uiState.value.comparison?.month)
        assertTrue(vm.uiState.value.canGoBack)
        assertFalse(vm.uiState.value.canGoForward)
        repeat(12) { vm.previousMonth(); runCurrent() }
        assertEquals(YearMonth.of(2025, 12), vm.uiState.value.comparison?.month)
        assertFalse(vm.uiState.value.canGoBack)
        vm.previousMonth(); runCurrent()
        assertEquals(YearMonth.of(2025, 12), vm.uiState.value.comparison?.month)
        vm.nextMonth(); runCurrent()
        assertEquals(YearMonth.of(2026, 1), vm.uiState.value.comparison?.month)
        assertEquals(100L, vm.uiState.value.comparison?.previous?.expense)
        vm.currentMonth(); runCurrent()
        assertEquals(YearMonth.of(2026, 12), vm.uiState.value.comparison?.month)
    }

    @Test fun chartUsesExpenseOnlyAndKeepsMonthsStableWhenSelectingBars() = runTest(dispatcher) {
        val vm = model(FakeRepository(listOf(
            row(100, "2026-09-01T00:00:00Z"),
            row(550, "2026-11-01T00:00:00Z", income = true),
            row(75, "2026-11-01T00:00:00Z").copy(isDeleted = true),
            row(40, "2026-12-10T00:00:00Z"),
        )))
        val bars = vm.uiState.value.bars
        assertEquals(listOf(0L, 0L, 100L, 0L, 0L, 40L), bars.map { it.amount })
        vm.selectBar(bars.first().month)
        runCurrent()
        assertEquals(YearMonth.of(2026, 12), vm.uiState.value.comparison?.month)
        vm.selectBar(bars[2].month)
        runCurrent()
        assertEquals(YearMonth.of(2026, 9), vm.uiState.value.comparison?.month)
        assertEquals(bars, vm.uiState.value.bars)
        assertEquals(100L, vm.uiState.value.comparison?.current?.expense)
    }

    @Test fun addingEditingDeletingAndRestoringRowsRefreshesBothComparisonPeriods() = runTest(dispatcher) {
        val first = row(100, "2026-11-10T00:00:00Z")
        val second = row(50, "2026-12-10T00:00:00Z")
        val repo = FakeRepository(listOf(first, second))
        val vm = model(repo)
        assertEquals(50L, vm.uiState.value.comparison?.current?.expense)
        repo.rows.value += row(300, "2026-12-10T00:00:00Z", income = true)
        runCurrent()
        assertEquals(300L, vm.uiState.value.comparison?.current?.income)
        // Editing a date must move the amount into the other period.
        repo.rows.value = listOf(first, second.copy(timestampEpochMillis = first.timestampEpochMillis))
        runCurrent()
        assertEquals(0L, vm.uiState.value.comparison?.current?.expense)
        assertEquals(150L, vm.uiState.value.comparison?.previous?.expense)
        repo.rows.value = listOf(first.copy(isDeleted = true), second)
        runCurrent()
        assertEquals(0L, vm.uiState.value.comparison?.previous?.expense)
        repo.rows.value = listOf(first, second)
        runCurrent()
        assertEquals(100L, vm.uiState.value.comparison?.previous?.expense)
    }

    @Test fun emptyDatabaseHasAUsefulCurrentPeriodAndNoInvalidNavigation() = runTest(dispatcher) {
        val vm = model()
        assertFalse(vm.uiState.value.isLoading)
        assertFalse(vm.uiState.value.loadFailed)
        assertEquals(0, vm.uiState.value.comparison?.current?.count)
        assertFalse(vm.uiState.value.canGoBack)
        assertFalse(vm.uiState.value.canGoForward)
    }

    @Test fun currentMonthExcludesFutureRowsUntilTheyBecomeDue() = runTest(dispatcher) {
        val vm = model(FakeRepository(listOf(row(72000, "2026-12-11T03:01:00Z"))))
        assertEquals(0L, vm.uiState.value.comparison?.current?.expense)
        clock += 60_000
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(72000L, vm.uiState.value.comparison?.current?.expense)
    }

    @Test fun futureDatedRowsAreReachableWithoutChangingTheDefaultMonth() = runTest(dispatcher) {
        val vm = model(FakeRepository(listOf(row(100, "2027-01-10T00:00:00Z"))))
        assertEquals(YearMonth.of(2026, 12), vm.uiState.value.comparison?.month)
        assertTrue(vm.uiState.value.canGoForward)
        vm.nextMonth(); runCurrent()
        assertEquals(YearMonth.of(2027, 1), vm.uiState.value.comparison?.month)
        assertEquals(100L, vm.uiState.value.comparison?.current?.expense)
        assertFalse(vm.uiState.value.canGoForward)
    }

    @Test fun aDeletedSelectedMonthStaysVisibleAsEmptyUntilUserNavigatesAway() = runTest(dispatcher) {
        val repo = FakeRepository(listOf(row(100, "2026-11-10T00:00:00Z")))
        val vm = model(repo)
        vm.previousMonth(); runCurrent()
        repo.rows.value = emptyList(); runCurrent()
        assertEquals(YearMonth.of(2026, 11), vm.uiState.value.comparison?.month)
        assertEquals(0, vm.uiState.value.comparison?.current?.count)
        assertTrue(vm.uiState.value.canGoForward)
    }

    @Test fun readFailureCanBeRetriedAndDoesNotDisplayStaleTotals() = runTest(dispatcher) {
        val repo = FakeRepository(listOf(row(100, "2026-12-10T00:00:00Z"))).apply { failReads = true }
        val vm = model(repo)
        assertTrue(vm.uiState.value.loadFailed)
        assertNull(vm.uiState.value.comparison)
        repo.failReads = false
        vm.retry(); runCurrent()
        assertFalse(vm.uiState.value.loadFailed)
        assertEquals(100L, vm.uiState.value.comparison?.current?.expense)
    }

    @Test fun settingsChangesRefreshCurrencyWithoutConvertingOrChangingAmounts() = runTest(dispatcher) {
        val settings = FakeSettings()
        val vm = model(FakeRepository(listOf(row(100, "2026-12-10T00:00:00Z"))), settings)
        settings.preferences.value = UserSettings(currency = CurrencyOption.USD)
        runCurrent()
        assertEquals(CurrencyOption.USD, vm.uiState.value.currency)
        assertEquals(100L, vm.uiState.value.comparison?.current?.expense)
    }

    @Test fun monthRolloverRefreshesDefaultButPreservesAnExplicitHistoricalSelection() = runTest(dispatcher) {
        val vm = model(FakeRepository(listOf(row(100, "2026-11-10T00:00:00Z"))))
        clock = Instant.parse("2027-01-01T00:00:00Z").toEpochMilli()
        advanceTimeBy(60_000); runCurrent()
        assertEquals(YearMonth.of(2027, 1), vm.uiState.value.comparison?.month)
        vm.previousMonth(); runCurrent()
        clock = Instant.parse("2027-02-01T00:00:00Z").toEpochMilli()
        advanceTimeBy(60_000); runCurrent()
        assertEquals(YearMonth.of(2026, 12), vm.uiState.value.comparison?.month)
        assertEquals(YearMonth.of(2027, 2), vm.uiState.value.currentMonth)
    }

    @Test fun timeZoneChangesRebuildTheMonthlyBuckets() = runTest(dispatcher) {
        val vm = model(FakeRepository(listOf(row(100, "2026-11-30T17:00:00Z"))))
        assertEquals(100L, vm.uiState.value.comparison?.current?.expense)
        timeZone = ZoneId.of("UTC")
        advanceTimeBy(60_000); runCurrent()
        assertEquals(0L, vm.uiState.value.comparison?.current?.expense)
        assertEquals(100L, vm.uiState.value.comparison?.previous?.expense)
    }

    private fun row(amount: Long, time: String, income: Boolean = false) = Transaction(
        amount = amount, type = if (income) TransactionType.INCOME else TransactionType.EXPENSE,
        categoryId = 1, categoryName = "Test", categoryEmoji = "", note = "",
        paymentMethod = PaymentMethod.CASH, timestampEpochMillis = Instant.parse(time).toEpochMilli(),
    )

    private class FakeRepository(initial: List<Transaction> = emptyList()) : TransactionRepository {
        val rows = MutableStateFlow(initial)
        var failReads = false
        override fun observeTransactions() = flow {
            if (failReads) throw IOException()
            emitAll(rows)
        }
        override fun observeCategories() = flowOf(emptyList<com.example.student_wallet.core.domain.model.Category>())
        override suspend fun addTransaction(transaction: Transaction): Long = error("Statistics must not write transactions")
    }

    private class FakeSettings : SettingsRepository {
        val preferences = MutableStateFlow(UserSettings())
        override fun observeSettings() = preferences
        override suspend fun setThemeMode(themeMode: ThemeMode) = Unit
        override suspend fun setCurrency(currency: CurrencyOption) = Unit
        override suspend fun setDynamicColor(enabled: Boolean) = Unit
    }
}
