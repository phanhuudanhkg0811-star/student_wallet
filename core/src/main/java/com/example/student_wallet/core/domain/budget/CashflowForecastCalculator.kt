package com.example.student_wallet.core.domain.budget

import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

/**
 * Read-only representation of an active monthly recurring expense commitment.
 *
 * [nextDueMonth] tracks the next unposted month so already-posted occurrences are excluded
 * when forecasting remaining commitments within a budget period.
 * [pendingTransactionId] carries the journaled Room transaction ID while an occurrence for
 * [nextDueMonth] is mid-posting, allowing exact-ID reconciliation without double-counting.
 */
data class RecurringCommitment(
    val id: String,
    val name: String,
    val amount: Long,
    val dayOfMonth: Int,
    val categoryId: Long,
    val nextDueMonth: YearMonth,
    val pendingTransactionId: Long? = null,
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

    /**
     * Reconciles in-flight recurring postings against committed ledger rows using strictly the
     * journaled [RecurringCommitment.pendingTransactionId]. Never matches by amount, category,
     * or due date.
     *
     * - When [RecurringCommitment.pendingTransactionId] is present in [committedTransactionIds],
     *   Room has already committed that occurrence even if the schedule has not yet advanced
     *   [RecurringCommitment.nextDueMonth]; advance by one month so it is counted once in posted
     *   expenses and omitted from upcoming commitments.
     * - When absent (before Room commit or after a rolled-back write), leave [nextDueMonth]
     *   unchanged so the unposted occurrence remains counted once in commitments.
     */
    fun reconcileInFlight(
        commitments: List<RecurringCommitment>,
        committedTransactionIds: Set<Long>,
    ): List<RecurringCommitment> = commitments.map { commitment ->
        val pendingId = commitment.pendingTransactionId
        if (pendingId != null && pendingId > 0L && pendingId in committedTransactionIds) {
            commitment.copy(
                nextDueMonth = commitment.nextDueMonth.plusMonths(1),
                pendingTransactionId = null,
            )
        } else {
            commitment
        }
    }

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
        val endMonth = YearMonth.from(periodEnd)
        val occurrences = mutableListOf<ScheduledOccurrence>()

        for (commitment in commitments) {
            var month = commitment.nextDueMonth
            while (!month.isAfter(endMonth)) {
                val dueDate = commitment.dateIn(month)
                if (!dueDate.isBefore(periodStart) && !dueDate.isAfter(periodEnd)) {
                    occurrences += ScheduledOccurrence(
                        commitmentId = commitment.id,
                        name = commitment.name,
                        categoryId = commitment.categoryId,
                        amount = commitment.amount,
                        dueDate = dueDate,
                    )
                }
                month = month.plusMonths(1)
            }
        }

        return occurrences.sortedWith(compareBy<ScheduledOccurrence>({ it.dueDate }, { it.commitmentId }))
    }
}
