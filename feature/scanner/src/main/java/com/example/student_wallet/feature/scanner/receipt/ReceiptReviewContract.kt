package com.example.student_wallet.feature.scanner.receipt

import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.feature.scanner.common.form.TransactionDraft
import java.time.LocalDate

data class ReceiptReviewUiState(
    val imagePath: String,
    val draft: TransactionDraft,
    val categories: List<Category> = emptyList(),
    val scanStatus: ReceiptScanStatus = ReceiptScanStatus.Scanning,
    val detection: ReceiptDetection = ReceiptDetection(),
    val hasEdits: Boolean = false,
    val isSaving: Boolean = false,
    val errorMessage: String? = null,
)

sealed interface ReceiptScanStatus {
    data object Scanning : ReceiptScanStatus
    data object Completed : ReceiptScanStatus
    data class Failed(val message: String) : ReceiptScanStatus
}

/** What was read from the picture, independent of what the user typed. */
data class ReceiptDetection(
    val storeName: String? = null,
    val date: LocalDate? = null,
    val totalAmount: Long? = null,
    val categoryName: String? = null,
    val totalRegion: ReceiptRegion? = null,
    val estimated: Boolean = false,
) {
    val isEmpty: Boolean
        get() = storeName == null && date == null && totalAmount == null && categoryName == null
}

sealed interface ReceiptReviewIntent {
    data class ChangeDraft(val draft: TransactionDraft) : ReceiptReviewIntent
    data object RetryScan : ReceiptReviewIntent
    data object Save : ReceiptReviewIntent

    /** Leaves without saving and discards the temporary picture. */
    data object Leave : ReceiptReviewIntent
}

sealed interface ReceiptReviewEffect {
    data class Saved(val path: String) : ReceiptReviewEffect
    data object Close : ReceiptReviewEffect
}
