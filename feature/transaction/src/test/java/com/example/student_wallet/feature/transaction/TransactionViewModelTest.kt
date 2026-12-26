package com.example.student_wallet.feature.transaction

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.example.student_wallet.core.domain.model.*
import com.example.student_wallet.core.domain.repository.*
import com.example.student_wallet.feature.transaction.entry.AmountError
import com.example.student_wallet.feature.transaction.search.LedgerIndex
import com.example.student_wallet.feature.transaction.search.LedgerSearch
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TransactionViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val stores = mutableListOf<ViewModelStore>()

    @Before fun setup() { Dispatchers.setMain(dispatcher) }
    @After fun teardown() {
        stores.forEach { it.clear() }
        Dispatchers.resetMain()
    }

    private class FakeIndex : LedgerIndex {
        var fail = false
        override fun find(rows: List<Transaction>, tokens: List<String>): Set<Long> {
            if (fail) throw IOException()
            return rows.filter { it.note.lowercase() in tokens }.map { it.id }.toSet()
        }
        override fun close() = Unit
    }

    private fun TestScope.model(
        repository: FakeRepository = FakeRepository(),
        index: FakeIndex = FakeIndex(),
    ): Pair<TransactionViewModel, FakeRepository> {
        val store = ViewModelStore().also(stores::add)
        val vm = ViewModelProvider(store, object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                TransactionViewModel(repository, repository, FakeSettings(), index, dispatcher,
                    now = { 1234 }, elapsedMillis = { testScheduler.currentTime }) as T
        })[TransactionViewModel::class.java]
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect() }
        runCurrent()
        return vm to repository
    }

    private fun TransactionViewModel.fill() {
        create()
        changeDraft { it.copy(expression = "20000+15000", categoryId = 1, note = "  Cơm trưa  ") }
    }

    @Test fun invalidAmountAndCategoryNeverReachTheDatabase() = runTest(dispatcher) {
        val (vm, repo) = model()
        vm.create()
        vm.changeDraft { it.copy(expression = "1÷0", categoryId = 1) }
        vm.save(); runCurrent()
        assertEquals(TransactionMessage.Amount(AmountError.DIVISION_BY_ZERO), vm.uiState.value.formError)
        vm.changeDraft { it.copy(expression = "100", categoryId = 7) }
        vm.save(); runCurrent()
        assertEquals(TransactionMessage.CategoryRequired, vm.uiState.value.formError)
        assertEquals(0, repo.inserts)
    }

    @Test fun doubleSaveIsIgnoredAndSuccessfulSaveUpdatesTheList() = runTest(dispatcher) {
        val (vm, repo) = model()
        repo.saveGate = CompletableDeferred()
        vm.fill()
        vm.save(); vm.save(); runCurrent()
        assertTrue(vm.uiState.value.isMutating)
        repo.saveGate!!.complete(Unit); runCurrent()
        assertEquals(1, repo.inserts)
        val saved = vm.uiState.value.transactions.single()
        assertEquals(35_000L, saved.amount)
        assertEquals("Cơm trưa", saved.note)
        assertEquals(1234L, saved.timestampEpochMillis)
        assertNull(vm.uiState.value.draft)
    }

    @Test fun failedSaveKeepsTheDraftAndCanBeRetried() = runTest(dispatcher) {
        val (vm, repo) = model()
        repo.failWrites = true
        vm.fill(); vm.save(); runCurrent()
        assertEquals(TransactionMessage.StorageFailure, vm.uiState.value.formError)
        assertEquals("20000+15000", vm.uiState.value.draft?.expression)
        assertFalse(vm.uiState.value.isMutating)
        repo.failWrites = false
        vm.save(); runCurrent()
        assertEquals(1, repo.inserts)
        assertNull(vm.uiState.value.draft)
    }

    @Test fun editUpdatesTheSameRowAndKeepsItsReceipt() = runTest(dispatcher) {
        val row = transaction(5).copy(receiptImagePath = "/receipts/scan.webp")
        val (vm, repo) = model(FakeRepository(listOf(row)))
        vm.edit(row)
        vm.changeDraft { it.copy(expression = "90000", paymentMethod = PaymentMethod.BANK_TRANSFER) }
        vm.save(); runCurrent()
        val saved = vm.uiState.value.transactions.single()
        assertEquals(5L, saved.id)
        assertEquals(90_000L, saved.amount)
        assertEquals(row.receiptImagePath, saved.receiptImagePath)
        assertEquals(PaymentMethod.BANK_TRANSFER, saved.paymentMethod)
        assertEquals(0, repo.inserts)
    }

    @Test fun createSimilarOpensAnIndependentDraftWithoutWriting() = runTest(dispatcher) {
        val row = transaction(5).copy(paymentMethod = PaymentMethod.MOMO, receiptImagePath = "/receipts/original.webp")
        val (vm, repo) = model(FakeRepository(listOf(row)))
        vm.showDetails(row.id); runCurrent()
        vm.createSimilar(row); runCurrent()

        val draft = requireNotNull(vm.uiState.value.draft)
        assertNull(draft.original)
        assertEquals(row.amount.toString(), draft.expression)
        assertEquals(row.type, draft.type)
        assertEquals(row.categoryId, draft.categoryId)
        assertEquals(row.paymentMethod, draft.paymentMethod)
        assertEquals(row.note, draft.note)
        assertEquals(1234L, draft.timestamp)
        assertNull(vm.uiState.value.selected)
        assertEquals(0, repo.inserts)
        vm.dismissEditor(); runCurrent()
        assertNull(vm.uiState.value.draft)
        assertEquals(listOf(row), repo.rows.value)
    }

    @Test fun createSimilarSavesANewRowWithoutReceiptAndGuardsDoubleSave() = runTest(dispatcher) {
        val row = transaction(5).copy(type = TransactionType.INCOME, categoryId = 7,
            categoryName = "Trợ cấp / Lương", categoryEmoji = "💸", receiptImagePath = "/receipts/original.webp")
        val (vm, repo) = model(FakeRepository(listOf(row)))
        vm.createSimilar(row); runCurrent()
        repo.saveGate = CompletableDeferred()
        vm.save(); vm.save(); runCurrent()
        assertTrue(vm.uiState.value.isMutating)
        vm.createSimilar(transaction(6)); runCurrent()
        assertEquals(TransactionType.INCOME, vm.uiState.value.draft?.type)
        repo.saveGate!!.complete(Unit); runCurrent()

        assertEquals(1, repo.inserts)
        assertEquals(row, repo.rows.value.first { it.id == row.id })
        val saved = repo.rows.value.single { it.id != row.id }
        assertEquals(row.copy(id = saved.id, timestampEpochMillis = 1234, receiptImagePath = null), saved)
        assertNull(vm.uiState.value.draft)
        assertEquals(TransactionMessage.Created, vm.messages.first())
    }

    @Test fun createSimilarStillValidatesCategoryAndCanRetryStorageFailure() = runTest(dispatcher) {
        val row = transaction(5).copy(categoryId = 999)
        val (vm, repo) = model(FakeRepository(listOf(row)))
        vm.createSimilar(row); runCurrent()
        vm.save(); runCurrent()
        assertEquals(TransactionMessage.CategoryRequired, vm.uiState.value.formError)
        assertEquals(0, repo.inserts)
        vm.changeDraft { it.copy(categoryId = 1) }; runCurrent()
        repo.failWrites = true
        vm.save(); runCurrent()
        assertEquals(TransactionMessage.StorageFailure, vm.uiState.value.formError)
        assertNotNull(vm.uiState.value.draft)
        assertEquals(listOf(row), repo.rows.value)
        repo.failWrites = false
        vm.save(); runCurrent()
        assertEquals(1, repo.inserts)
        assertNull(vm.uiState.value.draft)
    }

    @Test fun editingAnExternallyDeletedRowDoesNotRecreateIt() = runTest(dispatcher) {
        val row = transaction(5)
        val (vm, repo) = model(FakeRepository(listOf(row)))
        vm.edit(row)
        repo.rows.value = listOf(row.copy(isDeleted = true))
        vm.save(); runCurrent()
        assertEquals(TransactionMessage.RowMissing, vm.uiState.value.formError)
        assertEquals(0, repo.inserts)
        assertTrue(vm.uiState.value.transactions.isEmpty())
    }

    @Test fun deleteHidesImmediatelyAndUndoBeforeFiveSecondsRestoresIt() = runTest(dispatcher) {
        val row = transaction(5)
        val (vm, repo) = model(FakeRepository(listOf(row)))
        vm.delete(row); runCurrent()
        assertTrue(vm.uiState.value.transactions.isEmpty())
        assertTrue(repo.rows.value.single().isDeleted)
        advanceTimeBy(4_999)
        vm.undo(5); runCurrent()
        assertEquals(row, vm.uiState.value.transactions.single())
        advanceTimeBy(10); runCurrent()
        assertEquals(0, repo.permanentDeletes)
        assertTrue(vm.uiState.value.pendingDeletions.isEmpty())
    }

    @Test fun expiredDeleteCannotBeUndone() = runTest(dispatcher) {
        val row = transaction(5)
        val (vm, repo) = model(FakeRepository(listOf(row)))
        vm.delete(row); runCurrent()
        advanceTimeBy(5_000); runCurrent()
        vm.undo(5); runCurrent()
        assertTrue(repo.rows.value.isEmpty())
        assertEquals(1, repo.permanentDeletes)
        assertEquals(0, repo.restores)
        assertTrue(vm.uiState.value.pendingDeletions.isEmpty())
    }

    @Test fun separateDeletesKeepTheirOwnUndoDeadlines() = runTest(dispatcher) {
        val first = transaction(5)
        val second = transaction(6)
        val (vm, repo) = model(FakeRepository(listOf(first, second)))
        vm.delete(first); runCurrent()
        advanceTimeBy(1_000)
        vm.delete(second); runCurrent()
        advanceTimeBy(4_000); runCurrent()
        assertEquals(listOf(6L), vm.uiState.value.pendingDeletions.map { it.transaction.id })
        vm.undo(6); runCurrent()
        assertEquals(listOf(second), vm.uiState.value.transactions)
        assertEquals(1, repo.permanentDeletes)
    }

    @Test fun loadFailureCanBeRetried() = runTest(dispatcher) {
        val repo = FakeRepository(listOf(transaction(5))).apply { failReads = true }
        val (vm) = model(repo)
        assertTrue(vm.uiState.value.loadFailed)
        repo.failReads = false
        vm.retry(); runCurrent()
        assertFalse(vm.uiState.value.loadFailed)
        assertEquals(1, vm.uiState.value.transactions.size)
    }

    @Test fun homeDetailConsumesRestoredQuickAddWithoutOpeningAnEditor() = runTest(dispatcher) {
        val (vm) = model()
        vm.handleEntryRequest(1, detailRequested = true)
        vm.handleEntryRequest(1)
        runCurrent()
        assertNull(vm.uiState.value.draft)
        vm.handleEntryRequest(2)
        runCurrent()
        assertNotNull(vm.uiState.value.draft)
    }

    @Test fun repeatedNavigationRequestDoesNotResetOrReopenTheDraft() = runTest(dispatcher) {
        val (vm) = model()
        vm.handleEntryRequest(1)
        vm.changeDraft { it.copy(expression = "123") }
        vm.handleEntryRequest(1); runCurrent()
        assertEquals("123", vm.uiState.value.draft?.expression)
        vm.dismissEditor(); vm.handleEntryRequest(1); runCurrent()
        assertNull(vm.uiState.value.draft)
        vm.handleEntryRequest(2); runCurrent()
        assertNotNull(vm.uiState.value.draft)
    }

    @Test fun searchTracksEditsDeletesAndUndoWithoutFilteringSourceRows() = runTest(dispatcher) {
        val row = transaction(1).copy(note = "coffee")
        val (vm) = model(FakeRepository(listOf(row, transaction(2).copy(note = "tea"))))
        vm.search(LedgerSearch(text = "coffee", minimum = 25_000))
        runCurrent()
        assertEquals(listOf(row), vm.uiState.value.visibleTransactions)
        assertEquals(2, vm.uiState.value.transactions.size)
        vm.delete(row)
        runCurrent()
        assertTrue(vm.uiState.value.visibleTransactions.isEmpty())
        vm.undo(row.id)
        runCurrent()
        assertEquals(listOf(row), vm.uiState.value.visibleTransactions)
        vm.edit(row)
        vm.changeDraft { it.copy(note = "tea") }
        vm.save()
        runCurrent()
        assertTrue(vm.uiState.value.visibleTransactions.isEmpty())
        vm.search(LedgerSearch())
        runCurrent()
        assertEquals(2, vm.uiState.value.visibleTransactions.size)
    }

    @Test fun searchFailureCanBeRetriedAndDoesNotBlockTheLedger() = runTest(dispatcher) {
        val index = FakeIndex().apply { fail = true }
        val row = transaction(1).copy(note = "tea")
        val (vm) = model(FakeRepository(listOf(row)), index)
        vm.search(LedgerSearch(text = "tea"))
        runCurrent()
        assertTrue(vm.uiState.value.searchFailed)
        assertFalse(vm.uiState.value.loadFailed)
        assertEquals(listOf(row), vm.uiState.value.transactions)
        index.fail = false
        vm.retry()
        runCurrent()
        assertEquals(listOf(row), vm.uiState.value.visibleTransactions)
        assertFalse(vm.uiState.value.searchFailed)
    }

    @Test fun undo_succeedsEvenWhileAnotherDeleteIsInFlight() = runTest(dispatcher) {
        val first = transaction(5)
        val second = transaction(6)
        val (vm, repo) = model(FakeRepository(listOf(first, second)))
        vm.delete(first); runCurrent()
        assertEquals(listOf(first.id), vm.uiState.value.pendingDeletions.map { it.transaction.id })

        repo.softDeleteGate = CompletableDeferred()
        vm.delete(second); runCurrent()
        assertTrue(vm.uiState.value.isMutating)

        vm.undo(first.id); runCurrent()
        assertEquals(1, repo.restores)
        assertTrue(vm.uiState.value.transactions.any { it.id == first.id })
        assertTrue(vm.uiState.value.isMutating)

        repo.softDeleteGate!!.complete(Unit); runCurrent()
        assertFalse(vm.uiState.value.isMutating)
        assertEquals(listOf(second.id), vm.uiState.value.pendingDeletions.map { it.transaction.id })
    }

    @Test fun undo_rightAtExpiryBoundary_doesNotRaceWithPermanentDeletion() = runTest(dispatcher) {
        val first = transaction(5)
        val second = transaction(6)
        val (vm, repo) = model(FakeRepository(listOf(first, second)))
        vm.delete(first); runCurrent()
        advanceTimeBy(1_000)
        vm.delete(second); runCurrent()

        repo.restoreGate = CompletableDeferred()
        advanceTimeBy(3_999)
        vm.undo(first.id); runCurrent()

        // Both expiry deadlines elapse while restore(first) holds the deletion mutex.
        advanceTimeBy(1_001); runCurrent()
        assertEquals(0, repo.permanentDeletes)

        repo.restoreGate!!.complete(Unit); runCurrent()
        assertEquals(listOf(first), vm.uiState.value.transactions)
        assertEquals(1, repo.permanentDeletes)
        assertTrue(repo.rows.value.none { it.id == second.id })
    }

    private fun transaction(id: Long) = Transaction(
        id, 25_000, TransactionType.EXPENSE, 1, "Ăn uống", "🍜", "Cơm", PaymentMethod.CASH, 1000 + id,
    )

    private class FakeRepository(initial: List<Transaction> = emptyList()) : TransactionRepository, TransactionEditor {
        val rows = MutableStateFlow(initial)
        var failReads = false
        var failWrites = false
        var saveGate: CompletableDeferred<Unit>? = null
        var softDeleteGate: CompletableDeferred<Unit>? = null
        var restoreGate: CompletableDeferred<Unit>? = null
        var inserts = 0
        var restores = 0
        var permanentDeletes = 0
        override fun observeTransactions(): Flow<List<Transaction>> = flow {
            if (failReads) throw IOException()
            emitAll(rows.map { data -> data.filterNot { it.isDeleted } })
        }
        override fun observeCategories() = flowOf(listOf(
            Category(1, "Ăn uống", "🍜", TransactionType.EXPENSE, 0),
            Category(7, "Trợ cấp / Lương", "💸", TransactionType.INCOME, 0),
        ))
        override suspend fun addTransaction(transaction: Transaction): Long {
            saveGate?.await()
            if (failWrites) throw IOException()
            inserts++
            rows.value += transaction.copy(id = 100L + inserts)
            return 100L + inserts
        }
        override suspend fun update(transaction: Transaction): Boolean {
            if (failWrites) throw IOException()
            if (rows.value.none { it.id == transaction.id && !it.isDeleted }) return false
            rows.value = rows.value.map { if (it.id == transaction.id) transaction else it }
            return true
        }
        override suspend fun softDelete(id: Long): Boolean {
            softDeleteGate?.await()
            if (rows.value.none { it.id == id && !it.isDeleted }) return false
            rows.value = rows.value.map { if (it.id == id) it.copy(isDeleted = true) else it }
            return true
        }
        override suspend fun restore(id: Long): Boolean {
            restoreGate?.await()
            if (failWrites) throw IOException()
            restores++
            if (rows.value.none { it.id == id && it.isDeleted }) return false
            rows.value = rows.value.map { if (it.id == id) it.copy(isDeleted = false) else it }
            return true
        }
        override suspend fun deletePermanently(id: Long): Boolean {
            if (rows.value.none { it.id == id && it.isDeleted }) return false
            rows.value = rows.value.filterNot { it.id == id }
            permanentDeletes++
            return true
        }
    }

    private class FakeSettings : SettingsRepository {
        override fun observeSettings() = flowOf(UserSettings())
        override suspend fun setThemeMode(themeMode: ThemeMode) = Unit
        override suspend fun setCurrency(currency: CurrencyOption) = Unit
        override suspend fun setDynamicColor(enabled: Boolean) = Unit
    }
}
