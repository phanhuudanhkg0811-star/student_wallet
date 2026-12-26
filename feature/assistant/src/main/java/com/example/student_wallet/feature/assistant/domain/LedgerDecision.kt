package com.example.student_wallet.feature.assistant.domain

import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.feature.assistant.domain.AssistantIntent.*
import com.example.student_wallet.feature.assistant.domain.answer.ReplyStatus

/**
 * Decision table for questions that read the ledger. The first row whose evidence is complete wins; when nothing is
 * complete the sentence stays undecided and continues to the older rules, then possibly to Gemini.
 *
 * | Evidence in the sentence                          | Operation                                   |
 * |---------------------------------------------------|---------------------------------------------|
 * | why + a change, or a believed drop + a comparison  | explain the change between two periods      |
 * | highest + rising or falling                       | category that changed most                  |
 * | highest + future wording                          | current leader, no forecast of the winner   |
 * | highest + transaction, or highest inside a category| largest single transaction                 |
 * | highest + category or "what did I spend on"       | top categories                              |
 * | a category left out + period or amount question      | total without that category                  |
 * | highest, nothing says of what                     | previous question if there is one, else ask |
 * | income minus expense                              | cash flow                                   |
 * | sum up the wallet or a period, no side named      | cash flow and the categories behind it      |
 * | end of the period + what is left                  | forecast                                    |
 * | comparison                                        | two periods, same number of days            |
 * | counting + period or category                     | number of transactions                      |
 * | what may still be spent                           | what the limit leaves, never what was spent |
 * | an opinion ("ổn không", "đáng lo")                | ask how to look at it                       |
 * | amount question + spending + period, nothing else | total                                       |
 * | a ranking of films, teams, people                 | out of scope                                |
 */
internal object LedgerDecision {
    fun decide(frame: SemanticFrame, context: ConversationContext = ConversationContext()): Turn? = with(frame) {
        if (worldly) return Turn.Reply(OUT_OF_SCOPE, ReplyStatus.NOT_SUPPORTED)
        if (unfamiliar) return null
        if (notYet && !hasAmount && (asksAmount || spending || income || summary || highest)) return Turn.Reply(NOT_YET, ReplyStatus.NO_DATA)
        if (threshold && spending && !intending) period?.let { return Turn.Query(SpendingQuery(it, categoryName = expenseCategory)) }
        if (excluded != null && !hasAmount && !product && (asksAmount || spending || periods.isNotEmpty())) {
            if (highest) return Turn.Question("Mình chưa xếp hạng được khi bỏ một nhóm ra. Bạn xem bảng xếp hạng đầy đủ nhé.", options = listOf("Nhóm chi nhiều nhất ${(period ?: Period.ThisMonth).label()}"))
            if (comparison || periods.size > 1 || unsupportedPeriod || nextPeriod || advice) return null
            // "bỏ hẳn xem phim thì để dành được mấy" wants what it saves, not what is left.
            if (asksSaved) return Turn.Scenario(listOf(Slice(excluded, percent = 100)), period ?: Period.ThisMonth, compare = false, cutting = true)
            return Turn.Scenario(emptyList(), period ?: Period.ThisMonth, compare = false, cutting = true, excluded = excluded)
        }
        if (allowance && !hypothetical && !comparison && !advice && periods.all { it == Period.ThisMonth || it == Period.Today })
            return Turn.Analysis(AnalysisKind.ALLOWANCE, period ?: Period.ThisMonth, expenseCategory)
        if (hasAmount || hypothetical || planning || budget || unsupportedPeriod || periods.size > 2) return null
        if (rising && why && !advice || claimedDrop != null && comparison && rising && !highest) {
            return Turn.Analysis(AnalysisKind.INSIGHTS, category = expenseCategory.takeIf { claimedDrop == null }, claimedDrop = claimedDrop)
        }
        // "nên để mắt tới nhóm nào" asks where to look, which the ledger can show; "nên cắt nhóm nào" asks what to do.
        if (judgement && asksWhich && !highest) return judge(frame)
        if (advice || why && !highest) return null
        if (ranksSomethingElse) {
            val label = (period ?: Period.ThisMonth).label()
            return Turn.Question("Mình mới xếp hạng được theo nhóm chi hoặc theo từng giao dịch. Bạn muốn xem cách nào?",
                options = listOf("Nhóm chi nhiều nhất $label", "Giao dịch lớn nhất $label"))
        }
        if (highest) return ranking(frame, context)
        if (average && (spending || income)) return Turn.Question("Mình chưa tính trung bình cho cả kỳ. Phần dự báo có mức chi trung bình 7 ngày gần nhất.",
            options = listOf("Dự báo cuối tháng"))
        if (nextPeriod || product && !comparison) return null
        if (net || summary) return Turn.Analysis(AnalysisKind.CASH_FLOW, period ?: if (periods.isEmpty()) Period.ThisMonth else return null,
            assumedPeriod = period == null, summary = summary)
        if (comparison) return comparison(frame)
        if (judgement && (spending || income || expenseCategory != null)) return judge(frame)
        if (untilToday && (asksAmount || spending)) return Turn.Question("Bạn muốn tính từ đầu tháng này hay chỉ riêng hôm nay?",
            options = listOf("${expenseCategory ?: "Chi tiêu"} tháng này", "${expenseCategory ?: "Chi tiêu"} hôm nay"))
        // "cuối tháng còn bao nhiêu": what will be left, which only the forecast shows.
        if (ahead && balance && asksAmount && expenseCategory == null && periods.all { it == Period.ThisMonth }) return Turn.Analysis(AnalysisKind.FORECAST)
        if (balance || ahead || intending || unknownCategory) return null
        if (counting && !recent && (period != null || periods.isEmpty() && expenseCategory != null)) {
            val type = if (income && !spending && expenseCategory == null) TransactionType.INCOME else TransactionType.EXPENSE
            val name = if (type == TransactionType.EXPENSE) expenseCategory else null
            return Turn.Query(CountTransactions(period ?: Period.ThisMonth, type, name, assumedPeriod = period == null))
        }
        val within = period ?: return null
        // "hôm nay có thu gì không": whether any came in is said by how much.
        if (income && !spending && expenseCategory == null && yesOrNo && !recent && !judgement && unexplained.isEmpty()) return Turn.Query(SpendingQuery(within, TransactionType.INCOME))
        if (!totalAnswers) return null
        if (asksAmount && !recent && !lowest && income && !spending && expenseCategory == null) return Turn.Query(SpendingQuery(within, TransactionType.INCOME))
        if (asksAmount && !recent && !lowest && (expenseCategory != null || spending && !income)) {
            return Turn.Query(SpendingQuery(within, categoryName = expenseCategory))
        }
        if (namesFigure && !recent && !income) return Turn.Query(SpendingQuery(within, categoryName = expenseCategory))
        null
    }

