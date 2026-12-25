package com.example.student_wallet.feature.assistant.domain

import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.feature.assistant.data.rules.FoldedText
import com.example.student_wallet.feature.assistant.domain.answer.AnswerCard
import com.example.student_wallet.feature.assistant.domain.answer.AssistantAnswer
import com.example.student_wallet.feature.assistant.domain.answer.ReplyStatus
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

internal object ScenarioMath {
    /** Asks for one missing part at a time and repeats only what is new; the card appears once there is something to show. */
    fun goal(turn: Turn.Goal, money: (Long) -> String): AssistantAnswer {
        val thing = turn.name ?: "món này"
        val missing = (turn.target - (turn.saved ?: 0)).coerceAtLeast(0)
        when {
            turn.target <= 0 -> return AssistantAnswer("Bạn định mua $thing giá khoảng bao nhiêu? Mình chưa ghi gì vào sổ.", status = ReplyStatus.ASKED)
            turn.saved != null && missing == 0L -> return AssistantAnswer("Bạn đã đủ ${money(turn.target)} để mua $thing rồi.")
            turn.months == null && turn.saved == null -> return AssistantAnswer("Mục tiêu $thing ${money(turn.target)}, mình chưa ghi sổ. Bạn đã để dành được bao nhiêu?", status = ReplyStatus.ASKED)
            turn.months == null -> return AssistantAnswer("Bạn còn thiếu ${money(missing)}. Bạn muốn mua trong bao lâu?", status = ReplyStatus.ASKED)
        }
        val months = requireNotNull(turn.months)
        val monthly = (missing + months - 1) / months
        val check = when {
            turn.income == null || turn.mandatory == null -> ""
            else -> {
                val margin = turn.income - turn.mandatory - monthly
                if (margin < 0) " Sau chi bắt buộc, mỗi tháng còn thiếu ${money(-margin)}."
                else " Còn ${money(margin)} mỗi tháng sau chi bắt buộc và góp mục tiêu, chưa trừ các khoản khác."
            }
        } + if (turn.saved == null) " Số này tính từ 0 đ, bạn đã để dành được bao nhiêu rồi?" else ""
        val text = if (turn.monthly != null) "Góp ${money(turn.monthly)} mỗi tháng thì khoảng $months tháng là đủ." else "Bạn cần để dành ${money(monthly)} mỗi tháng trong $months tháng."
        return AssistantAnswer(text + check,
            listOf(AnswerCard.Analysis("Mục tiêu trong $months tháng", listOf(
                Metric("Giá mục tiêu", turn.target), Metric("Còn thiếu", missing),
                Metric("Góp mỗi tháng", monthly, "Chia đều và làm tròn lên. Muốn biết có đủ góp không, nhắn “thu nhập 6tr, chi bắt buộc 3tr”."),
            ))))
    }

    /**
     * Whether the goal fits what finished months left over ([usual], on average), and the time that would. Empty when the
     * ledger cannot tell. Past months say nothing certain about the next ones, so it is put as a comparison.
     */
    fun goalRoom(turn: Turn.Goal, usual: Long?, seen: Int, money: (Long) -> String): String {
        val months = turn.months ?: return ""
        val missing = turn.target - (turn.saved ?: return "")
        if (usual == null || missing <= 0 || turn.monthly != null || turn.income != null) return ""
        val monthly = (missing + months - 1) / months
        // One month is a single reading, not a habit, and is named as such.
        val basis = if (seen == 1) "Tháng trước, tháng duy nhất có đủ thu chi để so, bạn dư" else "Trung bình $seen tháng trước bạn dư"
        if (monthly <= usual) return " $basis ${money(usual)} nên mức này nằm trong khoản đó."
        val longer = if (usual <= 0) null else ((missing + usual - 1) / usual).takeIf { it in (months + 1L)..60L }
        return " $basis ${money(usual.coerceAtLeast(0))}, nên mức này cao hơn." +
            longer?.let { " Kéo dài thành $it tháng thì mỗi tháng còn ${money((missing + it - 1) / it)}." }.orEmpty()
    }

    private fun matches(row: Transaction, slice: Slice): Boolean {
        if (row.isDeleted || row.type != TransactionType.EXPENSE) return false
        val keyword = slice.keyword ?: return slice.category == null || slice.category == row.categoryName
        val note = FoldedText(row.note)
        if (keyword == "grab" && ("grabfood" in note.folded || "grab food" in note.folded)) return false
        return note.find(keyword, false).isNotEmpty()
    }

