package com.example.student_wallet.feature.assistant.domain

import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.feature.assistant.data.rules.FoldedText
import com.example.student_wallet.feature.assistant.domain.answer.AssistantAnswer

/** What was read from the ledger for an open question. Amounts in whole đồng; null means it was not asked for or is unknown. */
internal class LedgerReading(
    val period: Period,
    /** Rows of the period up to now. */
    val rows: List<Transaction>,
    /** Rows of the period before, for the same number of days. */
    val earlier: List<Transaction>? = null,
    val monthlyLimit: Long? = null,
    val dayOfMonth: Int = 1,
    val daysInMonth: Int = 30,
    /** Spending per category id above which one expense is unusual for that category. */
    val unusualAbove: Map<Long, Double> = emptyMap(),
    /** What the open goal needs each month, and what finished months left over on average. */
    val goalPerMonth: Long? = null,
    val usualLeft: Long? = null,
    /** How many finished months that average comes from. */
    val monthsSeen: Int = 0,
)

internal data class Figures(val group: String? = null, val amount: Long? = null, val change: Long? = null, val left: Long? = null, val count: Int = 0)

/**
 * Turns a reading into [Signal]s. The thresholds only decide which advice is worth showing. They are not a standard for good
 * or bad spending, and the reply always gives the figure instead of a verdict.
 *
 * | Signal                | Holds when                                                                              |
 * |-----------------------|-----------------------------------------------------------------------------------------|
 * | over budget           | spent more than the monthly limit the user set                                          |
 * | budget running fast   | share of the limit used is over 1.1 times the share of the month gone                    |
 * | spent over income     | income is on record and less than what was spent                                        |
 * | income mostly spent   | at least 90% of the income on record is spent                                           |
 * | money left            | income on record, less than 90% spent                                                   |
 * | income down           | income in both periods, at least 10% less than by the same day before                   |
 * | group up              | spent on in both periods, the largest rise, at least 10% more than by the same day before |
 * | group leads           | alone in first place with at least 40%, and other groups exist                          |
 * | many small expenses   | at least 8, each at most 1/20 of all spending, together at least a quarter of it         |
 * | unusual expense       | above the upper fence of its category over three finished months (8 entries or more)    |
 * | goal tight / fits     | needed per month against the average left over in finished months                        |
 */
internal class AdviceEvidence private constructor(val reading: LedgerReading, val tools: Set<AdviceTool>, private val asked: List<String>, untouched: Set<String>) {
    val period = reading.period
    private val spent = reading.rows.filter { it.type == TransactionType.EXPENSE && !it.isDeleted }
    val income = reading.rows.filter { it.type == TransactionType.INCOME && !it.isDeleted }.sumOf { it.amount }
    val expense = spent.sumOf { it.amount }
    val groups: List<Pair<String, Long>> = totals(spent)
    /** Several when they share the first place. */
    val leaders = FinanceTools.leaders(groups) { it.second }
    private val before = reading.earlier?.filter { !it.isDeleted }
    private val spentBefore = before?.filter { it.type == TransactionType.EXPENSE }?.sumOf { it.amount } ?: 0L

    /** Against the same days before, for every group with spending in both. */
    var changes: Map<String, Long> = emptyMap()
        private set

