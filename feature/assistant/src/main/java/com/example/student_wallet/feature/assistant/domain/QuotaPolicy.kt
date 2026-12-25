package com.example.student_wallet.feature.assistant.domain

import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/**
 * What this phone allows itself to ask Gemini. These limits keep an ordinary user inside the free quota. They are not a
 * security boundary: Google's own quota is, and staying on the Spark plan is what keeps the cost at zero.
 */
data class CloudLimits(
    val requestsPerDay: Int = 10,
    val tokensPerDay: Int = 20_000,
    val requestsPerMinute: Int = 3,
    val cooldownMillis: Long = 5_000,
    val duplicateMillis: Long = 30_000,
    val maxInputChars: Int = 500,
    /** Thinking tokens count towards this cap as well. */
    val maxOutputTokens: Int = 512,
)

/** Cloud usage persisted per local day. [dayKey] is an ISO date such as "2026-11-28". [tokens] includes reservations. */
data class QuotaState(
    val dayKey: String = "",
    val count: Int = 0,
    val tokens: Long = 0,
)

data class QuotaDecision(
    val allowed: Boolean,
    val remaining: Int,
)

/**
 * One question on its way to Gemini. [question] never leaves the device; only its hash is stored, to notice repeats.
 * [id] ties a late reply to its own reservation, because the same question can be asked again hours later.
 */
class CloudRequest(val question: String, val estimatedTokens: Int, val id: String = UUID.randomUUID().toString())

/** [tokens] is what is reserved for the request; once [settled] it is what Gemini reported. */
internal data class CloudCallAttempt(val atEpochMillis: Long, val requestHash: String, val tokens: Int = 0, val id: String = "", val settled: Boolean = false)

/**
 * The token budget of one day, split into what Gemini reported and what is still held back for requests without a report.
 * [expected] is what the next request will reserve.
 */
data class CloudBudget(val actual: Long, val pending: Long, val limit: Long, val expected: Long) {
    val remaining get() = (limit - actual - pending).coerceAtLeast(0)
}

/** Both results carry the state to store, because a clock that was moved back has to be written down once. */
internal sealed interface CloudCallReservation {
    val quota: QuotaState
    val recentAttempts: List<CloudCallAttempt>

    data class Allowed(override val quota: QuotaState, override val recentAttempts: List<CloudCallAttempt>) : CloudCallReservation
    data class Blocked(val reason: UnavailableReason, override val quota: QuotaState, override val recentAttempts: List<CloudCallAttempt>) : CloudCallReservation
}

