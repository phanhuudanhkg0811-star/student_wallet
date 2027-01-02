package com.example.student_wallet.core.data.local.dao

import androidx.room.Dao
import com.example.student_wallet.core.data.local.entity.StatementBatch
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.student_wallet.core.data.local.entity.TransactionEntity
import com.example.student_wallet.core.domain.repository.CategoryTotal
import kotlinx.coroutines.flow.Flow

@Dao
interface StatementBatchDao {
    @Insert suspend fun createBatch(batch: StatementBatch): Long

    @Query("UPDATE transactions SET importId = :batch WHERE id IN (:ids) AND importId IS NULL AND isWalletFee = 0")
    suspend fun tagBatch(batch: Long, ids: List<Long>): Int

    @Query("SELECT * FROM statement_batches WHERE walletId = :walletId ORDER BY id DESC")
    fun batches(walletId: Long): Flow<List<StatementBatch>>

    @Query("SELECT * FROM statement_batches WHERE id = :id AND undone = 0")
    suspend fun activeBatch(id: Long): StatementBatch?

    @Query("DELETE FROM transactions WHERE importId = :id AND isDeleted = 0 AND isWalletFee = 0 AND receiptImagePath IS NULL")
    suspend fun removeBatchRows(id: Long): Int

    @Query("UPDATE statement_batches SET undone = 1 WHERE id = :id AND undone = 0")
    suspend fun markUndone(id: Long): Int

    // Roll back the whole operation when any original row changed or disappeared.
    @androidx.room.Transaction
    suspend fun undoBatch(expected: StatementBatch) {
        require(activeBatch(expected.id) == expected && expected.size > 0)
        check(removeBatchRows(expected.id) == expected.size)
        check(markUndone(expected.id) == 1)
    }

}

@Dao
interface TransactionDao {
    // A linked entry now belongs to a schedule. An import undo must not remove it.
    @Query("""UPDATE transactions SET scheduleId = :scheduleId, importId = NULL
        WHERE id = :id AND isDeleted = 0 AND isWalletFee = 0 AND scheduleId IS NULL""")
    suspend fun linkSchedule(id: Long, scheduleId: String): Int

    @Query("SELECT * FROM transactions WHERE isDeleted = 0 ORDER BY timestampEpochMillis DESC")
    fun observeAll(): Flow<List<TransactionEntity>>

    // Include soft-deleted rows so callers can distinguish a pending undo from a missing entry.
    @Query("SELECT * FROM transactions WHERE id = :id")
    suspend fun findById(id: Long): TransactionEntity?

    @Query("SELECT * FROM transactions WHERE id = :id")
    fun observeById(id: Long): Flow<TransactionEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: TransactionEntity): Long

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAll(rows: List<TransactionEntity>): List<Long>

    @Query("""
        SELECT type, categoryName, SUM(amount) AS amount, COUNT(*) AS count
        FROM transactions WHERE isDeleted = 0 AND timestampEpochMillis >= :start
        AND timestampEpochMillis < :endExclusive GROUP BY type, categoryName
    """)
    suspend fun categoryTotals(start: Long, endExclusive: Long): List<CategoryTotal>

    @Query("""
        SELECT * FROM transactions WHERE isDeleted = 0 AND timestampEpochMillis >= :start
        AND timestampEpochMillis < :endExclusive ORDER BY timestampEpochMillis DESC
    """)
    suspend fun between(start: Long, endExclusive: Long): List<TransactionEntity>

    @Query("SELECT * FROM transactions WHERE isDeleted = 0 AND id IN (:ids)")
    suspend fun findActiveByIds(ids: List<Long>): List<TransactionEntity>

    @Query("SELECT * FROM transactions WHERE isDeleted = 0 ORDER BY timestampEpochMillis DESC, id DESC LIMIT :limit")
    suspend fun recentActive(limit: Int): List<TransactionEntity>

    @Query("""
        SELECT * FROM transactions
        WHERE isDeleted = 0
          AND type = :type
          AND amount = :amount
          AND timestampEpochMillis BETWEEN :fromMillis AND :toMillis
        ORDER BY timestampEpochMillis DESC
        LIMIT 1
    """)
    suspend fun findSimilarActive(
        type: String,
        amount: Long,
        fromMillis: Long,
        toMillis: Long,
    ): TransactionEntity?

    @Query("""
        SELECT * FROM transactions
        WHERE isDeleted = 0
          AND type = :type
          AND LOWER(TRIM(note)) = LOWER(TRIM(:note))
        ORDER BY timestampEpochMillis DESC
        LIMIT 1
    """)
    suspend fun findLatestActiveByNote(
        type: String,
        note: String,
    ): TransactionEntity?

    @Query("""
        SELECT COALESCE(SUM(CASE WHEN type = 'INCOME' THEN amount ELSE -amount END), 0)
          + (SELECT COALESCE(SUM(opening),0) FROM wallets)
          + (SELECT COALESCE(SUM(amount),0) FROM wallet_movements
             WHERE target IS NULL AND reversedAt IS NULL AND timestamp < :endExclusive)
        FROM transactions WHERE isDeleted = 0 AND timestampEpochMillis < :endExclusive
    """)
    suspend fun balanceBefore(endExclusive: Long): Long

    @Query("""
        UPDATE transactions SET importId = NULL, amount = :amount, type = :type,
            categoryId = :categoryId, categoryName = :categoryName, categoryEmoji = :categoryEmoji,
            note = :note, paymentMethod = :paymentMethod, timestampEpochMillis = :timestamp,
            walletId = CASE WHEN :walletId = 0 THEN walletId ELSE :walletId END
        WHERE id = :id AND isDeleted = 0 AND isWalletFee = 0
          AND (:walletId = 0 OR walletId = :walletId OR EXISTS(SELECT 1 FROM wallets WHERE id = :walletId AND archived = 0))
    """)
    suspend fun updateActive(
        id: Long, amount: Long, type: String, categoryId: Long, categoryName: String,
        categoryEmoji: String, note: String, paymentMethod: String, timestamp: Long, walletId: Long,
    ): Int

    @Query("SELECT id FROM transactions WHERE receiptImagePath = :path")
    suspend fun receiptIds(path: String): List<Long>

    @Query("UPDATE transactions SET receiptImagePath = NULL WHERE receiptImagePath = :path")
    suspend fun clearReceipt(path: String)

    @androidx.room.Transaction
    suspend fun detachReceipt(path: String): List<Long> {
        val ids = receiptIds(path)
        if (ids.isNotEmpty()) clearReceipt(path)
        return ids
    }

    @Query("UPDATE transactions SET receiptImagePath = :path WHERE id IN (:ids) AND receiptImagePath IS NULL")
    suspend fun restoreReceipt(path: String, ids: List<Long>)

    @Query("UPDATE transactions SET isDeleted = 1 WHERE id = :id AND isDeleted = 0 AND isWalletFee = 0")
    suspend fun softDelete(id: Long): Int

    @Query("UPDATE transactions SET isDeleted = 0 WHERE id = :id AND isDeleted = 1")
    suspend fun restore(id: Long): Int

    @Query("DELETE FROM transactions WHERE id = :id AND isDeleted = 1")
    suspend fun deleteIfDeleted(id: Long): Int
}
