package com.example.student_wallet.feature.assistant.domain.answer

import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.feature.assistant.domain.AssistantIntent
import com.example.student_wallet.feature.assistant.domain.DateRange
import com.example.student_wallet.feature.assistant.domain.Fact
import com.example.student_wallet.feature.assistant.domain.FactUnit
import com.example.student_wallet.feature.assistant.domain.FinanceTools
import com.example.student_wallet.feature.assistant.domain.Metric
import com.example.student_wallet.feature.assistant.domain.Period
import com.example.student_wallet.feature.assistant.domain.comparedRanges
import com.example.student_wallet.feature.assistant.domain.label
import com.example.student_wallet.feature.assistant.domain.toDateRange
import java.text.Normalizer
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs

/** Rule-based answer engine: every figure is computed locally from the user's transactions. */
class LocalAnswerEngine : AnswerEngine {

    override fun answer(
        intent: AssistantIntent,
        transactions: List<Transaction>,
        categories: List<Category>,
        nowEpochMillis: Long,
        zoneId: ZoneId,
        formatMoney: (Long) -> String,
    ): AssistantAnswer {
        val ctx = Context(
            transactions = transactions.filterNot { it.isDeleted },
            categories = categories,
            now = nowEpochMillis,
            zoneId = zoneId,
            money = formatMoney,
        )
        return when (intent) {
            is AssistantIntent.SpendingQuery -> ctx.spending(intent)
            is AssistantIntent.TopCategories -> ctx.topCategories(intent)
            is AssistantIntent.ComparePeriods -> ctx.compare(intent)
            is AssistantIntent.TopTransactions -> ctx.topTransactions(intent)
            is AssistantIntent.CountTransactions -> ctx.count(intent)
            is AssistantIntent.TopChange -> ctx.topChange(intent)
            AssistantIntent.ForecastTop -> ctx.forecastTop()
            is AssistantIntent.RecentTransactions -> ctx.recent(intent)
            is AssistantIntent.AddTransaction -> ctx.draft(intent)
            AssistantIntent.Help -> AssistantAnswer(HELP_TEXT)
            is com.example.student_wallet.feature.assistant.domain.GuidedRequest, is com.example.student_wallet.feature.assistant.domain.AdvicePlan, is AssistantIntent.Report, AssistantIntent.PlanBudget,
            is AssistantIntent.Unknown -> AssistantAnswer(UNKNOWN_TEXT, status = ReplyStatus.NOT_UNDERSTOOD)
        }
    }

