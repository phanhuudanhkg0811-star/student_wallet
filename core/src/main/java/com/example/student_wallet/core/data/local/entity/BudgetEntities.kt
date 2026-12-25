package com.example.student_wallet.core.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "budget_plans")
data class BudgetPlanEntity(@PrimaryKey val periodKey: String, val start: String, val end: String, val income: Long)

@Entity(tableName = "budgets", primaryKeys = ["periodKey", "categoryId"])
data class BudgetEntity(
    val periodKey: String, val categoryId: Long, val name: String, val amount: Long,
    val alerts: Boolean, val lastNotifiedTier: Int,
)

@Entity(
    tableName = "budget_reallocations",
    indices = [
        Index(value = ["periodKey"], name = "index_budget_reallocations_periodKey"),
    ],
)
data class BudgetReallocationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val periodKey: String, val fromCategoryId: Long, val toCategoryId: Long, val amount: Long, val at: Long,
)

@Entity(tableName = "saving_goals")
data class SavingGoalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String, val target: Long, val saved: Long, val daily: Long,
)

@Entity(
    tableName = "saving_contributions",
    indices = [
        Index(value = ["goalId"], name = "index_saving_contributions_goalId"),
    ],
)
data class SavingContributionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val goalId: Long, val amount: Long, val at: Long, val note: String,
)

@Entity(tableName = "bank_imports")
data class BankImportEntity(@PrimaryKey val fingerprint: String)
