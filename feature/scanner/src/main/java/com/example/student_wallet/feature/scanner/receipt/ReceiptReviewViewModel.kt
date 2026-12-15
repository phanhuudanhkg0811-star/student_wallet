package com.example.student_wallet.feature.scanner.receipt

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.repository.TransactionRepository
import com.example.student_wallet.feature.scanner.common.form.TransactionDraft
import com.example.student_wallet.feature.scanner.common.form.TransactionDrafts
import com.example.student_wallet.feature.scanner.common.image.ReceiptImageStore
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ReceiptReviewViewModel(
    private val imagePath: String,
    private val transactionRepository: TransactionRepository,
    private val imageStore: ReceiptImageStore,
    private val textRecognizer: ReceiptTextRecognizer,
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val nowMillis: () -> Long = System::currentTimeMillis,
) : ViewModel() {

    private enum class Field { AMOUNT, TYPE, CATEGORY, DATE, NOTE }

    /** Fields the user changed; recognition results never replace them. */
    private val editedFields = mutableSetOf<Field>()
    private var scanJob: Job? = null
    private var isLeaving = false

    private val _uiState = MutableStateFlow(
        ReceiptReviewUiState(
            imagePath = imagePath,
            draft = TransactionDraft(timestampEpochMillis = nowMillis()),
        ),
    )
    val uiState: StateFlow<ReceiptReviewUiState> = _uiState.asStateFlow()

    private val _effects = Channel<ReceiptReviewEffect>(Channel.BUFFERED)
    val effects = _effects.receiveAsFlow()

    init {
        viewModelScope.launch {
            transactionRepository.observeCategories().collect { categories ->
                _uiState.update { withSuggestions(it.copy(categories = categories)) }
            }
        }
        scan()
    }

    fun onIntent(intent: ReceiptReviewIntent) {
        when (intent) {
            is ReceiptReviewIntent.ChangeDraft -> changeDraft(intent.draft)
            ReceiptReviewIntent.RetryScan -> scan()
            ReceiptReviewIntent.Save -> save()
            ReceiptReviewIntent.Leave -> leave()
        }
    }

    private fun changeDraft(draft: TransactionDraft) {
        val current = _uiState.value
        if (current.isSaving || isLeaving) return
        val previous = current.draft
        if (draft.amountText != previous.amountText) editedFields += Field.AMOUNT
        if (draft.type != previous.type) editedFields += Field.TYPE
        if (draft.categoryId != previous.categoryId) editedFields += Field.CATEGORY
        if (draft.timestampEpochMillis != previous.timestampEpochMillis) editedFields += Field.DATE
        if (draft.note != previous.note) editedFields += Field.NOTE
        _uiState.update { it.copy(draft = draft, hasEdits = it.hasEdits || draft != previous, errorMessage = null) }
    }

    private fun scan() {
        if (scanJob?.isActive == true || _uiState.value.isSaving || isLeaving) return
        _uiState.update { it.copy(scanStatus = ReceiptScanStatus.Scanning) }
        scanJob = viewModelScope.launch {
            try {
                val lines = textRecognizer.recognize(imagePath)
                val today = Instant.ofEpochMilli(nowMillis()).atZone(zone).toLocalDate()
                val detection = detect(ReceiptParser.parse(lines, today))
                _uiState.update {
                    withSuggestions(
                        it.copy(scanStatus = ReceiptScanStatus.Completed, detection = detection),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: OcrModelUnavailableException) {
                showScanFailure(MODEL_UNAVAILABLE_MESSAGE)
            } catch (e: Exception) {
                showScanFailure(SCAN_FAILED_MESSAGE)
            }
        }
    }

    private fun showScanFailure(message: String) {
        _uiState.update { it.copy(scanStatus = ReceiptScanStatus.Failed(message)) }
    }

    private fun detect(receipt: ParsedReceipt) = ReceiptDetection(
        storeName = receipt.storeName,
        date = receipt.date,
        totalAmount = receipt.totalAmount,
        totalRegion = receipt.totalRegion,
        estimated = receipt.estimated,
        categoryName = StoreCategoryMatcher.matchFirst(
            listOfNotNull(receipt.storeName) + receipt.headerLines,
        ),
    )

    /** Fills the fields the user has not touched with the detected values. */
    private fun withSuggestions(state: ReceiptReviewUiState): ReceiptReviewUiState {
        if (state.isSaving) return state
        val detection = state.detection
        var draft = state.draft
        val amount = detection.totalAmount
        if (amount != null && Field.AMOUNT !in editedFields) {
            draft = draft.copy(amountText = amount.toString())
        }
        val storeName = detection.storeName
        if (storeName != null && Field.NOTE !in editedFields) {
            draft = draft.copy(note = storeName)
        }
        val date = detection.date
        if (date != null && Field.DATE !in editedFields) {
            draft = draft.copy(timestampEpochMillis = onDate(draft.timestampEpochMillis, date))
        }
        if (Field.TYPE !in editedFields && Field.CATEGORY !in editedFields) {
            suggestedCategory(detection.categoryName, state.categories)?.let {
                draft = draft.copy(categoryId = it.id)
            }
        }
        return state.copy(draft = draft)
    }

    private fun suggestedCategory(name: String?, categories: List<Category>): Category? =
        categories.firstOrNull {
            it.type == TransactionType.EXPENSE && it.name.equals(name, ignoreCase = true)
        }

    private fun onDate(timestampEpochMillis: Long, date: LocalDate): Long {
        val time = Instant.ofEpochMilli(timestampEpochMillis).atZone(zone).toLocalTime()
        return date.atTime(time).atZone(zone).toInstant().toEpochMilli()
    }

    private fun save() {
        val state = _uiState.value
        if (state.isSaving || isLeaving) return
        val invalid = TransactionDrafts.validate(state.draft, state.categories)
        if (invalid != null) {
            _uiState.update { it.copy(errorMessage = invalid.message) }
            return
        }
        _uiState.update { it.copy(isSaving = true, errorMessage = null) }
        viewModelScope.launch {
            // Interrupting half way would leave a picture that no transaction refers to.
            withContext(NonCancellable) { persist(state) }
        }
    }

    private fun saveFailed(message: String) {
        _uiState.update { it.copy(isSaving = false, errorMessage = message) }
    }

    private suspend fun persist(state: ReceiptReviewUiState) {
        val receiptPath = try {
            imageStore.saveAsReceipt(File(imagePath))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return saveFailed(IMAGE_SAVE_FAILED_MESSAGE)
        }
        try {
            val transaction = requireNotNull(
                TransactionDrafts.toTransaction(state.draft, state.categories, receiptPath),
            )
            transactionRepository.addTransaction(transaction)
        } catch (e: Exception) {
            deleteQuietly(receiptPath)
            if (e is CancellationException) throw e
            return saveFailed(SAVE_FAILED_MESSAGE)
        }
        deleteQuietly(imagePath)
        scanJob?.cancel()
        _effects.send(ReceiptReviewEffect.Saved(receiptPath))
    }

    private fun leave() {
        if (_uiState.value.isSaving || isLeaving) return
        isLeaving = true
        scanJob?.cancel()
        viewModelScope.launch {
            withContext(NonCancellable) { deleteQuietly(imagePath) }
            _effects.send(ReceiptReviewEffect.Close)
        }
    }

    /** A file that cannot be removed must not block saving or leaving. */
    private suspend fun deleteQuietly(path: String) {
        try {
            imageStore.delete(path)
        } catch (e: IOException) {
            // Temporary files live in the cache directory, which the system reclaims.
        } catch (e: SecurityException) {
            // Same as above.
        }
    }

    companion object {
        const val MODEL_UNAVAILABLE_MESSAGE =
            "Bộ nhận dạng chữ đang được Google Play tải về. Hãy kiểm tra mạng rồi thử lại, " +
                "hoặc nhập tay."
        const val SCAN_FAILED_MESSAGE =
            "Không đọc được chữ trên ảnh. Hãy thử lại hoặc nhập tay."
        const val IMAGE_SAVE_FAILED_MESSAGE = "Không lưu được ảnh hóa đơn. Hãy thử lại."
        const val SAVE_FAILED_MESSAGE = "Không lưu được giao dịch. Hãy thử lại."
    }
}
