package com.example.student_wallet.core.domain.payment

/**
 * Pure-Kotlin sanitized prefill payload handed from offline `:feature:group` settlements
 * to F22 (`:feature:scanner` `ScannerRoutes.debtRequest`) through `:app`.
 */
data class VietQrPrefillDraft(
    val amount: Long,
    val note: String,
) {
    companion object {
        const val MAX_NOTE_LENGTH = 50

        fun fromSettlement(
            groupName: String,
            fromName: String,
            toName: String,
            amount: Long,
        ): VietQrPrefillDraft? {
            if (amount <= 0L) return null
            val raw = "${groupName.trim()} ${fromName.trim()} tra ${toName.trim()}"
            val sanitized = raw
                .replace(Regex("[\\r\\n\\t]+"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
                .let { if (it.length <= MAX_NOTE_LENGTH) it else truncateSafely(it, MAX_NOTE_LENGTH) }
            return VietQrPrefillDraft(amount = amount, note = sanitized)
        }

        private fun truncateSafely(text: String, maxLength: Int): String {
            if (text.length <= maxLength) return text
            val cut = if (Character.isHighSurrogate(text[maxLength - 1])) maxLength - 1 else maxLength
            return text.substring(0, cut).trimEnd()
        }
    }
}
