package com.example.student_wallet.feature.transaction.statement

import com.example.student_wallet.core.domain.model.*
import com.example.student_wallet.feature.transaction.entry.FinancialCalculator
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle

internal enum class Direction { SIGNED, EXPENSE, INCOME }

internal data class Mapping(
    val date: Int,
    val amount: Int,
    val note: Int,
    val direction: Direction,
    val expenseId: Long?,
    val incomeId: Long?,
) {
    val valid get() = date >= 0 && amount >= 0 && setOf(date, amount, note).size == 3
}

internal fun Statement.directionFor(index: Int) = when (headers.getOrNull(index)?.lowercase()) {
    "debit", "ghi nợ" -> Direction.EXPENSE
    "credit", "ghi có" -> Direction.INCOME
    else -> Direction.SIGNED
}

internal fun Statement.mapping(categories: List<Category>): Mapping {
    fun find(vararg labels: String) = headers.indexOfFirst { it.lowercase() in labels }
    val amount = find("amount", "value", "số tiền", "debit", "credit", "ghi nợ", "ghi có")
    return Mapping(
        find("ngày", "ngày giao dịch", "date", "transaction date"), amount,
        find("description", "note", "memo", "nội dung", "mô tả", "ghi chú", "nội dung giao dịch"),
        directionFor(amount),
        categories.firstOrNull { it.type == TransactionType.EXPENSE }?.id,
        categories.firstOrNull { it.type == TransactionType.INCOME }?.id,
    )
}

internal enum class Issue { DATE, AMOUNT, CATEGORY, DUPLICATE }
internal data class PreviewRow(val number: Int, val transaction: Transaction? = null, val issue: Issue? = null)

private val dayFirst = DateTimeFormatter.ofPattern("d/M/uuuu").withResolverStyle(ResolverStyle.STRICT)
private val grouped = Regex("""[+-]?\d{1,3}([., ])\d{3}(?:\1\d{3})*""")
private val decimal = Regex("""[+-]?\d+(?:[.,]0{1,2})?""")

private fun parseAmount(value: String): Long? {
    val text = value.removeSuffix("₫").removeSuffix("đ").removeSuffix("VND").trim()
    return when {
        text.matches(grouped) -> text.filterNot { it in "., " }.toLongOrNull()
        text.matches(decimal) -> text.substringBefore('.').substringBefore(',').toLongOrNull()
        else -> null
    }
}

private fun parseDate(value: String, excel: Boolean): LocalDate? {
    val serial = if (excel) value.toDoubleOrNull() else null
    if (serial != null && serial in 61.0..2958465.0) return LocalDate.of(1899, 12, 30).plusDays(serial.toLong())
    val date = value.substringBefore(' ').substringBefore('T')
    return try {
        if (date.getOrNull(4) == '-') LocalDate.parse(date)
        else LocalDate.parse(date.replace('-', '/'), dayFirst)
    } catch (_: java.time.DateTimeException) { null }
}

private data class EntryKey(val day: LocalDate, val amount: Long, val type: TransactionType, val note: String)

internal fun Statement.preview(
    map: Mapping, categories: List<Category>, existing: List<Transaction>, zone: ZoneId,
): List<PreviewRow> {
    if (!map.valid) return emptyList()
    val seen = existing.mapTo(hashSetOf()) {
        EntryKey(Instant.ofEpochMilli(it.timestampEpochMillis).atZone(zone).toLocalDate(),
            it.amount, it.type, it.note.trim().lowercase())
    }
    return rows.mapIndexed { i, row ->
        val number = i + 2
        fun cell(index: Int) = row.getOrNull(index).orEmpty()
        val date = parseDate(cell(map.date), excel)?.takeIf { it.year in 1900..9999 }
            ?: return@mapIndexed PreviewRow(number, issue = Issue.DATE)
        val signed = parseAmount(cell(map.amount))
        val max = FinancialCalculator.MAX_AMOUNT
        if (signed == null || signed == 0L || signed !in -max..max) {
            return@mapIndexed PreviewRow(number, issue = Issue.AMOUNT)
        }
        val expense = map.direction == Direction.EXPENSE || (map.direction == Direction.SIGNED && signed < 0)
        val type = if (expense) TransactionType.EXPENSE else TransactionType.INCOME
        val id = if (expense) map.expenseId else map.incomeId
        val category = categories.find { it.id == id && it.type == type }
            ?: return@mapIndexed PreviewRow(number, issue = Issue.CATEGORY)
        val note = cell(map.note)
        val amount = kotlin.math.abs(signed)
        val fresh = seen.add(EntryKey(date, amount, type, note.lowercase()))
        PreviewRow(number, Transaction(
            type = type, categoryId = category.id, categoryName = category.name, categoryEmoji = category.emoji,
            note = note, amount = amount, paymentMethod = PaymentMethod.BANK_TRANSFER,
            timestampEpochMillis = date.atStartOfDay(zone).toInstant().toEpochMilli(),
        ), if (fresh) null else Issue.DUPLICATE)
    }
}
