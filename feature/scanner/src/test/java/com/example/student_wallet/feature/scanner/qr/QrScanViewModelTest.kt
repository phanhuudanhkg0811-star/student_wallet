package com.example.student_wallet.feature.scanner.qr

import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.payment.PaymentQr
import com.example.student_wallet.core.domain.payment.VietQrBuilder
import com.example.student_wallet.core.domain.payment.VietQrRequest
import com.example.student_wallet.core.domain.repository.TransactionRepository
import com.example.student_wallet.feature.scanner.common.form.DraftError
import com.example.student_wallet.feature.scanner.qr.pay.PaymentDrafts
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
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
class QrScanViewModelTest {

    private val validCode = VietQrBuilder.build(
        VietQrRequest(
            bankBin = "970436",
            accountNumber = "0011001234567",
            amount = 150_000L,
            content = "Tien an trua",
        ),
    )
    private val tamperedCode = validCode.replace("150000", "950000")
    private val foreignCode = "https://example.com"

    private val food = Category(
        id = 1L,
        name = "Ăn uống",
        emoji = "🍜",
        type = TransactionType.EXPENSE,
        colorHex = 0L,
    )
    private val repository = QrFakeTransactionRepository(listOf(food))
    private val decoder = QrFakeImageDecoder()

    @Before
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun TestScope.createViewModel(): QrScanViewModel {
        val viewModel = QrScanViewModel(repository, decoder, clock = { NOW })
        advanceUntilIdle()
        return viewModel
    }

    private fun QrScanViewModel.scan(vararg rawValues: String) {
        onIntent(QrScanIntent.FrameScanned(rawValues.toList()))
    }

    private fun QrScanViewModel.chooseCategory() {
        onIntent(QrScanIntent.ChangeDraft(uiState.value.draft.copy(categoryId = food.id)))
    }

