package com.example.student_wallet.core.domain.budget

import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.repository.BudgetLimit
import com.example.student_wallet.core.domain.repository.BudgetPlan
import com.example.student_wallet.core.domain.repository.BudgetRepository
import com.example.student_wallet.core.domain.repository.TransactionRepository
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

/**
 * Posted-only daily allowance summary matching `BudgetEngine.summary` semantics.
 *
 * [todaySpent] is derived from the exact same transaction snapshot as [spentSoFar] and is
 * context-only (already included in [spentSoFar] when [asOfDate] falls within the period).
 */
data class PostedAllowanceSummary(
    val budgetLimit: Long,
    val spentSoFar: Long,
    val remaining: Long,
    val dailySafe: Long,
    val daysLeft: Long,
    val todaySpent: Long,
)

/**
 * Result of calculating the recurring-commitments forecast for a coherent allowance snapshot.
 */
sealed interface CommitmentForecastResult {
    /** Verified, coherent calculation (including a verified zero in-period total). */
    data class Available(val forecast: CashflowForecast) : CommitmentForecastResult

    /** Commitments could not be verified (missing adapter, failed read, or unstable snapshot). */
    data object Unavailable : CommitmentForecastResult
}

/**
 * Single coherent evaluation of posted-only and after-bills allowance for one plan and date/zone.
 */
data class PeriodAllowanceEvaluation(
    val planKey: String,
    val periodStart: LocalDate,
    val periodEnd: LocalDate,
    val asOfDate: LocalDate,
    val zoneId: ZoneId,
    val base: PostedAllowanceSummary,
    val commitmentForecast: CommitmentForecastResult,
) {
    /** True when the evaluated period has already ended (`asOfDate > periodEnd`). */
    val isClosedPeriod: Boolean get() = base.daysLeft == 0L
}

/**
 * Shared pure evaluator used by both Budget and the Assistant host so posted spend,
 * day count, integer division, and in-flight posting reconciliation agree identically.
 */
object BudgetAllowanceSnapshot {

    fun evaluatePeriod(
        planKey: String,
        periodStart: LocalDate,
        periodEnd: LocalDate,
        budgetLimit: Long,
        transactions: List<Transaction>,
        commitments: RecurringCommitmentSnapshot,
        asOfDate: LocalDate,
        zoneId: ZoneId,
    ): PeriodAllowanceEvaluation {
        require(!periodEnd.isBefore(periodStart)) { "periodEnd must not be before periodStart" }
        require(budgetLimit >= 0L) { "budgetLimit must be non-negative" }

        val cutoff = minOf(periodEnd, asOfDate)
        var spentSoFar = 0L
        var todaySpent = 0L
        val committedTransactionIds = HashSet<Long>()

        for (tx in transactions) {
            if (tx.isDeleted) continue
            if (tx.id > 0L) committedTransactionIds.add(tx.id)
            if (tx.type != TransactionType.EXPENSE) continue
            val txDate = Instant.ofEpochMilli(tx.timestampEpochMillis).atZone(zoneId).toLocalDate()
            if (!txDate.isBefore(periodStart) && !txDate.isAfter(cutoff)) {
                spentSoFar += tx.amount
            }
            if (txDate == asOfDate) {
                todaySpent += tx.amount
            }
        }

        val effectiveStart = if (asOfDate.isBefore(periodStart)) periodStart else asOfDate
        val daysLeft = if (effectiveStart.isAfter(periodEnd)) {
            0L
        } else {
            ChronoUnit.DAYS.between(effectiveStart, periodEnd) + 1L
        }
        val remaining = budgetLimit - spentSoFar
        val dailySafe = if (daysLeft > 0L) remaining.coerceAtLeast(0L) / daysLeft else 0L

        val base = PostedAllowanceSummary(
            budgetLimit = budgetLimit,
            spentSoFar = spentSoFar,
            remaining = remaining,
            dailySafe = dailySafe,
            daysLeft = daysLeft,
            todaySpent = todaySpent,
        )

        val forecastResult = when (commitments) {
            is RecurringCommitmentSnapshot.Verified -> {
                val reconciled = CashflowForecastCalculator.reconcileInFlight(
                    commitments = commitments.commitments,
                    committedTransactionIds = committedTransactionIds,
                )
                CommitmentForecastResult.Available(
                    CashflowForecastCalculator.compute(
                        periodStart = periodStart,
                        periodEnd = periodEnd,
                        budgetLimit = budgetLimit,
                        spentSoFar = spentSoFar,
                        commitments = reconciled,
                        today = asOfDate,
                    ),
                )
            }
            RecurringCommitmentSnapshot.Unavailable,
            RecurringCommitmentSnapshot.MissingAdapter,
            -> CommitmentForecastResult.Unavailable
        }

        return PeriodAllowanceEvaluation(
            planKey = planKey,
            periodStart = periodStart,
            periodEnd = periodEnd,
            asOfDate = asOfDate,
            zoneId = zoneId,
            base = base,
            commitmentForecast = forecastResult,
        )
    }
}

