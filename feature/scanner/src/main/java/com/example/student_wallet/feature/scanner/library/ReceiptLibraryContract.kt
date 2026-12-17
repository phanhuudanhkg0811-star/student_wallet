package com.example.student_wallet.feature.scanner.library

import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.payment.VietnameseText

/** Only information needed to identify a linked receipt, never bank details. */
data class RepaymentReceipt(
    val name: String,
    val note: String,
    val amount: Long,
    val paidAt: Long?,
)

/** A saved picture together with the transactions that point at it, newest first. */
data class ReceiptItem(
    val path: String,
    val sizeBytes: Long,
    val lastModifiedMillis: Long,
    val transactions: List<Transaction> = emptyList(),
    val repayments: List<RepaymentReceipt> = emptyList(),
) {
    internal fun month(): YearMonth =
        YearMonth.from(Instant.ofEpochMilli(displayDate).atZone(ZoneId.systemDefault()))

    val debtRequestCount: Int get() = repayments.size
    val displayDate: Long
        get() = transactions.firstOrNull()?.timestampEpochMillis
            ?: repayments.singleOrNull()?.paidAt ?: lastModifiedMillis
    val imageLabel: String
        get() = if (transactions.isEmpty() && repayments.isNotEmpty()) "Biên lai trả nợ" else "Ảnh hóa đơn"

    // An attached image alone is not proof of payment. Never total unrelated requests.
    val direction: TransactionType?
        get() = transactions.firstOrNull()?.type
            ?: repayments.singleOrNull()?.paidAt?.let { TransactionType.INCOME }

    val amountLabel: String
        get() {
            val amount = transactions.firstOrNull()?.amount ?: repayments.singleOrNull()?.amount
                ?: return if (repayments.isEmpty()) "Chưa có số tiền" else "$debtRequestCount khoản"
            return when (val type = direction) {
                null -> MoneyFormatter.format(amount)
                else -> MoneyFormatter.formatSigned(amount, type == TransactionType.INCOME)
            }
        }

    val description: String
        get() {
            val transaction = transactions.firstOrNull()
            return when {
                transaction != null -> transaction.categoryName +
                    if (transactions.size > 1) " (+${transactions.size - 1})" else ""
                repayments.isEmpty() -> "Chưa gắn giao dịch"
                repayments.size == 1 && repayments.first().paidAt == null -> "Chờ nhận tiền"
                else -> "Biên lai trả nợ"
            }
        }

    internal fun matchingText(query: String): String? {
        if (query.isEmpty()) return null
        return sequence {
            transactions.forEach { yield(it.note) }
            repayments.forEach {
                yield(it.name)
                yield(it.note)
            }
            transactions.forEach { yield(it.categoryName) }
        }.firstOrNull { it.searchKey().contains(query) }
    }

    internal fun matches(query: String): Boolean = query.isEmpty() ||
        description.searchKey().contains(query) || matchingText(query) != null
}

internal fun String.searchKey(): String = VietnameseText.removeDiacritics(trim().lowercase())

enum class ReceiptFilter(val label: String) {
    ALL("Tất cả"),
    PURCHASES("Hóa đơn"),
    REPAYMENTS("Biên lai");

    fun includes(item: ReceiptItem): Boolean = when (this) {
        ALL -> true
        PURCHASES -> item.transactions.isNotEmpty() || item.debtRequestCount == 0
        REPAYMENTS -> item.debtRequestCount > 0
    }
}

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
    val filter: ReceiptFilter = ReceiptFilter.ALL,
    val query: String = "",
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
    data class Search(val query: String) : ReceiptLibraryIntent
    data class Filter(val filter: ReceiptFilter) : ReceiptLibraryIntent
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