/** Applies [limits] per calendar day in Vietnam, whatever time zone the phone is in. Pure apart from the injected clock. */
class QuotaPolicy(
    val limits: CloudLimits = CloudLimits(),
    private val zoneId: ZoneId = ZoneId.of("Asia/Ho_Chi_Minh"),
    private val clock: () -> Long = { System.currentTimeMillis() },
) {

    fun todayKey(): String = dayKey(clock())

    private fun dayKey(now: Long): String =
        Instant.ofEpochMilli(now).atZone(zoneId).toLocalDate().toString()

    /** Count already used today; a stored count from an earlier day no longer applies. */
    fun usedToday(stored: QuotaState): Int = onDay(stored, todayKey()).count

    /** ISO dates sort as text. A day ahead of today means the clock was moved back, which must not hand out a new quota. */
    private fun onDay(stored: QuotaState, day: String): QuotaState =
        if (stored.dayKey >= day) QuotaState(day, stored.count.coerceAtLeast(0), stored.tokens.coerceAtLeast(0)) else QuotaState(day)

    /** [recentTokens] are the sizes of the last requests, see [expectedTokens]. */
    fun check(stored: QuotaState, recentTokens: List<Int> = emptyList()): QuotaDecision {
        val today = onDay(stored, todayKey())
        val byTokens = (limits.tokensPerDay - today.tokens) / expectedTokens(TYPICAL_REQUEST_TOKENS.toInt(), recentTokens).coerceAtLeast(1)
        val remaining = minOf((limits.requestsPerDay - today.count).toLong(), byTokens).coerceAtLeast(0).toInt()
        return QuotaDecision(allowed = remaining > 0, remaining = remaining)
    }

    /**
     * What to hold back for the next request: the largest of the last few real ones when that is more than the estimate. A
     * request that would probably not fit is then not sent. Never more than a whole day, or one odd reading would lock Gemini
     * for good. The real size is only known afterwards, so the day can still end above the limit by one unusually large reply.
     */
    internal fun expectedTokens(estimate: Int, recentTokens: List<Int>): Int =
        maxOf(estimate, recentTokens.maxOrNull() ?: 0).coerceAtMost(maxOf(limits.tokensPerDay, estimate))

    internal fun budget(stored: QuotaState, attempts: List<CloudCallAttempt>, recentTokens: List<Int>): CloudBudget {
        val today = onDay(stored, todayKey())
        val pending = attempts.filter { !it.settled && dayKey(it.atEpochMillis) >= today.dayKey }.sumOf { it.tokens.toLong() }.coerceAtMost(today.tokens)
        return CloudBudget(today.tokens - pending, pending, limits.tokensPerDay.toLong(), expectedTokens(TYPICAL_REQUEST_TOKENS.toInt(), recentTokens).toLong())
    }

    internal fun reserve(
        stored: QuotaState,
        attempts: List<CloudCallAttempt>,
        requestHash: String,
        tokens: Int,
        id: String = "",
    ): CloudCallReservation {
        val now = clock()
        val today = onDay(stored, dayKey(now))
        // An attempt "in the future" was made before the clock was moved back; it counts as made just now.
        val recent = attempts.map { it.copy(atEpochMillis = minOf(it.atEpochMillis, now)) }
            // An unsettled request of today is still owed a report, however late it comes.
            .filter { it.atEpochMillis > now - maxOf(MINUTE_MILLIS, limits.duplicateMillis) || !it.settled && dayKey(it.atEpochMillis) == today.dayKey }
        val blocked = when {
            today.count >= limits.requestsPerDay -> UnavailableReason.QUOTA_EXCEEDED
            today.tokens + tokens > limits.tokensPerDay -> UnavailableReason.TOKEN_BUDGET
            recent.any { it.requestHash == requestHash && it.atEpochMillis > now - limits.duplicateMillis } -> UnavailableReason.DUPLICATE
            recent.any { it.atEpochMillis > now - limits.cooldownMillis } ||
                recent.count { it.atEpochMillis > now - MINUTE_MILLIS } >= limits.requestsPerMinute -> UnavailableReason.RATE_LIMITED
            else -> null
        }
        if (blocked != null) return CloudCallReservation.Blocked(blocked, today, recent)
        return CloudCallReservation.Allowed(
            quota = today.copy(count = today.count + 1, tokens = today.tokens + tokens),
            recentAttempts = recent + CloudCallAttempt(now, requestHash, tokens, id),
        )
    }

    /** Replaces the reservation of request [id] with what Gemini reported. Only the first report counts. */
    internal fun settle(
        stored: QuotaState,
        attempts: List<CloudCallAttempt>,
        id: String,
        actualTokens: Long,
    ): Pair<QuotaState, List<CloudCallAttempt>>? {
        val attempt = attempts.firstOrNull { it.id == id && !it.settled } ?: return null
        val actual = actualTokens.coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
        // A request sent before midnight belongs to the day it was sent on.
        val quota = if (stored.dayKey == dayKey(attempt.atEpochMillis)) stored.copy(tokens = (stored.tokens + actual - attempt.tokens).coerceAtLeast(0)) else stored
        return quota to attempts.map { if (it == attempt) it.copy(tokens = actual, settled = true) else it }
    }

    companion object {
        /** A whole request at its largest: instruction, schema, question and the full output allowance. An estimate, not a measurement. */
        const val TYPICAL_REQUEST_TOKENS = 1_900L
        const val MINUTE_MILLIS = 60_000L
    }
}