/**
 * Coherent live snapshot reader for today's covering budget plan.
 *
 * Captures the device [ZoneId] and [LocalDate] once per call, selects the first saved plan
 * covering today with positive allocated limits, validates that multi-source inputs stayed stable
 * across the read, and reconciles any in-flight recurring posting via its journaled transaction ID.
 * If stability cannot be established, retains the base summary and marks commitments unavailable.
 */
object BudgetAllowanceSnapshotReader {

    private const val MAX_STABILITY_ATTEMPTS = 3

    suspend fun readForToday(
        budgets: BudgetRepository,
        transactions: TransactionRepository,
        commitments: RecurringCommitmentObserver?,
        zoneProvider: () -> ZoneId = { ZoneId.systemDefault() },
        todayProvider: (ZoneId) -> LocalDate = { LocalDate.now(it) },
    ): PeriodAllowanceEvaluation? {
        val zone = zoneProvider()
        val today = todayProvider(zone)

        suspend fun readCommitments(): RecurringCommitmentSnapshot {
            if (commitments == null) return RecurringCommitmentSnapshot.MissingAdapter
            return try {
                commitments.observeCommitmentSnapshot().first()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                RecurringCommitmentSnapshot.Unavailable
            }
        }

        suspend fun readOnce(): RawInputs {
            val plans = budgets.observePlans().first()
            val limits = budgets.observeBudgets().first()
            val txs = transactions.observeTransactions().first()
            val recurring = readCommitments()
            return RawInputs(plans, limits, txs, recurring)
        }

        var previous = readOnce()
        repeat(MAX_STABILITY_ATTEMPTS) {
            val current = readOnce()
            if (current == previous) {
                return evaluateCoveringPlan(current, today, zone, stable = true)
            }
            previous = current
        }

        return evaluateCoveringPlan(previous, today, zone, stable = false)
    }

    private fun evaluateCoveringPlan(
        inputs: RawInputs,
        today: LocalDate,
        zone: ZoneId,
        stable: Boolean,
    ): PeriodAllowanceEvaluation? {
        val plan = inputs.plans.find { !today.isBefore(it.start) && !today.isAfter(it.end) } ?: return null
        val limit = inputs.limits.filter { it.periodKey == plan.key }.sumOf { it.amount }
        if (limit <= 0L) return null
        val commitmentSnapshot = if (stable) {
            inputs.commitments
        } else {
            RecurringCommitmentSnapshot.Unavailable
        }
        return BudgetAllowanceSnapshot.evaluatePeriod(
            planKey = plan.key,
            periodStart = plan.start,
            periodEnd = plan.end,
            budgetLimit = limit,
            transactions = inputs.transactions,
            commitments = commitmentSnapshot,
            asOfDate = today,
            zoneId = zone,
        )
    }

    private data class RawInputs(
        val plans: List<BudgetPlan>,
        val limits: List<BudgetLimit>,
        val transactions: List<Transaction>,
        val commitments: RecurringCommitmentSnapshot,
    )
}
