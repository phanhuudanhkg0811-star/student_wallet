package com.example.student_wallet.feature.assistant.domain

import com.example.student_wallet.core.domain.repository.CategoryTotal
import com.example.student_wallet.core.domain.model.TransactionType
import kotlin.math.abs
import org.json.JSONObject

/** One figure Gemini may point at by [id]. Which days, which side and which category it stands for is checked against the reply. */
internal data class BriefFigure(val id: String, val value: Long, val label: String, val period: Period? = null, val side: Side? = null, val category: String? = null, val unit: Unit = Unit.MONEY) {
    enum class Side { IN, OUT }
    enum class Unit { MONEY, PERCENT, DAYS }
}

/** What the budget of the month allows, taken from the budget feature. */
internal data class BriefBudget(val limit: Long, val left: Long, val perDay: Long? = null)

/**
 * The totals that go to Gemini when the user asks it about their own ledger. Totals only: no entry, note, name, account or
 * balance. The user's own categories are called own1, own2; what they are really called is put in on the device.
 *
 * Gemini reads the rounded amounts in [json] to reason with, but writes `{month.out}` where one belongs. [LedgerReply] fills
 * in the exact amount, so a figure in the reply is always one of the ledger's.
 */
internal class LedgerBrief(val figures: Map<String, BriefFigure>, val names: Map<String, String>, val json: String, val budget: BriefBudget?,
    /** The days the question is about, when it names some. A reply about other days alone does not answer it. */
    val asked: Period? = null,
) {
    fun amount(key: String, field: String) = figures["$key.$field"]?.value

    /** Money spent this month against the same days of last month, for one category or in all. Null without anything to compare with. */
    fun change(category: String?): Long? {
        val field = category?.let { name -> figures.values.firstOrNull { it.category == name }?.id?.substringAfter('.') ?: return null } ?: OUT
        if (figures.values.none { it.id.startsWith("$BEFORE.") && it.value > 0 }) return null
        return (amount(MONTH, field) ?: 0) - (amount(BEFORE, field) ?: 0)
    }

    companion object {
        const val MONTH = "month"
        const val BEFORE = "before"
        const val ASKED = "asked"
        private const val IN = "in"
        private const val OUT = "out"
        private const val GROUPS = 6

        /** What is always sent. [ASKED] joins them when the question names other days. */
        val PERIODS = listOf("today" to Period.Today, "yesterday" to Period.Yesterday, "week" to Period.ThisWeek, MONTH to Period.ThisMonth, "last_month" to Period.LastMonth)

        /**
         * [totals] by key, with [BEFORE] for last month up to the same day. [asked] are the days the question names; they have
         * totals of their own under [ASKED] when they are none of [PERIODS]. [idle] counts the days up to today without a single entry.
         */
        fun of(totals: Map<String, List<CategoryTotal>>, budget: BriefBudget?, asked: Period?, idle: Int, dayOfMonth: Int, daysInMonth: Int): LedgerBrief {
            val spent = totals.mapValues { (_, rows) -> rows.filter { it.type == TransactionType.EXPENSE.name && it.amount > 0 } }
            // The categories that matter most over everything that is sent, so that each keeps one name everywhere.
            val groups = spent.values.flatten().groupBy { it.categoryName }.mapValues { (_, rows) -> rows.maxOf { it.amount } }.entries.sortedByDescending { it.value }.take(GROUPS).map { it.key }
            val own = groups.filter { it !in CloudPayload.CATEGORY_CODES }
            val fields = groups.associateWith { name -> CloudPayload.CATEGORY_CODES[name]?.lowercase() ?: "own${own.indexOf(name) + 1}" }
            val figures = linkedMapOf<String, BriefFigure>()
            val json = JSONObject()
            fun add(figure: BriefFigure) { figures[figure.id] = figure }
            for ((key, rows) in totals) {
                val period = if (key == BEFORE) Period.LastMonth else if (key == ASKED) requireNotNull(asked) else PERIODS.first { it.first == key }.second
                val label = if (key == BEFORE) "cùng kỳ tháng trước" else period.label()
                val income = rows.filter { it.type == TransactionType.INCOME.name }.sumOf { it.amount }
                val expense = spent.getValue(key).sumOf { it.amount }
                add(BriefFigure("$key.$IN", income, "Thu $label", period, BriefFigure.Side.IN))
                add(BriefFigure("$key.$OUT", expense, "Chi $label", period, BriefFigure.Side.OUT))
                val part = JSONObject().put("entries", rows.sumOf { it.count }).put(IN, thousands(income)).put(OUT, thousands(expense))
                for ((name, field) in fields) {
                    val amount = spent.getValue(key).filter { it.categoryName == name }.sumOf { it.amount }
                    add(BriefFigure("$key.$field", amount, "$name $label", period, BriefFigure.Side.OUT, name))
                    if (amount > 0) part.put(field, thousands(amount))
                }
                if (key == ASKED) part.put("days", label)
                json.put(key, part)
            }
            // Named first, so that "cuối tuần rồi" is not taken for this week.
            asked?.let { period -> json.put("about", PERIODS.firstOrNull { it.second == period }?.first ?: ASKED) }
            val kept = (figures["$MONTH.$IN"]?.value ?: 0) - (figures["$MONTH.$OUT"]?.value ?: 0)
            if ((figures["$MONTH.$IN"]?.value ?: 0) > 0) {
                val field = if (kept < 0) "short" else "left"
                add(BriefFigure("$MONTH.$field", abs(kept), if (kept < 0) "Tháng này chi vượt thu" else "Thu trừ chi tháng này", Period.ThisMonth))
                json.getJSONObject(MONTH).put(field, thousands(abs(kept)))
            }
            if (spent[BEFORE].orEmpty().isNotEmpty()) {
                val change = JSONObject()
                for ((field, name) in listOf<Pair<String, String?>>(OUT to null) + fields.map { it.value to it.key }) {
                    val delta = (figures["$MONTH.$field"]?.value ?: 0) - (figures["$BEFORE.$field"]?.value ?: 0)
                    add(BriefFigure("change.$field", abs(delta), "${name ?: "Chi"} ${if (delta < 0) "giảm" else "tăng"} so với cùng kỳ tháng trước", Period.ThisMonth, BriefFigure.Side.OUT, name))
                    if (delta != 0L) change.put(field, (if (delta < 0) "down " else "up ") + thousands(abs(delta)))
                }
                json.put("change", change)
            }
            if (budget != null && budget.limit > 0) {
                val used = (budget.limit - budget.left).coerceAtLeast(0) * 100 / budget.limit
                add(BriefFigure("budget.limit", budget.limit, "Hạn mức tháng này"))
                add(BriefFigure(if (budget.left < 0) "budget.over" else "budget.left", abs(budget.left), if (budget.left < 0) "Vượt hạn mức" else "Hạn mức còn lại"))
                add(BriefFigure("budget.used", used, "Đã dùng", unit = BriefFigure.Unit.PERCENT))
                val part = JSONObject().put("limit", thousands(budget.limit)).put(if (budget.left < 0) "over" else "left", thousands(abs(budget.left))).put("used", "$used%")
                budget.perDay?.takeIf { budget.left > 0 }?.let { add(BriefFigure("budget.per_day", it, "Nên chi mỗi ngày")); part.put("per_day", thousands(it)) }
                json.put("budget", part)
            }
            add(BriefFigure("month.days_left", (daysInMonth - dayOfMonth).toLong(), "Số ngày còn lại", unit = BriefFigure.Unit.DAYS))
            json.put("calendar", JSONObject().put("day", dayOfMonth).put("days_in_month", daysInMonth).put("days_without_entry", idle))
            return LedgerBrief(figures, own.associateBy { requireNotNull(fields[it]) }, json.toString(), budget?.takeIf { it.limit > 0 }, asked)
        }

        /** Close enough to reason with, and shorter than whole đồng. */
        private fun thousands(amount: Long): Long = (amount + 500) / 1_000
    }
}
