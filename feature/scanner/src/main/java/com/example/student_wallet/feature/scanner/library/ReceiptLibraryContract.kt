package com.example.student_wallet.feature.scanner.library

import com.example.student_wallet.core.domain.model.Transaction

/** A saved picture together with the transactions that point at it, newest first. */
data class ReceiptItem(
    val path: String,
    val sizeBytes: Long,
    val lastModifiedMillis: Long,
    val transactions: List<Transaction> = emptyList(),
    /** Repayment requests that use this picture as their transfer receipt. */
    val debtRequestCount: Int = 0,
)

/** What the delete dialog tells the user before anything is removed. */
data class DeleteConfirmation(
    val receiptCount: Int,
    val freedBytes: Long,
    val linkedTransactionCount: Int,
    val linkedDebtRequestCount: Int = 0,
)

data class ReceiptLibraryUiState(
    val isLoading: Boolean = true,
    val loadFailed: Boolean = false,
    val receipts: List<ReceiptItem> = emptyList(),
    val viewerPath: String? = null,
    val selectedPaths: Set<String> = emptySet(),
    val deleteConfirmation: DeleteConfirmation? = null,
    val isDeleting: Boolean = false,
) {
    val totalSizeBytes: Long get() = receipts.sumOf { it.sizeBytes }
    val isSelecting: Boolean get() = selectedPaths.isNotEmpty()
    val selectedSizeBytes: Long
        get() = receipts.filter { it.path in selectedPaths }.sumOf { it.sizeBytes }
    val viewerIndex: Int get() = receipts.indexOfFirst { it.path == viewerPath }
    val viewerItem: ReceiptItem? get() = receipts.getOrNull(viewerIndex)
}

sealed interface ReceiptLibraryIntent {
    data object Refresh : ReceiptLibraryIntent

    data class OpenReceipt(val path: String) : ReceiptLibraryIntent
    data object ShowPrevious : ReceiptLibraryIntent
    data object ShowNext : ReceiptLibraryIntent
    data object CloseViewer : ReceiptLibraryIntent

    data class ToggleSelection(val path: String) : ReceiptLibraryIntent
    data object SelectAll : ReceiptLibraryIntent
    data object ClearSelection : ReceiptLibraryIntent

    data class RequestDelete(val path: String) : ReceiptLibraryIntent
    data object RequestDeleteSelected : ReceiptLibraryIntent
    data object ConfirmDelete : ReceiptLibraryIntent
    data object DismissDelete : ReceiptLibraryIntent
}

sealed interface ReceiptLibraryEffect {
    data class ShowMessage(val message: String) : ReceiptLibraryEffect
}
