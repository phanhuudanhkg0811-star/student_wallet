package com.example.student_wallet.feature.assistant.domain

/**
 * "tháng đó", "cùng kỳ ấy": the period of the figure just shown. It is written out before anything reads the sentence, so
 * every kind of question understands it. Without a figure to point at, or one of another length, the words stay as typed.
 */
internal object PeriodReference {
    fun expand(raw: String, period: Period?): String {
        val unit = when (period) {
            Period.ThisMonth, Period.LastMonth -> "tháng"
            Period.ThisWeek, Period.LastWeek -> "tuần"
            Period.Today, Period.Yesterday -> "hôm|bữa|ngày"
            else -> return raw
        }
        return Regex("""(?iu)(?<!\p{L})(?:cùng |cung |vẫn |van |cũng |cung )?(?:$unit|kỳ|kì|ky|${unit.fold()}) (?:đó|ấy|do|ay|vừa hỏi|vua hoi|vừa rồi xem)(?!\p{L})""")
            .replace(raw, period.label())
    }

    private fun String.fold() = com.example.student_wallet.feature.assistant.data.rules.FoldedText.fold(this)
}
