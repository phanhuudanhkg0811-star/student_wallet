package com.example.student_wallet.feature.assistant.domain

import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.repository.*
import com.example.student_wallet.feature.assistant.domain.answer.AnswerCard
import com.example.student_wallet.feature.assistant.domain.answer.AssistantAnswer
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlin.math.min

data class Metric(val label: String, val amount: Long, val caption: String = "")
data class PlanPreview(
    val plan: BudgetPlan,
    val saving: Long,
    val limits: List<BudgetLimit>,
    val historyMonths: Int,
    val recurring: Set<Long>,
    val usesCurrentMonth: Boolean = false,
    val existing: Boolean = false,
    val applied: Boolean = false,
)

object BudgetPlanner {
    fun splitEvenly(available: Long, count: Int): List<Long> {
        require(available >= 0 && count > 0)
        val base = available / count
        return List(count) { base + if (it < available % count) 1L else 0L }
    }

    fun propose(
        today: LocalDate, zone: ZoneId, history: List<Transaction>, categories: List<Category>,
        income: Long, saving: Long, existing: Boolean = false,
    ): PlanPreview {
        require(income in 1..999_000_000L && saving in 0 until income)
        val month = YearMonth.from(today)
        val next = month.plusMonths(1)
        val plan = BudgetPlan(next.atDay(1), next.atEndOfMonth(), income)
        val expenses = categories.filter { it.type == TransactionType.EXPENSE && it.id > 0 }
        val byMonth = history.filter { it.type == TransactionType.EXPENSE && !it.isDeleted }
            .groupBy { YearMonth.from(Instant.ofEpochMilli(it.timestampEpochMillis).atZone(zone)) }
        val weights = listOf(5L, 3L, 2L)
        val months = weights.indices.map { byMonth[month.minusMonths(it + 1L)].orEmpty() }
        val recent = byMonth[month].orEmpty()
        val useCurrent = months.all { it.isEmpty() } && recent.isNotEmpty()
        val recurring = mutableSetOf<Long>()
        val scores = expenses.associateWith { cat ->
            val sums = months.map { rows -> rows.filter { it.categoryId == cat.id }.sumOf { it.amount } }
            val low = sums.min()
            if (low > 0 && sums.max() <= low * 1.20) recurring += cat.id
            if (useCurrent) recent.filter { it.categoryId == cat.id }.sumOf { it.amount.toDouble() }
            else sums.indices.sumOf { weights[it] * sums[it].toDouble() }
        }
        val total = scores.values.sum()
        val spendable = income - saving
        var remaining = spendable
        val limits = expenses.sortedBy { scores.getValue(it) }.mapIndexed { index, category ->
            val share = if (total > 0) scores.getValue(category) / total else 1.0 / expenses.size
            val amount = if (index == expenses.lastIndex) remaining else min(remaining, (share * spendable).toLong())
            remaining -= amount
            BudgetLimit(plan.key, category.id, category.name, amount)
        }.sortedByDescending { it.amount }
        return PlanPreview(plan, saving, limits, months.count { it.isNotEmpty() }, recurring, usesCurrentMonth = useCurrent, existing = existing)
    }
}

