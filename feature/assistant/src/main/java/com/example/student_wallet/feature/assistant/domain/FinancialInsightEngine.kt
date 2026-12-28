package com.example.student_wallet.feature.assistant.domain

import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.repository.*
import com.example.student_wallet.feature.assistant.DailySafe
import com.example.student_wallet.feature.assistant.domain.answer.AnswerCard
import com.example.student_wallet.feature.assistant.domain.answer.AssistantAnswer
import com.example.student_wallet.feature.assistant.domain.answer.CategoryShare
import com.example.student_wallet.feature.assistant.domain.answer.LocalAnswerEngine
import com.example.student_wallet.feature.assistant.domain.answer.ReplyStatus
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
    val fixed: Map<Long, Long> = emptyMap(),
)

object BudgetPlanner {
    fun splitEvenly(available: Long, count: Int): List<Long> {
        require(available >= 0 && count > 0)
        val base = available / count
        return List(count) { base + if (it < available % count) 1L else 0L }
    }

    fun propose(
        today: LocalDate, zone: ZoneId, history: List<Transaction>, categories: List<Category>,
        income: Long, saving: Long, existing: Boolean = false, fixed: Map<Long, Long> = emptyMap(),
    ): PlanPreview {
        require(income in 1..999_000_000L && saving in 0 until income)
        val month = YearMonth.from(today)
        val next = month.plusMonths(1)
        val plan = BudgetPlan(next.atDay(1), next.atEndOfMonth(), income)
        val expenses = categories.filter { it.type == TransactionType.EXPENSE && it.id > 0 }
        require(fixed.all { (id, amount) -> amount in 1..income && expenses.any { it.id == id } })
        val flexible = expenses.filterNot { it.id in fixed }
        require(fixed.values.sum() <= income - saving)
        val byMonth = history.filter { it.type == TransactionType.EXPENSE && !it.isDeleted }
            .groupBy { YearMonth.from(Instant.ofEpochMilli(it.timestampEpochMillis).atZone(zone)) }
        val weights = listOf(5L, 3L, 2L)
        val months = weights.indices.map { byMonth[month.minusMonths(it + 1L)].orEmpty() }
        val recent = byMonth[month].orEmpty()
        val useCurrent = months.all { it.isEmpty() } && recent.isNotEmpty()
        val recurring = mutableSetOf<Long>()
        val scores = flexible.associateWith { cat ->
            val sums = months.map { rows -> rows.filter { it.categoryId == cat.id }.sumOf { it.amount } }
            val low = sums.min()
            if (low > 0 && sums.max() <= low * 1.20) recurring += cat.id
            if (useCurrent) recent.filter { it.categoryId == cat.id }.sumOf { it.amount.toDouble() }
            else sums.indices.sumOf { weights[it] * sums[it].toDouble() }
        }
        val total = scores.values.sum()
        val spendable = income - saving - fixed.values.sum()
        var remaining = spendable
        require(flexible.isNotEmpty() || spendable == 0L || expenses.isEmpty()) { "Chưa có danh mục để phân bổ phần tiền còn lại." }
        val locked = expenses.filter { it.id in fixed }.map { BudgetLimit(plan.key, it.id, it.name, fixed.getValue(it.id)) }
        val limits = (locked + flexible.sortedBy { scores.getValue(it) }.mapIndexed { index, category ->
            val share = if (total > 0) scores.getValue(category) / total else 1.0 / flexible.size
            val amount = if (index == flexible.lastIndex) remaining else min(remaining, (share * spendable).toLong())
            remaining -= amount
            BudgetLimit(plan.key, category.id, category.name, amount)
        }).sortedByDescending { it.amount }
        return PlanPreview(plan, saving, limits, months.count { it.isNotEmpty() }, recurring, usesCurrentMonth = useCurrent, existing = existing, fixed = fixed)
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
        require(preview.limits.all { it.categoryId !in preview.fixed || preview.fixed[it.categoryId] == it.amount })
        writer.create(preview.plan, preview.limits)
    }