    fun simulate(turn: Turn.Scenario, rows: List<Transaction>, previous: List<Transaction>, money: (Long) -> String): AssistantAnswer {
        if (turn.excluded != null) return without(turn, turn.excluded, rows, money)
        val hits = turn.slices.map { slice -> rows.filter { matches(it, slice) } }
        val missing = turn.slices.filterIndexed { index, _ -> hits[index].isEmpty() }.joinToString { it.label }
        if (hits.all { it.isEmpty() }) return AssistantAnswer("Không tìm thấy giao dịch khớp “$missing” ${turn.period.label()}. Hãy kiểm tra danh mục và ghi chú.", status = ReplyStatus.NO_DATA)
        // One part has no rows: it counts as zero and the rest is still worked out.
        val gap = if (missing.isEmpty()) "" else " ${turn.period.label().replaceFirstChar(Char::uppercaseChar)} chưa ghi khoản $missing nào nên phần đó là 0 đ."
        val covered = hits.flatten()
        if (covered.map { it.id }.distinct().size != covered.size) {
            return AssistantAnswer("Các điều kiện trùng giao dịch. Bạn thu hẹp từng nhóm để mình không tính hai lần nhé.")
        }
        val totals = hits.map { group -> group.sumOf { it.amount } }
        val cut = FinanceTools.cut(totals.mapIndexed { i, amount -> amount to turn.slices[i].percent },
            rows.filter { it.type == TransactionType.EXPENSE && !it.isDeleted }.sumOf { it.amount })
        val base = cut.base
        val scope = turn.slices.joinToString(" + ") { it.label }
        val metrics = buildList {
            add(Metric("Đã chi", base, "${covered.size} giao dịch · ${turn.period.label()}"))
            if (turn.compare) {
                val past = previous.filter { matches(it, turn.slices.single()) }
                if (past.isNotEmpty()) {
                    val change = FinanceTools.Change(past.sumOf { it.amount }, base)
                    add(Metric("Tháng trước", change.before, "${past.size} giao dịch"))
                    add(Metric("Chênh lệch", change.delta, "So với trọn tháng trước"))
                } else add(Metric("Tháng trước", 0, "Không có khoản khớp để so sánh"))
            }
            if (turn.cutting) {
                val breakdown = turn.slices.mapIndexed { i, slice -> "${money(totals[i])} × ${slice.percent}%" }.joinToString(" + ")
                add(Metric("Có thể giảm", cut.saved, breakdown))
                add(Metric("Sau điều chỉnh", cut.left, "Giả định, chưa thay đổi sổ"))
                if (cut.whole != cut.base) add(Metric("Tổng chi sau khi giảm", cut.wholeLeft, "Mọi khoản chi ${turn.period.label()}"))
            }
        }
        val text = when {
            !turn.cutting -> "Có ${covered.size} giao dịch khớp, tổng ${money(base)}."
            turn.focus == ScenarioFocus.WHOLE_LEFT -> "Tổng chi ${turn.period.label()} còn ${money(cut.wholeLeft)} nếu giảm được ${money(cut.saved)}."
            turn.focus == ScenarioFocus.LEFT -> "$scope ${turn.period.label()} còn ${money(cut.left)} sau khi giảm ${money(cut.saved)}."
            else -> "Có thể giảm ${money(cut.saved)} ${turn.period.label()}, $scope còn ${money(cut.left)}."
        }
        return AssistantAnswer(text + gap,
            facts = listOf(Fact("base", cut.base), Fact("saved", cut.saved), Fact("left", cut.left), Fact("whole_left", cut.wholeLeft)), cards = listOf(AnswerCard.Analysis(scope, metrics), AnswerCard.Evidence(covered.sortedByDescending { it.timestampEpochMillis }.take(20), covered.size)))
    }

    /** "Không tính tiền trọ thì tháng này tiêu bao nhiêu": every other expense of the period. */
    private fun without(turn: Turn.Scenario, category: String, rows: List<Transaction>, money: (Long) -> String): AssistantAnswer {
        val spent = rows.filter { it.type == TransactionType.EXPENSE && !it.isDeleted }
        val (left, rest) = spent.partition { it.categoryName == category }
        val label = turn.period.label()
        if (spent.isEmpty()) return AssistantAnswer("${label.replaceFirstChar(Char::uppercaseChar)} bạn chưa ghi khoản chi nào.", status = ReplyStatus.NO_DATA)
        val total = spent.sumOf { it.amount }
        val removed = left.sumOf { it.amount }
        val kept = FinanceTools.without(total, removed)
        return AssistantAnswer("Không tính $category, $label bạn chi ${money(kept)}.",
            facts = listOf(Fact("total", total), Fact("left_out", removed), Fact("without", kept)), cards =
            listOf(AnswerCard.Analysis("Không tính $category", listOf(
                Metric("Đã chi", total, "${spent.size} giao dịch · $label"), Metric(category, removed, "${left.size} giao dịch được bỏ ra"),
                Metric("Sau điều chỉnh", kept, "${rest.size} giao dịch còn lại. Sổ vẫn giữ nguyên"),
            )), AnswerCard.Evidence(rest.sortedByDescending { it.timestampEpochMillis }.take(20), rest.size)))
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
