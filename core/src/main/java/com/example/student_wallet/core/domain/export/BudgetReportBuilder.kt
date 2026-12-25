package com.example.student_wallet.core.domain.export

import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.repository.BudgetLimit
import com.example.student_wallet.core.domain.repository.BudgetPlan
import com.example.student_wallet.core.domain.repository.WalletSavingGoal
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

/**
 * Localized display strings for [BudgetReportBuilder]. Defaults to Vietnamese so pure-JVM
 * unit tests remain free of Android resource dependencies.
 */
data class BudgetReportLabels(
    val title: String = "Báo cáo Ngân sách & Tiết kiệm",
    val planIncomeLabel: String = "Thu nhập kế hoạch",
    val totalLimitLabel: String = "Tổng hạn mức",
    val totalSpentLabel: String = "Đã chi thực tế",
    val totalSavedLabel: String = "Tổng tiết kiệm",
    val chartTitle: String = "Chi tiêu theo danh mục ngân sách",
    val allocationsSectionTitle: String = "Chi tiết hạn mức danh mục",
    val goalsSectionTitle: String = "Hũ tiết kiệm",
    val categoryHeader: String = "Danh mục",
    val limitHeader: String = "Hạn mức",
    val spentHeader: String = "Đã chi",
    val remainingHeader: String = "Còn lại",
    val utilizationHeader: String = "Tỷ lệ",
    val goalNameHeader: String = "Mục tiêu",
    val goalSavedHeader: String = "Đã góp",
    val goalTargetHeader: String = "Đích",
    val goalProgressHeader: String = "Tiến độ",
    val emptyAllocationsMessage: String = "Chưa có hạn mức danh mục trong kỳ này.",
    val emptyGoalsMessage: String = "Chưa có hũ tiết kiệm nào.",
)

/** Pure-Kotlin builder transforming budget plans, limits, expenses, and saving goals into a [ReportDocument]. */
object BudgetReportBuilder {

    private const val MAX_CHART_ITEMS = 8
    private val dateTimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")
    private val dateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")

    /** Returns a clean filesystem-safe ASCII prefix (replacing `/` from [BudgetPlan.key]). */
    fun suggestedFileNamePrefix(plan: BudgetPlan?): String {
        if (plan == null) return "StudentWallet_Budget"
        val sanitizedKey = plan.key
            .replace(Regex("[^a-zA-Z0-9_-]"), "_")
            .replace(Regex("_+"), "_")
            .trim('_')
            .ifEmpty { "All" }
        return "StudentWallet_Budget_$sanitizedKey"
    }