    private class Context(
        val transactions: List<Transaction>,
        val categories: List<Category>,
        val now: Long,
        val zoneId: ZoneId,
        val money: (Long) -> String,
    ) {
        fun inPeriod(period: Period, type: TransactionType, categoryName: String?): List<Transaction> {
            return inRange(period.toDateRange(now, zoneId), type, categoryName)
        }

        fun inRange(range: DateRange, type: TransactionType, categoryName: String?): List<Transaction> {
            val key = categoryName?.takeIf { it.isNotBlank() }?.let(::normalize)
            return transactions.filter {
                it.type == type &&
                    range.contains(it.timestampEpochMillis) &&
                    (key == null || normalize(it.categoryName) == key)
            }
        }

        fun displayCategory(name: String, type: TransactionType): String {
            val key = normalize(name)
            return categories.firstOrNull { it.type == type && normalize(it.name) == key }?.name
                ?: transactions.firstOrNull { it.type == type && normalize(it.categoryName) == key }?.categoryName
                ?: name.trim()
        }

        fun spending(intent: AssistantIntent.SpendingQuery): AssistantAnswer {
            val items = inPeriod(intent.period, intent.type, intent.categoryName)
            val label = intent.period.label()
            val verb = verbOf(intent.type)
            val category = intent.categoryName
                ?.takeIf { it.isNotBlank() }
                ?.let { displayCategory(it, intent.type) }
            val forCategory = category?.let { " cho $it" }.orEmpty()
            if (items.isEmpty()) {
                if (intent.type == TransactionType.EXPENSE) {
                    val expense = category?.replaceFirstChar { it.lowercaseChar() } ?: "chi"
                    val canRecordToday = intent.period.toDateRange(now, zoneId).contains(now)
                    return AssistantAnswer(
                        assumption(intent.assumedPeriod, label) + "${label.capitalized()} bạn chưa ghi khoản $expense nào.",
                        if (canRecordToday) listOf(AnswerCard.RecordFirstExpense(category)) else emptyList(),
                        ReplyStatus.NO_DATA,
                    )
                }
                return AssistantAnswer(assumption(intent.assumedPeriod, label) + "${label.capitalized()} bạn chưa có khoản $verb nào$forCategory.", status = ReplyStatus.NO_DATA)
            }
            val total = items.sumOf { it.amount }
            val text = assumption(intent.assumedPeriod, label) + "${label.capitalized()} bạn đã $verb ${money(total)}$forCategory (${items.size} giao dịch)."
            val cards = mutableListOf<AnswerCard>(
                AnswerCard.Summary(total, category ?: "Tổng $verb", label.capitalized(), items.size),
            )
            if (category == null) {
                cards += AnswerCard.CategoryBreakdown(title = "Theo danh mục", items = breakdown(items, limit = 5))
            }
            return AssistantAnswer(text, cards, facts = listOf(Fact("total", total), Fact("count", items.size.toLong(), FactUnit.COUNT)))
        }

        fun topCategories(intent: AssistantIntent.TopCategories): AssistantAnswer {
            val items = inPeriod(intent.period, TransactionType.EXPENSE, null)
            val label = intent.period.label()
            if (items.isEmpty()) return nothing("${label.capitalized()} bạn chưa có khoản chi nào.")
            val shares = breakdown(items, limit = intent.limit.coerceAtLeast(1))
            val top = shares.first()
            val tied = FinanceTools.leaders(breakdown(items, limit = Int.MAX_VALUE)) { it.amount }
            val alone = if (intent.tieAsked && tied.size == 1) "Không có nhóm nào đồng hạng. " else ""
            val text = if (tied.size > 1) {
                "${label.capitalized()} ${tied.joinToString(" và ") { it.name }} đồng hạng chi nhiều nhất, mỗi nhóm ${money(top.amount)}."
            } else "${label.capitalized()} bạn chi nhiều nhất cho ${top.emoji} ${top.name}: " +
                "${money(top.amount)} (${percent(top.ratio * 100.0)}% tổng chi)."
            return AssistantAnswer(
                assumption(intent.assumedPeriod, label) + alone + text,
                // Every group in a tie is shown, even when that is more than the number asked for.
                listOf(AnswerCard.CategoryBreakdown(title = "Chi nhiều nhất $label", items = breakdown(items, limit = maxOf(shares.size, tied.size)))),
                facts = listOf(Fact("top_category", top.amount), Fact("tied", tied.size.toLong(), FactUnit.COUNT)),
            )
        }

        private fun nothing(text: String) = AssistantAnswer(text, status = ReplyStatus.NO_DATA)

        fun topTransactions(intent: AssistantIntent.TopTransactions): AssistantAnswer {
            val label = intent.period.label()
            val verb = verbOf(intent.type)
            val scope = intent.categoryName?.let { " ${displayCategory(it, intent.type)}" }.orEmpty()
            val items = inPeriod(intent.period, intent.type, intent.categoryName)
                .sortedWith(compareByDescending<Transaction> { it.amount }.thenByDescending { it.timestampEpochMillis })
            val top = items.firstOrNull() ?: return nothing("${label.capitalized()} bạn chưa có khoản $verb$scope nào.")
            val tied = FinanceTools.leaders(items) { it.amount }
            val shown = items.take(maxOf(intent.limit, tied.size).coerceIn(1, 10))
            val date = Instant.ofEpochMilli(top.timestampEpochMillis).atZone(zoneId).toLocalDate()
            val text = when {
                tied.size > 1 -> "${label.capitalized()} có ${tied.size} khoản $verb$scope cùng lớn nhất, mỗi khoản ${money(top.amount)}."
                else -> "Khoản $verb$scope lớn nhất $label là ${top.note.ifBlank { top.categoryName }}: ${money(top.amount)}, " +
                    "ngày ${date.dayOfMonth}/${date.monthValue}."
            }
            return AssistantAnswer(assumption(intent.assumedPeriod, label) + text,
                listOf(AnswerCard.TransactionList("Khoản $verb$scope lớn nhất $label", shown)), facts = listOf(Fact("largest", top.amount)))
        }

        fun count(intent: AssistantIntent.CountTransactions): AssistantAnswer {
            val label = intent.period.label()
            val verb = verbOf(intent.type)
            val category = intent.categoryName?.let { displayCategory(it, intent.type) }
            val items = inPeriod(intent.period, intent.type, intent.categoryName)
            if (items.isEmpty()) return nothing(assumption(intent.assumedPeriod, label) + "${label.capitalized()} bạn chưa ghi khoản ${category ?: verb} nào.")
            val total = items.sumOf { it.amount }
            return AssistantAnswer(
                assumption(intent.assumedPeriod, label) + "${label.capitalized()} có ${items.size} giao dịch ${category ?: verb}, tổng ${money(total)}.",
                listOf(AnswerCard.Summary(total, category ?: "Tổng $verb", label.capitalized(), items.size)),
                facts = listOf(Fact("count", items.size.toLong(), FactUnit.COUNT), Fact("total", total)),
            )
        }

        fun topChange(intent: AssistantIntent.TopChange): AssistantAnswer {
            val ranges = comparedRanges(intent.current, now, zoneId, intent.throughDay)
            fun totals(range: DateRange) = breakdown(inRange(range, TransactionType.EXPENSE, null), Int.MAX_VALUE).associate { it.name to it.amount }
            val current = totals(ranges.current)
            val previous = totals(ranges.previous)
            val label = intent.current.label()
            val (before, window) = when (intent.current) {
                Period.ThisWeek -> "tuần trước" to "${ranges.days} ngày đầu tuần"
                Period.Today -> "hôm qua" to "cả ngày"
                else -> "tháng trước" to "${ranges.days} ngày đầu tháng"
            }
            if (current.isEmpty() && previous.isEmpty()) return nothing("Cả $label và $before bạn đều chưa có khoản chi nào để so sánh.")
            if (previous.isEmpty()) return nothing("${before.capitalized()} chưa có dữ liệu cùng kỳ để so sánh. ${label.capitalized()} bạn đã chi ${money(current.values.sum())}.")
            val changes = (current.keys + previous.keys).map { it to FinanceTools.Change(previous[it] ?: 0L, current[it] ?: 0L).delta }
                .filter { if (intent.increase) it.second > 0 else it.second < 0 }
                .sortedWith(compareByDescending<Pair<String, Long>> { abs(it.second) }.thenBy { it.first })
            val word = if (intent.increase) "tăng" else "giảm"
            val (name, delta) = changes.firstOrNull()
                ?: return AssistantAnswer("Không có nhóm chi nào $word so với $before, tính cùng $window.")
            return AssistantAnswer(
                "$name $word nhiều nhất, ${if (intent.increase) "thêm" else "bớt"} ${money(abs(delta))} so với $before. Tính cùng $window.",
                listOf(AnswerCard.Analysis("Nhóm chi $word nhiều nhất", changes.take(5).map { (category, change) ->
                    Metric(category, change, "${money(previous[category] ?: 0L)} → ${money(current[category] ?: 0L)}")
                })),
                facts = listOf(Fact("top_change", delta)),
            )
        }

        fun forecastTop(): AssistantAnswer {
            val shares = breakdown(inPeriod(Period.ThisMonth, TransactionType.EXPENSE, null), Int.MAX_VALUE)
            val top = shares.firstOrNull()
                ?: return nothing("Tháng này bạn chưa ghi khoản chi nào nên mình chưa có cơ sở để dự đoán nhóm tốn nhất.")
            val today = Instant.ofEpochMilli(now).atZone(zoneId).toLocalDate()
            val left = today.lengthOfMonth() - today.dayOfMonth
            val gap = shares.getOrNull(1)?.let { ", hơn ${it.name} ${money(top.amount - it.amount)}" }.orEmpty()
            val outlook = if (left == 0) "Hôm nay là ngày cuối tháng."
                else "Tháng này còn $left ngày, mình chưa đủ dữ liệu để dự đoán nhóm đứng đầu cuối tháng."
            return AssistantAnswer(
                "Tính đến hôm nay, ${top.name} đang đứng đầu với ${money(top.amount)}$gap. $outlook",
                listOf(AnswerCard.CategoryBreakdown("Đang chi nhiều nhất tháng này", shares.take(3))),
                facts = listOf(Fact("current_leader", top.amount), Fact("days_left", left.toLong(), FactUnit.COUNT)),
            )
        }

        fun compare(intent: AssistantIntent.ComparePeriods): AssistantAnswer {
            // Only a running period and the one right before it can be lined up day by day.
            val pairs = listOf(Period.ThisMonth to Period.LastMonth, Period.ThisWeek to Period.LastWeek)
            val aligned = (intent.current to intent.previous).takeIf { it in pairs }
                ?.let { comparedRanges(intent.current, now, zoneId, intent.throughDay, intent.wholePrevious) }
            fun total(range: DateRange) = inRange(range, intent.type, intent.categoryName).sumOf { it.amount }
            val current = total(aligned?.current ?: intent.current.toDateRange(now, zoneId))
            val previous = total(aligned?.previous ?: intent.previous.toDateRange(now, zoneId))
            val curLabel = intent.current.label()
            val prevLabel = intent.previous.label()
            val verb = verbOf(intent.type)
            val forCategory = intent.categoryName
                ?.takeIf { it.isNotBlank() }
                ?.let { " cho ${displayCategory(it, intent.type)}" }
                .orEmpty()
            val basis = when {
                aligned == null -> ""
                intent.wholePrevious -> " ${prevLabel.capitalized()} tính trọn kỳ."
                else -> " Tính cùng ${aligned.days} ngày đầu ${if (intent.current == Period.ThisWeek) "tuần" else "tháng"}."
            }
            if (current == 0L && previous == 0L) {
                return nothing("Cả $curLabel và $prevLabel bạn đều chưa có khoản $verb nào$forCategory để so sánh.")
            }
            val change = FinanceTools.Change(previous, current)
            val delta = change.percent
            val text = when {
                delta == null ->
                    "${curLabel.capitalized()} bạn đã $verb ${money(current)}$forCategory. " +
                        "${prevLabel.capitalized()} chưa có dữ liệu $verb cùng kỳ để so sánh."
                current == previous ->
                    "${curLabel.capitalized()} bạn $verb ${money(current)}$forCategory, bằng đúng $prevLabel.$basis"
                else -> {
                    val direction = if (current > previous) "tăng" else "giảm"
                    "${curLabel.capitalized()} bạn $verb ${money(current)}$forCategory, " +
                        "$direction ${money(abs(change.delta))} (${percent(abs(delta))}%) so với $prevLabel (${money(previous)}).$basis"
                }
            }
            val card = AnswerCard.Comparison(
                currentLabel = curLabel.capitalized(),
                currentAmount = current,
                previousLabel = prevLabel.capitalized(),
                previousAmount = previous,
                deltaPercent = delta,
            )
            return AssistantAnswer(text, listOf(card), if (delta == null) ReplyStatus.NO_DATA else ReplyStatus.ANSWERED,
                listOf(Fact("current", current), Fact("previous", previous), Fact("change", change.delta)))
        }

        fun recent(intent: AssistantIntent.RecentTransactions): AssistantAnswer {
            val items = transactions
                .sortedWith(
                    compareByDescending<Transaction> { it.timestampEpochMillis }.thenByDescending { it.id },
                )
                .take(intent.limit.coerceAtLeast(1))
            if (items.isEmpty()) {
                return AssistantAnswer(
                    "Bạn chưa có giao dịch nào. Thử nói \"bún bò 35k\" để ghi khoản đầu tiên nhé.",
                    status = ReplyStatus.NO_DATA,
                )
            }
            return AssistantAnswer(
                "Đây là ${items.size} giao dịch gần nhất của bạn.",
                listOf(AnswerCard.TransactionList(title = "Giao dịch gần đây", items = items)),
            )
        }

        fun draft(intent: AssistantIntent.AddTransaction): AssistantAnswer {
            val ofType = categories.filter { it.type == intent.type }
            val key = intent.categoryName?.takeIf { it.isNotBlank() }?.let(::normalize)
            val category = key?.let { k -> ofType.firstOrNull { it.id > 0 && normalize(it.name) == k } }
            val timestamp = Instant.ofEpochMilli(now).atZone(zoneId)
                .plusDays(intent.dayOffset.toLong())
                .toInstant()
                .toEpochMilli()
            val categoryName = category?.name.orEmpty()
            val draft = Transaction(
                id = 0L,
                amount = intent.amount,
                type = intent.type,
                categoryId = category?.id ?: 0L,
                categoryName = categoryName,
                categoryEmoji = category?.emoji.orEmpty(),
                note = intent.note.trim().ifBlank { categoryName },
                paymentMethod = intent.paymentMethod,
                timestampEpochMillis = timestamp,
            )
            return AssistantAnswer(DRAFT_TEXT, listOf(AnswerCard.DraftTransaction(draft)))
        }

        fun breakdown(items: List<Transaction>, limit: Int): List<CategoryShare> {
            val total = items.sumOf { it.amount }
            if (total <= 0L) return emptyList()
            return items
                .groupBy { normalize(it.categoryName) }
                .map { (key, group) ->
                    val first = group.first()
                    val category = categories.firstOrNull { it.id != 0L && it.id == first.categoryId }
                        ?: categories.firstOrNull { it.type == first.type && normalize(it.name) == key }
                    val amount = group.sumOf { it.amount }
                    CategoryShare(
                        name = category?.name ?: first.categoryName,
                        emoji = category?.emoji ?: first.categoryEmoji,
                        amount = amount,
                        ratio = (amount.toDouble() / total).toFloat(),
                    )
                }
                .sortedWith(compareByDescending<CategoryShare> { it.amount }.thenBy { it.name })
                .take(limit)
        }
    }

