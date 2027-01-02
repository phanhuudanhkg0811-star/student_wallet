package com.example.student_wallet.feature.transaction.statement

import com.example.student_wallet.core.domain.model.*
import com.example.student_wallet.feature.transaction.entry.FinancialCalculator
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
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
    val credit: Int = -1,
    val suggest: Boolean = false,
) {
    val valid get() = date >= 0 && amount >= 0 && setOf(date, amount, note).size == 3 &&
        (credit < 0 || credit !in setOf(date, amount, note))
}

internal enum class Issue { DATE, AMOUNT, CATEGORY, NOTE, DUPLICATE }
internal data class PreviewRow(val number: Int, val transaction: Transaction? = null, val issue: Issue? = null, val transfer: Boolean = false)

private val dayFirst = DateTimeFormatter.ofPattern("d/M/uuuu").withResolverStyle(ResolverStyle.STRICT)
private val grouped = Regex("""[+-]?\d{1,3}([., ])\d{3}(?:\1\d{3})*""")
private val decimal = Regex("""[+-]?\d+(?:[.,]0{1,2})?""")

private val groupedDecimal = Regex("""[+-]?\d{1,3}(?:\.\d{3})+,00?|[+-]?\d{1,3}(?:,\d{3})+\.00?""")
private val reportWholeAmount = Regex("""\d+|\d{1,3}(?:,\d{3})+""")
private val clock = DateTimeFormatter.ofPattern("H:mm[:ss]").withResolverStyle(ResolverStyle.STRICT)

internal fun parseAmount(value: String, currency: String?): Long? {
    val raw = value.trim().replace('−', '-').replace('\u00a0', ' ').replace('\u202f', ' ')
    val unsigned = raw.removeSuffix("₫").removeSuffix("đ").removeSuffix("VND").trim()
    val normalized = if (unsigned.startsWith('(') && unsigned.endsWith(')')) {
        val digits = unsigned.drop(1).dropLast(1).trim()
        if (digits.firstOrNull()?.isDigit() != true) return null
        "-$digits"
    } else unsigned
    val text = when (currency) {
        "USD" -> normalized.replaceFirst("$", "")
        "EUR" -> normalized.replaceFirst("€", "")
        else -> normalized
    }
    return when {
        text.matches(groupedDecimal) -> text.substring(0, maxOf(text.lastIndexOf('.'), text.lastIndexOf(',')))
            .filterNot { it in ".," }.toLongOrNull()
        text.matches(grouped) -> text.filterNot { it in "., " }.toLongOrNull()
        text.matches(decimal) -> text.substringBefore('.').substringBefore(',').toLongOrNull()
        else -> null
    }
}

private fun parseDate(value: String, excel: Boolean): LocalDateTime? {
    val serial = if (excel) value.toDoubleOrNull() else null
    if (serial != null && serial in 61.0..2958465.0) {
        return LocalDate.of(1899, 12, 30).atStartOfDay().plusSeconds(Math.round(serial * 86400))
    }
    val day = value.substringBefore(' ').substringBefore('T')
    return try {
        val date = when {
            day.getOrNull(4) == '/' && '-' !in day -> LocalDate.parse(day.replace('/', '-'))
            day.getOrNull(4) == '-' -> LocalDate.parse(day)
            '.' in day && '/' !in day && '-' !in day -> LocalDate.parse(day.replace('.', '/'), dayFirst)
            '-' in day && '/' !in day -> LocalDate.parse(day.replace('-', '/'), dayFirst)
            else -> LocalDate.parse(day, dayFirst)
        }
        if (day == value) date.atStartOfDay() else date.atTime(LocalTime.parse(value.drop(day.length + 1).trim(), clock))
    } catch (_: java.time.DateTimeException) { null }
}

private data class EntryKey(val day: LocalDate, val amount: Long, val type: TransactionType, val note: String)

// Date-only sources cannot distinguish two times. Personal reports have minute precision.
internal data class TransferKey(val day: LocalDate, val amount: Long, val type: TransactionType)

internal fun WalletMovement.transferKey(id: Long, zone: ZoneId): TransferKey? {
    if (reversedAt != null || target == null || (source != id && target != id)) return null
    return TransferKey(Instant.ofEpochMilli(timestamp).atZone(zone).toLocalDate(), amount,
        if (source == id) TransactionType.EXPENSE else TransactionType.INCOME)
}

internal class LedgerKeys(existing: List<Transaction>, zone: ZoneId, private val minutePrecision: Boolean,
    val transfers: Set<TransferKey> = emptySet()) {
    private val times = hashMapOf<EntryKey, MutableSet<Int>>()

    init {
        for (tx in existing) {
            val date = Instant.ofEpochMilli(tx.timestampEpochMillis).atZone(zone).toLocalDateTime()
            times.getOrPut(key(date, tx)) { hashSetOf() }.add(time(date))
        }
    }

    private fun key(date: LocalDateTime, tx: Transaction) =
        EntryKey(date.toLocalDate(), tx.amount, tx.type, tx.note.trim().lowercase())

    private fun time(date: LocalDateTime) = date.toLocalTime().toSecondOfDay() / if (minutePrecision) 60 else 1

    fun checker(): (LocalDateTime, Transaction, Boolean) -> Boolean {
        val batch = hashMapOf<EntryKey, MutableSet<Int>>()
        return { date, tx, hasTime ->
            val key = key(date, tx)
            val at = if (hasTime) time(date) else -1
            val stored = times[key]
            val added = batch.getOrPut(key) { hashSetOf() }
            val duplicate = (stored != null && (at == -1 || at in stored)) ||
                (at == -1 && added.isNotEmpty()) || -1 in added || at in added
            if (!duplicate) added.add(at)
            duplicate
        }
    }
}

