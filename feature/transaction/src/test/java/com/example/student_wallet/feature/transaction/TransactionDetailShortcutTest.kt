package com.example.student_wallet.feature.transaction

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.ThemeMode
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.model.UserSettings
import com.example.student_wallet.core.domain.repository.SettingsRepository
import com.example.student_wallet.core.domain.repository.TransactionEditor
import com.example.student_wallet.core.domain.repository.TransactionRepository
import com.example.student_wallet.feature.transaction.search.LedgerIndex
import com.example.student_wallet.feature.transaction.search.LedgerSearch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TransactionDetailShortcutTest {
    private val dispatcher = StandardTestDispatcher()
    private val stores = mutableListOf<ViewModelStore>()

    @Before fun setup() { Dispatchers.setMain(dispatcher) }
    @After fun teardown() {
        stores.forEach { it.clear() }
        Dispatchers.resetMain()
    }

    @Test fun showDetails_opensHiddenTransactionWhilePreservingActiveFilter() = runTest(dispatcher) {
        val txVisible = Transaction(1L, 30_000L, TransactionType.EXPENSE, 1L, "Ăn uống", "🍜", "coffee", PaymentMethod.CASH, 2000L)
        val txHiddenByFilter = Transaction(2L, 45_000L, TransactionType.EXPENSE, 1L, "Ăn uống", "🍜", "tea", PaymentMethod.CASH, 1000L)
        val vm = createViewModel(listOf(txVisible, txHiddenByFilter))

        vm.search(LedgerSearch(text = "coffee"))
        runCurrent()
        assertEquals(listOf(1L), vm.uiState.value.visibleTransactions.map { it.id })

        // Opening recent transaction #2 from Home works even though "coffee" filter hides it
        vm.showDetails(2L)
        runCurrent()
        assertEquals(2L, vm.uiState.value.selected?.id)
        assertEquals("coffee", vm.search.value.text)

        // Closing detail preserves the active search filter
        vm.closeDetails()
        runCurrent()
        assertNull(vm.uiState.value.selected)
        assertEquals("coffee", vm.search.value.text)
        assertEquals(listOf(1L), vm.uiState.value.visibleTransactions.map { it.id })
    }

    @Test fun showDetails_ignoresMissingOrDeletedTransactionId() = runTest(dispatcher) {
        val tx = Transaction(1L, 30_000L, TransactionType.EXPENSE, 1L, "Ăn uống", "🍜", "Phở", PaymentMethod.CASH, 2000L)
        val vm = createViewModel(listOf(tx))

        assertTrue(vm.uiState.value.transactions.none { it.id == 999L })
        vm.showDetails(999L)
        runCurrent()
        assertNull(vm.uiState.value.selected)
    }

    private fun TestScope.createViewModel(initial: List<Transaction>): TransactionViewModel {
        val repo = FakeRepo(initial)
        val index = object : LedgerIndex {
            override fun find(rows: List<Transaction>, tokens: List<String>): Set<Long> =
                rows.filter { row -> tokens.any { row.note.lowercase().contains(it) } }.map { it.id }.toSet()
            override fun close() = Unit
        }
        val settings = object : SettingsRepository {
            override fun observeSettings() = flowOf(UserSettings())
            override suspend fun setThemeMode(themeMode: ThemeMode) = Unit
            override suspend fun setCurrency(currency: CurrencyOption) = Unit
            override suspend fun setDynamicColor(enabled: Boolean) = Unit
        }
        val store = ViewModelStore().also(stores::add)
        val vm = ViewModelProvider(store, object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                TransactionViewModel(repo, repo, settings, index, dispatcher, now = { 5000L }, elapsedMillis = { testScheduler.currentTime }) as T
        })[TransactionViewModel::class.java]
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect() }
        runCurrent()
        return vm
    }

    private class FakeRepo(initial: List<Transaction>) : TransactionRepository, TransactionEditor {
        private val rows = MutableStateFlow(initial)
        override fun observeTransactions(): Flow<List<Transaction>> = rows.map { list -> list.filterNot { it.isDeleted } }
        override fun observeCategories() = flowOf(listOf(Category(1L, "Ăn uống", "🍜", TransactionType.EXPENSE, 0L)))
        override suspend fun addTransaction(transaction: Transaction) = 0L
        override suspend fun update(transaction: Transaction) = false
        override suspend fun softDelete(id: Long) = false
        override suspend fun restore(id: Long) = false
        override suspend fun deletePermanently(id: Long) = false
    }
}
