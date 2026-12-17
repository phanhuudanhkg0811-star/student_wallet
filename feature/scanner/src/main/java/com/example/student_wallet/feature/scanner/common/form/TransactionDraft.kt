package com.example.student_wallet.feature.scanner.common.form

import com.example.student_wallet.core.domain.model.AmountPolicy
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
    INVALID_AMOUNT("Nhập số tiền nguyên từ 1 đến 999.000.000 đ. Có thể dùng dấu phân cách hàng nghìn."),
    MISSING_CATEGORY("Hãy chọn danh mục."),
}

object TransactionDrafts {

    const val MAX_AMOUNT = AmountPolicy.MAX_AMOUNT
    private val groupedAmount = Regex("""0*[0-9]{1,3}([., ])[0-9]{3}(?:\1[0-9]{3})*""")
    private val currencySuffixes = listOf("đ", "₫", "VND")

    /** Normalizes whole VND amounts and preserves unrecognized input for correction. */
    fun sanitizeAmountText(input: String): String {
        val trimmed = input.trim()
        val suffix = currencySuffixes.firstOrNull { trimmed.endsWith(it, ignoreCase = true) }
        val number = trimmed.dropLast(suffix?.length ?: 0).trimEnd()
            .replace('\u00A0', ' ').replace('\u202F', ' ')
        return when {
            number.all { it in '0'..'9' } -> number.trimStart('0')
            groupedAmount.matches(number) -> number.filter { it in '0'..'9' }.trimStart('0')
            else -> input
        }
    }

    fun parseAmount(amountText: String): Long? =
        sanitizeAmountText(amountText).takeIf { text -> text.all { it in '0'..'9' } }
            ?.let(AmountPolicy::parsePositive)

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
