package com.example.student_wallet.core.data.repository

import com.example.student_wallet.core.data.local.dao.CategoryDao
import com.example.student_wallet.core.data.local.dao.TransactionDao
import com.example.student_wallet.core.data.local.entity.toDomain
import com.example.student_wallet.core.data.local.entity.toEntity
import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.repository.ReceiptLinks
import com.example.student_wallet.core.domain.repository.TransactionRepository
import com.example.student_wallet.core.domain.repository.TransactionEditor
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class OfflineTransactionRepository(
    private val transactionDao: TransactionDao,
    private val categoryDao: CategoryDao,
) : TransactionRepository, TransactionEditor, ReceiptLinks {

    override suspend fun linkedIds(path: String) = transactionDao.receiptIds(path)

    override suspend fun detach(path: String) = transactionDao.detachReceipt(path)

    override suspend fun restoreLinks(path: String, ids: List<Long>) {
        ids.chunked(900).forEach { transactionDao.restoreReceipt(path, it) }
    }

    override fun observeTransactions(): Flow<List<Transaction>> =
        transactionDao.observeAll().map { entities ->
            entities.map { it.toDomain() }
        }

    override fun observeCategories(): Flow<List<Category>> =
        categoryDao.observeAll().map { entities ->
            entities.map { it.toDomain() }
        }

    override suspend fun addTransaction(transaction: Transaction): Long =
        transactionDao.insert(transaction.toEntity())

    override suspend fun update(transaction: Transaction): Boolean {
        require(transaction.id > 0 && transaction.amount > 0 && !transaction.isDeleted)
        return transactionDao.updateActive(
            id = transaction.id,
            amount = transaction.amount,
            type = transaction.type.name,
            categoryId = transaction.categoryId,
            categoryName = transaction.categoryName,
            categoryEmoji = transaction.categoryEmoji,
            note = transaction.note,
            paymentMethod = transaction.paymentMethod.name,
            timestamp = transaction.timestampEpochMillis,
        ) == 1
    }

    override suspend fun softDelete(id: Long): Boolean = transactionDao.softDelete(id) == 1
    override suspend fun restore(id: Long): Boolean = transactionDao.restore(id) == 1
    override suspend fun deletePermanently(id: Long): Boolean = transactionDao.deleteIfDeleted(id) == 1
}
