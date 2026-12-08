package com.example.student_wallet.feature.scanner.qr

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.payment.PaymentQr
import com.example.student_wallet.core.domain.payment.PaymentQrParser
import com.example.student_wallet.core.domain.payment.PaymentQrResult
import com.example.student_wallet.core.domain.repository.TransactionRepository
import com.example.student_wallet.feature.scanner.common.form.TransactionDrafts
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class QrScanViewModel(
    private val transactionRepository: TransactionRepository,
    private val imageDecoder: QrImageDecoder,
    private val clock: () -> Long = System::currentTimeMillis,
) : ViewModel() {

    private val _uiState = MutableStateFlow(QrScanUiState())
    val uiState: StateFlow<QrScanUiState> = _uiState.asStateFlow()

    private val _effects = Channel<QrScanEffect>(Channel.BUFFERED)
    val effects = _effects.receiveAsFlow()

    /** The camera reports the same code many times a second; it is only rejected once. */
    private var lastRejectedCode: String? = null

    init {
        viewModelScope.launch {
            transactionRepository.observeCategories().collect { categories ->
                _uiState.update { it.copy(categories = categories) }
            }
        }
    }

    fun onIntent(intent: QrScanIntent) {
        when (intent) {
            is QrScanIntent.FrameScanned -> onFrameScanned(intent.rawValues)
            is QrScanIntent.FrameFailed -> onFrameFailed(intent.failure)
            is QrScanIntent.ImagePicked -> decodeImage(intent.imageUri)
            QrScanIntent.DismissScanMessage -> _uiState.update { it.copy(scanMessage = null) }
            is QrScanIntent.ChangeDraft -> changeDraft(intent)
            QrScanIntent.CopyAccountNumber -> copyAccountNumber()
            QrScanIntent.Save -> save()
            QrScanIntent.ScanAnother -> scanAnother()
        }
    }

    private fun onFrameScanned(rawValues: List<String>) {
        val state = _uiState.value
        if (state.scannerError != null) _uiState.update { it.copy(scannerError = null) }
        // A picture chosen by the user takes priority over whatever the camera sees.
        if (state.payment != null || state.isDecodingImage || rawValues.isEmpty()) return

        val accepted = firstPayment(rawValues)
        when {
            accepted != null -> showPayment(accepted)
            lastRejectedCode !in rawValues -> reject(rawValues.first())
        }
    }

    private fun onFrameFailed(failure: QrDecodeFailure) {
        if (_uiState.value.payment != null) return
        _uiState.update { it.copy(scannerError = failure.message) }
    }

    private fun decodeImage(imageUri: String) {
        val state = _uiState.value
        if (state.payment != null || state.isDecodingImage) return
        _uiState.update { it.copy(isDecodingImage = true, scanMessage = null) }

        viewModelScope.launch {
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

            val accepted = firstPayment(rawValues)
            when {
                accepted != null -> showPayment(accepted)
                rawValues.isEmpty() -> finishDecodingWith(NO_CODE_IN_IMAGE_MESSAGE)
                else -> reject(rawValues.first())
            }
        }
    }

    private fun finishDecodingWith(message: String) {
        _uiState.update { it.copy(isDecodingImage = false, scanMessage = message) }
    }

    private fun firstPayment(rawValues: List<String>): PaymentQr? =
        rawValues.firstNotNullOfOrNull {
            (PaymentQrParser.parse(it) as? PaymentQrResult.Success)?.payment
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
                payment = payment,
                draft = PaymentQrDraftMapper.toDraft(payment, clock()),
                categories = it.categories,
                amountNotice = PaymentQrDraftMapper.amountNotice(payment),
            )
        }
    }

    private fun changeDraft(intent: QrScanIntent.ChangeDraft) {
        val state = _uiState.value
        if (state.payment == null || state.isSaving || state.isSaved) return
        _uiState.update { it.copy(draft = intent.draft, formError = null) }
    }

    private fun copyAccountNumber() {
        val accountNumber = _uiState.value.payment?.accountNumber ?: return
        _effects.trySend(QrScanEffect.CopyToClipboard(accountNumber))
    }

    private fun save() {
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
        persist(transaction)
    }

    private fun persist(transaction: Transaction) {
        viewModelScope.launch {
            try {
                transactionRepository.addTransaction(transaction)
                _uiState.update { it.copy(isSaving = false, isSaved = true) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isSaving = false, formError = SAVE_FAILED_MESSAGE) }
            }
        }
    }

    private fun scanAnother() {
        if (_uiState.value.isSaving) return
        lastRejectedCode = null
        _uiState.update { QrScanUiState(categories = it.categories) }
    }

    companion object {
        const val CHECKSUM_MESSAGE =
            "Mã QR sai mã kiểm tra nên không đáng tin cậy. " +
                "Hãy xin lại mã từ người nhận hoặc quét mã khác."
        const val UNSUPPORTED_MESSAGE =
            "Đây không phải mã thanh toán VietQR hoặc MoMo được hỗ trợ. Hãy quét mã khác."
        const val NO_CODE_IN_IMAGE_MESSAGE = "Không tìm thấy mã QR trong ảnh đã chọn."
        const val SAVE_FAILED_MESSAGE = "Không thể lưu giao dịch. Hãy thử lại."
    }
}
