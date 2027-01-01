package com.example.student_wallet.core.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import com.example.student_wallet.core.data.local.entity.*
import kotlinx.coroutines.flow.Flow

@Dao
interface BudgetDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun claimBankImport(entry: BankImportEntity): Long

    @Query("SELECT fingerprint FROM bank_imports")
    suspend fun bankImportsAll(): List<String>

    @Query("SELECT fingerprint FROM bank_imports WHERE fingerprint >= :prefix")
    suspend fun bankImportsFrom(prefix: String): List<String>

    @Query("SELECT fingerprint FROM bank_imports WHERE fingerprint >= :prefix AND fingerprint < :upperBound")
    suspend fun bankImportsInRange(prefix: String, upperBound: String): List<String>

    suspend fun bankImportsStartingWith(prefix: String): List<String> {
        if (prefix.isEmpty()) return bankImportsAll()
        val upperBound = nextPrefixUpperBound(prefix)
        return if (upperBound != null) {
            bankImportsInRange(prefix, upperBound)
        } else {
            bankImportsFrom(prefix).filter { it.startsWith(prefix) }
        }
    }

    @Query("SELECT * FROM budget_plans ORDER BY start DESC, end DESC")
    fun observePlans(): Flow<List<BudgetPlanEntity>>
    @Query("SELECT * FROM budgets ORDER BY categoryId")
    fun observeLimits(): Flow<List<BudgetEntity>>
    @Query("SELECT * FROM budget_reallocations ORDER BY id")
    fun observeMoves(): Flow<List<BudgetReallocationEntity>>
    @Query("SELECT * FROM budget_plans WHERE periodKey = :key")
    suspend fun plan(key: String): BudgetPlanEntity?
    @Query("SELECT * FROM budgets WHERE periodKey = :key")
    suspend fun limits(key: String): List<BudgetEntity>
    @Upsert suspend fun save(plan: BudgetPlanEntity)
    @Upsert suspend fun save(limit: BudgetEntity)
    @Query("DELETE FROM budgets WHERE periodKey = :key AND categoryId = :categoryId")
    suspend fun removeLimit(key: String, categoryId: Long): Int
    @Insert suspend fun insert(entry: BudgetReallocationEntity)
    @Query("UPDATE budgets SET alerts = NOT alerts WHERE periodKey = :key AND categoryId = :categoryId")
    suspend fun toggleAlerts(key: String, categoryId: Long)
    @Query("UPDATE budgets SET lastNotifiedTier = :tier WHERE periodKey = :key AND categoryId = :categoryId AND lastNotifiedTier < :tier")
    suspend fun markNotified(key: String, categoryId: Long, tier: Int)
    @Query("SELECT COALESCE(SUM(amount), 0) FROM transactions WHERE isDeleted = 0 AND type = 'EXPENSE' AND categoryId = :categoryId AND timestampEpochMillis >= :start AND timestampEpochMillis < :end")
    suspend fun spent(categoryId: Long, start: Long, end: Long): Long

    @Query("SELECT * FROM saving_goals ORDER BY id")
    fun observeGoals(): Flow<List<SavingGoalEntity>>
    @Query("SELECT COALESCE(SUM(saved), 0) FROM saving_goals")
    fun observeTotalSaved(): Flow<Long>
    @Query("SELECT COALESCE(SUM(saved), 0) FROM saving_goals")
    suspend fun totalSaved(): Long
    @Query("SELECT * FROM saving_goals WHERE id = :id")
    suspend fun goal(id: Long): SavingGoalEntity?
    @Query("SELECT " + WALLET_OFFSET + " + COALESCE(SUM(CASE type WHEN 'INCOME' THEN amount WHEN 'EXPENSE' THEN -amount ELSE 0 END), 0) FROM transactions WHERE isDeleted = 0 AND timestampEpochMillis <= :now")
    suspend fun walletBalance(now: Long): Long
    @Upsert suspend fun save(goal: SavingGoalEntity)
    @Insert suspend fun insert(entry: SavingContributionEntity)
}

internal fun nextPrefixUpperBound(prefix: String): String? {
    for (i in prefix.lastIndex downTo 0) {
        val ch = prefix[i]
        if (ch < Char.MAX_VALUE) {
            return prefix.substring(0, i) + (ch + 1)
        }
    }
    return null
}
