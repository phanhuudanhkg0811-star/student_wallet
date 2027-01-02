package com.example.student_wallet.feature.transaction.recurring

import com.example.student_wallet.core.domain.model.PaymentMethod
import java.io.IOException
import java.time.ZonedDateTime
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RecurringViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private val rent = MonthlyExpense("Rent", 2_500_000L, 15, 1L, PaymentMethod.BANK_TRANSFER)
    private val internet = MonthlyExpense("Internet", 200_000L, 10, 1L, PaymentMethod.MOMO)
    private val now = ZonedDateTime.parse("2026-12-20T09:00:00+07:00")

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `add increments added counter persists schedule and clears busy`() = runTest(testDispatcher) {
        val store = FakeRecurringScheduleStore()
        val viewModel = RecurringViewModel(store)

        viewModel.add(rent)
        advanceUntilIdle()

        assertEquals(listOf(rent), store.addedExpenses)
        assertEquals(1, store.items.value.size)
        assertEquals(ScheduleAction(busy = false, failed = false, added = 1), viewModel.action.value)
    }

    @Test
    fun `remove deletes schedule without incrementing added counter`() = runTest(testDispatcher) {
        val store = FakeRecurringScheduleStore()
        val viewModel = RecurringViewModel(store)

        viewModel.add(rent)
        advanceUntilIdle()
        val id = store.items.value.single().id

        viewModel.remove(id)
        advanceUntilIdle()

        assertEquals(listOf(id), store.removedIds)
        assertTrue(store.items.value.isEmpty())
        assertEquals(ScheduleAction(busy = false, failed = false, added = 1), viewModel.action.value)
    }

    @Test
    fun `failure sets failed flag and subsequent success clears it`() = runTest(testDispatcher) {
        val store = FakeRecurringScheduleStore()
        val viewModel = RecurringViewModel(store)

        store.nextError = IOException("Disk full")
        viewModel.add(rent)
        advanceUntilIdle()
        assertFalse(viewModel.action.value.busy)
        assertTrue(viewModel.action.value.failed)
        assertEquals(0, viewModel.action.value.added)

        store.nextError = IllegalStateException("Scheduler unavailable")
        viewModel.remove("missing-id")
        advanceUntilIdle()
        assertFalse(viewModel.action.value.busy)
        assertTrue(viewModel.action.value.failed)
        assertEquals(0, viewModel.action.value.added)

        store.nextError = null
        viewModel.add(internet)
        advanceUntilIdle()
        assertEquals(ScheduleAction(busy = false, failed = false, added = 1), viewModel.action.value)
    }

    @Test
    fun `concurrent add while busy is dropped cleanly without duplicate write`() = runTest(testDispatcher) {
        val gate = CompletableDeferred<Unit>()
        val store = FakeRecurringScheduleStore(addGate = gate)
        val viewModel = RecurringViewModel(store)

        viewModel.add(rent)
        runCurrent()
        assertTrue(viewModel.action.value.busy)

        viewModel.add(internet)
        runCurrent()
        assertEquals(listOf(rent), store.addedExpenses)

        gate.complete(Unit)
        advanceUntilIdle()

        assertEquals(listOf(rent), store.addedExpenses)
        assertEquals(1, store.items.value.size)
        assertEquals(ScheduleAction(busy = false, failed = false, added = 1), viewModel.action.value)
    }

    @Test
    fun `schedules flow emits updates and marks failed when upstream throws`() = runTest(testDispatcher) {
        val store = FakeRecurringScheduleStore()
        val viewModel = RecurringViewModel(store)
        val job = launch { viewModel.schedules.collect {} }
        advanceUntilIdle()

        viewModel.add(rent)
        advanceUntilIdle()
        assertEquals(1, viewModel.schedules.value?.size)
        job.cancel()

        val failingStore = object : RecurringScheduleStore {
            var fail = true
            override val schedules: Flow<List<ExpenseSchedule>> = flow {
                if (fail) throw IOException("Corrupt prefs")
                emit(emptyList())
            }
            override suspend fun add(expense: MonthlyExpense, now: ZonedDateTime) = Unit
            override suspend fun remove(id: String) = Unit
        }
        val failingVm = RecurringViewModel(failingStore)
        val failJob = launch { failingVm.schedules.collect {} }
        advanceUntilIdle()
        assertTrue(failingVm.action.value.failed)
        failingStore.fail = false
        failingVm.retry()
        advanceUntilIdle()
        assertFalse(failingVm.action.value.failed)
        assertEquals(emptyList<ExpenseSchedule>(), failingVm.schedules.value)
        failJob.cancel()
    }

    private inner class FakeRecurringScheduleStore(
        private val addGate: CompletableDeferred<Unit>? = null,
    ) : RecurringScheduleStore {
        val items = MutableStateFlow<List<ExpenseSchedule>>(emptyList())
        val addedExpenses = mutableListOf<MonthlyExpense>()
        val removedIds = mutableListOf<String>()
        var nextError: Exception? = null

        override val schedules: Flow<List<ExpenseSchedule>> = items

        override suspend fun add(expense: MonthlyExpense, now: ZonedDateTime) {
            addedExpenses += expense
            addGate?.await()
            nextError?.let { throw it }
            items.value = items.value + expense.start(this@RecurringViewModelTest.now)
        }

        override suspend fun remove(id: String) {
            removedIds += id
            nextError?.let { throw it }
            items.value = items.value.filterNot { it.id == id }
        }
    }
}
