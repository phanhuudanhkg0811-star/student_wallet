package com.example.student_wallet.feature.budget.banklistener

import com.example.student_wallet.core.domain.payment.PaymentCodes
import com.example.student_wallet.feature.budget.BudgetEngine

import java.security.MessageDigest
import java.text.Normalizer

enum class BankDirection { INCOME, EXPENSE }
data class BankDraft(val amount: Long, val direction: BankDirection, val note: String, val fingerprint: String)

/** Conservative parser for explicit VND debit/credit messages. Unknown/ambiguous input needs manual entry. */
object BankNotificationParser {
    private val amountPattern = Regex("(?:([+-])\\s*)?(\\d[\\d.,]*)(?:\\s*)(VND|VNĐ|đ)(?![\\p{L}])", RegexOption.IGNORE_CASE)
    fun parse(packageName: String, text: String, allowedPackages: Set<String>, notificationKey: String): BankDraft? {
        if (packageName !in allowedPackages || text.length > 8000) return null
        val normalized = Normalizer.normalize(text.replace('đ', 'd').replace('Đ', 'D'), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "").lowercase()
        if (Regex("\\b(otp|xac thuc|khuyen mai|uu dai)\\b").containsMatchIn(normalized)) return null
        val matches = amountPattern.findAll(text).toList()
        val signed = matches.filter { it.groupValues[1].isNotEmpty() }
        val candidate = if (signed.size == 1) signed.single() else if (matches.size == 1) matches.single() else return null
        val rawAmount = candidate.groupValues[2]
        if (!Regex("(?:\\d+|\\d{1,3}(?:,\\d{3})+|\\d{1,3}(?:\\.\\d{3})+)").matches(rawAmount)) return null
        val amount = rawAmount.filter(Char::isDigit).toLongOrNull() ?: return null
        if (amount !in 1..BudgetEngine.MAX_AMOUNT) return null
        val debit = Regex("\\b(giam|ghi no|thanh toan)\\b").containsMatchIn(normalized)
        val credit = Regex("\\b(tang|ghi co|nhan tien)\\b").containsMatchIn(normalized)
        val sign = candidate.groupValues[1]
        val direction = when {
            sign == "-" && !credit -> BankDirection.EXPENSE
            sign == "+" && !debit -> BankDirection.INCOME
            sign.isEmpty() && debit && !credit -> BankDirection.EXPENSE
            sign.isEmpty() && credit && !debit -> BankDirection.INCOME
            else -> return null
        }
        val note = text.substringAfter(Regex("(?:noi dung|nội dung|ND)\\s*:", RegexOption.IGNORE_CASE).find(text)?.value ?: "\u0000", "").trim().takeSafeChars(500)
        val hash = MessageDigest.getInstance("SHA-256").digest("$packageName|$notificationKey|${text.trim()}".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        // Keep just the reference for QR credits, including banks without an ND: label.
        val reference = if (direction == BankDirection.INCOME) PaymentCodes.extract(text) else null
        val safeNote = if (direction == BankDirection.INCOME && reference == null && PaymentCodes.extract(note) != null) "" else note
        // Money out keeps its note, and gains the reference when the bank printed it elsewhere.
        val expenseReference = if (direction == BankDirection.EXPENSE) PaymentCodes.extractExpense(text) else null
        val expenseNote = if (expenseReference == null || expenseReference in note.uppercase()) safeNote
            else "$expenseReference $safeNote".trim()
        return BankDraft(amount, direction, reference ?: expenseNote, hash)
    }

    internal fun combineNotificationText(title: CharSequence?, body: CharSequence?): String? {
        val cleanTitle = title?.toString()?.trim().orEmpty()
        val cleanBody = body?.toString()?.trim().orEmpty()
        if (cleanBody.isEmpty()) return cleanTitle.takeIf { it.isNotEmpty() }
        if (cleanTitle.isEmpty() || cleanBody.contains(cleanTitle, ignoreCase = true)) return cleanBody
        return "$cleanTitle. $cleanBody"
    }
}

internal fun String.takeSafeChars(maxChars: Int): String {
    if (length <= maxChars) return this
    val end = if (maxChars > 0 && Character.isHighSurrogate(this[maxChars - 1])) maxChars - 1 else maxChars
    return substring(0, end)
}
