package com.example.student_wallet.feature.assistant.domain

import java.time.Instant
import java.time.ZoneId

/** Cloud usage persisted per local day. [dayKey] is an ISO date such as "2026-11-28". */
data class QuotaState(
    val dayKey: String = "",
    val count: Int = 0,
)

data class QuotaDecision(
    val allowed: Boolean,
    val remaining: Int,
)

/** Caps cloud requests to [maxPerDay] per local calendar day. Pure apart from the injected clock. */
class QuotaPolicy(
    val maxPerDay: Int = DEFAULT_MAX_PER_DAY,
    private val zoneId: ZoneId = ZoneId.of("Asia/Ho_Chi_Minh"),
    private val clock: () -> Long = { System.currentTimeMillis() },
) {

    fun todayKey(): String =
        Instant.ofEpochMilli(clock()).atZone(zoneId).toLocalDate().toString()

    /** Count already used today; a stored count from another day no longer applies. */
    fun usedToday(stored: QuotaState): Int =
        if (stored.dayKey == todayKey()) stored.count.coerceAtLeast(0) else 0

    fun check(stored: QuotaState): QuotaDecision {
        val remaining = (maxPerDay - usedToday(stored)).coerceAtLeast(0)
        return QuotaDecision(allowed = remaining > 0, remaining = remaining)
    }

    /** State to persist after one successful cloud request. */
    fun consume(stored: QuotaState): QuotaState =
        QuotaState(dayKey = todayKey(), count = usedToday(stored) + 1)

    companion object {
        const val DEFAULT_MAX_PER_DAY = 20
    }
}
