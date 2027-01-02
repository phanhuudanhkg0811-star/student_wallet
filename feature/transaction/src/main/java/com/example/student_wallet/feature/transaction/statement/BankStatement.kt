package com.example.student_wallet.feature.transaction.statement

import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.TransactionType
import java.text.Normalizer

private fun String.key() = Normalizer.normalize(lowercase().replace('đ', 'd'), Normalizer.Form.NFD)
    .replace(Regex("\\p{M}+"), "").replace(Regex("[^a-z0-9]+"), " ").trim()

private val banks = mapOf(
    "Vietcombank" to "vietcombank|vietcom bank|vcb",
    "MB Bank" to "mbbank|mb bank|ngan hang quan doi",
    "Techcombank" to "techcombank|tcb",
    "BIDV" to "bidv",
    "VietinBank" to "vietinbank|vietin bank",
    "ACB" to "acb|ngan hang a chau",
    "TPBank" to "tpbank|tp bank",
    "VPBank" to "vpbank|vp bank",
    "Agribank" to "agribank",
    "Sacombank" to "sacombank",
)

private val dateLabels = listOf("ngay giao dich", "ngay hach toan", "ngay gd", "transaction date", "posting date", "trans date", "txn date", "thoi gian", "ngay", "date")
private val moneyLabels = listOf("so tien", "amount", "value", "transaction amount", "so tien giao dich")
private val outLabels = listOf("debit", "ghi no", "phat sinh no", "tien ra", "so tien ghi no", "chi", "withdrawal", "no")
private val inLabels = listOf("credit", "ghi co", "phat sinh co", "tien vao", "so tien ghi co", "thu", "deposit", "co")
private val noteLabels = listOf("description", "note", "memo", "noi dung", "mo ta", "ghi chu", "noi dung giao dich", "dien giai", "details", "transaction details", "remark", "remarks")

private fun String.matchesLabel(labels: List<String>): Boolean =
    labels.any { this == it || startsWith("$it ") && (it.length > 3 || substringAfter(' ') in listOf("vnd","debit","credit","date")) }

private fun List<String>.column(labels: List<String>) = indexOfFirst { it.key().matchesLabel(labels) }

private val nonPrincipal = Regex("\\b(balance|du|phi|fee)\\b")
private fun List<String>.amountColumn() = indexOfFirst {
    val key = it.key()
    key.matchesLabel(moneyLabels) && !nonPrincipal.containsMatchIn(key)
}

internal fun List<String>.isBankHeader() = column(dateLabels) >= 0 &&
    (amountColumn() >= 0 || column(outLabels + inLabels) >= 0)

internal fun Statement.directionFor(index: Int) = when {
    headers.getOrNull(index)?.key()?.matchesLabel(outLabels) == true -> Direction.EXPENSE
    headers.getOrNull(index)?.key()?.matchesLabel(inLabels) == true -> Direction.INCOME
    else -> Direction.SIGNED
}

internal fun Statement.mapping(categories: List<Category>): Mapping {
    val outIndex = headers.column(outLabels)
    val inIndex = headers.column(inLabels)
    val split = outIndex >= 0 && inIndex >= 0
    val amount = if (split) outIndex else headers.amountColumn().takeIf { it >= 0 } ?: maxOf(inIndex, outIndex)
    return Mapping(headers.column(dateLabels), amount, headers.column(noteLabels),
        if (split) Direction.SIGNED else directionFor(amount),
        categories.firstOrNull { it.type == TransactionType.EXPENSE }?.id,
        categories.firstOrNull { it.type == TransactionType.INCOME }?.id,
        credit = if (split) inIndex else -1)
}

internal fun bankStatement(table: List<List<String>>, excel: Boolean): Statement {
    require(table.size >= 2)
    // Only scan the preamble. A transfer description can mention an unrelated bank.
    val start = table.take(40).indexOfFirst { row ->
        row.isBankHeader()
    }.coerceAtLeast(0)
    val header = table[start]
    require(header.size >= 2)
    val before = table.take(start)
    val text = before.flatten().joinToString(" ").key()
    val bank = banks.entries.singleOrNull { Regex("\\b(${it.value})\\b").containsMatchIn(text) }?.key
    val data = table.drop(start + 1)
    val footer = data.takeLast(8).takeLastWhile {
        it.firstOrNull { cell -> cell.isNotBlank() }?.substringBefore(':')?.key() in listOf("so du cuoi ky", "closing balance", "tong cong", "total")
    }
    fun balance(lines: List<List<String>>, labels: List<String>): Long? {
        val row = lines.firstOrNull { it.any { cell -> cell.substringBefore(':').key() in labels } } ?: return null
        val label = row.indexOfFirst { it.substringBefore(':').key() in labels }
        val amount = row[label].substringAfter(':', "").trim().ifEmpty {
            row.drop(label + 1).firstOrNull { it.isNotBlank() } ?: return null
        }
        return parseAmount(amount, null)
    }
    val rows = data.dropLast(footer.size).map { row ->
        if (row.size <= header.size) row else {
            require(row.drop(header.size).all { it.isBlank() })
            row.take(header.size)
        }
    }
    require(rows.size in 1 until MAX_ROWS)
    return Statement(header, rows, excel, bank = bank, headerIndex = start,
        opening = balance(before, listOf("so du dau ky","opening balance")),
        closing = balance(footer, listOf("so du cuoi ky","closing balance")))
}

internal fun Statement.balanceDelta(rows: List<PreviewRow>): Long? {
    if (closing == null || opening == null || rows.size != this.rows.size) return null
    var sum = java.math.BigInteger.valueOf(opening)
    for (row in rows) {
        val tx = row.transaction ?: return null
        sum += java.math.BigInteger.valueOf(if (tx.type == TransactionType.INCOME) tx.amount else -tx.amount)
    }
    return (sum - java.math.BigInteger.valueOf(closing)).toString().toLongOrNull()
}
