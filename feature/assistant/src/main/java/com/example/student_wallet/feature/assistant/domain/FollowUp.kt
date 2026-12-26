package com.example.student_wallet.feature.assistant.domain

import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.feature.assistant.data.rules.Cues
import com.example.student_wallet.feature.assistant.data.rules.Words
import com.example.student_wallet.feature.assistant.domain.AssistantIntent.*

/**
 * Completes a question that leaves out what the previous one said. Only the missing part is taken from memory; whatever
 * the sentence names itself wins, and a sentence that names everything never reaches the memory at all.
 *
 * | Named in the sentence     | Taken from the previous figure     |
 * |---------------------------|------------------------------------|
 * | only a category           | operation and period               |
 * | only a period             | operation and category             |
 * | "nó", "nhóm đó"           | the category it named              |
 * | compare, count, largest   | category, and period if not named  |
 * | "không tính tiền trọ"     | period                             |
 */
internal object FollowUp {
    fun read(raw: String, frame: SemanticFrame, ctx: ConversationContext): Turn? {
        if (frame.hasAmount || frame.worldly || frame.advice || frame.planning || frame.ranksSomethingElse) return null
        val words = Words(raw).items
        val points = POINTS_BACK.matches(words)
        val subject = ctx.subject
        val named = frame.expenseCategory
        val pointed = if (points && named == null) subject?.category ?: subject?.referent else null
        // "nếu lùi một tuần" supposes nothing about money; only a share to cut makes it a calculation.
        val cuts = FinanceRequests.rate(com.example.student_wallet.feature.assistant.data.rules.FoldedText.fold(raw)) != null || "%" in raw
        if (frame.hypothetical && cuts || "%" in raw || points && FinanceRequests.cutsPart(raw)) return hypothetical(raw, frame, ctx, subject, points, pointed)
        if (subject == null) return null
        // "tổng kết ví" is complete without the last question, and two categories next to each other are not about its one figure.
        if (frame.summary && frame.periods.isEmpty() || frame.expenseCategories.size > 1 && !points) return null
        val earlier = subject.period ?: return null
        val period = frame.period ?: earlier
        val category = named ?: pointed
        if (frame.periods.size > 1 && !frame.comparison || frame.unsupportedPeriod || frame.nextPeriod || frame.why) return null
        // "nhóm đó" after a tie, or after an answer that named none.
        if (points && category == null) return if (frame.asksAmount || frame.comparison || frame.onlyPeriodAndGroup) which(raw, ctx) else null

        val income = (subject.lastQuery as? SpendingQuery)?.type == TransactionType.INCOME
        val whole = WHOLE.matches(words) || !frame.counting && BARE_TOTAL.matches(words)
        if (frame.excluded != null && !frame.highest && !frame.comparison) {
            if (frame.periods.isNotEmpty()) return null
            return if (frame.asksSaved) null else Turn.Scenario(emptyList(), earlier, compare = false, cutting = true, excluded = frame.excluded)
        }
        if (frame.comparison && !frame.highest && !frame.judgement) {
            if (named != null || frame.unknownCategory || frame.expenseCategories.size > 1) return null
            val kept = if (whole || frame.income) null else pointed ?: subject.category
            return if (kept == null && !income) null else LedgerDecision.compare(frame.periods.firstOrNull { it.isCurrent } ?: earlier.current, kept, if (income && !frame.spending) TransactionType.INCOME else TransactionType.EXPENSE, frame)
        }
        if (frame.highest) {
            if (frame.namesGroups || frame.rising || frame.falling || frame.ahead || frame.periods.isNotEmpty() || named != null && !points) return null
            return (pointed ?: subject.category)?.takeIf { !whole }?.let { Turn.Query(TopTransactions(earlier, TransactionType.EXPENSE, it, frame.limit ?: 1)) }
        }
        if (frame.allowance) return if (pointed == null) null else Turn.Analysis(AnalysisKind.ALLOWANCE, Period.ThisMonth, pointed)
        val other = frame.lowest || frame.future || frame.judgement || frame.asksWhich || frame.budget || frame.recent || frame.average || frame.balance || frame.intending || frame.untilToday || frame.unfamiliar
        if (other) return null
        if (frame.net) return if (frame.periods.isEmpty()) Turn.Analysis(AnalysisKind.CASH_FLOW, earlier) else null
        if (whole && !frame.spending && frame.periods.isEmpty() && subject.analysis?.kind == AnalysisKind.ALLOWANCE) return subject.analysis.copy(category = null)
        if (frame.counting) return if (frame.periods.isEmpty() || points) Turn.Query(CountTransactions(period, TransactionType.EXPENSE, category ?: subject.category.takeIf { !whole })) else null
        if (category != null) {
            if (frame.unexplained.size > 1) return null
            // "di chuyển tháng này hết bao nhiêu" is complete; "tiền trọ bao nhiêu" still needs the period.
            if (frame.spending || frame.asksAmount) return Turn.Query(SpendingQuery(period, categoryName = category))
            return sameOperation(subject, period, category, fresh = frame.periods.isEmpty() && !frame.corrects)
        }
        // "tháng trước thì hết bao nhiêu" names no category and no "tổng", so it asks about the same one.
        if (frame.periods.size == 1 && frame.asksAmount && subject.category != null && !whole && !frame.income && !SPENDS.matches(words) && frame.unexplained.size <= 1)
            return Turn.Query(SpendingQuery(period, categoryName = subject.category))
        if (frame.periods.isEmpty() && frame.unexplained.isEmpty() && (frame.asksAmount || whole || frame.income)) {
            val type = if (frame.income && !frame.spending) TransactionType.INCOME else TransactionType.EXPENSE
            return Turn.Query(SpendingQuery(earlier, type, subject.category.takeIf { type == TransactionType.EXPENSE && !whole }))
        }
        return null
    }

