package com.example.student_wallet.feature.assistant.domain.answer

import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.feature.assistant.domain.AssistantIntent
import com.example.student_wallet.feature.assistant.domain.DateRange
import com.example.student_wallet.feature.assistant.domain.Period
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
            is AssistantIntent.RecentTransactions -> ctx.recent(intent)
            is AssistantIntent.AddTransaction -> ctx.draft(intent)
            AssistantIntent.Help -> AssistantAnswer(HELP_TEXT)
            is com.example.student_wallet.feature.assistant.domain.GuidedRequest, is AssistantIntent.Report, AssistantIntent.PlanBudget,
            is AssistantIntent.Unknown -> AssistantAnswer(UNKNOWN_TEXT)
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
            val range = period.toDateRange(now, zoneId)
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
                        "${label.capitalized()} bạn chưa ghi khoản $expense nào.",
                        if (canRecordToday) listOf(AnswerCard.RecordFirstExpense(category)) else emptyList(),
                    )
                }
                return AssistantAnswer("${label.capitalized()} bạn chưa có khoản $verb nào$forCategory.")
            }
            val total = items.sumOf { it.amount }
            val text = "${label.capitalized()} bạn đã $verb ${money(total)}$forCategory (${items.size} giao dịch)."
            val cards = mutableListOf<AnswerCard>(
                AnswerCard.Summary(total, category ?: "Tổng $verb", label.capitalized(), items.size),
            )
            if (category == null) {
                cards += AnswerCard.CategoryBreakdown(title = "Theo danh mục", items = breakdown(items, limit = 5))
            }
            return AssistantAnswer(text, cards)
        }

        fun topCategories(intent: AssistantIntent.TopCategories): AssistantAnswer {
            val items = inPeriod(intent.period, TransactionType.EXPENSE, null)
            val label = intent.period.label()
            if (items.isEmpty()) {
                return AssistantAnswer("${label.capitalized()} bạn chưa có khoản chi nào.")
            }
            val shares = breakdown(items, limit = intent.limit.coerceAtLeast(1))
            val top = shares.first()
            val text = "${label.capitalized()} bạn chi nhiều nhất cho ${top.emoji} ${top.name}: " +
                "${money(top.amount)} (${percent(top.ratio * 100.0)}% tổng chi)."
            return AssistantAnswer(
                text,
                listOf(AnswerCard.CategoryBreakdown(title = "Chi nhiều nhất $label", items = shares)),
            )
        }

        fun compare(intent: AssistantIntent.ComparePeriods): AssistantAnswer {
            val current = inPeriod(intent.current, TransactionType.EXPENSE, intent.categoryName).sumOf { it.amount }
            val previous = inPeriod(intent.previous, TransactionType.EXPENSE, intent.categoryName).sumOf { it.amount }
            val curLabel = intent.current.label()
            val prevLabel = intent.previous.label()
            val forCategory = intent.categoryName
                ?.takeIf { it.isNotBlank() }
                ?.let { " cho ${displayCategory(it, TransactionType.EXPENSE)}" }
                .orEmpty()
            if (current == 0L && previous == 0L) {
                return AssistantAnswer(
                    "Cả $curLabel và $prevLabel bạn đều chưa có khoản chi nào$forCategory để so sánh.",
                )
            }
            val delta = if (previous == 0L) null else (current - previous) * 100.0 / previous
            val text = when {
                delta == null ->
                    "${curLabel.capitalized()} bạn đã chi ${money(current)}$forCategory. " +
                        "${prevLabel.capitalized()} chưa có dữ liệu chi tiêu để so sánh."
                current == previous ->
                    "${curLabel.capitalized()} bạn chi ${money(current)}$forCategory, bằng đúng $prevLabel."
                else -> {
                    val direction = if (current > previous) "tăng" else "giảm"
                    "${curLabel.capitalized()} bạn chi ${money(current)}$forCategory, " +
                        "$direction ${percent(abs(delta))}% so với $prevLabel (${money(previous)})."
                }
            }
            val card = AnswerCard.Comparison(
                currentLabel = curLabel.capitalized(),
                currentAmount = current,
                previousLabel = prevLabel.capitalized(),
                previousAmount = previous,
                deltaPercent = delta,
            )
            return AssistantAnswer(text, listOf(card))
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
