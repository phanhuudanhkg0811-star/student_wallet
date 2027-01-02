package com.example.student_wallet.feature.transaction.trends

import androidx.lifecycle.ViewModel
import com.example.student_wallet.core.data.repository.WalletRepository
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.repository.TransactionRepository
import com.example.student_wallet.feature.transaction.recurring.ExpenseSchedule
import com.example.student_wallet.feature.transaction.recurring.matchesEntry
import com.example.student_wallet.feature.transaction.recurring.RecurringStore
import java.time.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal enum class RangeKind { WEEK, MONTH, QUARTER, YEAR }

internal data class Span(val start: LocalDate, val end: LocalDate)
internal data class Periods(val first: Span, val second: Span) {
    companion object {
        fun preset(kind: RangeKind, today: LocalDate): Periods {
            val current = when (kind) {
                RangeKind.WEEK -> today.with(DayOfWeek.MONDAY)
                RangeKind.MONTH -> today.withDayOfMonth(1)
                RangeKind.QUARTER -> today.withDayOfMonth(1).minusMonths((today.monthValue - 1L) % 3)
                RangeKind.YEAR -> today.withDayOfYear(1)
            }
            val prior = when (kind) {
                RangeKind.WEEK -> current.minusWeeks(1)
                RangeKind.MONTH -> current.minusMonths(1)
                RangeKind.QUARTER -> current.minusMonths(3)
                RangeKind.YEAR -> current.minusYears(1)
            }
            return Periods(Span(current, today), Span(prior, current.minusDays(1)))
        }
    }
}

internal data class PeriodStats(val income: Long, val expense: Long, val fixed: Long, val top: List<Transaction>) {
    val net get() = income - expense
}

internal data class Projection(
    val balance: Long, val income: Long, val upcoming: Long, val estimated: Long,
    val shortage: LocalDate?, val dailyBalances: List<Long> = emptyList(),
    val startDate: LocalDate = LocalDate.now(),
) {
    val closing get() = balance + income - upcoming - estimated
}

internal data class Analysis(val a: PeriodStats, val b: PeriodStats, val projection: Projection)

internal fun analyze(
    rows: List<Transaction>, schedules: List<ExpenseSchedule>, balance: Long, periods: Periods, now: ZonedDateTime,
): Analysis {
    val today = now.toLocalDate()
    val end = YearMonth.from(today).atEndOfMonth()
    val cutoff = now.toInstant().toEpochMilli()
    val daily = LongArray(end.dayOfMonth + 1)
    var income = 0L
    var costs = 0L
    var variable = 0L
    fun planned(date: LocalDate, amount: Long, type: TransactionType) {
        val index = maxOf(today, date).dayOfMonth
        if (type == TransactionType.INCOME) {
            income += amount
            daily[index] += amount
        } else {
            costs += amount
            daily[index] -= amount
        }
    }

    val actual = mutableListOf<Pair<LocalDate, Transaction>>()
    val earliest = schedules.filter { it.active }.minOfOrNull { it.date }
    val candidates = mutableMapOf<LocalDate, MutableList<Transaction>>()
    val matched = mutableSetOf<Long>()
    val from = today.minusDays(30)
    for (tx in rows) {
        if (tx.isDeleted) continue
        val date = Instant.ofEpochMilli(tx.timestampEpochMillis).atZone(now.zone).toLocalDate()
        if (earliest != null && date in earliest..end && !tx.isWalletFee) {
            candidates.getOrPut(date) { mutableListOf() }.add(tx)
        }
        if (tx.timestampEpochMillis > cutoff) {
            if (date <= end) planned(date, tx.amount, tx.type)
            continue
        }
        actual.add(date to tx)
    }
    for (plan in schedules) {
        val current = if (plan.pendingId != null && rows.any(plan::ownsPending)) plan.advance() else plan
        for (date in current.dates(end)) {
            val day = candidates[date]
            val match = day?.firstOrNull { it.scheduleId == current.id }
                ?: day?.firstOrNull { current.expense.matchesEntry(it) }
            if (match == null) planned(date, current.expense.amount, current.expense.rule.type)
            else {
                day?.remove(match)
                matched.add(match.id)
            }
        }
    }
    // Never include a matched bill in the sample used for discretionary expenses.
    for ((date, tx) in actual) {
        if (date >= from && date < today && tx.type == TransactionType.EXPENSE && tx.scheduleId == null &&
            !tx.isWalletFee && tx.id !in matched) variable += tx.amount
    }
    var shortage: LocalDate? = null
    val series = mutableListOf(balance)
    var running = balance
    var estimated = 0L
    for (day in today.dayOfMonth..end.dayOfMonth) {
        running += daily[day]
        estimated = variable * (day - today.dayOfMonth) / 30
        series.add(running - estimated)
        if (shortage == null && running < estimated) shortage = today.withDayOfMonth(day)
    }

    fun stats(span: Span): PeriodStats {
        val matches = actual.filter { it.first in span.start..span.end }.map { it.second }
        val expense = matches.filter { it.type == TransactionType.EXPENSE }
        return PeriodStats(matches.filter { it.type == TransactionType.INCOME }.sumOf { it.amount },
            expense.sumOf { it.amount }, expense.filter { it.scheduleId != null || it.id in matched }.sumOf { it.amount },
            expense.sortedByDescending { it.amount }.take(5))
    }
    return Analysis(stats(periods.first), stats(periods.second), Projection(balance, income, costs, estimated, shortage, series, today))
}

internal class PlanningViewModel(
    private val repository: TransactionRepository, private val store: RecurringStore, private val wallets: WalletRepository,
) : ViewModel() {
    val periods = MutableStateFlow(Periods.preset(RangeKind.MONTH, LocalDate.now()))

    fun observe(id: Long?) = combine(repository.observeTransactions(), store.schedules, wallets.balances, periods,
        flow { while (true) { emit(ZonedDateTime.now()); delay(60_000) } }) { rows, plans, balances, spans, now ->
        analyze(rows.filter { id == null || it.walletId == id },
            plans.filter { id == null || it.expense.walletId == id },
            balances.filter { id == null || it.wallet.id == id }.sumOf { it.balance }, spans, now)
    }.flowOn(Dispatchers.Default)
}
