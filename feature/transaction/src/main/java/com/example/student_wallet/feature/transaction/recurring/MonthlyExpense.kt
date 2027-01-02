package com.example.student_wallet.feature.transaction.recurring

import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.feature.transaction.entry.FinancialCalculator
import com.example.student_wallet.core.domain.model.Recurrence
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.UUID

private val postingTime = LocalTime.of(0, 1)

internal fun nextCheck(now: ZonedDateTime): ZonedDateTime {
    val today = now.toLocalDate().atTime(postingTime).atZone(now.zone)
    return if (today > now) today else today.plusDays(1)
}

internal data class MonthlyExpense(
    val name: String,
    val amount: Long,
    val day: Int,
    val categoryId: Long,
    val payment: PaymentMethod,
    val walletId: Long = 1L,
    val rule: Recurrence = Recurrence(),
    val startDate: LocalDate? = null,
) {
    init {
        require(name.isNotBlank() && name.length <= 40)
        require(amount in 1..FinancialCalculator.MAX_AMOUNT && day in 1..31)
    }

    fun dateIn(month: YearMonth) = month.atDay(minOf(day, month.lengthOfMonth()))

    fun firstDate(now: ZonedDateTime): LocalDate {
        startDate?.let { return it }
        val current = YearMonth.from(now)
        val date = dateIn(current)
        if (date.atTime(postingTime).atZone(now.zone) >= now) return date
        return dateIn(current.plusMonths(1))
    }

    fun start(now: ZonedDateTime): ExpenseSchedule {
        val first = firstDate(now)
        require(first.atTime(postingTime).atZone(now.zone) >= now && (rule.until == null || first <= rule.until))
        return ExpenseSchedule(UUID.randomUUID().toString(), copy(startDate = null), YearMonth.from(first), next = first)
    }
}

internal data class ExpenseSchedule(
    val id: String,
    val expense: MonthlyExpense,
    val month: YearMonth,
    val pendingId: Long? = null,
    val next: LocalDate? = null,
) {
    // Always clamp the original day, so a February adjustment never carries into March.
    val date get() = next ?: expense.dateIn(month)
    val ended get() = expense.rule.until?.let { date > it } == true
    val active get() = !expense.rule.paused && !ended
    fun dates(through: LocalDate) = expense.rule.dates(date, expense.day, through)

    // Pending IDs may be reused after a rolled-back Room transaction.
    fun ownsPending(row: Transaction): Boolean = pendingId == row.id && row.scheduleId == id

    fun due(zone: ZoneId) = date.atTime(postingTime).atZone(zone)

    fun advance(): ExpenseSchedule {
        val following = expense.rule.after(date, expense.day)
        return copy(month = YearMonth.from(following), next = following, pendingId = null)
    }

    fun togglePause(now: ZonedDateTime): ExpenseSchedule {
        var plan = copy(expense = expense.copy(rule = expense.rule.copy(paused = !expense.rule.paused)))
        while (plan.active && plan.due(now.zone) < now) plan = plan.advance()
        return plan
    }

    fun transaction(category: Category, zone: ZoneId): Transaction {
        require(category.id == expense.categoryId && category.type == expense.rule.type)
        return Transaction(
            amount = expense.amount, type = expense.rule.type, categoryId = category.id,
            categoryName = category.name, categoryEmoji = category.emoji, note = expense.name,
            scheduleId = id, walletId = expense.walletId, paymentMethod = expense.payment, timestampEpochMillis = due(zone).toInstant().toEpochMilli(),
        )
    }
}

internal fun MonthlyExpense.matchesEntry(row: Transaction) =
    !row.isWalletFee && row.scheduleId == null && row.walletId == walletId && row.type == rule.type &&
        row.categoryId == categoryId && row.amount == amount && row.paymentMethod == payment && row.note.trim() == name
