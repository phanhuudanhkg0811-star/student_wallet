package com.example.student_wallet.feature.assistant.data.cloud

import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.feature.assistant.data.rules.CategoryKeywordMatcher
import com.example.student_wallet.feature.assistant.data.rules.FoldedText
import com.example.student_wallet.feature.assistant.data.rules.PhraseSet
import com.example.student_wallet.feature.assistant.data.rules.RuleBasedIntentParser
import com.example.student_wallet.feature.assistant.data.rules.VietnameseAmountParser
import com.example.student_wallet.feature.assistant.data.rules.VietnameseDateParser
import com.example.student_wallet.feature.assistant.data.rules.takeSafeChars
import com.example.student_wallet.feature.assistant.domain.ActionRequests
import com.example.student_wallet.feature.assistant.domain.AssistantIntent
import com.example.student_wallet.feature.assistant.domain.ConversationContext
import com.example.student_wallet.feature.assistant.domain.EntryGate
import com.example.student_wallet.feature.assistant.domain.RankTarget
import com.example.student_wallet.feature.assistant.domain.SemanticFrame
import com.example.student_wallet.feature.assistant.domain.Period
import com.example.student_wallet.feature.assistant.domain.AnalysisKind

/** Validates the fields that control local reads and drafts using evidence in the current sentence. */
internal object GroundedIntent {
    private val parser = RuleBasedIntentParser()

