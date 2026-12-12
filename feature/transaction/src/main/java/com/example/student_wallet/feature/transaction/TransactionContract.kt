package com.example.student_wallet.feature.transaction

import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.feature.transaction.entry.AmountError
import com.example.student_wallet.feature.transaction.entry.TransactionDraft
import com.example.student_wallet.feature.transaction.search.LedgerSearch

enum class TransactionFilter { ALL, EXPENSE, INCOME }

sealed interface TransactionMessage {
    data class Amount(val reason: AmountError) : TransactionMessage
    data object CategoryRequired : TransactionMessage
    data object Created : TransactionMessage
    data object Updated : TransactionMessage
    data object StorageFailure : TransactionMessage
    data object RowMissing : TransactionMessage
}

data class PendingDeletion(val transaction: Transaction, val expiresAt: Long)

data class TransactionUiState(
    val isLoading: Boolean = true,
    val loadFailed: Boolean = false,
    val transactions: List<Transaction> = emptyList(),
    val categories: List<Category> = emptyList(),
    val currency: CurrencyOption = CurrencyOption.VND,
    val visibleTransactions: List<Transaction> = transactions,
    val appliedSearch: LedgerSearch = LedgerSearch(),
    val highlights: List<String> = emptyList(),
    val searchFailed: Boolean = false,
    val draft: TransactionDraft? = null,
    val selected: Transaction? = null,
    val formError: TransactionMessage? = null,
    val isMutating: Boolean = false,
    val pendingDeletions: List<PendingDeletion> = emptyList(),
)
