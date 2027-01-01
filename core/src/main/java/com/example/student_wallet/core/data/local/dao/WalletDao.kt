package com.example.student_wallet.core.data.local.dao

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.example.student_wallet.core.data.local.entity.WalletEntity
import com.example.student_wallet.core.data.local.entity.WalletMovementEntity
import com.example.student_wallet.core.domain.model.WalletBalance
import kotlinx.coroutines.flow.Flow

data class WalletRow(
    @Embedded val wallet: WalletEntity,
    val income: Long,
    val expense: Long,
    val movement: Long,
) {
    fun domain() = WalletBalance(wallet.domain(), income, expense, movement)
}

const val WALLET_OFFSET = """(SELECT COALESCE(SUM(opening),0) FROM wallets)
    + (SELECT COALESCE(SUM(amount),0) FROM wallet_movements WHERE target IS NULL AND reversedAt IS NULL)"""

@Dao
interface WalletDao {
    @Query("SELECT * FROM wallets ORDER BY position, id")
    fun observeWallets(): Flow<List<WalletEntity>>

    @Query("SELECT * FROM wallets ORDER BY position, id")
    suspend fun wallets(): List<WalletEntity>

    @Query("SELECT id FROM wallets WHERE isDefault = 1 AND archived = 0 LIMIT 1")
    suspend fun defaultId(): Long?

    @Query("SELECT " + WALLET_OFFSET)
    fun observeOffset(): Flow<Long>

    @Insert suspend fun create(wallet: WalletEntity): Long
    @Update suspend fun update(wallet: WalletEntity)
    @Insert suspend fun record(event: WalletMovementEntity): Long

    @Query("SELECT * FROM wallet_movements ORDER BY timestamp DESC, id DESC")
    fun history(): Flow<List<WalletMovementEntity>>

    @Query("SELECT * FROM wallet_movements WHERE id = :id")
    suspend fun event(id: Long): WalletMovementEntity?

    @Query("UPDATE wallet_movements SET reversedAt = :now WHERE id = :id AND reversedAt IS NULL")
    suspend fun reverse(id: Long, now: Long): Int

    @Query("DELETE FROM transactions WHERE id = :id AND isWalletFee = 1")
    suspend fun removeFee(id: Long): Int

    @Query("""
        SELECT w.*, COALESCE(t.income,0) AS income, COALESCE(t.expense,0) AS expense,
            COALESCE(m.delta,0) AS movement FROM wallets w
        LEFT JOIN (
            SELECT walletId,
                SUM(CASE WHEN type = 'INCOME' THEN amount ELSE 0 END) AS income,
                SUM(CASE WHEN type = 'EXPENSE' THEN amount ELSE 0 END) AS expense
            FROM transactions WHERE isDeleted = 0 AND timestampEpochMillis <= :now GROUP BY walletId
        ) t ON w.id = t.walletId
        LEFT JOIN (
            SELECT walletId, SUM(changeAmount) AS delta FROM (
                SELECT source AS walletId, CASE WHEN target IS NULL THEN amount ELSE -amount END AS changeAmount
                    FROM wallet_movements WHERE reversedAt IS NULL
                UNION ALL
                SELECT target AS walletId, amount AS changeAmount FROM wallet_movements
                    WHERE target IS NOT NULL AND reversedAt IS NULL
            ) GROUP BY walletId
        ) m ON w.id = m.walletId
        ORDER BY w.position, w.id
    """)
    suspend fun balances(now: Long): List<WalletRow>
}