    internal suspend fun answer(
        turn: Turn, categories: List<Category>, now: Long, zone: ZoneId, money: (Long) -> String,
    ): AssistantAnswer {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        fun at(day: LocalDate) = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val start = today.withDayOfMonth(1)
        val throughToday = at(today.plusDays(1))
        if (turn is Turn.Goal) return ScenarioMath.goal(turn, money)
        if (turn is Turn.Scenario) {
            val range = turn.period.toDateRange(now, zone)
            val current = ledger.between(range.startInclusive, min(throughToday, range.endExclusive))
            val past = if (turn.compare) ledger.between(at(start.minusMonths(1)), at(start)) else emptyList()
            return ScenarioMath.simulate(turn, current, past, money)
        }
        if (turn == Turn.Recurring) {
            val repeats = ScenarioMath.recurring(ledger.between(at(start.minusMonths(3)), throughToday), today, zone)
            if (repeats.isEmpty()) return AssistantAnswer("Chưa thấy khoản có cùng ghi chú và danh mục ở cả ba tháng trước, ngày ghi lệch tối đa 5 ngày và số tiền lệch tối đa 20%.")
            val evidence = repeats.flatMap { it.rows }
            return AssistantAnswer("Tìm thấy ${repeats.size} khoản có thể lặp lại. Kiểm tra ba tháng đã ghi trước khi tính vào dự báo.",
                listOf(AnswerCard.Analysis("Có thể lặp hàng tháng", repeats.map {
                    Metric(it.name, it.amount, "Quanh ngày ${it.day} · " + if (it.paid) "Đã ghi tháng này" else "Chưa thấy trong sổ tháng này")
                }), AnswerCard.Evidence(evidence.take(20), evidence.size)))
        }
        if (turn is Turn.Plan) {
            val rows = ledger.between(at(start.minusMonths(3)), at(today.plusDays(1)))
            val exists = budgets.observePlans().first().any {
                it.start == start.plusMonths(1) && it.end == start.plusMonths(2).minusDays(1)
            }
            if (turn.fixed.isNotEmpty() && categories.none { it.type == TransactionType.EXPENSE && it.id !in turn.fixed } &&
                turn.fixed.values.sum() < turn.income - turn.saving) {
                return AssistantAnswer("Cần có danh mục chưa khóa để phân bổ tiền còn lại.")
            }
            val preview = BudgetPlanner.propose(today, zone, rows, categories, turn.income, turn.saving, exists, turn.fixed)
            if (preview.limits.isEmpty()) return AssistantAnswer("Cần có danh mục chi trước khi lên kế hoạch.")
            val basis = if (preview.usesCurrentMonth) "Chưa có tháng trọn vẹn. Tỷ lệ tạm dựa trên các khoản đã ghi tháng này. Bạn kiểm tra cả các mục 0 đ nhé."
                else if (preview.historyMonths == 0) "Chưa có lịch sử chi trong ba tháng trước, mình chia đều để bạn điều chỉnh."
                else "Tỷ lệ dựa trên ${preview.historyMonths} tháng có khoản chi, ưu tiên tháng gần nhất."
            val free = turn.income - turn.saving - turn.fixed.values.sum()
            val daily = free / preview.plan.start.lengthOfMonth()
            return AssistantAnswer("Còn ${money(free)} linh hoạt, khoảng ${money(daily)}/ngày trong ${preview.plan.start.lengthOfMonth()} ngày. $basis", listOf(AnswerCard.Plan(preview)))
        }
        require(turn is Turn.Analysis)
        return when (turn.kind) {
            AnalysisKind.CASH_FLOW -> {
                val range = turn.period.toDateRange(now, zone)
                val totals = ledger.categoryTotals(range.startInclusive, min(throughToday, range.endExclusive))
                val flow = FinanceTools.flow(totals.filter { it.type == TransactionType.INCOME.name }.sumOf { it.amount },
                    totals.filter { it.type == TransactionType.EXPENSE.name }.sumOf { it.amount })
                val label = turn.period.label()
                val assumed = LocalAnswerEngine.assumption(turn.assumedPeriod, label)
                // Only the user knows whether nothing was spent or nothing was written down.
                if (totals.isEmpty() && turn.period == Period.Today) return AssistantAnswer("Hôm nay sổ chưa có khoản nào. Bạn có quên ghi không?", listOf(AnswerCard.RecordFirstExpense(null)), ReplyStatus.NO_DATA)
                if (totals.isEmpty()) return AssistantAnswer("$assumed${label.replaceFirstChar(Char::uppercaseChar)} bạn chưa có khoản thu hay chi nào.", status = ReplyStatus.NO_DATA)
                val named = label.replaceFirstChar(Char::uppercaseChar)
                val text = assumed + when {
                    // "chi vượt thu" says little about a day on which nobody gets paid.
                    flow.income == 0L -> "$named chi ${money(flow.expense)}, chưa ghi khoản thu nào."
                    flow.expense == 0L -> "$named thu ${money(flow.income)}, chưa ghi khoản chi nào."
                    else -> "$named thu ${money(flow.income)}, chi ${money(flow.expense)}: "
                } + when {
                    flow.income == 0L || flow.expense == 0L -> ""
                    flow.net > 0 -> "còn dư ${money(flow.net)}."
                    flow.net < 0 -> "chi vượt thu ${money(-flow.net)}."
                    else -> "vừa đúng bằng nhau."
                }
                val card = report("Thu trừ chi $label", text, listOf(Metric("Thu", flow.income), Metric("Chi", flow.expense), Metric("Chênh lệch", flow.net)))
                val groups = totals.filter { turn.summary && it.type == TransactionType.EXPENSE.name && it.amount > 0 }
                    .sortedWith(compareByDescending<CategoryTotal> { it.amount }.thenBy { it.categoryName }).take(5)
                    .map { CategoryShare(it.categoryName, categories.find { known -> known.name == it.categoryName }?.emoji.orEmpty(), it.amount, (it.amount.toDouble() / flow.expense).toFloat()) }
                card.copy(cards = card.cards + listOfNotNull(AnswerCard.CategoryBreakdown("Đã chi vào", groups).takeIf { groups.isNotEmpty() }),
                    facts = listOf(Fact("income", flow.income), Fact("expense", flow.expense), Fact("net", flow.net)))
            }
            AnalysisKind.INSIGHTS -> {
                val previous = start.minusMonths(1)
                val days = min(today.dayOfMonth, previous.lengthOfMonth())
                suspend fun expenses(from: LocalDate) = ledger.categoryTotals(at(from), at(from.plusDays(days.toLong())))
                    .filter { it.type == TransactionType.EXPENSE.name && (turn.category == null || it.categoryName == turn.category) }.associateBy { it.categoryName }
                val current = expenses(start)
                val past = expenses(previous)
                if (current.isEmpty() || past.isEmpty()) {
                    val spent = current.values.sumOf { it.amount }
                    return AssistantAnswer("Cần có chi tiêu ở cả hai tháng để so sánh cùng kỳ." + if (past.isEmpty() && spent > 0)
                        " Tháng trước chưa có khoản nào cùng kỳ, còn tháng này bạn đã chi ${money(spent)}." else "", status = ReplyStatus.NO_DATA)
                }
                val delta = current.values.sumOf { it.amount } - past.values.sumOf { it.amount }
                val changes = (current.keys + past.keys).map { name ->
                    val before = past[name]
                    val after = current[name]
                    val averages = if (before != null && after != null)
                        " · TB/lần ${money(before.amount / before.count)} → ${money(after.amount / after.count)}" else ""
                    Metric(name, (after?.amount ?: 0L) - (before?.amount ?: 0L),
                        "${money(before?.amount ?: 0)} → ${money(after?.amount ?: 0)} · ${before?.count ?: 0} → ${after?.count ?: 0} lần$averages")
                }.sortedByDescending { it.amount }
                val biggest = changes.firstOrNull { it.amount > 0 }
                val detail = biggest?.let { " ${it.label} tăng nhiều nhất, thêm ${money(it.amount)}." }.orEmpty()
                val checked = turn.claimedDrop?.let { name -> changes.find { it.label == name } }?.let {
                    if (it.amount > 0) "Theo sổ, ${it.label} không giảm mà tăng ${money(it.amount)}. "
                    else if (it.amount < 0) "Theo sổ, ${it.label} đúng là đã giảm ${money(-it.amount)}. "
                    else "Theo sổ, ${it.label} không đổi. "
                }.orEmpty()
                report("Thay đổi trong $days ngày đầu tháng", checked + "So với cùng kỳ tháng trước, bạn chi " + when {
                    delta > 0 -> "nhiều hơn ${money(delta)}."
                    delta < 0 -> "ít hơn ${money(-delta)}."
                    else -> "bằng nhau."
                } + detail, changes + Metric("Tổng thay đổi", delta)).copy(facts = listOf(Fact("change", delta)))
            }
            AnalysisKind.ALLOWANCE -> allowance(turn, today, zone, ::at, money)
            AnalysisKind.UNUSUAL -> {
                val rows = ledger.between(at(start.minusMonths(3)), throughToday)
                    .filter { it.type == TransactionType.EXPENSE }
                val history = rows.filter { it.timestampEpochMillis < at(start) }.groupBy { it.categoryId }
                val thresholds = history.mapNotNull { (id, values) ->
                    upperFence(values.map { it.amount })?.let { id to it }
                }.toMap()
                if (thresholds.isEmpty()) return AssistantAnswer("Cần ít nhất 8 khoản cùng danh mục trong ba tháng đã kết thúc để so sánh.", status = ReplyStatus.NO_DATA)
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
                val history = ledger.between(at(start.minusMonths(3)), throughToday)
                val recent = history.filter { it.type == TransactionType.EXPENSE && it.timestampEpochMillis >= at(from) }
                val due = ScenarioMath.recurring(history, today, zone).filter { !it.paid && it.day > today.dayOfMonth }
                if (recent.isEmpty()) return AssistantAnswer("Chưa có khoản chi trong 7 ngày qua để dự báo.", status = ReplyStatus.NO_DATA)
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
                    if (trend.excludingLargest != null) add(Metric("Khoản lớn nhất 7 ngày", trend.largest))
                    add(Metric("Trung bình 7 ngày", trend.daily, "${recent.size} khoản chi trong $recordedDays ngày có ghi chép"))
                    add(Metric("Chi thêm nếu giữ nhịp", trend.additional))
                    add(Metric("Cuối tháng nếu giữ nhịp", projected))
                    if (due.isNotEmpty()) {
                        val extra = due.sumOf { it.amount }
                        add(Metric("Nếu còn phải trả ${due.size} khoản lặp", projected - extra,
                            "Giả định chi thêm ${money(extra)} cho " + due.joinToString { it.name } + ". Chưa tự trừ vào sổ."))
                    }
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

    internal suspend fun reason(question: Reasoning, now: Long, zone: ZoneId, goal: Turn.Goal?, money: (Long) -> String): AssistantAnswer {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        fun at(day: LocalDate) = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val start = today.withDayOfMonth(1)
        val before = comparedRanges(Period.ThisMonth, now, zone)
        val range = when (question) {
            is Reasoning.Attribution, is Reasoning.Verify -> before.current
            else -> question.within.toDateRange(now, zone)
        }
        return LedgerReasoner.answer(question, ReasoningRows(
            rows = ledger.between(range.startInclusive, min(at(today.plusDays(1)), range.endExclusive)),
            earlier = ledger.between(before.previous.startInclusive, before.previous.endExclusive),
            finished = ledger.between(at(start.minusMonths(3)), at(start)),
            everything = if (question is Reasoning.Recorded) ledger.between(0, at(today.plusDays(1))) else emptyList(),
            days = before.days, daysLeft = today.lengthOfMonth() - today.dayOfMonth, zone = zone,
        ), goal, money)
    }

    /** The totals Gemini may see when the user asks it about their ledger. [asked] are other days the question names; [safe] comes from the budget screen. */
    internal suspend fun brief(now: Long, zone: ZoneId, asked: Period?, safe: DailySafe?): LedgerBrief {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        fun at(day: LocalDate) = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val throughToday = at(today.plusDays(1))
        suspend fun totals(period: Period) = period.toDateRange(now, zone).let { ledger.categoryTotals(it.startInclusive, min(throughToday, it.endExclusive)) }
        val sent = LedgerBrief.PERIODS.associate { (key, period) -> key to totals(period) } +
            (LedgerBrief.BEFORE to comparedRanges(Period.ThisMonth, now, zone).previous.let { ledger.categoryTotals(it.startInclusive, it.endExclusive) }) +
            listOfNotNull(asked?.takeIf { period -> LedgerBrief.PERIODS.none { it.second == period } }?.let { LedgerBrief.ASKED to totals(it) })
        val limit = budgets.observeMonthlyTotalLimit(YearMonth.from(today)).first()
        val spent = sent.getValue(LedgerBrief.MONTH).filter { it.type == TransactionType.EXPENSE.name }.sumOf { it.amount }
        val last = ledger.between(at(today.minusDays(IDLE_LOOKBACK)), throughToday).filterNot { it.isDeleted }.maxOfOrNull { it.timestampEpochMillis }
        return LedgerBrief.of(sent, limit?.let { BriefBudget(it, it - spent, safe?.perDay) }, asked, idleDays(last, now, zone), today.dayOfMonth, today.lengthOfMonth())
    }

    /** Reads what the [tools] need, and no more. */
    internal suspend fun evidence(tools: Collection<AdviceTool>, period: Period, now: Long, zone: ZoneId, goal: Turn.Goal? = null, asked: List<String> = emptyList(), untouched: Set<String> = emptySet()): AdviceEvidence {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        fun at(day: LocalDate) = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val throughToday = at(today.plusDays(1))
        val start = today.withDayOfMonth(1)
        val range = period.toDateRange(now, zone)
        val comparable = period == Period.ThisMonth || period == Period.ThisWeek || period == Period.Today
        val finished = if (AdviceTool.SPENDING_PATTERN in tools || AdviceTool.SAVING_GOAL in tools) ledger.between(at(start.minusMonths(3)), at(start)).filterNot { it.isDeleted } else emptyList()
        val left = LedgerReasoner.finishedMonths(finished, zone).values
        return AdviceEvidence.weigh(LedgerReading(
            period = period,
            rows = ledger.between(range.startInclusive, min(throughToday, range.endExclusive)),
            earlier = if (AdviceTool.PERIOD_COMPARISON in tools && comparable) comparedRanges(period, now, zone).previous.let { ledger.between(it.startInclusive, it.endExclusive) } else null,
            monthlyLimit = if (AdviceTool.BUDGET_ANALYSIS in tools && period == Period.ThisMonth) budgets.observeMonthlyTotalLimit(YearMonth.from(today)).first() else null,
            dayOfMonth = today.dayOfMonth,
            daysInMonth = today.lengthOfMonth(),
            unusualAbove = if (AdviceTool.SPENDING_PATTERN in tools) finished.filter { it.type == TransactionType.EXPENSE }.groupBy { it.categoryId }
                .mapNotNull { (id, rows) -> upperFence(rows.map { it.amount })?.let { id to it } }.toMap() else emptyMap(),
            goalPerMonth = goal?.takeIf { AdviceTool.SAVING_GOAL in tools && it.missing == null && (it.months ?: 0) > 0 }
                ?.let { ((it.target - (it.saved ?: 0)).coerceAtLeast(0) + requireNotNull(it.months) - 1) / requireNotNull(it.months) }?.takeIf { it > 0 },
            usualLeft = left.takeIf { it.isNotEmpty() }?.let { it.sum() / it.size },
            monthsSeen = left.size,
        ), tools, asked, untouched)
    }

    /**
     * What a limit the user set still leaves. Without a limit there is no such figure, and the amount already spent must not
     * stand in for it. The safe amount for a single day belongs to the budget screen.
     */
    private suspend fun allowance(turn: Turn.Analysis, today: LocalDate, zone: ZoneId, at: (LocalDate) -> Long, money: (Long) -> String): AssistantAnswer {
        val name = turn.category
        val plan = budgets.observePlans().first().firstOrNull { !today.isBefore(it.start) && !today.isAfter(it.end) }
        val limit = if (name == null) budgets.observeMonthlyTotalLimit(YearMonth.from(today)).first()
            else plan?.let { current -> budgets.observeBudgets().first().firstOrNull { it.periodKey == current.key && it.name == name }?.amount }
        val scope = name?.let { "$it " }.orEmpty()
        if (limit == null) return AssistantAnswer("Bạn chưa đặt hạn mức ${name ?: "chi"} cho tháng này nên mình chưa biết còn được tiêu bao nhiêu. Bạn đặt ở tab Ngân sách nhé.",
            status = ReplyStatus.NO_DATA)
        val start = if (name == null || plan == null) today.withDayOfMonth(1) else plan.start
        val spent = ledger.categoryTotals(at(start), at(today.plusDays(1)))
            .filter { it.type == TransactionType.EXPENSE.name && (name == null || it.categoryName == name) }.sumOf { it.amount }
        val result = FinanceTools.Allowance(limit, spent)
        val text = (if (result.over) "Bạn đã vượt hạn mức ${scope}tháng này ${money(-result.left)}: đã chi ${money(spent)} trên ${money(limit)}."
            else "Hạn mức ${scope}tháng này còn ${money(result.left)}: đã chi ${money(spent)} trên ${money(limit)}.") +
            if (turn.period == Period.Today) " Mức nên chi riêng hôm nay xem ở tab Ngân sách." else ""
        return report("Hạn mức ${scope}tháng này", text, listOf(Metric("Hạn mức", limit), Metric("Đã chi", spent), Metric("Còn lại", result.left)))
            .copy(facts = listOf(Fact("limit", limit), Fact("spent", spent), Fact("allowance", result.left)))
    }

    private fun report(title: String, text: String, rows: List<Metric>) =
        AssistantAnswer(text, listOf(AnswerCard.Analysis(title, rows)))

    companion object {
        private const val IDLE_LOOKBACK = 60L

        /** Days in a row up to today without an entry; 0 when something was entered today or nothing was for a long time. */
        internal fun idleDays(last: Long?, now: Long, zone: ZoneId): Int = if (last == null) 0 else
            java.time.temporal.ChronoUnit.DAYS.between(Instant.ofEpochMilli(last).atZone(zone).toLocalDate(), Instant.ofEpochMilli(now).atZone(zone).toLocalDate()).toInt().coerceAtLeast(0)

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
