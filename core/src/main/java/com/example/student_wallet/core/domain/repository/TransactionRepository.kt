package com.example.student_wallet.core.domain.repository

import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

interface TransactionRepository {
    /** Opening balances and signed reconciliations, excluded from income and expenses. */
    fun observeBalanceOffset(): Flow<Long> = kotlinx.coroutines.flow.flowOf(0L)
    fun observeTransactions(): Flow<List<Transaction>>
    fun observeCategories(): Flow<List<Category>>
    suspend fun addTransaction(transaction: Transaction): Long

    suspend fun findSimilarActive(
        type: TransactionType,
        amount: Long,
        fromMillis: Long,
        toMillis: Long,
    ): Transaction? = observeTransactions().first().firstOrNull {
        !it.isDeleted &&
            it.type == type &&
            it.amount == amount &&
            it.timestampEpochMillis in fromMillis..toMillis
    }

    suspend fun findLatestActiveByNote(
        type: TransactionType,
        note: String,
    ): Transaction? {
        val trimmed = note.trim()
        if (trimmed.isEmpty()) return null
        return observeTransactions().first()
            .filter { !it.isDeleted && it.type == type && it.note.trim().equals(trimmed, ignoreCase = true) }
            .maxByOrNull { it.timestampEpochMillis }
    }
}

data class CategoryTotal(val type: String, val categoryName: String, val amount: Long, val count: Int)

interface LedgerOperations {
    suspend fun addTransactions(rows: List<Transaction>): List<Long>
    suspend fun categoryTotals(start: Long, endExclusive: Long): List<CategoryTotal>
    suspend fun between(start: Long, endExclusive: Long): List<Transaction>
    suspend fun balanceBefore(endExclusive: Long): Long
    suspend fun findActiveByIds(ids: List<Long>): List<Transaction>? = null
    suspend fun recentActive(limit: Int): List<Transaction>? = null
}
