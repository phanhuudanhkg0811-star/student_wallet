package com.example.student_wallet.feature.security.widget

import com.example.student_wallet.core.domain.budget.observeCurrentMonthlyBudget
import com.example.student_wallet.core.domain.repository.BudgetRepository
import com.example.student_wallet.core.domain.repository.SavingGoalRepository
import com.example.student_wallet.core.domain.repository.SettingsRepository
import com.example.student_wallet.core.domain.repository.TransactionRepository
import kotlinx.coroutines.flow.combine

internal fun observeWidgetSummary(
    transactions: TransactionRepository,
    settings: SettingsRepository,
    budgets: BudgetRepository,
    savings: SavingGoalRepository,
) = combine(
    transactions.observeTransactions(),
    settings.observeSettings(),
    budgets.observeCurrentMonthlyBudget(),
    savings.observeTotalSavedAmount(),
) { rows, preferences, budget, saved ->
    WidgetSummaryCalculator.compute(
        transactions = rows,
        settings = preferences,
        monthlyBudgetOverride = budget.limit,
        today = budget.day.date,
        zoneId = budget.day.zone,
        totalSaved = saved,
    )
}
