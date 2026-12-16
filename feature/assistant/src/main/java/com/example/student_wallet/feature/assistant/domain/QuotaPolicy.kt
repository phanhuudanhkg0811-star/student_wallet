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

internal data class CloudCallAttempt(val atEpochMillis: Long, val requestHash: String)

internal sealed interface CloudCallReservation {
    data class Allowed(val quota: QuotaState, val recentAttempts: List<CloudCallAttempt>) : CloudCallReservation
    data class Blocked(val reason: UnavailableReason) : CloudCallReservation
}

/** Caps cloud requests to [maxPerDay] per local calendar day. Pure apart from the injected clock. */
class QuotaPolicy(
    val maxPerDay: Int = DEFAULT_MAX_PER_DAY,
    private val zoneId: ZoneId = ZoneId.of("Asia/Ho_Chi_Minh"),
    private val clock: () -> Long = { System.currentTimeMillis() },
) {

    fun todayKey(): String = dayKey(clock())

    private fun dayKey(now: Long): String =
        Instant.ofEpochMilli(now).atZone(zoneId).toLocalDate().toString()

    /** Count already used today; a stored count from another day no longer applies. */
    fun usedToday(stored: QuotaState): Int = usedOnDay(stored, todayKey())

    private fun usedOnDay(stored: QuotaState, day: String): Int =
        if (stored.dayKey == day) stored.count.coerceAtLeast(0) else 0

    fun check(stored: QuotaState): QuotaDecision {
        val remaining = (maxPerDay - usedToday(stored)).coerceAtLeast(0)
        return QuotaDecision(allowed = remaining > 0, remaining = remaining)
    }

    fun consume(stored: QuotaState): QuotaState {
        val day = todayKey()
        return QuotaState(dayKey = day, count = usedOnDay(stored, day) + 1)
    }

    internal fun reserve(
        stored: QuotaState,
        attempts: List<CloudCallAttempt>,
        requestHash: String,
    ): CloudCallReservation {
        val now = clock()
        val day = dayKey(now)
        val used = usedOnDay(stored, day)
        if (used >= maxPerDay) return CloudCallReservation.Blocked(UnavailableReason.QUOTA_EXCEEDED)

        val recent = attempts.filter { it.atEpochMillis > now - MINUTE_MILLIS }
        val repeated = recent.any { it.requestHash == requestHash && it.atEpochMillis > now - DUPLICATE_MILLIS }
        val tooSoon = recent.any { it.atEpochMillis > now - MIN_INTERVAL_MILLIS }
        if (repeated || tooSoon || recent.size >= MAX_PER_MINUTE) {
            return CloudCallReservation.Blocked(UnavailableReason.RATE_LIMITED)
        }
        return CloudCallReservation.Allowed(
            quota = QuotaState(dayKey = day, count = used + 1),
            recentAttempts = recent + CloudCallAttempt(now, requestHash),
        )
    }

    companion object {
        const val DEFAULT_MAX_PER_DAY = 20
        private const val MAX_PER_MINUTE = 5
        private const val MINUTE_MILLIS = 60_000L
        private const val DUPLICATE_MILLIS = 30_000L
        private const val MIN_INTERVAL_MILLIS = 3_000L
    }
}