class FinancialInsightEngine(
    private val ledger: LedgerOperations,
    private val budgets: BudgetRepository,
    private val goals: SavingGoalRepository,
    private val writer: NewBudgetWriter,
) {
    internal suspend fun suggestedIncome(now: Long, zone: ZoneId): Pair<Long, Int>? {
        val first = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().withDayOfMonth(1)
        fun start(day: LocalDate) = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val months = ledger.between(start(first.minusMonths(3)), start(first))
            .filter { it.type == TransactionType.INCOME && !it.isDeleted }
            .groupBy { YearMonth.from(Instant.ofEpochMilli(it.timestampEpochMillis).atZone(zone)) }
        val amounts = months.values.map { entries -> entries.sumOf { it.amount } }
        if (amounts.isEmpty()) return null
        val average = amounts.sum() / amounts.size
        return if (average in 1_000L..999_000_000L) average to amounts.size else null
    }

    suspend fun apply(preview: PlanPreview) {
        require(!preview.existing && !preview.applied && preview.limits.isNotEmpty())
        require(preview.limits.all { it.amount >= 0 } && preview.limits.sumOf { it.amount } == preview.plan.income - preview.saving)
        writer.create(preview.plan, preview.limits)
    }

    internal suspend fun answer(
        turn: Turn, categories: List<Category>, now: Long, zone: ZoneId, money: (Long) -> String,
    ): AssistantAnswer {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        fun at(day: LocalDate) = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val start = today.withDayOfMonth(1)
        if (turn is Turn.Plan) {
            val rows = ledger.between(at(start.minusMonths(3)), at(today.plusDays(1)))
            val exists = budgets.observePlans().first().any {
                it.start == start.plusMonths(1) && it.end == start.plusMonths(2).minusDays(1)
            }
            val preview = BudgetPlanner.propose(today, zone, rows, categories, turn.income, turn.saving, exists)
            if (preview.limits.isEmpty()) return AssistantAnswer("Cần có danh mục chi trước khi lên kế hoạch.")
            val basis = if (preview.usesCurrentMonth) "Chưa có tháng trọn vẹn. Tỷ lệ tạm dựa trên các khoản đã ghi tháng này. Bạn kiểm tra cả các mục 0 đ nhé."
                else if (preview.historyMonths == 0) "Chưa có lịch sử chi trong ba tháng trước, mình chia đều để bạn điều chỉnh."
                else "Tỷ lệ dựa trên ${preview.historyMonths} tháng có khoản chi, ưu tiên tháng gần nhất."
            return AssistantAnswer("Bạn có thể chi ${money(turn.income - turn.saving)} tháng tới. $basis", listOf(AnswerCard.Plan(preview)))
        }
        require(turn is Turn.Analysis)
        val throughToday = at(today.plusDays(1))
        return when (turn.kind) {
            AnalysisKind.CASH_FLOW -> {
                val range = turn.period.toDateRange(now, zone)
                val totals = ledger.categoryTotals(range.startInclusive, min(throughToday, range.endExclusive))
                val income = totals.filter { it.type == TransactionType.INCOME.name }.sumOf { it.amount }
                val expense = totals.filter { it.type == TransactionType.EXPENSE.name }.sumOf { it.amount }
                val net = income - expense
                val direction = if (net > 0) "tăng" else if (net < 0) "giảm" else "cân bằng"
                report("Thu trừ chi ${turn.period.label()}", "Dòng tiền $direction theo ${totals.sumOf { it.count }} giao dịch.",
                    listOf(Metric("Thu", income), Metric("Chi", expense), Metric("Chênh lệch", net)))
            }
            AnalysisKind.INSIGHTS -> {
                val previous = start.minusMonths(1)
                val days = min(today.dayOfMonth, previous.lengthOfMonth())
                suspend fun expenses(from: LocalDate) = ledger.categoryTotals(at(from), at(from.plusDays(days.toLong())))
                    .filter { it.type == TransactionType.EXPENSE.name }.associateBy { it.categoryName }
                val current = expenses(start)
                val past = expenses(previous)
                if (current.isEmpty() || past.isEmpty()) return AssistantAnswer("Cần có chi tiêu ở cả hai tháng để so sánh cùng kỳ.")
                val delta = current.values.sumOf { it.amount } - past.values.sumOf { it.amount }
                val changes = (current.keys + past.keys).map { name ->
                    val before = past[name]
                    val after = current[name]
                    Metric(name, (after?.amount ?: 0L) - (before?.amount ?: 0L),
                        "${money(before?.amount ?: 0)} → ${money(after?.amount ?: 0)} · ${before?.count ?: 0} → ${after?.count ?: 0} lần")
                }.sortedByDescending { it.amount }
                val biggest = changes.firstOrNull { it.amount > 0 }
                val detail = biggest?.let { " ${it.label} tăng nhiều nhất, thêm ${money(it.amount)}." }.orEmpty()
                report("Thay đổi trong $days ngày đầu tháng", "So với cùng kỳ tháng trước, chênh lệch chi là ${money(delta)}.$detail", changes)
            }
            AnalysisKind.UNUSUAL -> {
                val rows = ledger.between(at(start.minusMonths(3)), throughToday)
                    .filter { it.type == TransactionType.EXPENSE }
                val history = rows.filter { it.timestampEpochMillis < at(start) }.groupBy { it.categoryId }
                val thresholds = history.mapNotNull { (id, values) ->
                    upperFence(values.map { it.amount })?.let { id to it }
                }.toMap()
                if (thresholds.isEmpty()) return AssistantAnswer("Cần ít nhất 8 khoản cùng danh mục trong ba tháng đã kết thúc để so sánh.")
                val outliers = rows.filter { it.timestampEpochMillis >= at(start) &&
                    it.amount > (thresholds[it.categoryId] ?: Double.POSITIVE_INFINITY) }
                    .sortedByDescending { it.amount }.take(5)
                report("Khoản chi lớn bất thường", if (outliers.isEmpty()) "Chưa thấy khoản vượt ngưỡng ở các danh mục đủ dữ liệu."
                    else "So với ba tháng trước, các khoản này vượt ngưỡng thống kê của từng danh mục.",
                    outliers.map { Metric(it.note.ifBlank { it.categoryName }, it.amount, it.categoryName) })
            }
            AnalysisKind.FORECAST -> {
                val month = YearMonth.from(today)
                val days = month.lengthOfMonth() - today.dayOfMonth
                if (days == 0) return AssistantAnswer("Hôm nay là ngày cuối tháng. Bạn có thể lên kế hoạch tháng tới.")
                val from = today.minusDays(6)
                val recent = ledger.between(at(from), throughToday).filter { it.type == TransactionType.EXPENSE }
                if (recent.isEmpty()) return AssistantAnswer("Chưa có khoản chi trong 7 ngày qua để dự báo.")
                val trend = project(recent.map { it.amount }, days)
                val recordedDays = recent.map { Instant.ofEpochMilli(it.timestampEpochMillis).atZone(zone).toLocalDate() }.distinct().size
                val reserved = goals.observeTotalSavedAmount().first()
                val balance = ledger.balanceBefore(throughToday) - reserved
                val cap = budgets.observeMonthlyTotalLimit(month).first()
                val spent = ledger.categoryTotals(at(start), throughToday).filter { it.type == "EXPENSE" }.sumOf { it.amount }
                val available = min(balance, cap?.minus(spent) ?: balance).coerceAtLeast(0L)
                val projected = balance - trend.additional
                val metrics = buildList {
                    add(Metric("Khả dụng trong sổ", balance, "Đã trừ khoản tiết kiệm"))
                    cap?.let { add(Metric("Hạn mức còn lại", it - spent)) }
                    add(Metric("Mức chi mỗi ngày", available / days, "Theo số dư và hạn mức hiện có"))
                    add(Metric("Trung bình 7 ngày", trend.daily, "${recent.size} khoản chi trong $recordedDays ngày có ghi chép"))
                    add(Metric("Chi thêm nếu giữ nhịp", trend.additional))
                    add(Metric("Cuối tháng nếu giữ nhịp", projected))
                    trend.excludingLargest?.let {
                        add(Metric("Nếu khoản lớn nhất không lặp lại", balance - it,
                            "Giữ nguyên số dư, chỉ loại ${money(trend.largest)} khỏi mức chi dự kiến."))
                    }
                }
                val caveat = when {
                    trend.excludingLargest != null -> "Khoản ${money(trend.largest)} chiếm hơn nửa tổng chi 7 ngày. Xem cả hai kịch bản bên dưới."
                    recordedDays < 3 -> "Mới có $recordedDays ngày ghi chi trong 7 ngày qua, ước tính có thể lệch nhiều."
                    else -> "Mức chi dựa trên 7 ngày vừa qua."
                }
                report("Ước tính $days ngày từ ngày mai", "$caveat Chưa tính thu nhập tương lai.", metrics)
            }
        }
    }

    private fun report(title: String, text: String, rows: List<Metric>) =
        AssistantAnswer(text, listOf(AnswerCard.Analysis(title, rows)))

    companion object {
        internal data class Projection(val daily: Long, val additional: Long, val largest: Long, val excludingLargest: Long?)

        internal fun project(amounts: List<Long>, days: Int): Projection {
            val total = amounts.sum()
            val largest = amounts.max()
            // Round once at the end, so 14 days projects exactly twice a seven-day total.
            fun overPeriod(value: Long) = value / 7 * days + value % 7 * days / 7
            val alternate = if (largest > total / 2) overPeriod(total - largest) else null
            return Projection(total / 7, overPeriod(total), largest, alternate)
        }

        internal fun upperFence(amounts: List<Long>): Double? {
            if (amounts.size < 8) return null
            val sorted = amounts.sorted()
            val q1 = sorted[sorted.size / 4]
            val q3 = sorted[sorted.size * 3 / 4]
            return q3 + 1.5 * (q3 - q1)
        }
    }
}
