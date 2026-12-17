package com.example.student_wallet.feature.assistant.data.cloud

import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.feature.assistant.data.rules.CategoryKeywordMatcher
import com.example.student_wallet.feature.assistant.data.rules.FoldedText
import com.example.student_wallet.feature.assistant.data.rules.PhraseSet
import com.example.student_wallet.feature.assistant.data.rules.RuleBasedIntentParser
import com.example.student_wallet.feature.assistant.data.rules.VietnameseAmountParser
import com.example.student_wallet.feature.assistant.data.rules.VietnameseDateParser
import com.example.student_wallet.feature.assistant.domain.AssistantIntent
import com.example.student_wallet.feature.assistant.domain.Period
import com.example.student_wallet.feature.assistant.domain.AnalysisKind

/** Validates the fields that control local reads and drafts using evidence in the current sentence. */
internal object GroundedIntent {
    private val parser = RuleBasedIntentParser()

    fun validate(intent: AssistantIntent, raw: String, categoryNames: List<String>): AssistantIntent {
        if (intent is AssistantIntent.Unknown) return intent

        val text = FoldedText(raw)
        val local = parser.parseText(raw, categoryNames).intent
        val periodMatches = VietnameseDateParser.findPeriods(text)
        val periods = periodMatches.map { it.period }
        val unknown = AssistantIntent.Unknown(raw)
        val category = CategoryKeywordMatcher.match(text, categoryNames)
        return when (intent) {
            is com.example.student_wallet.feature.assistant.domain.GuidedRequest -> intent // Every fragment was checked by GuidedRequestMapper.
            is AssistantIntent.Report -> {
                val requested = periods.singleOrNull() ?: Period.ThisMonth
                val evidence = when (intent.kind) {
                    AnalysisKind.CASH_FLOW -> Regex("""\b(?:thu.+chi|vao.+ra|du ra|am hay du|thu chi|rong)\b""")
                    AnalysisKind.INSIGHTS -> Regex("""\b(?:do dau|nguyen nhan|keo .+ len|doi len|phinh|tang|giam|bien dong)\b""")
                    AnalysisKind.FORECAST -> Regex("""\b(?:cuoi thang|cam cu|tru duoc|keo dai|du dung|se con|con lai moi ngay)\b""")
                    AnalysisKind.UNUSUAL -> Regex("""\b(?:la thuong|khac la|vuot xa|khac han|bat thuong|dot bien|ngoai le)\b""")
                }
                intent.takeIf {
                    periods.size <= 1 && requested == intent.period &&
                        (it.kind == AnalysisKind.CASH_FLOW || requested == Period.ThisMonth) &&
                        VietnameseAmountParser.find(text) == null && category == null &&
                        !UNSUPPORTED_DATE.containsMatchIn(text.folded) && evidence.containsMatchIn(text.folded)
                } ?: unknown
            }
            AssistantIntent.PlanBudget -> intent.takeIf {
                periods.isEmpty() && category == null && VietnameseAmountParser.find(text) == null &&
                    !UNSUPPORTED_DATE.containsMatchIn(text.folded) &&
                    Regex("""\b(?:thang sau|thang toi|thang tiep theo)\b""").containsMatchIn(text.folded) &&
                    Regex("""\b(?:ngan sach|chi tieu|thu nhap|han muc)\b""").containsMatchIn(text.folded)
            } ?: unknown
            is AssistantIntent.AddTransaction ->
                if (intent.categoryName != null && intent.categoryName !in categoryNames) unknown
                else validateTransaction(intent, local, text, periods) ?: unknown
            is AssistantIntent.SpendingQuery ->
                intent.takeIf { validSpending(it, local, text, periods, category) } ?: unknown
            is AssistantIntent.TopCategories ->
                intent.takeIf {
                    local is AssistantIntent.TopCategories && FINANCE.matches(text) && category == null &&
                        !UNSUPPORTED_DATE.containsMatchIn(text.folded) &&
                        it.period == periods.singleOrNull() && it.limit == local.limit
                } ?: unknown
            is AssistantIntent.ComparePeriods ->
                intent.takeIf {
                    local is AssistantIntent.ComparePeriods && periods.size == 2 &&
                        !UNSUPPORTED_DATE.containsMatchIn(text.folded) &&
                        (FINANCE.matches(text) || isBareComparison(text, periodMatches.map { it.start until it.endExclusive })) &&
                        it.current == local.current && it.previous == local.previous &&
                        it.current != it.previous && validCategory(it.categoryName, category, text)
                } ?: unknown
            is AssistantIntent.RecentTransactions ->
                intent.takeIf {
                    local is AssistantIntent.RecentTransactions && TRANSACTIONS.matches(text) &&
                        category == null && !UNSUPPORTED_DATE.containsMatchIn(text.folded) &&
                        periods.isEmpty() && it.limit == local.limit
                } ?: unknown
            AssistantIntent.Help -> if (local == AssistantIntent.Help) intent else unknown
            is AssistantIntent.Unknown -> intent
        }
    }

