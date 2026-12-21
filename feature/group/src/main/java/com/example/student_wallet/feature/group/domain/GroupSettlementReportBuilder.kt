package com.example.student_wallet.feature.group.domain

import com.example.student_wallet.core.domain.export.ReportBarChart
import com.example.student_wallet.core.domain.export.ReportBarChartItem
import com.example.student_wallet.core.domain.export.ReportDocument
import com.example.student_wallet.core.domain.export.ReportKpiCard
import com.example.student_wallet.core.domain.export.ReportSummaryRow
import com.example.student_wallet.core.domain.export.ReportTableSection
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.GroupDetailSnapshot
import com.example.student_wallet.core.domain.model.GroupMemberRole
import com.example.student_wallet.core.domain.model.GroupMemberStatus
import com.example.student_wallet.core.domain.model.MemberBalanceSummary
import com.example.student_wallet.core.domain.model.SettlementTransfer
import java.text.Normalizer
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Pure-Kotlin builder transforming a group snapshot into `:core`'s shared [ReportDocument]. */
object GroupSettlementReportBuilder {

    private val dateTimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")
    private val dateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")

    fun buildDocument(
        snapshot: GroupDetailSnapshot,
        balances: List<MemberBalanceSummary>,
        transfers: List<SettlementTransfer>,
        currency: CurrencyOption,
        zoneId: ZoneId = ZoneId.systemDefault(),
        generatedAtMillis: Long = System.currentTimeMillis(),
    ): ReportDocument {
        val activeExpenses = snapshot.expenses.filter { !it.isReverted }
            .sortedByDescending { it.expenseAtMillis }
        val activeSettlements = snapshot.settlements.filter { !it.isReverted }
        val totalSpend = activeExpenses.sumOf { it.totalAmount }
        val totalSettled = activeSettlements.sumOf { it.amount }
        val remainingUnsettled = balances.filter { it.netBalance > 0L }.sumOf { it.netBalance }
        val progressBase = totalSettled + remainingUnsettled
        val progressPct = when {
            activeExpenses.isEmpty() -> 100
            progressBase <= 0L -> 100
            else -> ((totalSettled * 100L) / progressBase).toInt().coerceIn(0, 100)
        }

        val exportedAtText = Instant.ofEpochMilli(generatedAtMillis)
            .atZone(zoneId)
            .format(dateTimeFormatter)

        val membershipByMemberId = snapshot.group.members.associateBy { it.member.id }

        val memberBalanceRows = balances.map { summary ->
            val membership = membershipByMemberId[summary.member.id]
            val roleLabel = buildString {
                append(if (membership?.role == GroupMemberRole.ADMIN) "Quản trị" else "Thành viên")
                if (membership?.status == GroupMemberStatus.FORMER) append(" (Cũ)")
            }
            val balanceLabel = when {
                summary.netBalance > 0L -> "+${MoneyFormatter.format(summary.netBalance, currency)} (Được nhận)"
                summary.netBalance < 0L -> "${MoneyFormatter.format(summary.netBalance, currency)} (Cần trả)"
                else -> "${MoneyFormatter.format(0L, currency)} (Cân bằng)"
            }
            listOf(
                summary.member.displayName,
                roleLabel,
                MoneyFormatter.format(summary.totalPaid, currency),
                MoneyFormatter.format(summary.totalOwed, currency),
                balanceLabel,
            )
        }

        val expenseRows = activeExpenses.map { expense ->
            val dateText = Instant.ofEpochMilli(expense.expenseAtMillis)
                .atZone(zoneId)
                .format(dateFormatter)
            val titleAndNote = if (expense.note.isNotBlank()) {
                "${expense.title}\nGhi chú: ${expense.note}"
            } else {
                expense.title
            }
            val payerName = membershipByMemberId[expense.payerMemberId]?.member?.displayName ?: "Thành viên"
            listOf(
                dateText,
                titleAndNote,
                payerName,
                expense.splitMode.displayLabel,
                MoneyFormatter.format(expense.totalAmount, currency),
            )
        }

        val transferRows = transfers.mapIndexed { index, transfer ->
            listOf(
                "#${index + 1}",
                "${transfer.fromMember.displayName} → ${transfer.toMember.displayName}",
                MoneyFormatter.format(transfer.amount, currency),
            )
        }

        val emptyTransfersMessage = if (activeExpenses.isEmpty()) {
            "Chưa có khoản chi nào"
        } else {
            "Đã tất toán toàn bộ"
        }

        val kpiCards = listOf(
            ReportKpiCard(
                label = "Tổng chi tiêu nhóm",
                value = MoneyFormatter.format(totalSpend, currency),
                detail = "${activeExpenses.size} khoản chi",
            ),
            ReportKpiCard(
                label = "Đã tất toán",
                value = MoneyFormatter.format(totalSettled, currency),
                detail = "$progressPct% hoàn thành",
            ),
            ReportKpiCard(
                label = "Dư nợ còn lại",
                value = MoneyFormatter.format(remainingUnsettled, currency),
                detail = "${transfers.size} lượt chuyển",
            ),
            ReportKpiCard(
                label = "Thành viên",
                value = "${balances.size}",
                detail = snapshot.group.groupType.displayLabel,
            ),
        )

        val chart = ReportBarChart(
            title = "Đóng góp chi tiêu theo thành viên (Đã chi)",
            items = balances
                .sortedWith(
                    compareByDescending<MemberBalanceSummary> { it.totalPaid }
                        .thenBy { it.member.displayName },
                )
                .map { summary ->
                    ReportBarChartItem(
                        label = summary.member.displayName,
                        value = summary.totalPaid,
                        formattedValue = MoneyFormatter.format(summary.totalPaid, currency),
                    )
                },
        )

        val sections = listOf(
            ReportTableSection(
                title = "Số dư từng thành viên",
                headers = listOf("Thành viên", "Vai trò", "Đã chi", "Phải chia", "Số dư"),
                rows = memberBalanceRows,
                columnWeights = listOf(2.2f, 1.3f, 1.5f, 1.5f, 2.0f),
                numericColumns = setOf(2, 3, 4),
                emptyMessage = "Chưa có thành viên",
            ),
            ReportTableSection(
                title = "Chi tiết các khoản chi",
                headers = listOf("Ngày", "Tiêu đề & Ghi chú", "Người trả", "Chế độ chia", "Số tiền"),
                rows = expenseRows,
                columnWeights = listOf(1.2f, 3.0f, 1.5f, 1.3f, 1.5f),
                numericColumns = setOf(4),
                emptyMessage = "Chưa có khoản chi nào",
            ),
            ReportTableSection(
                title = "Gợi ý tất toán tối ưu",
                headers = listOf("Lượt", "Chuyển khoản", "Số tiền"),
                rows = transferRows,
                columnWeights = listOf(0.9f, 4.6f, 2.0f),
                numericColumns = setOf(2),
                emptyMessage = emptyTransfersMessage,
            ),
        )

        // Clean legacy flat rows without "---" or lone "-" placeholder cells for backward compatibility.
        val legacyRows = mutableListOf<List<String>>()
        memberBalanceRows.forEach { row ->
            legacyRows += listOf("Thành viên") + row
        }
        if (transfers.isNotEmpty()) {
            transfers.forEachIndexed { index, transfer ->
                legacyRows += listOf(
                    "Chuyển #${index + 1}",
                    "${transfer.fromMember.displayName} → ${transfer.toMember.displayName}",
                    "Tối ưu chuyển khoản",
                    "",
                    "",
                    MoneyFormatter.format(transfer.amount, currency),
                )
            }
        } else {
            legacyRows += listOf(
                "Trạng thái",
                emptyTransfersMessage,
                "",
                "",
                "",
                MoneyFormatter.format(0L, currency),
            )
        }

        return ReportDocument(
            title = "Bảng tất toán nhóm — ${snapshot.group.name}",
            subtitle = "Loại: ${snapshot.group.groupType.displayLabel} · Xuất lúc $exportedAtText · Đơn vị: ${currency.name}",
            headers = listOf("Mục", "Thành viên / Giao dịch", "Vai trò / Chế độ", "Đã chi", "Phải chia", "Số dư / Cần chuyển"),
            rows = legacyRows,
            summaryRows = listOf(
                ReportSummaryRow("Số khoản chi", "${activeExpenses.size}"),
                ReportSummaryRow("Tổng chi tiêu nhóm", MoneyFormatter.format(totalSpend, currency)),
                ReportSummaryRow("Tổng đã tất toán", MoneyFormatter.format(totalSettled, currency)),
                ReportSummaryRow("Dư nợ còn lại", MoneyFormatter.format(remainingUnsettled, currency)),
                ReportSummaryRow("Số lượt chuyển khoản tối ưu", "${transfers.size}"),
            ),
            generatedAtMillis = generatedAtMillis,
            kpiCards = kpiCards,
            chart = chart,
            sections = sections,
        )
    }

    fun suggestedFileNamePrefix(groupName: String): String {
        val normalized = Normalizer.normalize(groupName, Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .replace('đ', 'd')
            .replace('Đ', 'D')
            .replace(Regex("[^a-zA-Z0-9]+"), "_")
            .trim('_')
            .take(32)
            .ifEmpty { "Nhom" }
        return "TatToan_$normalized"
    }
}