    private fun judge(frame: SemanticFrame) = Turn.Question("Mình chưa tự chấm được chi tiêu là ổn hay không. Bạn muốn xem theo cách nào?",
        options = views(frame.period, frame.expenseCategory))

    private fun ranking(frame: SemanticFrame, context: ConversationContext): Turn? = with(frame) {
        val money = finance
        if ((rising || falling) && money) return Turn.Query(TopChange(comparedPeriod(frame), rising, throughDay))
        if (!money && !bareRanking) return null
        if (nextPeriod) return Turn.Question(NOT_STARTED, options = listOf("Dự báo cuối tháng", "Nhóm chi nhiều nhất tháng này"))
        // "so với tháng trước, nhóm nào ... nhất" without a word for up or down could mean either.
        if (comparison) return Turn.Question("Bạn muốn xem nhóm chi nhiều nhất hay nhóm tăng nhiều nhất?", options = listOf("Nhóm chi nhiều nhất tháng này", "Nhóm nào tăng nhiều nhất?"))
        if (periods.size > 1) return null
        val earlier = when (val last = context.lastQuery) {
            is SpendingQuery -> last.period
            is TopCategories -> last.period
            is TopTransactions -> last.period
            is CountTransactions -> last.period
            else -> null
        }
        val within = period ?: earlier ?: Period.ThisMonth
        val assumed = period == null && earlier == null
        val current = period == null || period == Period.ThisMonth
        val type = if (income && !spending) TransactionType.INCOME else TransactionType.EXPENSE
        when {
            ahead && current && target != RankTarget.TRANSACTION && type == TransactionType.EXPENSE -> Turn.Query(ForecastTop)
            target == RankTarget.TRANSACTION || type == TransactionType.INCOME || target != RankTarget.NONE && expenseCategory != null && !namesGroups ->
                Turn.Query(TopTransactions(within, type, expenseCategory.takeIf { type == TransactionType.EXPENSE }, limit ?: 1, assumed))
            target == RankTarget.CATEGORY || tieAsked -> Turn.Query(TopCategories(within, limit ?: 3, assumed, tieAsked))
            else -> followUp(context, period) ?: Turn.Question("Bạn muốn xem nhóm chi hay một giao dịch?",
                options = listOf("Nhóm chi nhiều nhất ${within.label()}", "Giao dịch lớn nhất ${within.label()}"))
        }
    }

