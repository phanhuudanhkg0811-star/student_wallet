package com.example.student_wallet.feature.scanner.receipt

import com.example.student_wallet.core.domain.payment.VietnameseText
import java.util.Locale
import kotlin.math.abs

/**
 * A row reduced to lower case words without diacritics, so that labels still match when the
 * accents are missing or misread. Only meant for finding labels, never for reading values.
 */
internal class ReceiptLabelKey(text: String) {

    val words: List<String> =
        VietnameseText.removeDiacritics(text.lowercase(Locale.ROOT))
            .split(separators)
            .filter { it.isNotEmpty() }
            .map(::repairDigits)

    private val spaced = words.joinToString(" ", prefix = " ", postfix = " ")
    private val compact = words.joinToString("")

    /** Whole word match; longer phrases also match when the spaces were lost. */
    fun has(phrase: String): Boolean {
        if (spaced.contains(" $phrase ")) return true
        if (' ' !in phrase) return false
        val joined = phrase.replace(" ", "")
        return joined.length >= MIN_JOINED_LENGTH && compact.contains(joined)
    }

    fun hasAny(phrases: List<String>): Boolean = phrases.any(::has)

    /** Like [has], but long phrases may also differ by one misread character. */
    fun hasRoughly(phrase: String): Boolean {
        if (has(phrase)) return true
        val joined = phrase.replace(" ", "")
        if (joined.length < MIN_FUZZY_LENGTH) return false
        return (joined.length - 1..joined.length + 1).any { size ->
            compact.windowed(size).any { withinOneEdit(it, joined) }
        }
    }

    fun hasAnyRoughly(phrases: List<String>): Boolean = phrases.any(::hasRoughly)

    private fun repairDigits(word: String): String {
        if (word.count { it in 'a'..'z' } < 2) return word
        return word.replace('0', 'o').replace('6', 'o').replace('1', 'l')
    }

    private fun withinOneEdit(first: String, second: String): Boolean {
        if (abs(first.length - second.length) > 1) return false
        var start = 0
        while (start < first.length && start < second.length && first[start] == second[start]) {
            start++
        }
        val skipFirst = if (first.length >= second.length) 1 else 0
        val skipSecond = if (second.length >= first.length) 1 else 0
        if (start == first.length && start == second.length) return true
        return first.drop(start + skipFirst) == second.drop(start + skipSecond)
    }

    private companion object {
        val separators = Regex("[^a-z0-9]+")
        const val MIN_JOINED_LENGTH = 6
        const val MIN_FUZZY_LENGTH = 8
    }
}