internal fun Statement.preview(
    map: Mapping, categories: List<Category>, existing: List<Transaction>, zone: ZoneId,
    categoryOverrides: Map<Int, Long> = emptyMap(),
) = preview(map, categories, LedgerKeys(existing, zone, reportCurrency != null), zone, categoryOverrides)

internal fun Statement.preview(
    map: Mapping, categories: List<Category>, keys: LedgerKeys, zone: ZoneId,
    categoryOverrides: Map<Int, Long> = emptyMap(),
): List<PreviewRow> {
    if (!map.valid) return emptyList()
    val duplicate = keys.checker()
    val report = reportCurrency != null
    val protectedAmountPrefix = if (excel) null else when (reportCurrency) {
        "USD" -> "'+\$"
        "EUR" -> "'+€"
        else -> null
    }
    // Cache consecutive values without building another file-sized index.
    var lastDate: String? = null
    var parsedDate: LocalDateTime? = null
    var lastAmount: String? = null
    var parsedAmount: Long? = null
    return rows.mapIndexed { i, row ->
        val number = i + if (report) 5 else 2 + headerIndex
        fun cell(index: Int) = row.getOrNull(index).orEmpty()
        val rawDate = cell(map.date)
        if (rawDate != lastDate) {
            lastDate = rawDate
            parsedDate = parseDate(rawDate, excel)?.takeIf { it.year in 1900..9999 }
        }
        val date = parsedDate ?: return@mapIndexed PreviewRow(number, issue = Issue.DATE)
        val rawAmount = cell(map.amount)
        if (rawAmount != lastAmount) {
            lastAmount = rawAmount
            // Undo CSV formula protection only for a complete signed income amount from the report writer.
            val amount = if (protectedAmountPrefix != null && rawAmount.startsWith(protectedAmountPrefix) &&
                reportWholeAmount.matches(rawAmount.substring(protectedAmountPrefix.length))
            ) rawAmount.drop(1) else rawAmount
            parsedAmount = parseAmount(amount, reportCurrency)
        }
        val signed = if (map.credit < 0) parsedAmount else {
            fun side(raw: String) = if (raw.isBlank() || raw == "-") 0L else parseAmount(raw, null)
            val debit = side(rawAmount)
            val credit = side(cell(map.credit))
            when {
                debit == null || credit == null -> null
                debit == 0L && credit > 0L -> credit
                credit == 0L && debit != 0L -> -kotlin.math.abs(debit)
                else -> null
            }
        }
        val max = FinancialCalculator.MAX_AMOUNT
        if (signed == null || signed == 0L || signed !in -max..max) {
            return@mapIndexed PreviewRow(number, issue = Issue.AMOUNT)
        }
        val expense = if (map.credit >= 0) signed < 0 else map.direction == Direction.EXPENSE || (map.direction == Direction.SIGNED && signed < 0)
        val type = if (expense) TransactionType.EXPENSE else TransactionType.INCOME
        val id = if (expense) map.expenseId else map.incomeId
        val category = categories.find { it.type == type && if (report) it.name == cell(2) else it.id == id }
            ?: return@mapIndexed PreviewRow(number, issue = Issue.CATEGORY)
        val note = cell(map.note).let { if (report && it == "-") "" else it }
        if (note.length > 500) return@mapIndexed PreviewRow(number, issue = Issue.NOTE)
        val payment = if (!report) PaymentMethod.BANK_TRANSFER else when (cell(3)) {
            "Tiền mặt" -> PaymentMethod.CASH
            "Chuyển khoản" -> PaymentMethod.BANK_TRANSFER
            "MoMo" -> PaymentMethod.MOMO
            else -> PaymentMethod.OTHER
        }
        val zonedDate = date.atZone(zone)
        val mappedTransaction = Transaction(
            type = type, categoryId = category.id, categoryName = category.name, categoryEmoji = category.emoji,
            note = note, amount = kotlin.math.abs(signed), paymentMethod = payment,
            timestampEpochMillis = zonedDate.toInstant().toEpochMilli(),
        )
        val overrideId = categoryOverrides[number]
        val effectiveCategory = when {
            overrideId != null -> categories.find { it.id == overrideId && it.type == type }
                ?: return@mapIndexed PreviewRow(number, mappedTransaction, Issue.CATEGORY)
            map.suggest && !report -> com.example.student_wallet.feature.transaction.entry.CategorySuggester
                .suggest(note, type, categories) ?: category
            else -> category
        }
        val tx = if (effectiveCategory == category) mappedTransaction else mappedTransaction.copy(
            categoryId = effectiveCategory.id,
            categoryName = effectiveCategory.name,
            categoryEmoji = effectiveCategory.emoji,
        )
        val timed = ':' in rawDate || (excel && date.toLocalTime() != LocalTime.MIDNIGHT)
        val transfer = TransferKey(zonedDate.toLocalDate(), tx.amount, tx.type) in keys.transfers
        PreviewRow(number, tx, if (duplicate(zonedDate.toLocalDateTime(), tx, timed) || transfer) Issue.DUPLICATE else null, transfer)
    }
}