    fun validate(intent: AssistantIntent, raw: String, categoryNames: List<String>): AssistantIntent {
        if (intent is AssistantIntent.Unknown) return intent

        val text = FoldedText(raw)
        val local = parser.parseText(raw, categoryNames).intent
        // Fields are checked against the sentence, not against what the device rules made of it.
        val frame = SemanticFrame(raw, categoryNames)
        val periodMatches = VietnameseDateParser.findPeriods(text)
        val periods = periodMatches.map { it.period }
        val unknown = AssistantIntent.Unknown(raw)
        val category = CategoryKeywordMatcher.match(text, categoryNames)
        return when (intent) {
            is com.example.student_wallet.feature.assistant.domain.AdvicePlan -> intent // Checked by CloudReplyCheck.
            is com.example.student_wallet.feature.assistant.domain.GuidedRequest -> intent // Every fragment was checked by GuidedRequestMapper.
            is AssistantIntent.Report -> {
                val requested = periods.singleOrNull() ?: Period.ThisMonth
                val evidence = when (intent.kind) {
                    AnalysisKind.CASH_FLOW -> Regex("""\b(?:thu.+chi|vao.+ra|du ra|am hay du|thu chi|rong)\b""")
                    AnalysisKind.INSIGHTS -> Regex("""\b(?:do dau|nguyen nhan|keo .+ len|doi len|phinh|tang|giam|bien dong)\b""")
                    AnalysisKind.FORECAST -> Regex("""\b(?:cuoi thang|cam cu|tru duoc|keo dai|du dung|se con|con lai moi ngay)\b""")
                    AnalysisKind.ALLOWANCE -> return unknown // Never proposed by the model; see LedgerDecision.
                    AnalysisKind.UNUSUAL -> Regex("""\b(?:la thuong|khac la|vuot xa|khac han|bat thuong|dot bien|ngoai le)\b""")
                }
                intent.takeIf {
                    periods.size <= 1 && requested == intent.period &&
                        (it.kind == AnalysisKind.CASH_FLOW || requested == Period.ThisMonth) &&
                        VietnameseAmountParser.find(text) == null && category == null &&
                        !UNSUPPORTED_DATE.containsMatchIn(text.folded) && evidence.containsMatchIn(text.folded) && !frame.highest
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
                else validateTransaction(intent, raw, categoryNames, frame, text, periods) ?: unknown
            is AssistantIntent.SpendingQuery ->
                intent.takeIf { !frame.highest && !frame.comparison && !frame.counting && !frame.future && !frame.nextPeriod && validSpending(it, text, periods, category) } ?: unknown
            is AssistantIntent.TopCategories -> intent.takeIf {
                (frame.ranking || frame.asksWhichGroup) && !frame.rising && !frame.falling && !looksAhead(frame) && periodHolds(it.period, it.assumedPeriod, frame) &&
                    (frame.target != RankTarget.TRANSACTION) && (category == null || frame.namesGroups) && it.limit == (frame.limit ?: 3)
            } ?: unknown
            is AssistantIntent.TopTransactions -> intent.takeIf {
                frame.ranking && !frame.rising && !frame.falling && !looksAhead(frame) && periodHolds(it.period, it.assumedPeriod, frame) &&
                    !frame.namesGroups && typeHolds(it.type, frame) && categoryHolds(it.categoryName, it.type, frame) && it.limit == (frame.limit ?: 1)
            } ?: unknown
            is AssistantIntent.CountTransactions -> intent.takeIf {
                (frame.counting || HOW_MANY.matches(text)) && !frame.ranking && it.period == frame.period && !frame.unsupportedPeriod &&
                    typeHolds(it.type, frame) && categoryHolds(it.categoryName, it.type, frame)
            } ?: unknown
            is AssistantIntent.TopChange -> if (frame.ranking && frame.rising != frame.falling && !frame.unsupportedPeriod && !frame.nextPeriod &&
                frame.periods.all { it == Period.ThisMonth || it == Period.LastMonth }
            ) AssistantIntent.TopChange(Period.ThisMonth, frame.rising, frame.throughDay) else unknown
            AssistantIntent.ForecastTop -> intent.takeIf {
                frame.ranking && frame.future && !frame.nextPeriod && !frame.unsupportedPeriod && frame.target != RankTarget.TRANSACTION &&
                    frame.periods.all { it == Period.ThisMonth }
            } ?: unknown
            is AssistantIntent.ComparePeriods -> {
                val running = (intent.current to intent.previous) in RUNNING_PAIRS
                val named = periods.toSet() == setOf(intent.current, intent.previous)
                intent.takeIf {
                    it.current != it.previous && (named || running && frame.comparison && periods.isNotEmpty()) &&
                        periods.all { p -> p == it.current || p == it.previous } && !frame.unsupportedPeriod && !frame.nextPeriod && !frame.why && !frame.ranking &&
                        (named || FINANCE.matches(text) || isBareComparison(text, periodMatches.map { p -> p.start until p.endExclusive })) &&
                        typeHolds(it.type, frame) && categoryHolds(it.categoryName, it.type, frame)
                }?.copy(wholePrevious = frame.wholePrevious, throughDay = frame.throughDay) ?: unknown
            }
            is AssistantIntent.RecentTransactions -> intent.takeIf {
                frame.recent && TRANSACTIONS.matches(text) && category == null && !frame.unsupportedPeriod &&
                    periods.isEmpty() && it.limit == (frame.limit ?: 5)
            } ?: unknown
            AssistantIntent.Help -> if (local == AssistantIntent.Help) intent else unknown
            is AssistantIntent.Unknown -> intent
        }
    }

    private fun validateTransaction(
        proposed: AssistantIntent.AddTransaction,
        raw: String,
        categoryNames: List<String>,
        frame: SemanticFrame,
        text: FoldedText,
        periods: List<Period>,
    ): AssistantIntent.AddTransaction? {
        if (frame.hypothetical || frame.intending || frame.highest || frame.comparison || '?' in raw || ActionRequests.answer(raw, categoryNames) != null ||
            EntryGate.check(raw, categoryNames, ConversationContext(), null) != null) return null
        val draft = parser.transactionFields(raw, categoryNames) ?: return null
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
            ?: text.original.trim().takeSafeChars(MAX_NOTE_LENGTH)
        return draft.copy(note = note.takeSafeChars(MAX_NOTE_LENGTH), categoryName = draft.categoryName ?: proposed.categoryName)
    }

    private fun validSpending(
        proposed: AssistantIntent.SpendingQuery,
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
            incoming || INFLOW.matches(text) -> TransactionType.INCOME
            outgoing || OUTFLOW.matches(text) || category != null -> TransactionType.EXPENSE
            else -> return false
        }
        return proposed.type == type
    }

    private fun looksAhead(frame: SemanticFrame) = frame.nextPeriod || frame.unsupportedPeriod || frame.future && (frame.period ?: Period.ThisMonth) == Period.ThisMonth

    /** A period in the reply must be in the sentence; without one only this month is accepted, and it is labelled as assumed. */
    private fun periodHolds(proposed: Period, assumed: Boolean, frame: SemanticFrame) =
        if (frame.periods.isEmpty()) assumed && proposed == Period.ThisMonth else !assumed && frame.period == proposed

    private fun typeHolds(proposed: TransactionType, frame: SemanticFrame) =
        proposed == if (frame.income && !frame.spending) TransactionType.INCOME else TransactionType.EXPENSE

    private fun categoryHolds(proposed: String?, type: TransactionType, frame: SemanticFrame) =
        if (type == TransactionType.INCOME) proposed == null else proposed == frame.expenseCategory && !frame.unknownCategory

    private fun validCategory(proposed: String?, expected: String?, text: FoldedText): Boolean =
        proposed == expected && (expected != null || !CATEGORY_FILTER.containsMatchIn(text.folded))

    private fun isBareComparison(text: FoldedText, periods: List<IntRange>): Boolean {
        var remaining = text.original
        for (period in periods.asReversed()) remaining = remaining.replaceRange(period, " ")
        val words = FoldedText.fold(remaining).trim().trimEnd('?').trim()
        return BARE_COMPARISON.matches(words)
    }

    private val RUNNING_PAIRS = listOf(
        Period.ThisMonth to Period.LastMonth, Period.ThisWeek to Period.LastWeek, Period.Today to Period.Yesterday,
    )
    private val HOW_MANY = PhraseSet("mấy", "bao nhiêu", "nhiêu")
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
