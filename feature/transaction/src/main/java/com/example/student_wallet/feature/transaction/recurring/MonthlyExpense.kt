package com.example.student_wallet.feature.transaction.recurring

import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.feature.transaction.entry.FinancialCalculator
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
) {
    init {
        require(name.isNotBlank() && name.length <= 40)
        require(amount in 1..FinancialCalculator.MAX_AMOUNT && day in 1..31)
    }

    fun dateIn(month: YearMonth) = month.atDay(minOf(day, month.lengthOfMonth()))

    fun firstDate(now: ZonedDateTime): LocalDate {
        val current = YearMonth.from(now)
        val date = dateIn(current)
        if (date.atTime(postingTime).atZone(now.zone) >= now) return date
        return dateIn(current.plusMonths(1))
    }

    fun start(now: ZonedDateTime) = ExpenseSchedule(UUID.randomUUID().toString(), this, YearMonth.from(firstDate(now)))
}

internal data class ExpenseSchedule(
    val id: String,
    val expense: MonthlyExpense,
    val month: YearMonth,
    val pendingId: Long? = null,
) {
    // Always clamp the original day, so a February adjustment never carries into March.
    val date get() = expense.dateIn(month)

    fun due(zone: ZoneId) = date.atTime(postingTime).atZone(zone)

    fun advance() = copy(month = month.plusMonths(1), pendingId = null)

    fun transaction(category: Category, zone: ZoneId): Transaction {
        require(category.id == expense.categoryId && category.type == TransactionType.EXPENSE)
        return Transaction(
            amount = expense.amount, type = TransactionType.EXPENSE, categoryId = category.id,
            categoryName = category.name, categoryEmoji = category.emoji, note = expense.name,
            walletId = expense.walletId, paymentMethod = expense.payment, timestampEpochMillis = due(zone).toInstant().toEpochMilli(),
        )
    }
}
