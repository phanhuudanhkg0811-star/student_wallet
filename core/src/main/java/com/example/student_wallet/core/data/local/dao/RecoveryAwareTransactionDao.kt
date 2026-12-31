package com.example.student_wallet.core.data.local.dao

import androidx.room.withTransaction
import com.example.student_wallet.core.data.local.AppDatabase
import com.example.student_wallet.core.data.local.RecoveryLedgerGate
import com.example.student_wallet.core.data.local.entity.TransactionEntity

/** Every ledger mutation must take the same Room writer transaction as the recovery boundary. */
internal class RecoveryAwareTransactionDao(
    private val database: AppDatabase,
    private val delegate: TransactionDao,
    private val gate: RecoveryLedgerGate,
) : TransactionDao by delegate {
    private suspend fun <T> write(block: suspend () -> T): T = database.withTransaction {
        gate.requireWritesAllowed()
        block()
    }

    override suspend fun insert(entity: TransactionEntity): Long = write { delegate.insert(entity) }

    override suspend fun insertAll(rows: List<TransactionEntity>): List<Long> = write { delegate.insertAll(rows) }

    override suspend fun updateActive(
        id: Long,
        amount: Long,
        type: String,
        categoryId: Long,
        categoryName: String,
        categoryEmoji: String,
        note: String,
        paymentMethod: String,
        timestamp: Long,
    ): Int = write {
        delegate.updateActive(id, amount, type, categoryId, categoryName, categoryEmoji, note, paymentMethod, timestamp)
    }

    override suspend fun clearReceipt(path: String) = write { delegate.clearReceipt(path) }

    override suspend fun detachReceipt(path: String): List<Long> = write { delegate.detachReceipt(path) }

    override suspend fun restoreReceipt(path: String, ids: List<Long>) = write { delegate.restoreReceipt(path, ids) }

    override suspend fun softDelete(id: Long): Int = write { delegate.softDelete(id) }

    override suspend fun restore(id: Long): Int = write { delegate.restore(id) }

    override suspend fun deleteIfDeleted(id: Long): Int = write { delegate.deleteIfDeleted(id) }
}
