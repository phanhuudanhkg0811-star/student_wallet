package com.example.student_wallet.core.domain.model

/**
 * Shared monetary input policy governing digit sanitization and `0..MAX_AMOUNT` range enforcement
 * across `:feature:group`, `:feature:budget`, and `:feature:scanner`.
 */
object AmountPolicy {

    const val MAX_AMOUNT: Long = 999_000_000L
    const val MAX_DIGITS: Int = 9

    /**
     * Keeps only ASCII digits (`0..9`), optionally trims leading `'0'`, and caps length at [maxDigits].
     */
    fun sanitizeDigits(
        input: String,
        maxDigits: Int = MAX_DIGITS,
        trimLeadingZeros: Boolean = false,
    ): String {
        val digitsOnly = input.filter { it in '0'..'9' }
        val normalized = if (trimLeadingZeros) digitsOnly.trimStart('0') else digitsOnly
        return normalized.take(maxDigits.coerceAtLeast(0))
    }

    /**
     * Parses a non-negative monetary amount in `0L..MAX_AMOUNT`.
     * Returns `null` if [input] is blank, negative, non-numeric, or exceeds [MAX_AMOUNT].
     */
    fun parseNonNegative(input: String): Long? {
        if (input.contains('-')) return null
        val digits = input.filter { it in '0'..'9' }
        if (digits.isEmpty()) return null
        return digits.toLongOrNull()?.takeIf { it in 0L..MAX_AMOUNT }
    }

    /**
     * Parses a strictly positive monetary amount in `1L..MAX_AMOUNT`.
     * Returns `null` if [input] is blank, `<= 0`, non-numeric, or exceeds [MAX_AMOUNT].
     */
    fun parsePositive(input: String): Long? =
        parseNonNegative(input)?.takeIf { it > 0L }
}
