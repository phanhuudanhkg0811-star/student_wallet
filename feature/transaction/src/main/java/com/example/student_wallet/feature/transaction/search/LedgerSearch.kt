package com.example.student_wallet.feature.transaction.search

import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.feature.transaction.TransactionFilter
import java.text.Normalizer
import java.time.LocalDate
import java.time.ZoneId

data class LedgerSearch(
    val text: String = "",
    val type: TransactionFilter = TransactionFilter.ALL,
    val from: LocalDate? = null,
    val through: LocalDate? = null,
    val minimum: Long? = null,
    val maximum: Long? = null,
    val payments: Set<PaymentMethod> = emptySet(),
    val categoryId: Long? = null,
    val walletId: Long? = null,
) {
    val hasFilters get() = walletId != null || categoryId != null || from != null || through != null || minimum != null || maximum != null || payments.isNotEmpty()
    val active get() = text.isNotBlank() || type != TransactionFilter.ALL || hasFilters

    internal fun select(rows: List<Transaction>, hits: Set<Long>?, zone: ZoneId): List<Transaction> {
        val start = from?.atStartOfDay(zone)?.toInstant()?.toEpochMilli() ?: Long.MIN_VALUE
        val end = through?.plusDays(1)?.atStartOfDay(zone)?.toInstant()?.toEpochMilli()
        return rows.filter { row ->
            !row.isDeleted && (walletId == null || row.walletId == walletId) && (categoryId == null || row.categoryId == categoryId) && (hits == null || row.id in hits) &&
                (type == TransactionFilter.ALL ||
                    (type == TransactionFilter.EXPENSE && row.type == TransactionType.EXPENSE) ||
                    (type == TransactionFilter.INCOME && row.type == TransactionType.INCOME)) &&
                row.timestampEpochMillis >= start && (end == null || row.timestampEpochMillis < end) &&
                (minimum == null || row.amount >= minimum) && (maximum == null || row.amount <= maximum) &&
                (payments.isEmpty() || row.paymentMethod in payments)
        }
    }
}

// Use identical word boundaries for indexing, MATCH and spans in the original UTF-16 string.
internal object SearchWords {
    private val word = Regex("""[\p{L}\p{N}][\p{L}\p{N}\p{M}]*""")
    private val marks = Regex("""\p{M}+""")

    private fun fold(value: String) = Normalizer.normalize(value.lowercase(), Normalizer.Form.NFD)
        .replace(marks, "").replace('đ', 'd')

    fun tokens(value: String) = word.findAll(value).map { fold(it.value) }.toList()

    // Lowercase letters and digits only. User punctuation and FTS operators never become syntax.
    fun expression(tokens: List<String>) = tokens.distinct().joinToString(" ") { "$it*" }

    fun matches(value: String, tokens: List<String>): List<IntRange> =
        word.findAll(value).filter { match ->
            val folded = fold(match.value)
            tokens.any { folded.startsWith(it) }
        }.map { it.range }.toList()
}
