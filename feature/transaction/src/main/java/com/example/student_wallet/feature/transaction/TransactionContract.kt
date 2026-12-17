package com.example.student_wallet.feature.transaction

import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.feature.transaction.entry.AmountError
import com.example.student_wallet.feature.transaction.entry.TransactionDraft
import com.example.student_wallet.feature.transaction.search.LedgerSearch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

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

class LedgerSummary(rows: List<Transaction>, val zone: ZoneId = ZoneId.systemDefault()) {
    val groups: Map<LocalDate, List<Transaction>>
    val totals: Pair<Long, Long>

    init {
        var income = 0L
        var expense = 0L
        groups = rows.groupBy {
            if (it.type == TransactionType.INCOME) income += it.amount else expense += it.amount
            Instant.ofEpochMilli(it.timestampEpochMillis).atZone(zone).toLocalDate()
        }
        totals = income to expense
    }
}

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
    val summary: LedgerSummary? = null,
)
