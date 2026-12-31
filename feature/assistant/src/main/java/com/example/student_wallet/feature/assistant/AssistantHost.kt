package com.example.student_wallet.feature.assistant

import com.example.student_wallet.core.domain.budget.CommitmentForecastResult
import java.time.LocalDate
import java.time.ZoneId

/** Screens of the app the assistant can lead to. It never does there what the user has to do. */
enum class AppPlace { SCANNER, RECEIPT_CAPTURE, QR_SCAN, RECEIPT_LIBRARY, PAYMENT_REQUEST, BUDGET, GROUP, TRANSACTIONS }

/** [amount] and [note] are what the user said, to be filled in on [AppPlace.PAYMENT_REQUEST]. Nothing is created by opening it. */
data class AppDestination(val place: AppPlace, val amount: Long? = null, val note: String? = null)

/** What the budget screen shows as safe to spend: [perDay] from today to the end of the period, out of [remaining]. */
data class DailySafe(val perDay: Long, val remaining: Long, val daysLeft: Long)

/**
 * Coherent snapshot for an explicit after-bills daily allowance question about today.
 *
 * [base] is the posted-only daily allowance for the same plan and [asOfDate].
 * [commitments] carries either a verified [CommitmentForecastResult.Available] forecast (including
 * a verified zero in-period total) or [CommitmentForecastResult.Unavailable].
 * [todaySpent] is non-deleted expenses dated on [asOfDate] in [zoneId] from the same snapshot
 * (context only; already counted in [base] and never subtracted again).
 */
data class DailyAllowanceAfterBills(
    val planKey: String,
    val periodStart: LocalDate,
    val periodEnd: LocalDate,
    val asOfDate: LocalDate,
    val zoneId: ZoneId,
    val base: DailySafe,
    val commitments: CommitmentForecastResult,
    val todaySpent: Long? = null,
)

/**
 * What the app around the assistant offers. Features never import each other, so `:app` connects them here. Everything is
 * optional: for a place that is not in [places] the assistant only says where to find it, without a button that does nothing.
 *
 * [dailySafe] must return the figure of the budget feature itself, null when there is no budget. The assistant has no formula
 * of its own for it.
 *
 * [dailySafeAfterBills] optionally provides a coherent after-bills allowance snapshot for explicit recurring-bill questions
 * about today, defaulting to `null`.
 */
class AssistantHost(
    val places: Set<AppPlace> = emptySet(),
    val open: (AppDestination) -> Unit = {},
    val dailySafe: (suspend () -> DailySafe?)? = null,
    val dailySafeAfterBills: (suspend () -> DailyAllowanceAfterBills?)? = null,
)