    companion object {
        /** Said first when the sentence named no period, so a figure is never taken for another one. */
        internal fun assumption(assumed: Boolean, label: String) = if (assumed) "Bạn chưa nêu kỳ nên mình tạm xét $label. " else ""

        const val DRAFT_TEXT = "Mình đã soạn sẵn giao dịch, bạn kiểm tra rồi bấm Lưu nhé."

        private val EXAMPLES = listOf(
            "\"Bún bò 35k\"",
            "\"Tháng này ăn uống hết bao nhiêu?\"",
            "\"Tháng này tiêu nhiều nhất vào gì?\"",
            "\"Tháng này so với tháng trước\"",
            "\"Mấy giao dịch gần đây\"",
        )

        val HELP_TEXT: String =
            "Bạn có thể nói với mình những câu như:\n" + EXAMPLES.joinToString("\n") { "• $it" }

        val UNKNOWN_TEXT: String =
            "Mình cần thêm thông tin. Bạn có thể nhập khoản tiền hoặc chọn kỳ muốn xem, ví dụ\n" +
                EXAMPLES.take(3).joinToString("\n") { "• $it" }

        private fun verbOf(type: TransactionType): String =
            if (type == TransactionType.INCOME) "thu" else "chi"

        private fun DateRange.contains(epochMillis: Long): Boolean =
            epochMillis >= startInclusive && epochMillis < endExclusive

        private fun String.capitalized(): String = replaceFirstChar { it.titlecase(Locale.ROOT) }

        /** One decimal place with a Vietnamese decimal comma, e.g. 12.5 -> "12,5". */
        private fun percent(value: Double): String =
            String.format(Locale.US, "%.1f", value).replace('.', ',')

        /** Case- and diacritic-insensitive key: "Ăn Uống" and "an uong" match. */
        internal fun normalize(value: String): String {
            val lowered = value.trim().lowercase(Locale.ROOT).replace('đ', 'd')
            return Normalizer.normalize(lowered, Normalizer.Form.NFD)
                .replace(Regex("\\p{M}+"), "")
                .replace(Regex("\\s+"), " ")
        }
    }
}
