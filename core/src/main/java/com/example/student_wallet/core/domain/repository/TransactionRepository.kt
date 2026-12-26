package com.example.student_wallet.core.domain.repository

import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.Transaction
import kotlinx.coroutines.flow.Flow

interface TransactionRepository {
    fun observeTransactions(): Flow<List<Transaction>>
    fun observeCategories(): Flow<List<Category>>
    suspend fun addTransaction(transaction: Transaction): Long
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
