package com.example.student_wallet.feature.scanner.library

import android.net.Uri
import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.repository.TransactionRepository
import com.example.student_wallet.feature.scanner.common.image.ReceiptImageStore
import com.example.student_wallet.feature.scanner.common.image.StoredReceipt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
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
import java.io.File
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class ReceiptLibraryViewModelTest {

    private val repayment = RepaymentReceipt("Minh Anh", "Chia tiền ăn tối", 120_000L, null)
    private val dispatcher = StandardTestDispatcher()
    private val store = LibraryFakeImageStore(
        listOf(
            StoredReceipt(path = FIRST, sizeBytes = 2048L, lastModifiedMillis = 3_000L),
            StoredReceipt(path = SECOND, sizeBytes = 1024L, lastModifiedMillis = 2_000L),
            StoredReceipt(path = THIRD, sizeBytes = 512L, lastModifiedMillis = 1_000L),
        ),
    )
    private val repository = LibraryFakeTransactionRepository(
        listOf(
            transaction(id = 1L, path = FIRST, timestamp = 10L),
            transaction(id = 2L, path = FIRST, timestamp = 20L),
            transaction(id = 3L, path = SECOND, timestamp = 30L, isDeleted = true),
            transaction(id = 4L, path = null, timestamp = 40L),
        ),
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `state is loading until the pictures are listed`() = runTest(dispatcher) {
        val viewModel = ReceiptLibraryViewModel(store, repository, store::delete)

        assertTrue(viewModel.uiState.value.isLoading)
        observe(viewModel)

        assertFalse(viewModel.uiState.value.isLoading)
    }

    @Test
    fun `pictures are joined with the transactions that use them`() = runTest(dispatcher) {
        val viewModel = ReceiptLibraryViewModel(store, repository, store::delete)
        observe(viewModel)

        val state = viewModel.uiState.value
        assertEquals(listOf(FIRST, SECOND, THIRD), state.receipts.map { it.path })
        assertEquals(listOf(2L, 1L), state.receipts[0].transactions.map { it.id })
        assertTrue(state.receipts[1].transactions.isEmpty())
        assertTrue(state.receipts[2].transactions.isEmpty())
        assertEquals(3584L, state.totalSizeBytes)
    }

    @Test
    fun `join follows later transaction changes`() = runTest(dispatcher) {
        val viewModel = ReceiptLibraryViewModel(store, repository, store::delete)
        observe(viewModel)

        repository.transactions.value = listOf(transaction(id = 9L, path = THIRD))
        advanceUntilIdle()

        val receipts = viewModel.uiState.value.receipts
        assertTrue(receipts[0].transactions.isEmpty())
        assertEquals(listOf(9L), receipts[2].transactions.map { it.id })
    }

    @Test
    fun `refresh picks up changes and forgets missing pictures`() = runTest(dispatcher) {
        val viewModel = ReceiptLibraryViewModel(store, repository, store::delete)
        observe(viewModel)
        viewModel.onIntent(ReceiptLibraryIntent.ToggleSelection(FIRST))
        viewModel.onIntent(ReceiptLibraryIntent.OpenReceipt(FIRST))

        store.files.removeAll { it.path == FIRST }
        viewModel.onIntent(ReceiptLibraryIntent.Refresh)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(listOf(SECOND, THIRD), state.receipts.map { it.path })
        assertTrue(state.selectedPaths.isEmpty())
        assertNull(state.viewerPath)
    }

    @Test
    fun `listing failure ends loading and is reported`() = runTest(dispatcher) {
        store.failListing = true
        val viewModel = ReceiptLibraryViewModel(store, repository, store::delete)
        observe(viewModel)

        val state = viewModel.uiState.value
        assertFalse(state.isLoading)
        assertTrue(state.loadFailed)
        assertTrue(state.receipts.isEmpty())
        assertEquals(
            ReceiptLibraryEffect.ShowMessage("Không đọc được thư viện ảnh."),
            viewModel.effects.first(),
        )
    }

    @Test
    fun `viewer moves between pictures and stops at both ends`() = runTest(dispatcher) {
        val viewModel = ReceiptLibraryViewModel(store, repository, store::delete)
        observe(viewModel)

        viewModel.onIntent(ReceiptLibraryIntent.OpenReceipt(FIRST))
        viewModel.onIntent(ReceiptLibraryIntent.ShowPrevious)
        advanceUntilIdle()
        assertEquals(FIRST, viewModel.uiState.value.viewerPath)

        repeat(5) { viewModel.onIntent(ReceiptLibraryIntent.ShowNext) }
        advanceUntilIdle()
        assertEquals(THIRD, viewModel.uiState.value.viewerPath)

        viewModel.onIntent(ReceiptLibraryIntent.CloseViewer)
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.viewerItem)
    }

    @Test
    fun `delete request describes freed space and linked transactions`() = runTest(dispatcher) {
        val viewModel = ReceiptLibraryViewModel(store, repository, store::delete)
        observe(viewModel)

        viewModel.onIntent(ReceiptLibraryIntent.RequestDelete(FIRST))
        advanceUntilIdle()

        assertEquals(
            DeleteConfirmation(receiptCount = 1, freedBytes = 2048L, linkedTransactionCount = 2),
            viewModel.uiState.value.deleteConfirmation,
        )
        assertTrue(store.deletedPaths.isEmpty())
    }

    @Test
    fun `pictures used as repayment receipts are counted and announced`() = runTest(dispatcher) {
        val viewModel = ReceiptLibraryViewModel(
            store,
            repository,
            deleteReceipt = store::delete,
            debtReceiptUsage = flowOf(mapOf(THIRD to listOf(repayment))),
        )
        observe(viewModel)
        advanceUntilIdle()

        assertEquals(1, viewModel.uiState.value.receipts.single { it.path == THIRD }.debtRequestCount)

        viewModel.onIntent(ReceiptLibraryIntent.RequestDelete(THIRD))
        advanceUntilIdle()

        assertEquals(
            DeleteConfirmation(
                receiptCount = 1,
                freedBytes = 512L,
                linkedTransactionCount = 0,
                linkedDebtRequestCount = 1,
            ),
            viewModel.uiState.value.deleteConfirmation,
        )
    }

    @Test
    fun `dismissing the dialog deletes nothing`() = runTest(dispatcher) {
        val viewModel = ReceiptLibraryViewModel(store, repository, store::delete)
        observe(viewModel)

        viewModel.onIntent(ReceiptLibraryIntent.RequestDelete(FIRST))
        viewModel.onIntent(ReceiptLibraryIntent.DismissDelete)
        viewModel.onIntent(ReceiptLibraryIntent.ConfirmDelete)
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.deleteConfirmation)
        assertTrue(store.deletedPaths.isEmpty())
        assertEquals(3, viewModel.uiState.value.receipts.size)
    }

    @Test
    fun `successful delete updates the list and closes the viewer`() = runTest(dispatcher) {
        val viewModel = ReceiptLibraryViewModel(store, repository, store::delete)
        observe(viewModel)
        viewModel.onIntent(ReceiptLibraryIntent.OpenReceipt(FIRST))

        viewModel.onIntent(ReceiptLibraryIntent.RequestDelete(FIRST))
        viewModel.onIntent(ReceiptLibraryIntent.ConfirmDelete)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(listOf(FIRST), store.deletedPaths)
        assertEquals(listOf(SECOND, THIRD), state.receipts.map { it.path })
        assertEquals(1536L, state.totalSizeBytes)
        assertNull(state.viewerPath)
        assertNull(state.deleteConfirmation)
        assertFalse(state.isDeleting)
        assertEquals(
            ReceiptLibraryEffect.ShowMessage("Đã xóa 1 ảnh, giải phóng 2 KB."),
            viewModel.effects.first(),
        )
    }

    @Test
    fun `refused delete keeps the picture and reports it`() = runTest(dispatcher) {
        store.refusedPaths += FIRST
        val viewModel = ReceiptLibraryViewModel(store, repository, store::delete)
        observe(viewModel)

        viewModel.onIntent(ReceiptLibraryIntent.RequestDelete(FIRST))
        viewModel.onIntent(ReceiptLibraryIntent.ConfirmDelete)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(3, state.receipts.size)
        assertFalse(state.isDeleting)
        assertEquals(
            ReceiptLibraryEffect.ShowMessage("Không xóa được 1 ảnh. Hãy thử lại."),
            viewModel.effects.first(),
        )
    }

    @Test
    fun `delete that throws is reported as a failure`() = runTest(dispatcher) {
        store.throwingPaths += SECOND
        val viewModel = ReceiptLibraryViewModel(store, repository, store::delete)
        observe(viewModel)

        viewModel.onIntent(ReceiptLibraryIntent.RequestDelete(SECOND))
        viewModel.onIntent(ReceiptLibraryIntent.ConfirmDelete)
        advanceUntilIdle()

        assertEquals(3, viewModel.uiState.value.receipts.size)
        assertEquals(
            ReceiptLibraryEffect.ShowMessage("Không xóa được 1 ảnh. Hãy thử lại."),
            viewModel.effects.first(),
        )
    }

    @Test
    fun `partly failed multi delete keeps the failed picture selected`() = runTest(dispatcher) {
        store.refusedPaths += SECOND
        val viewModel = ReceiptLibraryViewModel(store, repository, store::delete)
        observe(viewModel)

        viewModel.onIntent(ReceiptLibraryIntent.SelectAll)
        viewModel.onIntent(ReceiptLibraryIntent.ToggleSelection(THIRD))
        viewModel.onIntent(ReceiptLibraryIntent.RequestDeleteSelected)
        advanceUntilIdle()
        assertEquals(
            DeleteConfirmation(receiptCount = 2, freedBytes = 3072L, linkedTransactionCount = 2),
            viewModel.uiState.value.deleteConfirmation,
        )

        viewModel.onIntent(ReceiptLibraryIntent.ConfirmDelete)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(listOf(SECOND, THIRD), state.receipts.map { it.path })
        assertEquals(setOf(SECOND), state.selectedPaths)
        assertEquals(
            ReceiptLibraryEffect.ShowMessage("Đã xóa 1 ảnh (2 KB), còn 1 ảnh không xóa được."),
            viewModel.effects.first(),
        )
    }

    @Test
    fun `filtered viewer and select all skip repayment receipts`() = runTest(dispatcher) {
        val usage = flowOf(mapOf(SECOND to listOf(repayment)))
        val viewModel = ReceiptLibraryViewModel(store, repository, store::delete, usage)
        observe(viewModel)
        viewModel.onIntent(ReceiptLibraryIntent.Filter(ReceiptFilter.PURCHASES))
        runCurrent()
        assertEquals(listOf(FIRST, THIRD), viewModel.uiState.value.receipts.map { it.path })
        assertEquals(20L, viewModel.uiState.value.receipts.first().displayDate)

        viewModel.onIntent(ReceiptLibraryIntent.OpenReceipt(FIRST))
        viewModel.onIntent(ReceiptLibraryIntent.ShowNext)
        runCurrent()
        assertEquals(THIRD, viewModel.uiState.value.viewerPath)
        viewModel.onIntent(ReceiptLibraryIntent.CloseViewer)
        viewModel.onIntent(ReceiptLibraryIntent.SelectAll)
        viewModel.onIntent(ReceiptLibraryIntent.RequestDeleteSelected)
        runCurrent()
        assertEquals(2, viewModel.uiState.value.deleteConfirmation?.receiptCount)
        viewModel.onIntent(ReceiptLibraryIntent.ConfirmDelete)
        advanceUntilIdle()
        viewModel.onIntent(ReceiptLibraryIntent.Filter(ReceiptFilter.REPAYMENTS))
        runCurrent()
        val remaining = viewModel.uiState.value.receipts.single()
        assertEquals(SECOND, remaining.path)
        assertEquals("Biên lai trả nợ", remaining.imageLabel)
        assertEquals(2_000L, remaining.displayDate)
    }

    @Test
    fun `only a confirmed repayment has a signed income and payment date`() {
        val pending = ReceiptItem(SECOND, 100L, 2_000L, repayments = listOf(repayment))
        assertEquals("120.000 đ", pending.amountLabel)
        assertNull(pending.direction)
        assertEquals("Chờ nhận tiền", pending.description)
        assertEquals(2_000L, pending.displayDate)
        val paid = pending.copy(repayments = listOf(repayment.copy(paidAt = 9_000L)))
        assertEquals("+120.000 đ", paid.amountLabel)
        assertEquals(TransactionType.INCOME, paid.direction)
        assertEquals(9_000L, paid.displayDate)
        assertEquals("Biên lai trả nợ", paid.description)
        assertEquals("2 khoản", paid.copy(repayments = listOf(repayment, repayment)).amountLabel)
    }

    @Test
    fun `text search respects filters and limits selection to matched pictures`() = runTest(dispatcher) {
        val viewModel = ReceiptLibraryViewModel(store, repository, store::delete, flowOf(mapOf(THIRD to listOf(repayment))))
        observe(viewModel)
        assertEquals("−25.000 đ", viewModel.uiState.value.receipts.first().amountLabel)
        assertEquals("Chưa có số tiền", viewModel.uiState.value.receipts[1].amountLabel)
        fun search(query: String): List<String> {
            viewModel.onIntent(ReceiptLibraryIntent.Search(query))
            runCurrent()
            return viewModel.uiState.value.receipts.map { it.path }
        }

        assertEquals(listOf(THIRD), search(" MINH ANH "))
        assertEquals("Minh Anh", viewModel.uiState.value.receipts.single().matchingText("minh anh"))
        assertEquals(listOf(THIRD), search("tien an toi"))
        assertEquals("Chia tiền ăn tối", viewModel.uiState.value.receipts.single().matchingText("tien an toi"))
        viewModel.onIntent(ReceiptLibraryIntent.SelectAll)
        runCurrent()
        assertEquals(setOf(THIRD), viewModel.uiState.value.selectedPaths)
        assertEquals(listOf(FIRST), search("an uong"))
        assertFalse(viewModel.uiState.value.isSelecting)
        viewModel.onIntent(ReceiptLibraryIntent.Filter(ReceiptFilter.REPAYMENTS))
        runCurrent()
        assertTrue(viewModel.uiState.value.receipts.isEmpty())
        assertEquals(listOf(THIRD), search(""))
    }

    private fun TestScope.observe(viewModel: ReceiptLibraryViewModel) {
        backgroundScope.launch { viewModel.uiState.collect {} }
        // The collector runs in the background scope, which advanceUntilIdle alone does not wait for.
        runCurrent()
    }

    private fun transaction(
        id: Long,
        path: String?,
        timestamp: Long = 0L,
        isDeleted: Boolean = false,
    ) = Transaction(
        id = id,
        amount = 25_000L,
        type = TransactionType.EXPENSE,
        categoryId = 1L,
        categoryName = "Ăn uống",
        categoryEmoji = "",
        note = "",
        paymentMethod = PaymentMethod.CASH,
        timestampEpochMillis = timestamp,
        receiptImagePath = path,
        isDeleted = isDeleted,
    )

    private companion object {
        const val FIRST = "/receipts/first.webp"
        const val SECOND = "/receipts/second.webp"
        const val THIRD = "/receipts/third.webp"
    }
}

