package com.example.student_wallet.feature.scanner.receipt

import android.net.Uri
import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.repository.TransactionRepository
import com.example.student_wallet.feature.scanner.common.form.DraftError
import com.example.student_wallet.feature.scanner.common.form.TransactionDraft
import com.example.student_wallet.feature.scanner.common.image.ReceiptImageStore
import com.example.student_wallet.feature.scanner.common.image.StoredReceipt
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import java.time.LocalDateTime
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
class ReceiptReviewViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val zone = ZoneId.of("Asia/Ho_Chi_Minh")
    private val now = millis(LocalDateTime.of(2026, 11, 28, 9, 15))

    private val repository = ReceiptFakeTransactionRepository()
    private val store = ReceiptFakeImageStore()
    private val recognizer = ReceiptFakeTextRecognizer()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun millis(time: LocalDateTime) = time.atZone(zone).toInstant().toEpochMilli()

    private fun viewModel() = ReceiptReviewViewModel(
        imagePath = TEMP_PATH,
        transactionRepository = repository,
        imageStore = store,
        textRecognizer = recognizer,
        zone = zone,
        nowMillis = { now },
    )

    private suspend fun ReceiptReviewViewModel.nextEffect(): ReceiptReviewEffect? =
        withTimeoutOrNull(1_000) { effects.first() }

    private fun ReceiptReviewViewModel.edit(
        change: ReceiptReviewUiState.() -> TransactionDraft,
    ) = onIntent(ReceiptReviewIntent.ChangeDraft(uiState.value.change()))

    private fun TestScope.readyViewModel(): ReceiptReviewViewModel {
        val viewModel = viewModel()
        advanceUntilIdle()
        return viewModel
    }

    @Test
    fun `recognised values fill the form`() = runTest(dispatcher) {
        val state = readyViewModel().uiState.value

        assertEquals(false, state.hasEdits)
        assertEquals(ReceiptScanStatus.Completed, state.scanStatus)
        assertEquals("45000", state.draft.amountText)
        assertEquals("HIGHLANDS COFFEE", state.draft.note)
        assertEquals(1L, state.draft.categoryId)
        assertEquals(millis(LocalDateTime.of(2026, 11, 20, 9, 15)), state.draft.timestampEpochMillis)
        assertEquals("Ăn uống", state.detection.categoryName)
    }

    @Test
    fun `late results keep the fields the user edited`() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        recognizer.gate = gate
        val viewModel = readyViewModel()
        viewModel.edit { draft.copy(amountText = "99000") }
        viewModel.edit { draft.copy(note = "Cà phê với bạn") }
        viewModel.edit { draft.copy(categoryId = 5L) }

        gate.complete(Unit)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state.hasEdits)
        assertEquals("99000", state.draft.amountText)
        assertEquals("Cà phê với bạn", state.draft.note)
        assertEquals(5L, state.draft.categoryId)
        assertEquals(millis(LocalDateTime.of(2026, 11, 20, 9, 15)), state.draft.timestampEpochMillis)
        assertEquals(45_000L, state.detection.totalAmount)
    }

    @Test
    fun `category is suggested once categories arrive`() = runTest(dispatcher) {
        val categories = repository.categories.value
        repository.categories.value = emptyList()
        val viewModel = readyViewModel()
        assertNull(viewModel.uiState.value.draft.categoryId)

        repository.categories.value = categories
        advanceUntilIdle()

        assertEquals(1L, viewModel.uiState.value.draft.categoryId)
    }

    @Test
    fun `missing model can be retried`() = runTest(dispatcher) {
        recognizer.failure = OcrModelUnavailableException()
        val viewModel = readyViewModel()
        assertEquals(
            ReceiptScanStatus.Failed(ReceiptReviewViewModel.MODEL_UNAVAILABLE_MESSAGE),
            viewModel.uiState.value.scanStatus,
        )

        recognizer.failure = null
        viewModel.onIntent(ReceiptReviewIntent.RetryScan)
        advanceUntilIdle()

        assertEquals(ReceiptScanStatus.Completed, viewModel.uiState.value.scanStatus)
        assertEquals("45000", viewModel.uiState.value.draft.amountText)
    }

    @Test
    fun `manual entry can be saved after recognition fails`() = runTest(dispatcher) {
        recognizer.failure = IOException("broken")
        val viewModel = readyViewModel()
        assertEquals(
            ReceiptScanStatus.Failed(ReceiptReviewViewModel.SCAN_FAILED_MESSAGE),
            viewModel.uiState.value.scanStatus,
        )
        viewModel.edit { draft.copy(amountText = "12000") }
        viewModel.edit { draft.copy(categoryId = 1L) }

        viewModel.onIntent(ReceiptReviewIntent.Save)
        advanceUntilIdle()

        assertEquals(12_000L, repository.added.single().amount)
        assertEquals(ReceiptReviewEffect.Saved(SAVED_PATH), viewModel.nextEffect())
    }

    @Test
    fun `saving stores the picture and removes the temporary file`() = runTest(dispatcher) {
        val viewModel = readyViewModel()

        viewModel.onIntent(ReceiptReviewIntent.Save)
        advanceUntilIdle()

        val saved = repository.added.single()
        assertEquals(SAVED_PATH, saved.receiptImagePath)
        assertEquals("HIGHLANDS COFFEE", saved.note)
        assertEquals(listOf(TEMP_PATH), store.deleted)
        assertEquals(ReceiptReviewEffect.Saved(SAVED_PATH), viewModel.nextEffect())
    }

    @Test
    fun `invalid draft is not saved`() = runTest(dispatcher) {
        recognizer.lines = emptyList()
        val viewModel = readyViewModel()

        viewModel.onIntent(ReceiptReviewIntent.Save)
        advanceUntilIdle()

        assertEquals(DraftError.INVALID_AMOUNT.message, viewModel.uiState.value.errorMessage)
        assertEquals(0, store.saveCount)
        assertTrue(repository.added.isEmpty())
    }

    @Test
    fun `repeated save requests store one transaction`() = runTest(dispatcher) {
        val viewModel = readyViewModel()

        viewModel.onIntent(ReceiptReviewIntent.Save)
        viewModel.onIntent(ReceiptReviewIntent.Save)
        advanceUntilIdle()
        viewModel.onIntent(ReceiptReviewIntent.Save)
        advanceUntilIdle()

        assertEquals(1, store.saveCount)
        assertEquals(1, repository.added.size)
    }

    @Test
    fun `failed insert removes the saved picture and keeps the form`() = runTest(dispatcher) {
        repository.failure = IllegalStateException("database is full")
        val viewModel = readyViewModel()
        val draft = viewModel.uiState.value.draft

        viewModel.onIntent(ReceiptReviewIntent.Save)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(listOf(SAVED_PATH), store.deleted)
        assertEquals(draft, state.draft)
        assertEquals(false, state.isSaving)
        assertEquals(ReceiptReviewViewModel.SAVE_FAILED_MESSAGE, state.errorMessage)
        assertNull(viewModel.nextEffect())

        repository.failure = null
        viewModel.onIntent(ReceiptReviewIntent.Save)
        advanceUntilIdle()

        assertEquals(1, repository.added.size)
        assertEquals(ReceiptReviewEffect.Saved(SAVED_PATH), viewModel.nextEffect())
    }

    @Test
    fun `unreadable picture is reported and nothing is inserted`() = runTest(dispatcher) {
        store.saveFailure = IOException("not an image")
        val viewModel = readyViewModel()

        viewModel.onIntent(ReceiptReviewIntent.Save)
        advanceUntilIdle()

        assertEquals(
            ReceiptReviewViewModel.IMAGE_SAVE_FAILED_MESSAGE,
            viewModel.uiState.value.errorMessage,
        )
        assertTrue(repository.added.isEmpty())
        assertTrue(store.deleted.isEmpty())
    }

    @Test
    fun `leaving deletes the temporary file`() = runTest(dispatcher) {
        recognizer.gate = CompletableDeferred()
        val viewModel = readyViewModel()

        viewModel.onIntent(ReceiptReviewIntent.Leave)
        viewModel.onIntent(ReceiptReviewIntent.Leave)
        advanceUntilIdle()

        assertEquals(listOf(TEMP_PATH), store.deleted)
        assertEquals(ReceiptReviewEffect.Close, viewModel.nextEffect())
        assertNull(viewModel.nextEffect())
    }

    @Test
    fun `leaving is ignored while saving`() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        repository.gate = gate
        val viewModel = readyViewModel()
        viewModel.onIntent(ReceiptReviewIntent.Save)
        advanceUntilIdle()

        viewModel.onIntent(ReceiptReviewIntent.Leave)
        advanceUntilIdle()
        assertTrue(store.deleted.isEmpty())

        gate.complete(Unit)
        advanceUntilIdle()

        assertEquals(ReceiptReviewEffect.Saved(SAVED_PATH), viewModel.nextEffect())
    }

    private companion object {
        const val TEMP_PATH = "/cache/scanner_captures/capture.jpg"
        const val SAVED_PATH = "/files/receipts/receipt.webp"
    }

    private class ReceiptFakeTransactionRepository : TransactionRepository {
        val categories = MutableStateFlow(
            listOf(
                Category(1L, "Ăn uống", "🍜", TransactionType.EXPENSE, 0L),
                Category(5L, "Giải trí", "🎮", TransactionType.EXPENSE, 0L),
            ),
        )
        val added = mutableListOf<Transaction>()
        var failure: Exception? = null
        var gate: CompletableDeferred<Unit>? = null

        override fun observeTransactions(): Flow<List<Transaction>> = MutableStateFlow(emptyList())

        override fun observeCategories(): Flow<List<Category>> = categories

        override suspend fun addTransaction(transaction: Transaction): Long {
            gate?.await()
            failure?.let { throw it }
            added += transaction
            return added.size.toLong()
        }
    }

    private class ReceiptFakeImageStore : ReceiptImageStore {
        val deleted = mutableListOf<String>()
        var saveCount = 0
        var saveFailure: IOException? = null

        override fun newCaptureFile(): File = File(TEMP_PATH)

        override suspend fun importFromUri(uri: Uri): File? = null

        override suspend fun saveAsReceipt(source: File): String {
            saveFailure?.let { throw it }
            saveCount++
            return SAVED_PATH
        }

        override suspend fun listReceipts(): List<StoredReceipt> = emptyList()

        override suspend fun delete(path: String): Boolean {
            deleted += path
            return true
        }
    }

    private class ReceiptFakeTextRecognizer : ReceiptTextRecognizer {
        var lines = listOf(
            RecognizedLine("HIGHLANDS COFFEE", 0, 0, 400, 30),
            RecognizedLine("Ngày: 20/11/2026", 0, 50, 300, 80),
            RecognizedLine("Tổng cộng", 0, 100, 200, 130),
            RecognizedLine("45.000", 500, 100, 600, 130),
        )
        var failure: Exception? = null
        var gate: CompletableDeferred<Unit>? = null

        override suspend fun recognize(imagePath: String): List<RecognizedLine> {
            gate?.await()
            failure?.let { throw it }
            return lines
        }
    }
}