    fun buildDocument(
        plan: BudgetPlan?,
        limits: List<BudgetLimit>,
        transactions: List<Transaction>,
        goals: List<WalletSavingGoal>,
        currency: CurrencyOption,
        zoneId: ZoneId = ZoneId.systemDefault(),
        generatedAtMillis: Long = System.currentTimeMillis(),
        labels: BudgetReportLabels = BudgetReportLabels(),
    ): ReportDocument {
        val filteredExpenses = transactions.filter { tx ->
            if (tx.isDeleted || tx.type != TransactionType.EXPENSE) return@filter false
            if (plan == null) return@filter true
            val txDate = Instant.ofEpochMilli(tx.timestampEpochMillis)
                .atZone(zoneId)
                .toLocalDate()
            !txDate.isBefore(plan.start) && !txDate.isAfter(plan.end)
        }

        val spentByCategory = filteredExpenses
            .groupBy { it.categoryId }
            .mapValues { (_, txs) -> txs.sumOf { it.amount } }

        val planIncome = plan?.income ?: 0L
        val totalLimit = limits.sumOf { it.amount }
        val totalSpent = filteredExpenses.sumOf { it.amount }
        val totalSaved = goals.sumOf { it.saved }

        val periodLabel = plan?.let {
            "${it.start.format(dateFormatter)} – ${it.end.format(dateFormatter)}"
        } ?: "-"
        val exportedAtText = Instant.ofEpochMilli(generatedAtMillis)
            .atZone(zoneId)
            .format(dateTimeFormatter)

        val allocationHeaders = listOf(
            labels.categoryHeader,
            labels.limitHeader,
            labels.spentHeader,
            labels.remainingHeader,
            labels.utilizationHeader,
        )
        val allocationRows = limits.map { limit ->
            val spent = spentByCategory[limit.categoryId] ?: 0L
            val remaining = limit.amount - spent
            listOf(
                limit.name,
                MoneyFormatter.format(limit.amount, currency),
                MoneyFormatter.format(spent, currency),
                MoneyFormatter.format(remaining, currency),
                formatPercent(spent, limit.amount),
            )
        }

        val goalHeaders = listOf(
            labels.goalNameHeader,
            labels.goalSavedHeader,
            labels.goalTargetHeader,
            labels.goalProgressHeader,
        )
        val goalRows = goals.map { goal ->
            listOf(
                goal.name,
                MoneyFormatter.format(goal.saved, currency),
                MoneyFormatter.format(goal.target, currency),
                formatPercent(goal.saved, goal.target),
            )
        }

        val chartItems = limits
            .map { limit -> limit.name to (spentByCategory[limit.categoryId] ?: 0L) }
            .filter { (_, spent) -> spent > 0L }
            .sortedWith(compareByDescending<Pair<String, Long>> { it.second }.thenBy { it.first })
            .take(MAX_CHART_ITEMS)
            .map { (name, spent) ->
                ReportBarChartItem(
                    label = name,
                    value = spent,
                    formattedValue = MoneyFormatter.format(spent, currency),
                )
            }
        val chart = if (chartItems.isNotEmpty()) {
            ReportBarChart(
                title = labels.chartTitle,
                items = chartItems,
            )
        } else {
            null
        }

        val kpiCards = listOf(
            ReportKpiCard(
                label = labels.planIncomeLabel,
                value = MoneyFormatter.format(planIncome, currency),
                detail = periodLabel,
            ),
            ReportKpiCard(
                label = labels.totalLimitLabel,
                value = MoneyFormatter.format(totalLimit, currency),
                detail = "${limits.size}",
            ),
            ReportKpiCard(
                label = labels.totalSpentLabel,
                value = MoneyFormatter.format(totalSpent, currency),
                detail = formatPercent(totalSpent, totalLimit),
            ),
            ReportKpiCard(
                label = labels.totalSavedLabel,
                value = MoneyFormatter.format(totalSaved, currency),
                detail = "${goals.size}",
            ),
        )

        val sections = listOf(
            ReportTableSection(
                title = labels.allocationsSectionTitle,
                headers = allocationHeaders,
                rows = allocationRows,
                columnWeights = listOf(2.2f, 1.6f, 1.6f, 1.6f, 1.0f),
                numericColumns = setOf(1, 2, 3, 4),
                emptyMessage = labels.emptyAllocationsMessage,
            ),
            ReportTableSection(
                title = labels.goalsSectionTitle,
                headers = goalHeaders,
                rows = goalRows,
                columnWeights = listOf(2.4f, 1.8f, 1.8f, 1.2f),
                numericColumns = setOf(1, 2, 3),
                emptyMessage = labels.emptyGoalsMessage,
            ),
        )

        return ReportDocument(
            title = labels.title,
            subtitle = "$periodLabel · $exportedAtText · ${currency.name} (${currency.symbol})",
            headers = allocationHeaders,
            rows = allocationRows,
            summaryRows = listOf(
                ReportSummaryRow(labels.planIncomeLabel, MoneyFormatter.format(planIncome, currency)),
                ReportSummaryRow(labels.totalLimitLabel, MoneyFormatter.format(totalLimit, currency)),
                ReportSummaryRow(labels.totalSpentLabel, MoneyFormatter.format(totalSpent, currency)),
                ReportSummaryRow(labels.totalSavedLabel, MoneyFormatter.format(totalSaved, currency)),
            ),
            generatedAtMillis = generatedAtMillis,
            kpiCards = kpiCards,
            chart = chart,
            sections = sections,
        )
    }

    private fun formatPercent(numerator: Long, denominator: Long): String {
        if (denominator <= 0L) return "0%"
        return "${((numerator.toDouble() / denominator.toDouble()) * 100.0).roundToInt()}%"
    }
}