    @Test
    fun multiplePaymentsWaitForAChoiceAndIgnoreNewFrames() = runTest {
        val vm = createViewModel()
        vm.scan(validCode, validCode, "2|99|0900000000|MAU||0|0|35000")
        assertNull(vm.uiState.value.payment)
        assertEquals(2, vm.uiState.value.choices.size)
        vm.scan(validCode)
        vm.onIntent(QrScanIntent.Choose(vm.uiState.value.choices.last()))
        assertEquals("35000", vm.uiState.value.draft.amountText)
        assertEquals(2, vm.uiState.value.choices.size)
        vm.chooseCategory()
        assertTrue(vm.uiState.value.hasEdits)

        vm.onIntent(QrScanIntent.ReturnToChoices)
        assertNull(vm.uiState.value.payment)
        assertFalse(vm.uiState.value.hasEdits)
        vm.onIntent(QrScanIntent.Choose(vm.uiState.value.choices.first()))
        assertEquals("150000", vm.uiState.value.draft.amountText)
        assertNull(vm.uiState.value.draft.categoryId)

        vm.chooseCategory()
        vm.onIntent(QrScanIntent.Save)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.isSaved)
        assertTrue(vm.uiState.value.choices.isEmpty())
        vm.onIntent(QrScanIntent.ScanAnother)
        assertNull(vm.uiState.value.payment)
        assertTrue(vm.uiState.value.choices.isEmpty())
    }

    @Test
    fun `valid code shows the payment and a prefilled draft`() = runTest {
        val viewModel = createViewModel()

        viewModel.scan(validCode)

        val state = viewModel.uiState.value
        assertEquals("0011001234567", state.payment?.accountNumber)
        assertEquals("150000", state.draft.amountText)
        assertEquals("Tien an trua", state.draft.note)
        assertEquals(PaymentMethod.BANK_TRANSFER, state.draft.paymentMethod)
        assertEquals(NOW, state.draft.timestampEpochMillis)
        assertEquals(listOf(food), state.categories)
        assertNull(state.scanMessage)
    }

    @Test
    fun `a payment code wins over other codes in the same frame`() = runTest {
        val viewModel = createViewModel()

        viewModel.scan(foreignCode, validCode)

        assertNotNull(viewModel.uiState.value.payment)
    }

    @Test
    fun `bad checksum is explained and scanning continues`() = runTest {
        val viewModel = createViewModel()

        viewModel.scan(tamperedCode)

        assertNull(viewModel.uiState.value.payment)
        assertEquals(QrScanViewModel.CHECKSUM_MESSAGE, viewModel.uiState.value.scanMessage)

        viewModel.scan(validCode)

        assertNotNull(viewModel.uiState.value.payment)
        assertNull(viewModel.uiState.value.scanMessage)
    }

    @Test
    fun `repeated frames do not bring a dismissed message back`() = runTest {
        val viewModel = createViewModel()
        viewModel.scan(foreignCode)
        assertEquals(QrScanViewModel.UNSUPPORTED_MESSAGE, viewModel.uiState.value.scanMessage)

        viewModel.onIntent(QrScanIntent.DismissScanMessage)
        repeat(5) { viewModel.scan(foreignCode) }
        viewModel.scan()
        viewModel.scan(foreignCode)

        assertNull(viewModel.uiState.value.scanMessage)
    }

    @Test
    fun `a different rejected code gets its own message`() = runTest {
        val viewModel = createViewModel()
        viewModel.scan(foreignCode)

        viewModel.scan(tamperedCode)

        assertEquals(QrScanViewModel.CHECKSUM_MESSAGE, viewModel.uiState.value.scanMessage)
    }

    @Test
    fun `frames after a result do not replace it`() = runTest {
        val viewModel = createViewModel()
        viewModel.scan(validCode)
        val shown = viewModel.uiState.value

        viewModel.scan(tamperedCode)
        viewModel.scan("2|99|0901234567|B||0|0|0")

        assertEquals(shown, viewModel.uiState.value)
    }

    @Test
    fun `frame failure is shown until a frame succeeds`() = runTest {
        val viewModel = createViewModel()

        viewModel.onIntent(QrScanIntent.FrameFailed(QrDecodeFailure.MODEL_NOT_READY))
        assertEquals(
            QrDecodeFailure.MODEL_NOT_READY.message,
            viewModel.uiState.value.scannerError,
        )

        viewModel.scan()
        assertNull(viewModel.uiState.value.scannerError)
    }

    @Test
    fun `picture with a payment code opens the result`() = runTest {
        decoder.values = listOf(validCode)
        val viewModel = createViewModel()

        viewModel.onIntent(QrScanIntent.ImagePicked("content://qr/1"))
        assertTrue(viewModel.uiState.value.isDecodingImage)
        viewModel.scan(foreignCode)
        assertNull(viewModel.uiState.value.scanMessage)
        advanceUntilIdle()

        assertNotNull(viewModel.uiState.value.payment)
        assertFalse(viewModel.uiState.value.isDecodingImage)
        assertNull(viewModel.uiState.value.imageUri)
    }

    @Test
    fun `picture without a code is reported`() = runTest {
        val viewModel = createViewModel()

        viewModel.onIntent(QrScanIntent.ImagePicked("content://qr/1"))
        advanceUntilIdle()

        assertEquals(
            QrScanViewModel.NO_CODE_IN_IMAGE_MESSAGE,
            viewModel.uiState.value.scanMessage,
        )
        assertFalse(viewModel.uiState.value.isDecodingImage)
        assertEquals("content://qr/1", viewModel.uiState.value.imageUri)
        viewModel.scan(validCode)
        assertNull(viewModel.uiState.value.payment)

        viewModel.onIntent(QrScanIntent.ScanAnother)
        assertNull(viewModel.uiState.value.imageUri)
        assertNull(viewModel.uiState.value.scanMessage)
    }

    @Test
    fun `unreadable picture is reported`() = runTest {
        decoder.failure = QrDecodeFailure.UNREADABLE_IMAGE
        val viewModel = createViewModel()

        viewModel.onIntent(QrScanIntent.ImagePicked("content://qr/1"))
        advanceUntilIdle()

        assertEquals(
            QrDecodeFailure.UNREADABLE_IMAGE.message,
            viewModel.uiState.value.scanMessage,
        )
        assertFalse(viewModel.uiState.value.isDecodingImage)
    }

    @Test
    fun `copy sends the account number`() = runTest {
        val viewModel = createViewModel()
        viewModel.scan(validCode)

        viewModel.onIntent(QrScanIntent.CopyAccountNumber)

        assertEquals(
            QrScanEffect.CopyToClipboard("0011001234567"),
            viewModel.effects.first(),
        )
    }

    @Test
    fun `MoMo copy is labelled as phone and a new scan resets edits`() = runTest {
        val viewModel = createViewModel()
        viewModel.scan("2|99|0900000000|TAI KHOAN MAU||0|0|45000|Ca phe mau")
        viewModel.onIntent(QrScanIntent.CopyAccountNumber)
        assertEquals(QrScanEffect.CopyToClipboard("0900000000", "Số điện thoại MoMo"), viewModel.effects.first())
        val draft = viewModel.uiState.value.draft
        assertFalse(viewModel.uiState.value.hasEdits)
        viewModel.onIntent(QrScanIntent.ChangeDraft(draft.copy(note = "Ăn sáng")))
        assertTrue(viewModel.uiState.value.hasEdits)
        viewModel.onIntent(QrScanIntent.ScanAnother)
        assertFalse(viewModel.uiState.value.hasEdits)
    }

    @Test
    fun `saving needs a category`() = runTest {
        val viewModel = createViewModel()
        viewModel.scan(validCode)

        viewModel.onIntent(QrScanIntent.Save)
        advanceUntilIdle()

        assertEquals(DraftError.MISSING_CATEGORY.message, viewModel.uiState.value.formError)
        assertTrue(repository.saved.isEmpty())
    }

    @Test
    fun `saves the transaction once even when tapped twice`() = runTest {
        val gate = CompletableDeferred<Unit>()
        repository.gate = gate
        val viewModel = createViewModel()
        viewModel.scan(validCode)
        viewModel.chooseCategory()

        viewModel.onIntent(QrScanIntent.Save)
        viewModel.onIntent(QrScanIntent.Save)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.isSaving)
        viewModel.onIntent(QrScanIntent.ScanAnother)
        assertNotNull(viewModel.uiState.value.payment)

        gate.complete(Unit)
        advanceUntilIdle()
        viewModel.onIntent(QrScanIntent.Save)
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.isSaved)
        assertEquals(1, repository.saved.size)
        val transaction = repository.saved.single()
        assertEquals(150_000L, transaction.amount)
        assertEquals(food.id, transaction.categoryId)
        assertEquals(TransactionType.EXPENSE, transaction.type)
        assertEquals(PaymentMethod.BANK_TRANSFER, transaction.paymentMethod)
        assertEquals("Tien an trua", transaction.note)
        assertEquals(NOW, transaction.timestampEpochMillis)
    }

    @Test
    fun `failed save can be retried`() = runTest {
        repository.failure = IllegalStateException("disk full")
        val viewModel = createViewModel()
        viewModel.scan(validCode)
        viewModel.chooseCategory()

        viewModel.onIntent(QrScanIntent.Save)
        advanceUntilIdle()
        assertEquals(QrScanViewModel.SAVE_FAILED_MESSAGE, viewModel.uiState.value.formError)
        assertFalse(viewModel.uiState.value.isSaving)

        repository.failure = null
        viewModel.onIntent(QrScanIntent.Save)
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.isSaved)
        assertEquals(1, repository.saved.size)
    }

    @Test
    fun `a bank payment leaves the form and never saves it here`() = runTest {
        val drafts = FakePaymentDrafts()
        val viewModel = QrScanViewModel(repository, decoder, clock = { NOW }, payments = drafts)
        advanceUntilIdle()
        viewModel.scan(validCode)
        viewModel.onIntent(QrScanIntent.PayWithBank)
        assertEquals(DraftError.MISSING_CATEGORY.message, viewModel.uiState.value.formError)

        viewModel.chooseCategory()
        viewModel.onIntent(QrScanIntent.ChangeDraft(viewModel.uiState.value.draft.copy(amountText = "1000")))
        viewModel.onIntent(QrScanIntent.PayWithBank)
        assertEquals(QrScanViewModel.AMOUNT_CHANGED_MESSAGE, viewModel.uiState.value.formError)
        assertTrue(drafts.created.isEmpty())

        viewModel.onIntent(QrScanIntent.ChangeDraft(viewModel.uiState.value.draft.copy(amountText = "150000")))
        repeat(2) { viewModel.onIntent(QrScanIntent.PayWithBank) }
        advanceUntilIdle()
        assertEquals(QrScanEffect.OpenPayment("p1"), viewModel.effects.first())
        assertEquals(1, drafts.created.size)
        assertEquals(listOf<String?>(validCode), drafts.originals)
        assertNotNull(viewModel.uiState.value.payment)

        drafts.started.value = setOf("p1")
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.payment)
        assertEquals(3, viewModel.uiState.value.waitingPayments)
        assertTrue(repository.saved.isEmpty())
    }

    @Test
    fun `the category comes from the last expense with the same note or the shop name`() = runTest {
        fun code(content: String) = VietQrBuilder.build(VietQrRequest("970436", "0011001234567", 20_000, content))
        val vm = createViewModel()
        vm.scan(code("Tra sua"))
        advanceUntilIdle()
        assertEquals(food.id, vm.uiState.value.draft.categoryId)
        assertFalse(vm.uiState.value.hasEdits)

        vm.onIntent(QrScanIntent.ScanAnother)
        vm.scan(code("Khong ro"))
        advanceUntilIdle()
        assertNull(vm.uiState.value.draft.categoryId)

        repository.history += Transaction(
            amount = 9_000, type = TransactionType.EXPENSE, categoryId = food.id, categoryName = food.name, categoryEmoji = food.emoji,
            note = "khong ro ", paymentMethod = PaymentMethod.CASH, timestampEpochMillis = 1,
        )
        vm.onIntent(QrScanIntent.ScanAnother)
        vm.scan(code("Khong ro"))
        advanceUntilIdle()
        assertEquals(food.id, vm.uiState.value.draft.categoryId)
    }

    @Test
    fun `scan another returns to scanning and reports codes again`() = runTest {
        val viewModel = createViewModel()
        viewModel.scan(foreignCode)
        viewModel.scan(validCode)

        viewModel.onIntent(QrScanIntent.ScanAnother)

        assertEquals(QrScanUiState(categories = listOf(food)), viewModel.uiState.value)
        viewModel.scan(foreignCode)
        assertEquals(QrScanViewModel.UNSUPPORTED_MESSAGE, viewModel.uiState.value.scanMessage)
    }

    private companion object {
        const val NOW = 1_700_000_000_000L
    }
}