    private fun validateTransaction(
        proposed: AssistantIntent.AddTransaction,
        local: AssistantIntent,
        text: FoldedText,
        periods: List<Period>,
    ): AssistantIntent.AddTransaction? {
        val draft = local as? AssistantIntent.AddTransaction ?: return null
        val amount = VietnameseAmountParser.find(text) ?: return null
        val remainder = text.original.replaceRange(amount.start, amount.endExclusive, " ")
        if (amount.amount != proposed.amount || VietnameseAmountParser.find(remainder) != null) return null
        val day = VietnameseDateParser.findDayOffset(text)
        if (UNSUPPORTED_DATE.containsMatchIn(text.folded) || periods.size > 1 ||
            (day == null && periods.isNotEmpty()) ||
            (day != null && VietnameseDateParser.findDayOffset(text.original.replaceRange(day.start, day.endExclusive, " ")) != null)
        ) return null
        if (proposed.type != draft.type || proposed.paymentMethod != draft.paymentMethod ||
            proposed.dayOffset != draft.dayOffset ||
            (draft.categoryName != null && proposed.categoryName != null && proposed.categoryName != draft.categoryName)
        ) return null
        val note = proposed.note.takeIf { it.isNotBlank() && text.original.contains(it, ignoreCase = true) }
            ?: draft.note.takeIf { it.isNotBlank() && text.original.contains(it, ignoreCase = true) }
            ?: text.original.trim().take(MAX_NOTE_LENGTH)
        return draft.copy(note = note.take(MAX_NOTE_LENGTH), categoryName = draft.categoryName ?: proposed.categoryName)
    }

    private fun validSpending(
        proposed: AssistantIntent.SpendingQuery,
        local: AssistantIntent,
        text: FoldedText,
        periods: List<Period>,
        category: String?,
    ): Boolean {
        if (UNSUPPORTED_DATE.containsMatchIn(text.folded) || BALANCE.matches(text) ||
            !validCategory(proposed.categoryName, category, text)
        ) return false
        val period = periods.singleOrNull() ?: when {
            periods.isNotEmpty() -> return false
            SINCE_MONTH_START.matches(text) -> Period.ThisMonth
            SINCE_WEEK_START.matches(text) -> Period.ThisWeek
            else -> return false
        }
        if (proposed.period != period) return false

        val incoming = INCOME.matches(text) || CategoryKeywordMatcher.hasIncomeKeyword(text)
        val outgoing = EXPENSE.matches(text)
        if (incoming && outgoing) return false
        val type = when {
            local is AssistantIntent.SpendingQuery && incoming -> TransactionType.INCOME
            local is AssistantIntent.SpendingQuery && (outgoing || category != null) -> TransactionType.EXPENSE
            (local is AssistantIntent.Unknown || local is AssistantIntent.SpendingQuery) &&
                INFLOW.matches(text) -> TransactionType.INCOME
            (local is AssistantIntent.Unknown || local is AssistantIntent.SpendingQuery) &&
                OUTFLOW.matches(text) -> TransactionType.EXPENSE
            else -> return false
        }
        return proposed.type == type
    }

    private fun validCategory(proposed: String?, expected: String?, text: FoldedText): Boolean =
        proposed == expected && (expected != null || !CATEGORY_FILTER.containsMatchIn(text.folded))

    private fun isBareComparison(text: FoldedText, periods: List<IntRange>): Boolean {
        var remaining = text.original
        for (period in periods.asReversed()) remaining = remaining.replaceRange(period, " ")
        val words = FoldedText.fold(remaining).trim().trimEnd('?').trim()
        return BARE_COMPARISON.matches(words)
    }

    private const val MAX_NOTE_LENGTH = 100
    private val CATEGORY_FILTER = Regex("""\b(?:chi(?: tieu| phi)?\s+(?:cho|vao)|xai\s+(?:cho|vao)|tien\s+cho|khoan\s+cho|danh muc)\s+(?!(?:nao|gi)\b)\w""")
    private val UNSUPPORTED_DATE = Regex("""\b(?:ngay\s*\d{1,2}|thang\s*\d{1,2}|nam\s*(?:nay|ngoai|truoc|\d{4})|thu\s*[2-7]|chu nhat|cuoi tuan|ngay mai|hom sau|\d{1,2}\s*/\s*\d{1,2})\b""")
    private val BARE_COMPARISON = Regex("""(?:so voi|so vs|so sanh(?:\s+voi)?)(?:\s+(?:thi sao|the nao))?""")
    private val SINCE_MONTH_START = PhraseSet("từ đầu tháng", "kể từ đầu tháng")
    private val SINCE_WEEK_START = PhraseSet("từ đầu tuần", "kể từ đầu tuần")
    private val INFLOW = PhraseSet("tiền chảy vào", "dòng tiền vào", "tiền đổ về", "nguồn thu")
    private val OUTFLOW = PhraseSet("tiền chảy ra", "dòng tiền ra", "bỏ ra bao nhiêu", "ví nhẹ đi")
    private val INCOME = PhraseSet("thu nhập", "tiền vào", "tiền về", "thu được", "thu vào", "nhận được", "nhận", "lương")
    private val EXPENSE = PhraseSet("tiêu", "chi", "chi phí", "tốn", "trả", "mua", "xài", "tiền ra")
    private val FINANCE = PhraseSet("chi", "tiêu", "tốn", "tiền", "khoản", "danh mục", "giao dịch", "mua", "xài")
    private val TRANSACTIONS = PhraseSet("giao dịch", "khoản", "ghi chi", "ghi thu")
    private val BALANCE = PhraseSet("số dư", "tiết kiệm", "còn dư", "còn lại", "dư được")
}