    val signals: Map<Signal, Figures> = linkedMapOf<Signal, Figures>().apply {
        if (AdviceTool.BUDGET_ANALYSIS in tools) reading.monthlyLimit?.takeIf { it > 0 }?.let { limit ->
            if (expense > limit) put(Signal.OVER_BUDGET, Figures(amount = expense, change = expense - limit, left = 0))
            else if (expense * reading.daysInMonth * 10 > limit * reading.dayOfMonth * 11) put(Signal.BUDGET_RUNNING_FAST, Figures(amount = expense, left = limit - expense))
        }
        if (AdviceTool.CASH_FLOW in tools && income > 0) when {
            expense > income -> put(Signal.SPENT_OVER_INCOME, Figures(amount = expense, change = expense - income))
            expense * 10 >= income * 9 -> put(Signal.INCOME_MOSTLY_SPENT, Figures(amount = expense, left = income - expense))
            expense > 0 -> put(Signal.MONEY_LEFT, Figures(amount = expense, left = income - expense))
        }
        if (AdviceTool.PERIOD_COMPARISON in tools && before != null) {
            val incomeBefore = before.filter { it.type == TransactionType.INCOME }.sumOf { it.amount }
            if (income > 0 && income * 10 <= incomeBefore * 9) put(Signal.INCOME_DOWN, Figures(change = incomeBefore - income))
            if (expense in 1 until spentBefore) put(Signal.SPENDING_DOWN, Figures(change = spentBefore - expense))
            val past = totals(before.filter { it.type == TransactionType.EXPENSE }).toMap()
            changes = groups.mapNotNull { (name, amount) -> past[name]?.let { name to amount - it } }.toMap()
            groups.filter { it.first !in untouched && (asked.isEmpty() || it.first in asked) }.mapNotNull { (name, amount) -> past[name]?.takeIf { it > 0 && amount * 10 >= it * 11 }?.let { Figures(name, amount, amount - it) } }
                .maxByOrNull { it.change ?: 0 }?.let { figures -> kind(figures.group, Signal.FLEXIBLE_GROUP_UP, Signal.ESSENTIAL_GROUP_UP)?.let { put(it, figures) } }
        }
        if (AdviceTool.CATEGORY_ANALYSIS in tools && groups.size > 1) leaders.singleOrNull()?.takeIf { it.second * 10 >= expense * 4 && it.first !in untouched && (asked.isEmpty() || it.first in asked) }?.let { (name, amount) ->
            kind(name, Signal.FLEXIBLE_GROUP_LEADS, Signal.ESSENTIAL_GROUP_LEADS)?.let { put(it, Figures(name, amount)) }
        }
        if (AdviceTool.SPENDING_PATTERN in tools) {
            val small = spent.filter { it.amount * 20 <= expense }
            if (small.size >= 8 && small.sumOf { it.amount } * 4 >= expense) put(Signal.MANY_SMALL_EXPENSES, Figures(amount = small.sumOf { it.amount }, count = small.size))
            spent.filter { it.amount > (reading.unusualAbove[it.categoryId] ?: Double.POSITIVE_INFINITY) }.maxByOrNull { it.amount }
                ?.let { put(Signal.UNUSUAL_EXPENSE, Figures(it.categoryName, it.amount)) }
        }
        if (AdviceTool.SAVING_GOAL in tools && reading.goalPerMonth != null && reading.usualLeft != null)
            put(if (reading.goalPerMonth > reading.usualLeft) Signal.GOAL_TIGHT else Signal.GOAL_FITS, Figures(amount = reading.goalPerMonth, left = reading.usualLeft))
    }

    /** What moved between the two periods, when income and spending of the earlier one are on record. */
    fun shift(money: (Long) -> String): AssistantAnswer? = before?.takeIf { rows -> rows.isNotEmpty() }?.let { earlier ->
        LedgerReasoner.attribution(left = true, ReasoningRows(reading.rows, earlier, emptyList(), emptyList(), reading.dayOfMonth, reading.daysInMonth - reading.dayOfMonth, java.time.ZoneId.of("Asia/Ho_Chi_Minh")), money)
    }

    /** What the ledger can tell about a product: its own entries, or that it is not kept apart. */
    fun item(name: String, category: String?, money: (Long) -> String): String {
        val hits = spent.filter { FoldedText(it.note).find(name, false).isNotEmpty() }
        if (hits.isNotEmpty()) return "Sổ ${period.label()} có ${hits.size} khoản ghi “$name”, tổng ${money(hits.sumOf { it.amount })}."
        val group = category?.let { c -> groups.firstOrNull { it.first == c } }
        return "Sổ chưa tách riêng $name" + if (group == null) "." else "; cả nhóm ${group.first} ${period.label()} là ${money(group.second)}."
    }

    private fun kind(name: String?, flexible: Signal, essential: Signal): Signal? = when (name) {
        in AdviceText.FLEXIBLE -> flexible
        in AdviceText.ESSENTIAL -> essential
        else -> null
    }

    private fun totals(rows: List<Transaction>) = rows.groupBy { it.categoryName }.map { (name, group) -> name to group.sumOf { it.amount } }.sortedByDescending { it.second }

    companion object {
        /** With [asked], only those categories can be the one that rose or leads; one in [untouched] never is. */
        fun weigh(reading: LedgerReading, tools: Collection<AdviceTool>, asked: List<String> = emptyList(), untouched: Set<String> = emptySet()) = AdviceEvidence(reading, tools.toSet(), asked, untouched)
    }
}
