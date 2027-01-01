package com.example.student_wallet.core.domain.budget

import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.repository.BudgetRepository
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

data class WalletDay(val date: LocalDate, val zone: ZoneId)

data class MonthlyBudget(val day: WalletDay, val limit: Long?)

internal fun millisUntilNextMidnight(now: Instant, zone: ZoneId): Long {
    val nextMidnight = now.atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant()
    return (nextMidnight.toEpochMilli() - now.toEpochMilli()).coerceAtLeast(1_000L)
}

@OptIn(ExperimentalCoroutinesApi::class)
fun BudgetRepository.observeCurrentMonthlyBudget() = flow {
    while (true) {
        val now = Instant.now()
        val zone = ZoneId.systemDefault()
        emit(WalletDay(now.atZone(zone).toLocalDate(), zone))
        delay(minOf(millisUntilNextMidnight(now, zone), 60 * 60_000L))
    }
}.distinctUntilChanged().flatMapLatest { day ->
    observeMonthlyTotalLimit(YearMonth.from(day.date)).map { MonthlyBudget(day, it) }
}

data class WalletTotals(
    val available: Long,
    val monthlyIncome: Long,
    val monthlyExpense: Long,
    val todayExpense: Long,
    val monthlyExpenseByCategory: Map<Long, Long>,
    val recentTransactions: List<Transaction>,
)

fun walletTotals(
    transactions: List<Transaction>,
    totalSaved: Long,
    today: LocalDate,
    zone: ZoneId,
    now: Instant = Instant.now(),
    balanceOffset: Long = 0,
): WalletTotals {
    val cutoff = minOf(now.toEpochMilli(), today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1)
    val month = YearMonth.from(today)
    var balance = balanceOffset - totalSaved
    var monthlyIncome = 0L
    var monthlyExpense = 0L
    var todayExpense = 0L
    val byCategory = mutableMapOf<Long, Long>()
    val active = transactions.filter { !it.isDeleted && it.timestampEpochMillis <= cutoff }
    for (transaction in active) {
        val date = Instant.ofEpochMilli(transaction.timestampEpochMillis).atZone(zone).toLocalDate()
        val amount = transaction.amount
        val inMonth = YearMonth.from(date) == month
        when (transaction.type) {
            TransactionType.INCOME -> {
                balance += amount
                if (inMonth) monthlyIncome += amount
            }
            TransactionType.EXPENSE -> {
                balance -= amount
                if (date == today) todayExpense += amount
                if (inMonth) {
                    monthlyExpense += amount
                    byCategory[transaction.categoryId] = byCategory.getOrDefault(transaction.categoryId, 0) + amount
                }
            }
        }
    }
    return WalletTotals(balance, monthlyIncome, monthlyExpense, todayExpense, byCategory,
        active.sortedByDescending { it.timestampEpochMillis }.take(5))
}