private class QrFakeTransactionRepository(
    private val categories: List<Category>,
) : TransactionRepository {
    val saved = mutableListOf<Transaction>()
    var gate: CompletableDeferred<Unit>? = null
    var failure: Exception? = null

    val history = mutableListOf<Transaction>()
    override fun observeTransactions(): Flow<List<Transaction>> = flowOf(history.toList())

    override fun observeCategories(): Flow<List<Category>> = flowOf(categories)

    override suspend fun addTransaction(transaction: Transaction): Long {
        gate?.await()
        failure?.let { throw it }
        saved += transaction
        return saved.size.toLong()
    }
}

private class QrFakeImageDecoder : QrImageDecoder {
    var values: List<String> = emptyList()
    var failure: QrDecodeFailure? = null

    override suspend fun decode(imageUri: String): List<String> {
        failure?.let { throw QrDecodeException(it) }
        return values
    }
}

private class FakePaymentDrafts : PaymentDrafts {
    override val started = MutableStateFlow(emptySet<String>())
    override val waiting = MutableStateFlow(3)
    val created = mutableListOf<Transaction>()
    override val byImage = true
    val originals = mutableListOf<String?>()
    override suspend fun create(payment: PaymentQr, expense: Transaction, original: String?): String {
        created += expense
        originals += original
        return "p${created.size}"
    }
}
