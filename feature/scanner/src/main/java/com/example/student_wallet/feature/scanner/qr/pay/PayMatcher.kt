package com.example.student_wallet.feature.scanner.qr.pay

internal enum class ReviewReason { SEVERAL, AMOUNT, TIME, BANK }

internal sealed interface PayMatch {
    data object None : PayMatch

    /** [sure] needs the app's own code reported by SePay. Everything else is only a suggestion. */
    data class Found(val signals: List<DebitSignal>, val sure: Boolean) : PayMatch
    data class Review(val reason: ReviewReason, val signals: List<DebitSignal>) : PayMatch
}

internal object PayMatcher {
    const val WINDOW_MS = 30 * 60_000L

    /** Phone and bank clocks differ a little. The window itself follows the bank's transaction time. */
    private const val CLOCK_SKEW_MS = 2 * 60_000L

    fun match(session: PaySession, signals: List<DebitSignal>): PayMatch {
        val known = signals.distinctBy { it.claim }
        val coded = if (session.code == null) emptyList() else known.filter { it.code == session.code }
        if (coded.isNotEmpty()) {
            val reason = when {
                coded.groupBy { it.source }.any { it.value.size > 1 } || coded.any { it.changed } -> ReviewReason.SEVERAL
                coded.any { it.amount != session.amount } -> ReviewReason.AMOUNT
                coded.any { !inWindow(session, it) } -> ReviewReason.TIME
                coded.any { !sameBank(session, it) } -> ReviewReason.BANK
                else -> null
            }
            return if (reason != null) PayMatch.Review(reason, coded)
            else PayMatch.Found(coded, sure = coded.any { it.source == SignalSource.SEPAY })
        }
        // Without the code, an equal amount at the right time may still be another purchase.
        val similar = known.filter {
            it.code == null && it.amount == session.amount && inWindow(session, it) && sameBank(session, it)
        }
        return when {
            similar.isEmpty() -> PayMatch.None
            similar.groupBy { it.source }.any { it.value.size > 1 } -> PayMatch.Review(ReviewReason.SEVERAL, similar)
            else -> PayMatch.Found(similar, sure = false)
        }
    }

    fun windowOver(session: PaySession, now: Long) = now > session.createdAt + WINDOW_MS

    private fun inWindow(session: PaySession, signal: DebitSignal) =
        signal.at in session.createdAt - CLOCK_SKEW_MS..session.createdAt + WINDOW_MS

    private fun sameBank(session: PaySession, signal: DebitSignal) =
        signal.bankId == null || signal.bankId == session.bankId
}
