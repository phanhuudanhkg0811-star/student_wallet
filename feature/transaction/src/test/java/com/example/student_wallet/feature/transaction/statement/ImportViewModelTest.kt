package com.example.student_wallet.feature.transaction.statement

import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ImportViewModelTest {
    private lateinit var dispatcher: TestDispatcher

    @Before fun setup() {
        dispatcher = StandardTestDispatcher()
        Dispatchers.setMain(dispatcher)
    }

    @After fun teardown() = Dispatchers.resetMain()

    @Test fun malformedDocumentRequestsReselectionAndDoesNotRetainParseState() = runTest(dispatcher) {
        val vm = viewModel()

        vm.openFrom { ByteArrayInputStream("not a statement".toByteArray()) }
        advanceUntilIdle()

        assertEquals(StatementImportFailureKind.INVALID_FILE, vm.state.value.failure?.failureKind)
        assertEquals(StatementImportRecoveryAction.RESELECT_FILE, vm.state.value.failure?.recoveryAction)
        assertFalse(vm.state.value.failure?.retainedState ?: true)
        assertNull(vm.state.value.statement)
    }

    @Test fun openAccessAndReadFailuresAreClassifiedAsFileAccess() = runTest(dispatcher) {
        val openFailure = viewModel()
        openFailure.openFrom { throw IOException("private access detail") }
        advanceUntilIdle()
        assertEquals(StatementImportFailureKind.FILE_ACCESS, openFailure.state.value.failure?.failureKind)

        val readFailure = viewModel()
        readFailure.openFrom {
            object : InputStream() {
                override fun read(): Int = throw IOException("private read detail")
            }
        }
        advanceUntilIdle()
        assertEquals(StatementImportFailureKind.FILE_ACCESS, readFailure.state.value.failure?.failureKind)
        assertEquals(StatementImportRecoveryAction.RESELECT_FILE, readFailure.state.value.failure?.recoveryAction)
    }

    @Test fun saveFailureRetainsMappingAndAtomicStoreAllowsSameImportRetry() = runTest(dispatcher) {
        val store = FakeStore().apply { failOnAddNumber = 2 }
        val vm = viewModel(store = store)
        vm.openFrom { statementStream() }
        advanceUntilIdle()
        vm.overrideCategory(2, 3)
        advanceUntilIdle()
        val mapping = vm.state.value.mapping
        val approvedRows = vm.state.value.rows
        assertNotNull(mapping)

        vm.save()
        advanceUntilIdle()

        assertEquals(StatementImportFailureKind.SAVE, vm.state.value.failure?.failureKind)
        assertTrue(vm.state.value.failure?.retainedState == true)
        assertEquals(StatementImportRecoveryAction.RETRY_SAVE, vm.state.value.failure?.recoveryAction)
        assertEquals(mapping, vm.state.value.mapping)
        assertEquals(approvedRows, vm.state.value.rows)
        assertEquals(mapOf(2 to 3L), vm.state.value.categoryOverrides)
        assertTrue(store.saved.isEmpty())

        store.failOnAddNumber = null
        vm.save()
        advanceUntilIdle()
        assertNull(vm.state.value.failure)
        assertEquals(2, vm.state.value.saved)
        assertEquals(2, store.saved.size)
        assertEquals(3L, store.saved.first().categoryId)
    }

    @Test fun mappingChangeClearsCategoryAndDuplicateDecisions() = runTest(dispatcher) {
        val vm = viewModel()
        vm.openFrom { statementStream() }
        advanceUntilIdle()
        vm.overrideCategory(2, 3)
        advanceUntilIdle()
        vm.toggleDuplicate(3)

        vm.change(requireNotNull(vm.state.value.mapping).copy(note = -1))
        advanceUntilIdle()

        assertTrue(vm.state.value.categoryOverrides.isEmpty())
        assertTrue(vm.state.value.overrides.isEmpty())
    }

    @Test fun staleOverrideIsRevalidatedAgainstCategoriesInsideAtomicSave() = runTest(dispatcher) {
        val store = FakeStore()
        val vm = viewModel(store = store)
        vm.openFrom { statementStream() }
        advanceUntilIdle()
        vm.overrideCategory(2, 3)
        advanceUntilIdle()
        store.availableCategories = store.availableCategories.filterNot { it.id == 3L }

        vm.save()
        advanceUntilIdle()

        assertNull(vm.state.value.saved)
        assertEquals(StatementImportFailureKind.SAVE, vm.state.value.failure?.failureKind)
        assertEquals(Issue.CATEGORY, vm.state.value.rows.first { it.number == 2 }.issue)
        assertTrue(store.saved.isEmpty())
        assertEquals(mapOf(2 to 3L), vm.state.value.categoryOverrides)
    }

    @Test fun changingWalletRechecksDuplicatesAndSavesToSelectedWallet() = runTest(dispatcher) {
        val store = FakeStore()
        val vm = viewModel(store)
        vm.selectWallet(1)
        vm.openFrom { statementStream() }
        advanceUntilIdle()
        vm.save()
        advanceUntilIdle()
        assertEquals(listOf(1L, 1L), store.saved.map { it.walletId })
        vm.openFrom { statementStream() }
        advanceUntilIdle()
        assertTrue(vm.state.value.rows.all { it.issue == Issue.DUPLICATE })
        vm.selectWallet(2)
        advanceUntilIdle()
        assertTrue(vm.state.value.rows.all { it.issue == null })
        vm.save()
        advanceUntilIdle()
        assertEquals(listOf(1L, 1L, 2L, 2L), store.saved.map { it.walletId })
    }

    @Test fun cancellationDoesNotBecomeImportFailure() = runTest(dispatcher) {
        val vm = viewModel()

        vm.openFrom { throw CancellationException("cancelled") }
        advanceUntilIdle()

        assertNull(vm.state.value.failure)
    }

    private fun viewModel(store: FakeStore = FakeStore()) = ImportViewModel(
        StatementDocumentReader { error("Direct reader path is unused in JVM seam tests") },
        store,
        dispatcher,
    )

    private fun statementStream() = ByteArrayInputStream(
        "Date,Amount,Note\n2026-01-01,-12000,Lunch\n2026-01-02,-18000,Books".toByteArray(),
    )

    private class FakeStore : StatementImportStore {
        var availableCategories = listOf(
            Category(1L, "Food", "F", TransactionType.EXPENSE, 0xFF008000),
            Category(2L, "Income", "I", TransactionType.INCOME, 0xFF008000),
            Category(3L, "Groceries", "G", TransactionType.EXPENSE, 0xFF008000),
        )
        val saved = mutableListOf<Transaction>()
        var failOnAddNumber: Int? = null

        override suspend fun deletedTransactionIds(): Set<Long> = emptySet()
        override suspend fun categories(): List<Category> = availableCategories
        override suspend fun transactions(): List<Transaction> = saved.toList()
        override suspend fun <T> atomic(block: suspend StatementImportStore.() -> T): T {
            val original = saved.toList()
            return try {
                block(this)
            } catch (error: Throwable) {
                saved.clear()
                saved.addAll(original)
                throw error
            }
        }
        override suspend fun addTransaction(transaction: Transaction): Long {
            if (failOnAddNumber != null && saved.size + 1 == failOnAddNumber) {
                saved += transaction
                throw IllegalStateException("private local database failure")
            }
            saved += transaction
            return saved.size.toLong()
        }
    }
}