    /** "Cái nào nhiều nhất?" right after a figure asks about that figure: its entries if it had a category, else its groups. */
    private fun followUp(context: ConversationContext, period: Period?): Turn? = when (val last = context.lastQuery) {
        is SpendingQuery -> Turn.Query(if (last.categoryName != null || last.type == TransactionType.INCOME)
            TopTransactions(period ?: last.period, last.type, last.categoryName) else TopCategories(period ?: last.period))
        is CountTransactions -> Turn.Query(TopTransactions(period ?: last.period, last.type, last.categoryName))
        is TopCategories -> Turn.Query(TopCategories(period ?: last.period, last.limit))
        else -> null
    }

    private fun comparison(frame: SemanticFrame): Turn? = with(frame) {
        val label = (period ?: Period.ThisMonth).label()
        if (expenseCategories.size > 1 && periods.size < 2) return Turn.Question("Mình so sánh được một nhóm giữa hai kỳ, chưa so hai nhóm với nhau. Bạn xem từng nhóm nhé.",
            options = expenseCategories.take(3).map { "$it $label bao nhiêu" })
        val current = comparedPeriod(frame)
        val previous = when (current) {
            Period.ThisMonth -> Period.LastMonth
            Period.ThisWeek -> Period.LastWeek
            Period.Today -> Period.Yesterday
            else -> return null
        }
        if (unknownCategory || periods.any { it != current && it != previous } || !spending && !income && !finance && !twoPeriods && periods.isEmpty()) return null
        val type = if (income && !spending) TransactionType.INCOME else TransactionType.EXPENSE
        Turn.Query(ComparePeriods(current, previous, expenseCategory.takeIf { type == TransactionType.EXPENSE }, type, wholePrevious, throughDay))
    }

    /** [current] against the period before it; null when no such pair is kept in the ledger. */
    fun compare(current: Period, category: String?, type: TransactionType = TransactionType.EXPENSE, frame: SemanticFrame? = null): Turn? {
        val previous = when (current) {
            Period.ThisMonth -> Period.LastMonth
            Period.ThisWeek -> Period.LastWeek
            Period.Today -> Period.Yesterday
            else -> return null
        }
        if (frame != null && frame.periods.any { it != current && it != previous }) return null
        return Turn.Query(ComparePeriods(current, previous, category.takeIf { type == TransactionType.EXPENSE }, type, frame?.wholePrevious ?: false, frame?.throughDay))
    }

    /** Ways to look at the same period and category, offered when the sentence does not say which one it wants. */
    fun views(period: Period?, category: String?): List<String> {
        val label = (period ?: Period.ThisMonth).label()
        return listOfNotNull(
            category?.let { "$it $label bao nhiêu" } ?: "Chi tiêu $label",
            if (category == null) "Nhóm chi nhiều nhất $label" else "Khoản $category lớn nhất $label",
            "${category ?: "Chi tiêu"} tháng này so với tháng trước".takeIf { period == null || period == Period.ThisMonth },
        )
    }

    private fun comparedPeriod(frame: SemanticFrame): Period = when {
        frame.periods.any { it == Period.ThisWeek || it == Period.LastWeek } -> Period.ThisWeek
        frame.periods.any { it == Period.Today || it == Period.Yesterday } -> Period.Today
        else -> Period.ThisMonth
    }

    const val OUT_OF_SCOPE = "Câu này ngoài phạm vi nên mình không trả lời được. Mình chỉ hỗ trợ chuyện thu chi trong Student Wallet, ví dụ “Tháng này tiêu nhiều nhất vào gì?”."
    const val NOT_YET = "Ngày đó chưa tới hoặc không có trên lịch nên sổ chưa có gì. Bạn thử hỏi một ngày đã qua nhé."
    const val NOT_STARTED = "Kỳ đó chưa diễn ra nên chưa có số liệu để xếp hạng. Bạn có thể xem dự báo hoặc nhóm chi tháng này."
}
