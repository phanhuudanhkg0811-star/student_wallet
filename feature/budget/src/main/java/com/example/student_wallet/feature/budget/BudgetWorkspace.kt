package com.example.student_wallet.feature.budget

import java.time.LocalDate

data class SavedBudgetPlan(val period: BudgetPeriod, val income: Long, val allocations: List<Allocation>, val history: List<Reallocation>)
data class BudgetWorkspace(
    val period: BudgetPeriod = BudgetPeriod(LocalDate.now().withDayOfMonth(1), LocalDate.now().withDayOfMonth(1).plusMonths(1).minusDays(1)),
    val income: Long = 0,
    val allocations: List<Allocation> = emptyList(),
    val goals: List<SavingGoal> = emptyList(),
    val history: List<Reallocation> = emptyList(),
    val otherPlans: List<SavedBudgetPlan> = emptyList(),
)
