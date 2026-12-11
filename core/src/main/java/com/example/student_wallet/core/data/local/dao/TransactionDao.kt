package com.example.student_wallet.core.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.student_wallet.core.data.local.entity.TransactionEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface TransactionDao {
    @Query("SELECT * FROM transactions WHERE isDeleted = 0 ORDER BY timestampEpochMillis DESC")
    fun observeAll(): Flow<List<TransactionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: TransactionEntity): Long

    @Query("""
        UPDATE transactions SET amount = :amount, type = :type,
            categoryId = :categoryId, categoryName = :categoryName, categoryEmoji = :categoryEmoji,
            note = :note, paymentMethod = :paymentMethod, timestampEpochMillis = :timestamp
        WHERE id = :id AND isDeleted = 0
    """)
    suspend fun updateActive(
        id: Long, amount: Long, type: String, categoryId: Long, categoryName: String,
        categoryEmoji: String, note: String, paymentMethod: String, timestamp: Long,
    ): Int

    @Query("UPDATE transactions SET isDeleted = 1 WHERE id = :id AND isDeleted = 0")
    suspend fun softDelete(id: Long): Int

    @Query("UPDATE transactions SET isDeleted = 0 WHERE id = :id AND isDeleted = 1")
    suspend fun restore(id: Long): Int

    @Query("DELETE FROM transactions WHERE id = :id AND isDeleted = 1")
    suspend fun deleteIfDeleted(id: Long): Int
}
