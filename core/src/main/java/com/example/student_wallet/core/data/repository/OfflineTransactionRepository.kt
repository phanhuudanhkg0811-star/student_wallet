package com.example.student_wallet.core.data.repository

import android.database.SQLException
import androidx.room.withTransaction
import com.example.student_wallet.core.data.local.AppDatabase
import com.example.student_wallet.core.data.local.entity.TransactionEntity
import com.example.student_wallet.core.data.local.dao.CategoryDao
import com.example.student_wallet.core.data.local.dao.TransactionDao
import com.example.student_wallet.core.data.local.entity.CategoryEntity
import com.example.student_wallet.core.data.local.entity.toDomain
import com.example.student_wallet.core.data.local.entity.toEntity
import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.repository.CategoryRepository
import com.example.student_wallet.core.domain.repository.ReceiptLinks
import com.example.student_wallet.core.domain.repository.TransactionRepository
import com.example.student_wallet.core.domain.repository.TransactionEditor
import com.example.student_wallet.core.domain.repository.LedgerOperations
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class OfflineTransactionRepository(
    private val transactionDao: TransactionDao,
    private val categoryDao: CategoryDao,
    private val database: AppDatabase? = null,
) : TransactionRepository, CategoryRepository, TransactionEditor, ReceiptLinks, LedgerOperations {

    override fun observeBalanceOffset() = database?.walletDao()?.observeOffset() ?: super.observeBalanceOffset()

    private suspend fun <T> write(rows: List<Transaction>, insert: suspend (List<TransactionEntity>) -> T): T {
        require(rows.none { it.isWalletFee })
        val db = database ?: return insert(rows.map { it.toEntity() })
        return db.withTransaction {
            val wallets = db.walletDao().wallets().filterNot { it.archived }
            val default = wallets.single { it.isDefault }.id
            val active = wallets.map { it.id }.toSet()
            insert(rows.map {
                val id = if (it.walletId == 0L) default else it.walletId
                require(id in active)
                it.toEntity().copy(walletId = id)
            })
        }
    }

    override suspend fun addTransactions(rows: List<Transaction>): List<Long> {
        require(rows.isNotEmpty() && rows.all { it.id == 0L && it.categoryId > 0 && it.amount > 0 && !it.isDeleted })
        return write(rows, transactionDao::insertAll)
    }

    override suspend fun categoryTotals(start: Long, endExclusive: Long) =
        transactionDao.categoryTotals(start, endExclusive)

    override suspend fun between(start: Long, endExclusive: Long) =
        transactionDao.between(start, endExclusive).map { it.toDomain() }

    override suspend fun balanceBefore(endExclusive: Long) = transactionDao.balanceBefore(endExclusive)

    override suspend fun findActiveByIds(ids: List<Long>): List<Transaction> {
        if (ids.isEmpty()) return emptyList()
        return ids.distinct().chunked(900).flatMap { chunk ->
            transactionDao.findActiveByIds(chunk).map { it.toDomain() }
        }
    }

    override suspend fun recentActive(limit: Int): List<Transaction> =
        if (limit <= 0) emptyList() else transactionDao.recentActive(limit).map { it.toDomain() }

    override suspend fun findSimilarActive(
        type: TransactionType,
        amount: Long,
        fromMillis: Long,
        toMillis: Long,
    ): Transaction? = transactionDao.findSimilarActive(type.name, amount, fromMillis, toMillis)?.toDomain()

    override suspend fun findLatestActiveByNote(
        type: TransactionType,
        note: String,
    ): Transaction? {
        val trimmed = note.trim()
        if (trimmed.isEmpty()) return null
        return transactionDao.findLatestActiveByNote(type.name, trimmed)?.toDomain()
    }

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

    override suspend fun createCategory(
        name: String,
        emoji: String,
        type: TransactionType,
        colorHex: Long,
    ): Result<Long> {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return Result.failure(IllegalArgumentException("Category name must not be blank"))
        return try {
            Result.success(
                categoryDao.insert(
                    CategoryEntity(
                        name = trimmed,
                        emoji = emoji,
                        type = type.name,
                        colorHex = colorHex,
                    ),
                ),
            )
        } catch (e: SQLException) {
            Result.failure(e)
        }
    }

    override suspend fun updateCategoryColor(categoryId: Long, colorHex: Long): Boolean =
        try {
            categoryDao.updateColor(categoryId, colorHex) == 1
        } catch (_: SQLException) {
            false
        }

    override suspend fun addTransaction(transaction: Transaction): Long =
        write(listOf(transaction)) { transactionDao.insert(it.single()) }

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
            walletId = transaction.walletId,
        ) == 1
    }

    override suspend fun softDelete(id: Long): Boolean = transactionDao.softDelete(id) == 1
    override suspend fun restore(id: Long): Boolean = transactionDao.restore(id) == 1
    override suspend fun deletePermanently(id: Long): Boolean = transactionDao.deleteIfDeleted(id) == 1
}