    /** The last calculation again, for another category. */
    private fun sameOperation(subject: ConversationContext, period: Period, category: String, fresh: Boolean): Turn = when {
        subject.scenario != null && subject.scenario.excluded == null && subject.scenario.slices.size == 1 ->
            subject.scenario.copy(slices = listOf(Slice(category, percent = subject.scenario.slices.single().percent)), period = period)
        // A limit is for the month; "hôm 12 ăn gì" asks what was spent that day.
        subject.analysis?.kind == AnalysisKind.ALLOWANCE && (fresh || period == Period.ThisMonth) -> subject.analysis.copy(category = category)
        subject.comparing && fresh -> LedgerDecision.compare(period, category) ?: Turn.Query(SpendingQuery(period, categoryName = category))
        subject.lastQuery is CountTransactions -> Turn.Query(CountTransactions(period, TransactionType.EXPENSE, category))
        subject.lastQuery is TopTransactions -> Turn.Query(TopTransactions(period, TransactionType.EXPENSE, category))
        else -> Turn.Query(SpendingQuery(period, categoryName = category))
    }

    /** "Nếu giảm nó 20%", "30% thì sao". */
    private fun hypothetical(raw: String, frame: SemanticFrame, ctx: ConversationContext, subject: ConversationContext?, points: Boolean, pointed: String?): Turn? {
        val s = com.example.student_wallet.feature.assistant.data.rules.FoldedText.fold(raw).trim().trimEnd('?', '!', '.', ' ')
        val rate = FinanceRequests.rate(s)
        val scenario = subject?.scenario
        if (rate != null && RATE_ONLY.matches(s) && frame.expenseCategory == null && scenario != null && scenario.excluded == null && !scenario.compare && scenario.slices.size == 1)
            return scenario.copy(slices = listOf(scenario.slices.single().copy(percent = rate)), cutting = true)
        if (!points || frame.expenseCategory != null || rate == null) return null
        if (pointed == null) return which(raw, ctx)
        return Turn.Scenario(listOf(Slice(pointed, percent = rate)), frame.period ?: subject?.period ?: Period.ThisMonth, compare = false, cutting = true, focus = frame.focus)
    }

    private fun which(raw: String, ctx: ConversationContext) =
        Turn.Question("Bạn đang nói đến nhóm chi nào?", ctx.copy(awaiting = Slot.CATEGORY, unfinished = raw))

    private val Period.isCurrent get() = this == Period.ThisMonth || this == Period.ThisWeek || this == Period.Today
    private val Period.current get() = when (this) {
        Period.LastMonth -> Period.ThisMonth
        Period.LastWeek -> Period.ThisWeek
        Period.Yesterday -> Period.Today
        else -> this
    }

    private val POINTS_BACK = Cues("nó", "nhóm đó", "nhóm này", "nhóm ấy", "khoản đó", "khoản ấy", "mục đó", "mục này", "danh mục đó", "danh mục này", "loại đó", "cái đó", "phần đó", "mục ấy", "nhóm vừa hỏi", "mục vừa hỏi", "vừa hỏi", "nhóm vừa xem", "vừa xem", "cùng nhóm", "cùng mục", "nhóm vừa rồi")
    private val SPENDS = Cues("chi", "tiêu", "xài", "chi tiêu")
    private val WHOLE = Cues("tổng chi", "tổng thu", "chi tiêu", "tất cả", "toàn bộ")
    /** "còn tổng thì sao" is every category; "tổng cộng mấy lần" still counts the same one. */
    private val BARE_TOTAL = Cues("còn tổng", "tổng thì sao", "tổng hết", "tính tổng")
    private val RATE_ONLY = Regex("""(?:(?:neu|thu|con|vay|the|a|nham|chi|thi|y|la) )*(?:(?:giam|bot|cat) )?(?:con |xuong |di )?\d{1,3} ?(?:%|phan tram)(?: (?:thi|sao|nha|nhe|thoi|co|di))*""")
}
