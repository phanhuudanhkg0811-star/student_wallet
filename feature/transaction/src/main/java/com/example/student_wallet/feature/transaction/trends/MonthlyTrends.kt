package com.example.student_wallet.feature.transaction.trends

import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId

data class MonthlyTotals(val income: Long = 0, val expense: Long = 0, val count: Int = 0) {
    val net: Long get() = income - expense
    // A deficit is a negative rate; no income has no defined savings rate.
    val savingsRate: BigDecimal? get() = if (income == 0L) null else percentage(net, income)
}

data class MetricChange(val current: Long, val previous: Long) {
    val difference: Long get() = current - previous
    // A zero baseline cannot produce a meaningful percentage, including 0 -> 0.
    val percent: BigDecimal? get() = if (previous == 0L) null else percentage(difference, previous)
}

data class MonthlyComparison(
    val month: YearMonth,
    val current: MonthlyTotals,
    val previous: MonthlyTotals,
) {
    val incomeChange: MetricChange get() = MetricChange(current.income, previous.income)
    val expenseChange: MetricChange get() = MetricChange(current.expense, previous.expense)
}

/** Aggregated once per data/time-zone change, independently of ledger filters. */
class MonthlyTrendIndex private constructor(private val months: Map<YearMonth, MonthlyTotals>) {
    val earliest: YearMonth? = months.keys.minOrNull()
    val latest: YearMonth? = months.keys.maxOrNull()

    fun compare(month: YearMonth) = MonthlyComparison(
        month, months[month] ?: MonthlyTotals(), months[month.minusMonths(1)] ?: MonthlyTotals(),
    )

    companion object {
        fun from(transactions: List<Transaction>, zone: ZoneId, asOf: Long = Long.MAX_VALUE): MonthlyTrendIndex {
            // Future months remain available as projections. Count only posted rows this month.
            val nextMonth = if (asOf == Long.MAX_VALUE) Long.MAX_VALUE else
                YearMonth.from(Instant.ofEpochMilli(asOf).atZone(zone)).plusMonths(1)
                    .atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val months = mutableMapOf<YearMonth, MonthlyTotals>()
            transactions.forEach { transaction ->
                if (transaction.isDeleted || (transaction.timestampEpochMillis > asOf &&
                    transaction.timestampEpochMillis < nextMonth)) return@forEach
                val month = YearMonth.from(Instant.ofEpochMilli(transaction.timestampEpochMillis).atZone(zone))
                val totals = months[month] ?: MonthlyTotals()
                months[month] = when (transaction.type) {
                    TransactionType.INCOME -> totals.copy(income = Math.addExact(totals.income, transaction.amount), count = totals.count + 1)
                    TransactionType.EXPENSE -> totals.copy(expense = Math.addExact(totals.expense, transaction.amount), count = totals.count + 1)
                }
            }
            return MonthlyTrendIndex(months.toMap())
        }
    }
}

private fun percentage(numerator: Long, denominator: Long): BigDecimal =
    BigDecimal.valueOf(numerator).multiply(BigDecimal.valueOf(100))
        .divide(BigDecimal.valueOf(denominator), 1, RoundingMode.HALF_UP)
