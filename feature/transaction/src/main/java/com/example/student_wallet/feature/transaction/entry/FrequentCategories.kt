package com.example.student_wallet.feature.transaction.entry

import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType

internal fun frequentCategories(
    rows: List<Transaction>, categories: List<Category>, type: TransactionType, wallet: Long, now: Long,
): List<Category> {
    val options = categories.filter { it.type == type }.associateBy { it.id }
    // Room emits the newest rows first. Stable sorting breaks ties by recent use.
    return rows.asSequence()
        .filter { !it.isDeleted && !it.isWalletFee && it.timestampEpochMillis <= now &&
            it.type == type && it.walletId == wallet && it.categoryId in options }
        .take(500)
        .groupingBy { it.categoryId }.eachCount()
        .filterValues { it >= 2 }.entries.sortedByDescending { it.value }
        .take(4).map { options.getValue(it.key) }
}
