package com.example.student_wallet.feature.group.domain

import com.example.student_wallet.core.domain.export.ReportDocument
import com.example.student_wallet.core.domain.export.ReportSummaryRow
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

    fun buildDocument(
        snapshot: GroupDetailSnapshot,
        balances: List<MemberBalanceSummary>,
        transfers: List<SettlementTransfer>,
        currency: CurrencyOption,
        zoneId: ZoneId = ZoneId.systemDefault(),
        generatedAtMillis: Long = System.currentTimeMillis(),
    ): ReportDocument {
        val activeExpenses = snapshot.expenses.filter { !it.isReverted }
        val activeSettlements = snapshot.settlements.filter { !it.isReverted }
        val totalSpend = activeExpenses.sumOf { it.totalAmount }
        val totalSettled = activeSettlements.sumOf { it.amount }
        val remainingUnsettled = balances.filter { it.netBalance > 0L }.sumOf { it.netBalance }

        val exportedAtText = Instant.ofEpochMilli(generatedAtMillis)
            .atZone(zoneId)
            .format(dateTimeFormatter)

        val membershipByMemberId = snapshot.group.members.associateBy { it.member.id }

        val rows = mutableListOf<List<String>>()
        balances.forEach { summary ->
            val membership = membershipByMemberId[summary.member.id]
            val roleLabel = buildString {
                append(if (membership?.role == GroupMemberRole.ADMIN) "Quản trị" else "Thành viên")
                if (membership?.status == GroupMemberStatus.FORMER) append(" (Cũ)")
            }
            val balanceLabel = when {
                summary.netBalance > 0L -> "+${MoneyFormatter.format(summary.netBalance, currency)} (Được nhận)"
                summary.netBalance < 0L -> MoneyFormatter.format(summary.netBalance, currency) + " (Cần trả)"
                else -> "${MoneyFormatter.format(0L, currency)} (Cân bằng)"
            }
            rows += listOf(
                "Thành viên",
                summary.member.displayName,
                roleLabel,
                MoneyFormatter.format(summary.totalPaid, currency),
                MoneyFormatter.format(summary.totalOwed, currency),
                balanceLabel,
            )
        }

        if (transfers.isNotEmpty()) {
            rows += listOf(
                "---",
                "Gợi ý tất toán (Min-Cash Flow)",
                "-",
                "-",
                "-",
                "-",
            )
            transfers.forEachIndexed { index, transfer ->
                rows += listOf(
                    "Chuyển #${index + 1}",
                    "${transfer.fromMember.displayName} → ${transfer.toMember.displayName}",
                    "Min-Cash Flow",
                    "-",
                    "-",
                    MoneyFormatter.format(transfer.amount, currency),
                )
            }
        } else {
            rows += listOf(
                "Trạng thái",
                if (activeExpenses.isEmpty()) "Chưa có khoản chi nào" else "Đã tất toán toàn bộ",
                "-",
                "-",
                "-",
                MoneyFormatter.format(0L, currency),
            )
        }

        return ReportDocument(
            title = "Bảng tất toán nhóm — ${snapshot.group.name}",
            subtitle = "Loại: ${snapshot.group.groupType.displayLabel} · Xuất lúc $exportedAtText · Đơn vị: ${currency.name}",
            headers = listOf("Mục", "Thành viên / Giao dịch", "Vai trò / Chế độ", "Đã chi", "Phải chia", "Số dư / Cần chuyển"),
            rows = rows,
            summaryRows = listOf(
                ReportSummaryRow("Số khoản chi hiệu lực", "${activeExpenses.size}"),
                ReportSummaryRow("Tổng chi tiêu nhóm", MoneyFormatter.format(totalSpend, currency)),
                ReportSummaryRow("Tổng đã tất toán", MoneyFormatter.format(totalSettled, currency)),
                ReportSummaryRow("Dư nợ còn lại", MoneyFormatter.format(remainingUnsettled, currency)),
                ReportSummaryRow("Số lượt chuyển khoản tối ưu", "${transfers.size}"),
            ),
            generatedAtMillis = generatedAtMillis,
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
