package com.example.student_wallet.feature.scanner.common.form

import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType

/** Editable values of a transaction before it is saved. */
data class TransactionDraft(
    val amountText: String = "",
    val type: TransactionType = TransactionType.EXPENSE,
    val categoryId: Long? = null,
    val note: String = "",
    val paymentMethod: PaymentMethod = PaymentMethod.CASH,
    val timestampEpochMillis: Long = 0L,
)

enum class DraftError(val message: String) {
    INVALID_AMOUNT("Số tiền phải lớn hơn 0 và không quá 999.000.000 đ."),
    MISSING_CATEGORY("Hãy chọn danh mục."),
}

object TransactionDrafts {

    const val MAX_AMOUNT = 999_000_000L
    private const val MAX_AMOUNT_DIGITS = 12

    /** Keeps only the digits the amount field may hold, without leading zeros. */
    fun sanitizeAmountText(input: String): String =
        input.filter { it in '0'..'9' }.trimStart('0').take(MAX_AMOUNT_DIGITS)

    fun parseAmount(amountText: String): Long? =
        amountText.toLongOrNull()?.takeIf { it in 1..MAX_AMOUNT }

    fun selectedCategory(draft: TransactionDraft, categories: List<Category>): Category? =
        categories.firstOrNull { it.id == draft.categoryId && it.type == draft.type }

    fun validate(draft: TransactionDraft, categories: List<Category>): DraftError? = when {
        parseAmount(draft.amountText) == null -> DraftError.INVALID_AMOUNT
        selectedCategory(draft, categories) == null -> DraftError.MISSING_CATEGORY
        else -> null
    }

    /** Returns null while [validate] still reports an error. */
    fun toTransaction(
        draft: TransactionDraft,
        categories: List<Category>,
        receiptImagePath: String? = null,
    ): Transaction? {
        val amount = parseAmount(draft.amountText) ?: return null
        val category = selectedCategory(draft, categories) ?: return null
        return Transaction(
            amount = amount,
            type = draft.type,
            categoryId = category.id,
            categoryName = category.name,
            categoryEmoji = category.emoji,
            note = draft.note.trim(),
            paymentMethod = draft.paymentMethod,
            timestampEpochMillis = draft.timestampEpochMillis,
            receiptImagePath = receiptImagePath,
        )
    }
}
