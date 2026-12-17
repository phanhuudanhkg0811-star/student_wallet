package com.example.student_wallet.feature.assistant.ui

import com.example.student_wallet.core.domain.format.MoneyFormatter

internal data class DraftAmountInput private constructor(val amount: Long?, val error: String?) {
    companion object {
        private val format = Regex(
            """([0-9]{1,3}(?:\.[0-9]{3})++|[0-9]+)(?:\p{Zs}*(?:đ|₫|VND))?""",
            RegexOption.IGNORE_CASE,
        )
        private val maxDigits = AssistantDefaults.MAX_AMOUNT.toString().length

        fun parse(raw: String): DraftAmountInput {
            val text = raw.trim()
            if (text.isEmpty()) return invalid("Vui lòng nhập số tiền.")

            val number = format.matchEntire(text)?.groupValues?.get(1)
                ?: return invalid("Nhập số tiền nguyên bằng đồng, ví dụ 68000 hoặc 68.000 đ.")
            val digits = number.replace(".", "")
            if (digits.length > maxDigits) return invalid("Số tiền được nhập tối đa $maxDigits chữ số.")

            val amount = digits.toLong()
            if (amount !in 1L..AssistantDefaults.MAX_AMOUNT) {
                val limit = MoneyFormatter.format(AssistantDefaults.MAX_AMOUNT)
                return invalid("Số tiền phải lớn hơn 0 và không quá $limit.")
            }
            return DraftAmountInput(amount, null)
        }

        private fun invalid(error: String) = DraftAmountInput(null, error)
    }
}
