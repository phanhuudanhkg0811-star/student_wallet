package com.example.student_wallet.feature.security.widget

import com.example.student_wallet.core.domain.budget.BudgetLevel
import com.example.student_wallet.core.domain.budget.budgetLevel
import com.example.student_wallet.core.domain.budget.budgetProgress
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.budget.walletTotals
import com.example.student_wallet.core.domain.model.UserSettings

import java.time.LocalDate

import java.time.ZoneId
import kotlin.math.roundToInt

data class WidgetSummary(
    val currentBalance: Long,
    val todayExpense: Long,
    val monthIncome: Long,
    val monthExpense: Long,
    val budgetLimit: Long,
    val isReferenceBudget: Boolean,
    val budgetProgressFraction: Float,
    val budgetPercent: Int,
    val budgetLevel: BudgetLevel,
    val currency: CurrencyOption,
)

/** Pure Kotlin calculator for the Home Screen Glance Widget metrics and budget alert tier. */
object WidgetSummaryCalculator {

    const val DEFAULT_MONTHLY_REFERENCE_LIMIT = 2_000_000L

    fun compute(
        transactions: List<Transaction>,
        settings: UserSettings,
        monthlyBudgetOverride: Long? = null,
        today: LocalDate = LocalDate.now(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        totalSaved: Long = 0,
        balanceOffset: Long = 0,
    ): WidgetSummary {
        val totals = walletTotals(transactions, totalSaved, today, zoneId, balanceOffset = balanceOffset)

        val (effectiveLimit, isReference) = when {
            monthlyBudgetOverride != null && monthlyBudgetOverride > 0L -> monthlyBudgetOverride to false
            totals.monthlyIncome > 0L -> totals.monthlyIncome to true
            else -> DEFAULT_MONTHLY_REFERENCE_LIMIT to true
        }

        val progress = budgetProgress(totals.monthlyExpense, effectiveLimit)
        val level = budgetLevel(totals.monthlyExpense, effectiveLimit)
        val percent = ((totals.monthlyExpense.toDouble() / effectiveLimit.toDouble()) * 100.0)
            .roundToInt()
            .coerceAtLeast(0)

        return WidgetSummary(
            currentBalance = totals.available,
            todayExpense = totals.todayExpense,
            monthIncome = totals.monthlyIncome,
            monthExpense = totals.monthlyExpense,
            budgetLimit = effectiveLimit,
            isReferenceBudget = isReference,
            budgetProgressFraction = progress,
            budgetPercent = percent,
            budgetLevel = level,
            currency = settings.currency,
        )
    }

    fun budgetStatusLabel(level: BudgetLevel): String = when (level) {
        BudgetLevel.OK -> "Ngân sách ổn"
        BudgetLevel.WARN -> "Sắp chạm hạn mức"
        BudgetLevel.BAD -> "Vượt cảnh báo"
    }
}