private class LibraryFakeImageStore(initial: List<StoredReceipt>) : ReceiptImageStore {
    val files = initial.toMutableList()
    val deletedPaths = mutableListOf<String>()
    val refusedPaths = mutableSetOf<String>()
    val throwingPaths = mutableSetOf<String>()
    var failListing = false

    override fun newCaptureFile(): File = error("Not used by the library")

    override suspend fun importFromUri(uri: Uri): File? = error("Not used by the library")

    override suspend fun saveAsReceipt(source: File): String = error("Not used by the library")

    override suspend fun listReceipts(): List<StoredReceipt> {
        if (failListing) throw IOException("Listing failed")
        return files.toList()
    }

    override suspend fun delete(path: String): Boolean {
        if (path in throwingPaths) throw SecurityException("Delete denied")
        if (path in refusedPaths) return false
        deletedPaths += path
        return files.removeAll { it.path == path }
    }
}

private class LibraryFakeTransactionRepository(
    initial: List<Transaction>,
) : TransactionRepository {
    val transactions = MutableStateFlow(initial)

    override fun observeTransactions(): Flow<List<Transaction>> = transactions

    override fun observeCategories(): Flow<List<Category>> = flowOf(emptyList())

    override suspend fun addTransaction(transaction: Transaction): Long =
        error("Not used by the library")
}
