package com.example.student_wallet.feature.scanner.qr

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.payment.PaymentQr
import com.example.student_wallet.core.domain.payment.PaymentQrParser
import com.example.student_wallet.core.domain.payment.PaymentQrResult
import com.example.student_wallet.core.domain.repository.TransactionRepository
import com.example.student_wallet.feature.scanner.common.form.TransactionDrafts
import com.example.student_wallet.feature.scanner.qr.pay.PaymentDrafts
import com.example.student_wallet.feature.scanner.receipt.StoreCategoryMatcher
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class QrScanViewModel(
    private val transactionRepository: TransactionRepository,
    private val imageDecoder: QrImageDecoder,
    private val clock: () -> Long = System::currentTimeMillis,
    private val payments: PaymentDrafts = PaymentDrafts.Disabled,
) : ViewModel() {

    private val _uiState = MutableStateFlow(QrScanUiState(byImage = payments.byImage))
    val uiState: StateFlow<QrScanUiState> = _uiState.asStateFlow()

    private val _effects = Channel<QrScanEffect>(Channel.BUFFERED)
    val effects = _effects.receiveAsFlow()

    /** The camera reports the same code many times a second; it is only rejected once. */
    private var lastRejectedCode: String? = null
    private var imageDecodeJob: Job? = null

    /** Review page opened from the current form. */
    private var paymentId: String? = null

    /** Text of the codes on screen, so an unusual one can be handed over unchanged. */
    private var originals: Map<PaymentQr, String> = emptyMap()

    init {
        viewModelScope.launch {
            transactionRepository.observeCategories().collect { categories ->
                _uiState.update { it.copy(categories = categories) }
            }
        }
        viewModelScope.launch {
            payments.waiting.catch { if (it !is IOException) throw it }
                .collect { count -> _uiState.update { it.copy(waitingPayments = count) } }
        }
        viewModelScope.launch {
            // Once the bank page takes over, saving this form as well would count the expense twice.
            payments.started.catch { if (it !is IOException) throw it }
                .collect { started -> if (paymentId in started) scanAnother() }
        }
    }

    fun onIntent(intent: QrScanIntent) {
        when (intent) {
            is QrScanIntent.FrameScanned -> onFrameScanned(intent.rawValues)
            is QrScanIntent.FrameFailed -> onFrameFailed(intent.failure)
            is QrScanIntent.ImagePicked -> decodeImage(intent.imageUri)
            QrScanIntent.DismissScanMessage -> _uiState.update { it.copy(scanMessage = null) }
            is QrScanIntent.Choose -> {
                val state = _uiState.value
                if (state.payment == null && intent.payment in state.choices) showPayment(intent.payment)
            }
            QrScanIntent.ReturnToChoices -> returnToChoices()
            is QrScanIntent.ChangeDraft -> changeDraft(intent)
            QrScanIntent.CopyAccountNumber -> copyAccountNumber()
            QrScanIntent.Save -> validated(::persist)
            QrScanIntent.PayWithBank -> validated(::openPayment)
            QrScanIntent.ScanAnother -> scanAnother()
        }
    }

    private fun onFrameScanned(rawValues: List<String>) {
        val state = _uiState.value
        if (state.scannerError != null) _uiState.update { it.copy(scannerError = null) }
        // A picture chosen by the user takes priority over whatever the camera sees.
        if (state.payment != null || state.choices.isNotEmpty() || state.imageUri != null || rawValues.isEmpty()) return

        when {
            acceptPayments(rawValues) -> return
            lastRejectedCode !in rawValues -> reject(rawValues.first())
        }
    }

    private fun onFrameFailed(failure: QrDecodeFailure) {
        if (_uiState.value.payment != null || _uiState.value.imageUri != null) return
        _uiState.update { it.copy(scannerError = failure.message) }
    }

    private fun decodeImage(imageUri: String) {
        val state = _uiState.value
        if (state.payment != null || state.choices.isNotEmpty() || state.isDecodingImage) return
        _uiState.update { it.copy(imageUri = imageUri, isDecodingImage = true, scanMessage = null, scannerError = null) }

        imageDecodeJob = viewModelScope.launch {
            val rawValues = try {
                imageDecoder.decode(imageUri)
            } catch (e: CancellationException) {
                throw e
            } catch (e: QrDecodeException) {
                finishDecodingWith(e.failure.message)
                return@launch
            } catch (e: Exception) {
                finishDecodingWith(QrDecodeFailure.SCANNER_ERROR.message)
                return@launch
            }

            when {
                acceptPayments(rawValues) -> return@launch
                rawValues.isEmpty() -> finishDecodingWith(NO_CODE_IN_IMAGE_MESSAGE)
                else -> reject(rawValues.first())
            }
        }
    }

    private fun finishDecodingWith(message: String) {
        _uiState.update { it.copy(isDecodingImage = false, scanMessage = message) }
    }

    private fun acceptPayments(rawValues: List<String>): Boolean {
        val read = rawValues.distinct().mapNotNull { text ->
            (PaymentQrParser.parse(text) as? PaymentQrResult.Success)?.let { it.payment to text }
        }.toMap()
        val payments = read.keys.toList()
        if (payments.isNotEmpty()) originals = read
        when (payments.size) {
            0 -> return false
            1 -> showPayment(payments.single())
            else -> _uiState.update { QrScanUiState(categories = it.categories, choices = payments, waitingPayments = it.waitingPayments, byImage = it.byImage) }
        }
        return true
    }

    private fun reject(rawValue: String) {
        lastRejectedCode = rawValue
        val message = when (PaymentQrParser.parse(rawValue)) {
            PaymentQrResult.ChecksumMismatch -> CHECKSUM_MESSAGE
            PaymentQrResult.Unsupported -> UNSUPPORTED_MESSAGE
            is PaymentQrResult.Success -> return
        }
        finishDecodingWith(message)
    }

    private fun showPayment(payment: PaymentQr) {
        lastRejectedCode = null
        _uiState.update {
            QrScanUiState(
                choices = it.choices,
                waitingPayments = it.waitingPayments, byImage = it.byImage,
                payment = payment,
                draft = PaymentQrDraftMapper.toDraft(payment, clock()),
                categories = it.categories,
                amountNotice = PaymentQrDraftMapper.amountNotice(payment),
            )
        }
        viewModelScope.launch { suggestCategory(payment) }
    }

    /** Uses the category of the last expense with the same note, or the name of the shop. The user can change it. */
    private suspend fun suggestCategory(payment: PaymentQr) {
        val note = _uiState.value.draft.note.trim()
        val before = try {
            transactionRepository.observeTransactions().first()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }.filter { !it.isDeleted && it.type == TransactionType.EXPENSE && note.isNotEmpty() && it.note.trim().equals(note, ignoreCase = true) }
            .maxByOrNull { it.timestampEpochMillis }
        val name = StoreCategoryMatcher.matchFirst(listOfNotNull(payment.recipientName, payment.content))
        _uiState.update { state ->
            val expenses = state.categories.filter { it.type == TransactionType.EXPENSE }
            val found = expenses.find { it.id == before?.categoryId } ?: expenses.find { it.name == name }
            val untouched = state.payment == payment && state.draft.categoryId == null && state.draft.type == TransactionType.EXPENSE
            if (found == null || !untouched || state.isSaving || state.isSaved) state
            else state.copy(draft = state.draft.copy(categoryId = found.id))
        }
    }

    private fun returnToChoices() {
        _uiState.update {
            if (it.payment == null || it.choices.isEmpty() || it.isSaving || it.isSaved) it
            else QrScanUiState(choices = it.choices, categories = it.categories, waitingPayments = it.waitingPayments, byImage = it.byImage)
        }
    }

    private fun changeDraft(intent: QrScanIntent.ChangeDraft) {
        val state = _uiState.value
        if (state.payment == null || state.isSaving || state.isSaved) return
        _uiState.update { it.copy(draft = intent.draft, formError = null, hasEdits = it.hasEdits || it.draft != intent.draft) }
    }

    private fun copyAccountNumber() {
        val payment = _uiState.value.payment ?: return
        val accountNumber = payment.accountNumber ?: return
        _effects.trySend(QrScanEffect.CopyToClipboard(accountNumber, PaymentQrDraftMapper.accountLabel(payment)))
    }

    private fun validated(next: (Transaction) -> Unit) {
        val state = _uiState.value
        if (state.payment == null || state.isSaving || state.isSaved) return

        val transaction = TransactionDrafts.toTransaction(state.draft, state.categories)
        if (transaction == null) {
            val error = TransactionDrafts.validate(state.draft, state.categories)
            _uiState.update { it.copy(formError = error?.message) }
            return
        }
        // Flagged before launching so a second tap cannot start another insert.
        _uiState.update { it.copy(isSaving = true, formError = null) }
        next(transaction)
    }

    private fun openPayment(transaction: Transaction) {
        val payment = requireNotNull(_uiState.value.payment)
        if (payment.amount != null && payment.amount != transaction.amount) {
            _uiState.update { it.copy(isSaving = false, formError = AMOUNT_CHANGED_MESSAGE) }
            return
        }
        viewModelScope.launch {
            try {
                val id = payments.create(payment, transaction, originals[payment])
                paymentId = id
                _uiState.update { it.copy(isSaving = false) }
                _effects.send(QrScanEffect.OpenPayment(id))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _uiState.update { it.copy(isSaving = false, formError = SAVE_FAILED_MESSAGE) }
            }
        }
    }

    private fun persist(transaction: Transaction) {
        viewModelScope.launch {
            try {
                transactionRepository.addTransaction(transaction)
                _uiState.update {
                    it.copy(choices = emptyList(), hasEdits = false, isSaving = false, savedTransaction = transaction)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isSaving = false, formError = SAVE_FAILED_MESSAGE) }
            }
        }
    }

    private fun scanAnother() {
        if (_uiState.value.isSaving) return
        imageDecodeJob?.cancel()
        imageDecodeJob = null
        lastRejectedCode = null
        paymentId = null
        _uiState.update { QrScanUiState(categories = it.categories, waitingPayments = it.waitingPayments, byImage = it.byImage) }
    }

    companion object {
        const val CHECKSUM_MESSAGE =
            "Mã QR sai mã kiểm tra nên không đáng tin cậy. " +
                "Hãy xin lại mã từ người nhận hoặc quét mã khác."
        const val UNSUPPORTED_MESSAGE =
            "Đây không phải mã thanh toán VietQR hoặc MoMo được hỗ trợ. Hãy quét mã khác."
        const val NO_CODE_IN_IMAGE_MESSAGE = "Không tìm thấy mã QR trong ảnh đã chọn."
        const val AMOUNT_CHANGED_MESSAGE =
            "Số tiền khác với mã QR. Hãy dùng đúng số tiền trong mã, hoặc chỉ ghi vào Ví."
        const val SAVE_FAILED_MESSAGE = "Không thể lưu giao dịch. Hãy thử lại."
    }
}
