package com.example.student_wallet.feature.assistant.ui

internal enum class DraftAmountError {
    EMPTY,
    INVALID_FORMAT,
    TOO_MANY_DIGITS,
    OUT_OF_RANGE,
}

internal data class DraftAmountInput private constructor(
    val amount: Long?,
    val error: String?,
    val errorKind: DraftAmountError? = null,
) {
    companion object {
        private val format = Regex(
            """([0-9]{1,3}(?:\.[0-9]{3})++|[0-9]+)(?:\p{Zs}*(?:đ|₫|VND))?""",
            RegexOption.IGNORE_CASE,
        )
        internal val maxDigits = AssistantDefaults.MAX_AMOUNT.toString().length

        fun parse(raw: String): DraftAmountInput {
            val text = raw.trim()
            if (text.isEmpty()) return invalid(DraftAmountError.EMPTY)

            val number = format.matchEntire(text)?.groupValues?.get(1)
                ?: return invalid(DraftAmountError.INVALID_FORMAT)
            val digits = number.replace(".", "")
            if (digits.length > maxDigits) return invalid(DraftAmountError.TOO_MANY_DIGITS)

            val amount = digits.toLong()
            if (amount !in 1L..AssistantDefaults.MAX_AMOUNT) {
                return invalid(DraftAmountError.OUT_OF_RANGE)
            }
            return DraftAmountInput(amount, null, null)
        }

        private fun invalid(kind: DraftAmountError) = DraftAmountInput(null, kind.name, kind)
    }
}
