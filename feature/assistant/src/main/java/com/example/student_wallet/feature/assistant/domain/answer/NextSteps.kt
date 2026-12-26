package com.example.student_wallet.feature.assistant.domain.answer

import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.feature.assistant.domain.AssistantIntent
import com.example.student_wallet.feature.assistant.domain.Period
import com.example.student_wallet.feature.assistant.domain.label

/** Follow-up chips that continue the answer just given: same period and category, and no "why did it rise" unless it rose. */
internal object NextSteps {
    fun after(query: AssistantIntent?, answer: AssistantAnswer, comparing: Boolean): List<String>? {
        val empty = answer.status == ReplyStatus.NO_DATA
        val rose = answer.cards.filterIsInstance<AnswerCard.Comparison>().firstOrNull()?.let { it.deltaPercent != null && it.currentAmount > it.previousAmount } == true ||
            comparing && answer.facts.any { it.id == "top_change" && it.value > 0 }
        val compared = answer.facts.any { it.id == "top_change" } || answer.cards.any { it is AnswerCard.Comparison && it.deltaPercent != null }
        return when (query) {
            // Nothing was recorded in the earlier period, so do not send the user there.
            is AssistantIntent.SpendingQuery -> if (comparing && !compared) listOf("Nhóm chi nhiều nhất ${query.period.label()}", "Giao dịch lớn nhất ${query.period.label()}") else buildList {
                neighbour(query.period)?.let { add("Còn ${it.label()}?") }
                if (rose) add("Vì sao tăng?")
                else if (query.period == Period.ThisMonth && query.type == TransactionType.EXPENSE && !comparing)
                    add("${query.categoryName ?: "Chi tiêu"} tháng này so với tháng trước")
                if (query.type == TransactionType.EXPENSE && !empty) add("Nếu giảm 20%?")
            }
            is AssistantIntent.CountTransactions -> listOfNotNull(neighbour(query.period)?.let { "Còn ${it.label()}?" }, "Giao dịch lớn nhất ${query.period.label()}")
            is AssistantIntent.TopCategories -> listOf("Giao dịch lớn nhất ${query.period.label()}", "Chi tiêu ${query.period.label()}") +
                if (query.period == Period.ThisMonth) listOf("Nhóm nào tăng nhiều nhất?") else emptyList()
            AssistantIntent.ForecastTop -> listOf("Giao dịch lớn nhất tháng này", "Dự báo cuối tháng", "Chi tiêu tháng này")
            is AssistantIntent.TopTransactions -> listOfNotNull("Nhóm chi nhiều nhất ${query.period.label()}".takeIf { query.type == TransactionType.EXPENSE && query.categoryName == null },
                neighbour(query.period)?.let { "Còn ${it.label()}?" })
            else -> null
        }
    }

    /** The period people compare with next, never the one just shown. */
    fun neighbour(period: Period): Period? = when (period) {
        Period.Today -> Period.Yesterday
        Period.Yesterday -> Period.Today
        Period.ThisWeek -> Period.LastWeek
        Period.LastWeek -> Period.ThisWeek
        Period.ThisMonth -> Period.LastMonth
        Period.LastMonth -> Period.ThisMonth
        is Period.LastNDays, is Period.Days -> null
    }
}
