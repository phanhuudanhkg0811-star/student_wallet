package com.example.student_wallet.feature.transaction.entry

import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.payment.VietnameseText
import java.util.Locale

data class TransactionDraft(
    val original: Transaction? = null,
    val expression: String = "",
    val type: TransactionType = TransactionType.EXPENSE,
    val categoryId: Long? = null,
    val paymentMethod: PaymentMethod = PaymentMethod.CASH,
    val timestamp: Long,
    val note: String = "",
    private val initialTimestamp: Long = timestamp,
    val walletId: Long = original?.walletId ?: 0L,
) {
    val hasUnsavedChanges: Boolean
        get() = expression != (original?.amount?.toString().orEmpty()) ||
            note != original?.note.orEmpty() ||
            type != (original?.type ?: TransactionType.EXPENSE) ||
            categoryId != original?.categoryId || walletId != (original?.walletId ?: 0L) ||
            paymentMethod != (original?.paymentMethod ?: PaymentMethod.CASH) ||
            timestamp != (original?.timestampEpochMillis ?: initialTimestamp)

    fun transaction(categories: List<Category>): Transaction {
        val amount = FinancialCalculator.amount(expression)
        val category = categories.firstOrNull { it.id == categoryId && it.type == type }
            ?: throw MissingCategoryException()
        return Transaction(
            id = original?.id ?: 0,
            walletId = walletId,
            amount = amount,
            type = type,
            categoryId = category.id,
            categoryName = category.name,
            categoryEmoji = category.emoji,
            note = note.trim(),
            paymentMethod = paymentMethod,
            timestampEpochMillis = timestamp,
            receiptImagePath = original?.receiptImagePath,
        )
    }

    companion object {
        fun from(transaction: Transaction) = TransactionDraft(
            original = transaction, expression = transaction.amount.toString(), type = transaction.type,
            categoryId = transaction.categoryId, paymentMethod = transaction.paymentMethod,
            timestamp = transaction.timestampEpochMillis, note = transaction.note,
        )
    }
}

class MissingCategoryException : IllegalArgumentException()

/** Suggestions use the shared categories, never hard-coded database IDs. */
object CategorySuggester {
    private val rules = listOf(
        "Trợ cấp / Lương" to listOf("luong", "tro cap", "hoc bong", "thuong"),
        "Di chuyển" to listOf("grab", "xe buyt", "xang", "gui xe", "taxi"),
        "Đi chợ / Mua sắm" to listOf("winmart", "sieu thi", "bach hoa", "mua sam", "shopee"),
        "Ăn uống" to listOf("com", "bun", "pho", "cafe", "ca phe", "an sang", "an trua", "an toi", "tra sua"),
        "Tiền trọ & điện nước" to listOf("tien tro", "tien dien", "tien nuoc", "tien phong"),
        "Học tập" to listOf("hoc phi", "sach", "photocopy", "van phong pham"),
        "Giải trí" to listOf("xem phim", "cinema", "game", "karaoke", "netflix"),
    )

    fun suggest(note: String, type: TransactionType, categories: List<Category>): Category? {
        val words = " " + VietnameseText.removeDiacritics(note.lowercase(Locale.ROOT))
            .replace(Regex("[^a-z0-9]+"), " ").trim() + " "
        return rules.firstNotNullOfOrNull { (name, terms) ->
            categories.firstOrNull { category ->
                category.type == type && category.name == name && terms.any { " $it " in words }
            }
        }
    }
}
