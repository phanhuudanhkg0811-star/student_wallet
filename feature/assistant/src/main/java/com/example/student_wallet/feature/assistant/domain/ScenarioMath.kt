package com.example.student_wallet.feature.assistant.domain

import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.feature.assistant.data.rules.FoldedText
import com.example.student_wallet.feature.assistant.domain.answer.AnswerCard
import com.example.student_wallet.feature.assistant.domain.answer.AssistantAnswer
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

internal object ScenarioMath {
    fun goal(turn: Turn.Goal, money: (Long) -> String): AssistantAnswer {
        val missing = (turn.target - (turn.saved ?: 0)).coerceAtLeast(0)
        val monthly = (missing + turn.months - 1) / turn.months
        val note = if (turn.saved == null) "Tạm tính từ 0 đ. Bạn có thể ghi thêm “đã có 3tr”." else "Đã có ${money(turn.saved)}."
        val check = when {
            turn.saved == null -> "Bạn đã có sẵn bao nhiêu cho mục tiêu này?"
            turn.income == null || turn.mandatory == null -> "Để kiểm tra khả năng góp, nhập “thu nhập 6tr, chi bắt buộc 3tr”."
            else -> {
                val margin = turn.income - turn.mandatory - monthly
                if (margin < 0) "Mỗi tháng còn thiếu ${money(-margin)} sau chi bắt buộc."
                else "Còn ${money(margin)} mỗi tháng sau chi bắt buộc và góp mục tiêu, chưa trừ các khoản khác."
            }
        }
        return AssistantAnswer(if (missing == 0L) "Bạn đã đủ tiền theo số vừa nhập." else "Cần góp ${money(monthly)} mỗi tháng. $note $check",
            listOf(AnswerCard.Analysis("Mục tiêu trong ${turn.months} tháng", listOf(
                Metric("Giá mục tiêu", turn.target), Metric("Còn thiếu", missing),
                Metric("Góp mỗi tháng", monthly, "Chia đều và làm tròn lên. Chưa tính lãi hoặc thu nhập tương lai."),
            ))))
    }

    private fun matches(row: Transaction, slice: Slice): Boolean {
        if (row.isDeleted || row.type != TransactionType.EXPENSE) return false
        val keyword = slice.keyword ?: return slice.category == null || slice.category == row.categoryName
        val note = FoldedText(row.note)
        if (keyword == "grab" && ("grabfood" in note.folded || "grab food" in note.folded)) return false
        return note.find(keyword, false).isNotEmpty()
    }

    fun simulate(turn: Turn.Scenario, rows: List<Transaction>, previous: List<Transaction>, money: (Long) -> String): AssistantAnswer {
        val hits = turn.slices.map { slice -> rows.filter { matches(it, slice) } }
        if (hits.any { it.isEmpty() }) {
            val missing = turn.slices.filterIndexed { index, _ -> hits[index].isEmpty() }.joinToString { it.label }
            return AssistantAnswer("Không tìm thấy giao dịch khớp “$missing” ${turn.period.label()}. Hãy kiểm tra danh mục và ghi chú.")
        }
        val covered = hits.flatten()
        if (covered.map { it.id }.distinct().size != covered.size) {
            return AssistantAnswer("Các điều kiện trùng giao dịch. Bạn thu hẹp từng nhóm để mình không tính hai lần nhé.")
        }
        val totals = hits.map { group -> group.sumOf { it.amount } }
        val base = totals.sum()
        val reduction = totals.mapIndexed { i, amount ->
            val rate = turn.slices[i].percent
            amount / 100 * rate + amount % 100 * rate / 100
        }.sum()
        val scope = turn.slices.joinToString(" + ") { it.label }
        val metrics = buildList {
            add(Metric("Đã chi", base, "${covered.size} giao dịch · ${turn.period.label()}"))
            if (turn.compare) {
                val past = previous.filter { matches(it, turn.slices.single()) }
                if (past.isNotEmpty()) {
                    val old = past.sumOf { it.amount }
                    add(Metric("Tháng trước", old, "${past.size} giao dịch"))
                    add(Metric("Chênh lệch", base - old, "So với trọn tháng trước"))
                } else add(Metric("Tháng trước", 0, "Không có khoản khớp để so sánh"))
            }
            if (turn.cutting) {
                val breakdown = turn.slices.mapIndexed { i, slice -> "${money(totals[i])} × ${slice.percent}%" }.joinToString(" + ")
                add(Metric("Có thể giảm", reduction, breakdown))
                add(Metric("Sau điều chỉnh", base - reduction, "Giả định, chưa thay đổi sổ"))
            }
        }
        return AssistantAnswer(if (turn.cutting) "Có thể giảm ${money(reduction)} ${turn.period.label()}."
            else "Có ${covered.size} giao dịch khớp, tổng ${money(base)}.",
            listOf(AnswerCard.Analysis(scope, metrics), AnswerCard.Evidence(covered.sortedByDescending { it.timestampEpochMillis }.take(20), covered.size)))
    }

    data class Recurrence(val name: String, val amount: Long, val day: Int, val rows: List<Transaction>, val paid: Boolean)

    fun recurring(rows: List<Transaction>, today: LocalDate, zone: ZoneId): List<Recurrence> {
        fun date(t: Transaction) = Instant.ofEpochMilli(t.timestampEpochMillis).atZone(zone).toLocalDate()
        val month = YearMonth.from(today)
        val groups = rows.filter { it.type == TransactionType.EXPENSE && !it.isDeleted && it.note.trim().length >= 3 }
            .groupBy { it.categoryId to FoldedText.fold(it.note.trim()).replace(Regex("""\s+"""), " ") }
        return groups.values.mapNotNull { group ->
            val byMonth = group.groupBy { YearMonth.from(date(it)) }
            val samples = (1L..3L).map { byMonth[month.minusMonths(it)]?.singleOrNull() ?: return@mapNotNull null }
            val dates = samples.map { date(it).dayOfMonth }.sorted()
            val amounts = samples.map { it.amount }.sorted()
            if (dates.last() - dates.first() > 5 || amounts.last() > amounts.first() * 1.20) return@mapNotNull null
            Recurrence(samples.first().note, amounts[1], dates[1].coerceAtMost(month.lengthOfMonth()), samples, byMonth.containsKey(month))
        }.sortedBy { it.day }
    }
}
