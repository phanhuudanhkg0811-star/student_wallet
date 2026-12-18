package com.example.student_wallet.core.domain.repository

import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.flow.Flow

data class BudgetPlan(val start: LocalDate, val end: LocalDate, val income: Long) {
    val key: String get() = "$start/$end"
}

data class BudgetLimit(
    val periodKey: String, val categoryId: Long, val name: String, val amount: Long,
    val alerts: Boolean = true, val lastNotifiedTier: Int = 0,
)

data class BudgetMove(val periodKey: String, val from: Long, val to: Long, val amount: Long, val at: Long)

data class WalletSavingGoal(val id: Long, val name: String, val target: Long, val saved: Long, val daily: Long)

interface BudgetRepository {
    fun observePlans(): Flow<List<BudgetPlan>>
    fun observeBudgets(): Flow<List<BudgetLimit>>
    fun observeMoves(): Flow<List<BudgetMove>>
    fun observeMonthlyTotalLimit(yearMonth: YearMonth): Flow<Long?>
    suspend fun savePlan(plan: BudgetPlan)
    suspend fun setLimit(limit: BudgetLimit)
    suspend fun removeLimit(periodKey: String, categoryId: Long): BudgetLimit?
    suspend fun toggleAlerts(periodKey: String, categoryId: Long)
    suspend fun transfer(periodKey: String, from: Long, to: Long, amount: Long)
    suspend fun markNotified(periodKey: String, categoryId: Long, tier: Int)
}

interface SavingGoalRepository {
    fun observeGoals(): Flow<List<WalletSavingGoal>>
    fun observeTotalSavedAmount(): Flow<Long>
    suspend fun createGoal(name: String, target: Long, daily: Long)
    suspend fun updateGoal(id: Long, name: String, target: Long, daily: Long)
    /** Positive amount deposits, negative amount withdraws. */
    suspend fun contribute(id: Long, amount: Long, note: String = "")
}

fun interface NewBudgetWriter {
    suspend fun create(plan: BudgetPlan, limits: List<BudgetLimit>)
}
