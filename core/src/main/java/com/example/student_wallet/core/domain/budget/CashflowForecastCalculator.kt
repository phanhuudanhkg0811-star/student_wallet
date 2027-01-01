package com.example.student_wallet.core.domain.budget

import com.example.student_wallet.core.domain.model.Recurrence
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/**
 * Read-only representation of an active monthly recurring expense commitment.
 *
 * [nextDueMonth] tracks the next unposted month so already-posted occurrences are excluded
 * when forecasting remaining commitments within a budget period.
 */
data class RecurringCommitment(
    val id: String,
    val name: String,
    val amount: Long,
    val dayOfMonth: Int,
    val categoryId: Long,
    val nextDueMonth: YearMonth,
    val rule: Recurrence = Recurrence(),
    val nextDate: LocalDate? = null,
) {
    init {
        require(amount > 0L) { "Commitment amount must be positive" }
        require(dayOfMonth in 1..31) { "dayOfMonth must be in 1..31" }
    }

    /**
     * Resolves the scheduled date inside [month], clamping [dayOfMonth] to the month's length
     * without carrying overflow into the following month.
     */
    fun dateIn(month: YearMonth): LocalDate =
        month.atDay(minOf(dayOfMonth, month.lengthOfMonth()))
}

/**
 * Concrete unposted occurrence of a [RecurringCommitment] falling inside a budget period.
 */
data class ScheduledOccurrence(
    val commitmentId: String,
    val name: String,
    val categoryId: Long,
    val amount: Long,
    val dueDate: LocalDate,
)

/**
 * Cashflow forecast combining actual spending so far with unposted recurring commitments.
 */
data class CashflowForecast(
    val periodStart: LocalDate,
    val periodEnd: LocalDate,
    val daysLeft: Long,
    val spentSoFar: Long,
    val committedUpcoming: Long,
    val projectedTotalSpend: Long,
    val discretionaryRemaining: Long,
    val discretionaryDailySafe: Long,
    val upcomingOccurrences: List<ScheduledOccurrence>,
    val committedByCategory: Map<Long, Long>,
)

/**
 * Pure domain calculator projecting unposted recurring commitments onto a budget period.
 */
object CashflowForecastCalculator {

    fun compute(
        periodStart: LocalDate,
        periodEnd: LocalDate,
        budgetLimit: Long,
        spentSoFar: Long,
        commitments: List<RecurringCommitment>,
        today: LocalDate,
    ): CashflowForecast {
        require(!periodEnd.isBefore(periodStart)) { "periodEnd must not be before periodStart" }
        require(budgetLimit >= 0L) { "budgetLimit must be non-negative" }
        require(spentSoFar >= 0L) { "spentSoFar must be non-negative" }

        val effectiveStart = if (today.isBefore(periodStart)) periodStart else today
        val daysLeft = if (effectiveStart.isAfter(periodEnd)) {
            0L
        } else {
            ChronoUnit.DAYS.between(effectiveStart, periodEnd) + 1L
        }

        val upcomingOccurrences = if (daysLeft == 0L) {
            emptyList()
        } else {
            collectOccurrences(periodStart, periodEnd, commitments)
        }

        val committedUpcoming = upcomingOccurrences.sumOf { it.amount }
        val projectedTotalSpend = spentSoFar + committedUpcoming
        val discretionaryRemaining = budgetLimit - projectedTotalSpend
        val discretionaryDailySafe = if (daysLeft > 0L) {
            discretionaryRemaining.coerceAtLeast(0L) / daysLeft
        } else {
            0L
        }
        val committedByCategory = upcomingOccurrences
            .groupBy { it.categoryId }
            .mapValues { (_, occurrences) -> occurrences.sumOf { it.amount } }

        return CashflowForecast(
            periodStart = periodStart,
            periodEnd = periodEnd,
            daysLeft = daysLeft,
            spentSoFar = spentSoFar,
            committedUpcoming = committedUpcoming,
            projectedTotalSpend = projectedTotalSpend,
            discretionaryRemaining = discretionaryRemaining,
            discretionaryDailySafe = discretionaryDailySafe,
            upcomingOccurrences = upcomingOccurrences,
            committedByCategory = committedByCategory,
        )
    }

    private fun collectOccurrences(
        periodStart: LocalDate,
        periodEnd: LocalDate,
        commitments: List<RecurringCommitment>,
    ): List<ScheduledOccurrence> {
        val occurrences = mutableListOf<ScheduledOccurrence>()

        for (commitment in commitments) {
            val first = commitment.nextDate ?: commitment.dateIn(commitment.nextDueMonth)
            for (dueDate in commitment.rule.dates(first, commitment.dayOfMonth, periodEnd)) {
                if (!dueDate.isBefore(periodStart) && !dueDate.isAfter(periodEnd)) {
                    occurrences += ScheduledOccurrence(
                        commitmentId = commitment.id,
                        name = commitment.name,
                        categoryId = commitment.categoryId,
                        amount = commitment.amount,
                        dueDate = dueDate,
                    )
                }
            }
        }

        return occurrences.sortedWith(compareBy<ScheduledOccurrence>({ it.dueDate }, { it.commitmentId }))
    }
}
