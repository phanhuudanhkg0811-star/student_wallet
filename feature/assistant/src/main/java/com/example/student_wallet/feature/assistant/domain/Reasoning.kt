package com.example.student_wallet.feature.assistant.domain

import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.feature.assistant.data.rules.CategoryKeywordMatcher
import com.example.student_wallet.feature.assistant.data.rules.Cues
import com.example.student_wallet.feature.assistant.data.rules.FoldedText
import com.example.student_wallet.feature.assistant.data.rules.VietnameseAmountParser
import com.example.student_wallet.feature.assistant.data.rules.Words
import com.example.student_wallet.feature.assistant.domain.answer.AnswerCard
import com.example.student_wallet.feature.assistant.domain.answer.AnswerPart
import com.example.student_wallet.feature.assistant.domain.answer.AssistantAnswer
import com.example.student_wallet.feature.assistant.domain.answer.PartKind
import com.example.student_wallet.feature.assistant.domain.answer.ReplyStatus
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId

/**
 * Questions a single total does not answer although every figure is on the device.
 *
 * | Asked                                                     | [Reasoning]     | Easily mistaken for        |
 * |-----------------------------------------------------------|-----------------|----------------------------|
 * | "giảm 10% và 25% khác nhau sao", "một nhẹ một mạnh"         | [Options]       | one cut                    |
 * | "mình nghĩ do tiền nhà tăng, kiểm tra giúp"                 | [Verify]        | the total of that category |
 * | "nhóm nào kéo lên, nhóm nào kéo xuống", "tiền dư đổi sao"    | [Attribution]   | this month's cash flow     |
 * | "sổ có ghi riêng cà phê không", "có chắc là trà sữa không"   | [Item]          | the total of the category  |
 * | "có kết luận ... được không", "có chắc cuối tháng ..."        | [Certainty]     | not understood             |
 * | "hai mức đó chênh nhau bao nhiêu" after two terms of a goal  | [GoalGap]       | another term               |
 * | "dựa trên mấy tháng"                                       | [Basis]         | not understood             |
 * | "có chi vượt thu không"                                    | [OverIncome]    | a request for advice       |
 * | "chi theo từng nhóm"                                       | [Groups]        | the total                  |
 * | "đã ghi những khoản thu, chi nào"                           | [Recorded]      | spending only              |
 * | "bắt đầu theo dõi thế nào", "tìm khoản ghi thiếu"             | [Tracking]      | advice on spending         |
 */
internal sealed interface Reasoning {
    val within: Period get() = Period.ThisMonth

    /** Each rate is taken from the same recorded amount, never from the result of the one before. */
    data class Options(val category: String?, val rates: List<Int>, val period: Period, val assumed: Boolean) : Reasoning { override val within get() = period }
    data class Verify(val category: String?, val rising: Boolean) : Reasoning
    data class Attribution(val left: Boolean) : Reasoning
    data class Item(val item: String, val category: String?, val repeated: Boolean) : Reasoning
    data class Certainty(val about: Claim, val category: String?, val period: Period = Period.ThisMonth) : Reasoning { override val within get() = period }
    data object Basis : Reasoning
    /** Two versions of one goal next to each other. */
    data class GoalGap(val before: Turn.Goal, val after: Turn.Goal) : Reasoning
    data class OverIncome(val period: Period) : Reasoning { override val within get() = period }
    data class Groups(val period: Period) : Reasoning { override val within get() = period }
    /** [asked] is the kind the question is about, when it is about one. */
    data class Recorded(val period: Period, val any: Boolean, val asked: TransactionType? = null) : Reasoning { override val within get() = period }
    /** With [simpler] the user finds writing things down tiresome. */
    data class Tracking(val category: String?, val missing: Boolean, val simpler: Boolean = false) : Reasoning

    enum class Claim { NOTHING_HAPPENED, SAVED_IT_ALL, END_OF_MONTH, OTHER }

    companion object {
        /** What "nhẹ" and "mạnh" stand for when no rate is given. The reply says that they are examples. */
        val EXAMPLE_RATES = listOf(10, 25)

        fun read(raw: String, frame: SemanticFrame, ctx: ConversationContext): Reasoning? {
            if (frame.worldly || frame.hasAmount) return null
            val words = Words(raw).items
            val folded = FoldedText.fold(raw)
            fun has(cues: Cues) = cues.matches(words)
            val request = SemanticRequest.of(raw, frame)
            val period = frame.period ?: ctx.subject?.period ?: Period.ThisMonth
            val category = frame.expenseCategory
            val yesOrNo = frame.yesOrNo || has(CHECKS) || ENDS_ASKING.matches(words.takeLast(2))

            if (!has(INSTEAD) && frame.expenseCategories.size <= 1) {
                val about = category ?: ctx.subject?.let { it.category ?: it.referent }
                val rates = rates(folded)
                if (rates.size in 2..4 && (Concept.REDUCE_SPENDING in request.concepts || frame.falling)) return Options(about, rates, period, assumed = false)
                if (rates.isEmpty() && request.levels.size == 2 && Concept.REDUCE_SPENDING in request.concepts && about != null) return Options(about, EXAMPLE_RATES, period, assumed = true)
            }
            if (Avoid.LOGGING in request.avoid && has(EASIER) && !frame.asksAmount) return Tracking(category, missing = false, simpler = true)
            if (Concept.TRACKING in request.concepts && Avoid.LOGGING !in request.avoid && !frame.asksAmount && (request.asks.isNotEmpty() || has(STEP))) return Tracking(category, has(MISSING))
            // "Tháng này mình chưa tiêu đồng nào đúng không?"
            if (yesOrNo && has(NOTHING_SPENT) && !frame.asksAmount) return Certainty(Claim.NOTHING_HAPPENED, category, period)
            if (has(CONCLUDES) && !frame.asksAmount) return if (!has(LATER) && !has(SAVES) && has(ABSENT)) Certainty(Claim.NOTHING_HAPPENED, category, period) else Certainty(when {
                has(LATER) -> Claim.END_OF_MONTH
                has(SAVES) -> Claim.SAVED_IT_ALL
                request.item != null || has(IS_IT) && category != null -> return Item(request.item ?: requireNotNull(category), category, has(REPEATED))
                else -> Claim.OTHER
            }, category)
            if (has(EVIDENCE) && request.item != null) return Item(request.item, category, has(REPEATED))
            // "Mình nghĩ do tiền nhà tăng, kiểm tra giúp": a guess to test. "Vì sao tăng" asks for the cause itself.
            if (has(GUESSES) && has(CHECKS) && !frame.why && frame.rising != frame.falling && (category != null || frame.income)) return Verify(category, frame.rising)
            if (has(PULLS_UP) && has(PULLS_DOWN) || frame.namesGroups && frame.rising && frame.falling) return Attribution(left = false)
            // "Sao tổng chi vẫn y như cũ?": equal totals can still hide a rise and a fall.
            if (frame.why && has(UNCHANGED) && category == null && !frame.income && (frame.spending || ctx.comparing)) return Attribution(left = false)
            if ((frame.net || has(LEFT_OVER)) && !frame.why && (frame.comparison || has(CHANGES) && has(EARLIER))) return Attribution(left = true)
            // "Do thu ít đi hay do chi nhiều lên?"
            if (EITHER_SIDE.containsMatchIn(folded)) return Attribution(left = true)
            if (yesOrNo && OVER_INCOME.containsMatchIn(folded)) return OverIncome(period)
            if (has(BY_GROUP) && !frame.highest && !frame.lowest && !frame.comparison && !frame.advice && category == null) return Groups(period)
            if (frame.periods.size <= 1 && (has(BOTH_KINDS) && has(RECORDED) || has(ANY_ENTRY) && yesOrNo && category == null)) return Recorded(period, any = !has(BOTH_KINDS), asked = when { has(BOTH_KINDS) || frame.income && frame.spending -> null; "khoan thu" in folded -> TransactionType.INCOME; "khoan chi" in folded -> TransactionType.EXPENSE; else -> null })
            return null
        }

        /** "Hai mức đó chênh nhau bao nhiêu một tháng?" after the goal was worked out twice. */
        fun goalGap(raw: String, ctx: ConversationContext): GoalGap? {
            val after = ctx.goal ?: return null
            val before = ctx.goalBefore ?: return null
            return GoalGap(before, after).takeIf { Words(raw).items.let { GAP.matches(it) && BOTH.matches(it) } && VietnameseAmountParser.findAllAmounts(raw).isEmpty() }
        }

        fun asksForBasis(raw: String): Boolean = BASIS.matches(Words(raw).items)

        /** Every share the sentence names, in order: "10%", "một phần tư", "một nửa". */
        fun rates(folded: String): List<Int> = RATE.findAll(folded).mapNotNull { hit ->
            when {
                hit.groupValues[1].isNotEmpty() -> hit.groupValues[1].toInt()
                hit.groupValues[2].isNotEmpty() -> 100 / FRACTIONS.getValue(hit.groupValues[2])
                else -> 50
            }.takeIf { it in 1..100 }
        }.distinct().toList()

        private val GAP = Cues("chênh", "chênh nhau", "chênh lệch", "khác nhau", "cách nhau", "hơn nhau", "lệch nhau", "so hai", "hơn kém")
        private val BOTH = Cues("hai", "2", "cả hai", "với nhau", "nhau", "mức trước", "cách trước", "lúc nãy", "hồi nãy")
        private val RATE = Regex("""(?<![\d.,-])(\d{1,3})\s*(?:%|phan tram)|\bmot phan (ba|tu|bon|nam|muoi)\b|\b(?:mot nua|phan nua)\b""")
        private val FRACTIONS = mapOf("ba" to 3, "tu" to 4, "bon" to 4, "nam" to 5, "muoi" to 10)
        private val ENDS_ASKING = Cues("chưa", "không", "hông", "ko")
        private val INSTEAD = Cues("thay vì", "chứ không", "không phải", "đổi từ")
        private val EASIER = Cues("đơn giản", "dễ hơn", "nhanh hơn", "cách nào", "gọn", "đỡ mất công", "làm sao", "sao giờ", "sao đây")
        private val STEP = Cues("bước", "cách", "chỉ mình", "bắt đầu", "sao")
        private val MISSING = Cues("còn thiếu", "khoản thiếu", "ghi thiếu", "ghi sót", "sót khoản", "quên ghi")
        private val CONCLUDES = Cues("kết luận", "khẳng định", "đủ cơ sở", "có chắc", "chắc chắn", "chứng tỏ", "có nghĩa là", "chắc là .. không")
        private val LATER = Cues("cuối tháng", "hết tháng", "cứ như vậy", "cứ thế", "cứ như thế", "về sau")
        private val SAVES = Cues("tiết kiệm", "để dành", "còn nguyên", "dư hết", "giữ được", "dư được")
        private val ABSENT = Cues("không có ghi", "không ghi", "chưa ghi", "không hề", "không có khoản", "chưa có khoản", "không thấy ghi", "trống")
        private val NOTHING_SPENT = Cues("chưa tiêu đồng nào", "không tiêu đồng nào", "chưa chi đồng nào", "không chi đồng nào", "chưa tiêu gì", "không tiêu gì", "chưa chi gì", "không chi gì", "chưa xài đồng nào", "không xài gì")
        private val IS_IT = Cues("có chắc là", "chắc là")
        private val EVIDENCE = Cues("bằng chứng", "ghi riêng", "có ghi", "ghi rõ", "tách riêng", "có riêng", "có chắc là", "có phải là", "tính riêng", "thấy ghi")
        private val REPEATED = Cues("liên tục", "thường xuyên", "hay mua", "mấy lần", "đều đều", "lặp lại", "suốt")
        private val GUESSES = Cues("mình nghĩ", "tôi nghĩ", "tui nghĩ", "nghi", "giả thuyết", "hình như", "chắc do", "chắc tại", "có phải", "phải chăng", "đoán", "cho là", "cho rằng", "có đúng")
        private val CHECKS = Cues("kiểm tra", "kiểm chứng", "xem đúng", "đúng không", "phải không", "có đúng", "có phải", "đối chiếu giúp", "xem lại giúp", "soi giúp")
        private val PULLS_UP = Cues("kéo lên", "đội lên", "đẩy lên", "làm tăng", "nhóm tăng", "nhóm nào tăng")
        private val PULLS_DOWN = Cues("kéo xuống", "làm giảm", "nhóm giảm", "nhóm nào giảm", "bớt xuống", "hạ xuống")
        private val LEFT_OVER = Cues("tiền dư", "phần dư", "khoản dư", "tiền để dành", "thu trừ chi", "tiền còn dư")
        private val CHANGES = Cues("thay đổi", "khác", "chênh", "lệch", "tăng", "giảm")
        private val EARLIER = Cues("cùng kỳ", "tháng trước", "kỳ trước")
        private val OVER_INCOME = Regex("""\b(?:chi|tieu|xai)\b(?: \w+){0,3} (?:vuot|hon|qua|lo|nhieu hon)(?: \w+){0,2} (?:thu nhap|thu|luong)\b""")
        private val UNCHANGED = Cues("y như cũ", "vẫn như cũ", "như cũ", "không đổi", "không thay đổi", "vẫn vậy", "vẫn thế", "vẫn bằng", "bằng nhau", "y chang", "không giảm", "vẫn không giảm")
        private val EITHER_SIDE = Regex("""\b(?:do|vi|tai) (?:thu|luong|thu nhap|tien vao)\b.*\bhay(?: la)?(?: (?:do|vi|tai))? (?:chi|tieu|xai)\b|\b(?:do|vi|tai) (?:chi|tieu|xai)\b.*\bhay(?: la)?(?: (?:do|vi|tai))? (?:thu|luong|thu nhap)\b""")
        private val BY_GROUP = Cues("theo nhóm", "theo từng nhóm", "từng nhóm", "theo danh mục", "từng danh mục", "theo từng danh mục", "từng mục", "chia theo nhóm")
        private val BOTH_KINDS = Cues("thu và chi", "thu với chi", "thu lẫn chi", "thu chi nào", "khoản thu nào", "thu và khoản chi")
        private val RECORDED = Cues("ghi", "ghi nhận", "có trong sổ", "trong sổ", "nhập")
        private val ANY_ENTRY = Cues("có giao dịch nào", "có khoản nào vừa", "có khoản nào được ghi", "có gì trong sổ", "có khoản nào trong sổ", "có khoản chi nào trong sổ", "có khoản thu nào trong sổ", "có khoản chi nào được ghi", "có khoản thu nào được ghi")
        private val BASIS = Cues("dựa trên mấy", "dựa vào mấy", "dựa trên bao nhiêu", "dựa vào đâu", "dựa trên đâu", "căn cứ vào đâu", "căn cứ gì", "lấy từ đâu", "tính từ mấy tháng", "dữ liệu mấy tháng", "bao nhiêu tháng dữ liệu", "lấy mấy tháng")
    }
}

/** The rows a [Reasoning] looks at. [earlier] covers the same number of days one month before. */
internal class ReasoningRows(val rows: List<Transaction>, val earlier: List<Transaction>, val finished: List<Transaction>, val everything: List<Transaction>, val days: Int, val daysLeft: Int, val zone: ZoneId)

/** Answers a [Reasoning]. Every sentence says no more than the rows show; in particular, "not recorded" is never "did not happen". */
internal object LedgerReasoner {
    fun answer(question: Reasoning, data: ReasoningRows, goal: Turn.Goal?, money: (Long) -> String): AssistantAnswer = when (question) {
        is Reasoning.Options -> options(question, data, money)
        is Reasoning.Verify -> verify(question, data, money)
        is Reasoning.Attribution -> attribution(question.left, data, money)
        is Reasoning.Item -> item(question, data, money)
        is Reasoning.Certainty -> certainty(question, data, money)
        is Reasoning.GoalGap -> goalGap(question, money)
        Reasoning.Basis -> basis(data, goal, money)
        is Reasoning.OverIncome -> overIncome(question.period, data, money)
        is Reasoning.Groups -> groups(question.period, data, money)
        is Reasoning.Recorded -> recorded(question, data, money)
        is Reasoning.Tracking -> tracking(question)
    }

    private fun List<Transaction>.spent() = filter { it.type == TransactionType.EXPENSE && !it.isDeleted }
    private fun List<Transaction>.received() = filter { it.type == TransactionType.INCOME && !it.isDeleted }
    private fun List<Transaction>.sum() = sumOf { it.amount }
    private fun Period.capital() = label().replaceFirstChar(Char::uppercaseChar)

    private fun say(text: String, kind: PartKind = PartKind.CALCULATION, cards: List<AnswerCard> = emptyList(), next: List<String> = emptyList(), status: ReplyStatus = ReplyStatus.ANSWERED) =
        AssistantAnswer(text, cards, status, parts = listOf(AnswerPart(kind, text)), next = next)

    private fun options(q: Reasoning.Options, data: ReasoningRows, money: (Long) -> String): AssistantAnswer {
        val base = data.rows.spent().filter { q.category == null || it.categoryName == q.category }.sum()
        val name = q.category ?: "Tổng chi"
        if (base == 0L) return say("${q.period.capital()} chưa ghi khoản ${q.category ?: "chi"} nào nên chưa có mức gốc để tính thử.", PartKind.FACT, status = ReplyStatus.NO_DATA)
        val cuts = q.rates.map { it to FinanceTools.percentOf(base, it) }
        val lines = cuts.joinToString("; ") { (rate, saved) -> "giảm $rate% tiết kiệm ${money(saved)}, còn ${money(base - saved)}" }
        val gap = cuts.maxOf { it.second } - cuts.minOf { it.second }
        val lead = if (q.assumed) "Mình lấy ví dụ mức nhẹ ${q.rates.first()}% và mức mạnh ${q.rates.last()}%. " else ""
        val text = "$lead$name ${q.period.label()} là ${money(base)}: $lines. Hai mức chênh nhau ${money(gap)}.".let { if (cuts.size == 2) it else it.replace("Hai mức chênh nhau", "Mức cao nhất và thấp nhất chênh nhau") } + " Đây chỉ là tính thử, sổ không đổi."
        return say(text, PartKind.SCENARIO, listOf(AnswerCard.Analysis("$name: so các mức giảm", listOf(Metric("Mức gốc", base)) + cuts.map { (rate, saved) -> Metric("Giảm $rate%", saved, "Còn ${money(base - saved)}") } + Metric("Chênh lệch", gap))))
    }

    private fun verify(q: Reasoning.Verify, data: ReasoningRows, money: (Long) -> String): AssistantAnswer {
        val name = q.category ?: "Phần thu"
        fun part(rows: List<Transaction>) = (if (q.category == null) rows.received() else rows.spent().filter { it.categoryName == q.category }).sum()
        val before = part(data.earlier)
        val after = part(data.rows)
        if (data.earlier.spent().isEmpty() && data.earlier.received().isEmpty()) return say("Chưa kiểm tra được: tháng trước chưa ghi khoản nào cùng kỳ để so. Tháng này $name là ${money(after)}.", PartKind.FACT, status = ReplyStatus.NO_DATA)
        val delta = after - before
        val holds = if (q.rising) delta > 0 else delta < 0
        val moved = when {
            before == 0L && after > 0 -> "tháng trước chưa ghi khoản nào cùng kỳ, tháng này là ${money(after)}"
            delta == 0L -> "hai kỳ bằng nhau, đều ${money(after)}"
            delta > 0 -> "tăng ${money(delta)}, từ ${money(before)} lên ${money(after)}"
            else -> "giảm ${money(-delta)}, từ ${money(before)} xuống ${money(after)}"
        }
        val total = data.rows.spent().sum() - data.earlier.spent().sum()
        val others = changes(data).filter { it.first != q.category && it.second > 0 }.take(2)
        val rest = when {
            q.category == null || total <= 0 -> ""
            holds -> " Tổng chi tăng ${money(total)}, nên nhóm này góp ${if (delta >= total) "trọn phần tăng" else "một phần"}."
            others.isNotEmpty() -> " Tổng chi tăng ${money(total)}: kéo lên là ${others.joinToString(" và ") { (group, amount) -> "$group (+${money(amount)})" }}" + changes(data).filter { it.second < 0 }.takeLast(2).let { down -> if (down.isEmpty()) "." else ", kéo xuống là ${down.joinToString(" và ") { (group, amount) -> "$group (−${money(-amount)})" }}." }
            else -> ""
        }
        val lead = if (holds) "Sổ cho thấy đúng là vậy" else "Sổ không cho thấy điều đó"
        return say("$lead: $name, so với cùng kỳ tháng trước, $moved.$rest", cards = listOf(AnswerCard.Analysis("$name: cùng kỳ hai tháng", listOf(Metric("Tháng trước", before), Metric("Tháng này", after), Metric("Chênh lệch", delta)))))
    }

    /** Every group with its change, largest rise first. */
    private fun changes(data: ReasoningRows): List<Pair<String, Long>> {
        val before = data.earlier.spent().groupBy { it.categoryName }.mapValues { it.value.sum() }
        val after = data.rows.spent().groupBy { it.categoryName }.mapValues { it.value.sum() }
        return (before.keys + after.keys).map { it to (after[it] ?: 0L) - (before[it] ?: 0L) }.sortedByDescending { it.second }
    }

    fun attribution(left: Boolean, data: ReasoningRows, money: (Long) -> String): AssistantAnswer {
        if (data.earlier.spent().isEmpty() && data.earlier.received().isEmpty()) return say("Tháng trước chưa ghi khoản nào cùng kỳ nên chưa so sánh được.", PartKind.FACT, status = ReplyStatus.NO_DATA)
        val spent = FinanceTools.Change(data.earlier.spent().sum(), data.rows.spent().sum())
        val income = FinanceTools.Change(data.earlier.received().sum(), data.rows.received().sum())
        // Without income on record in one of the two periods, "thu trừ chi" would compare a real figure with a gap in the ledger.
        val gap = if (!left) null else when { income.before == 0L -> "Tháng trước"; income.after == 0L -> "Tháng này"; else -> null }
        val rest = FinanceTools.Change(income.before - spent.before, income.after - spent.after)
        fun moved(change: Long, same: String) = when { change > 0 -> "tăng ${money(change)}"; change < 0 -> "giảm ${money(-change)}"; else -> same }
        val all = changes(data)
        val fresh = all.filter { (name, _) -> data.earlier.spent().none { it.categoryName == name } }.map { it.first }.toSet()
        fun list(groups: List<Pair<String, Long>>) = groups.joinToString(", ") { (name, amount) -> "$name ${if (amount > 0) "+" else "−"}${money(kotlin.math.abs(amount))}" + if (name in fresh) " (tháng trước chưa ghi)" else "" }
        val up = all.filter { it.second > 0 }
        val down = all.filter { it.second < 0 }.reversed()
        val same = all.filter { it.second == 0L }
        val head = if (gap != null) "$gap chưa ghi khoản thu nào trong cùng kỳ nên chưa so được phần còn dư. Riêng phần chi ${moved(spent.delta, "không đổi")} so với cùng kỳ tháng trước."
            else if (left) "Thu trừ chi tháng này ${money(rest.after)}, cùng kỳ tháng trước ${money(rest.before)}: ${moved(rest.delta, "không đổi")}. Phần thu ${moved(income.delta, "không đổi")}, phần chi ${moved(spent.delta, "không đổi")}."
            else if (spent.delta == 0L && up.isNotEmpty() && down.isNotEmpty()) "Tổng chi bằng cùng kỳ tháng trước, đều ${money(spent.after)}, vì phần tăng và phần giảm vừa bù nhau."
            else "So với cùng kỳ tháng trước, tổng chi ${moved(spent.delta, "không đổi")}."
        val body = listOfNotNull(up.takeIf { it.isNotEmpty() }?.let { "Kéo lên: ${list(it)}." }, down.takeIf { it.isNotEmpty() }?.let { "Kéo xuống: ${list(it)}." }, same.takeIf { it.isNotEmpty() }?.let { groups -> "Không đổi: ${groups.joinToString(", ") { it.first }}." })
        val rows = (if (left && gap == null) listOf(Metric("Thu trừ chi tháng trước", rest.before), Metric("Thu trừ chi tháng này", rest.after)) else emptyList()) + all.filter { it.second != 0L }.map { Metric(it.first, it.second) } + Metric("Tổng chi thay đổi", spent.delta)
        return say((listOf(head) + body).joinToString(" "), cards = listOf(AnswerCard.Analysis("Thay đổi trong ${data.days} ngày đầu tháng", rows)))
    }

    private fun item(q: Reasoning.Item, data: ReasoningRows, money: (Long) -> String): AssistantAnswer {
        val hits = data.rows.spent().filter { FoldedText(it.note).find(q.item, false).isNotEmpty() }
        val group = q.category?.let { name -> data.rows.spent().filter { it.categoryName == name } }.orEmpty()
        val within = "tháng này"
        if (hits.isEmpty()) {
            val near = if (group.isEmpty()) "" else " Tháng này có ${group.size} khoản ${q.category}, tổng ${money(group.sum())}, nhưng ghi chú không nói rõ là ${q.item} nên mình không dám chắc."
            return say("Sổ $within chưa có khoản nào ghi rõ “${q.item}”.$near Lần sau bạn ghi kèm tên món, ví dụ “${q.item} 30k”, thì mình tách riêng được.", PartKind.FACT)
        }
        val dates = hits.map { Instant.ofEpochMilli(it.timestampEpochMillis).atZone(data.zone).toLocalDate() }.distinct().sorted()
        val often = if (!q.repeated) "" else if (dates.size >= 3) " Các khoản rơi vào ${dates.size} ngày khác nhau." else " Mới có ${dates.size} ngày, chưa đủ để nói là liên tục."
        return say("Sổ $within có ${hits.size} khoản ghi “${q.item}”, tổng ${money(hits.sum())}.$often", PartKind.FACT, listOf(AnswerCard.Evidence(hits.take(20), hits.size)))
    }

    private fun certainty(q: Reasoning.Certainty, data: ReasoningRows, money: (Long) -> String): AssistantAnswer {
        val income = data.rows.received().sum()
        val spent = data.rows.spent().sum()
        return when (q.about) {
            Reasoning.Claim.NOTHING_HAPPENED -> data.rows.spent().filter { q.category == null || it.categoryName == q.category }.takeIf { it.isNotEmpty() }?.let { rows ->
                say("Không phải vậy. ${q.period.capital()} sổ có ${rows.size} khoản ${q.category ?: "chi"}, tổng ${money(rows.sum())}.", PartKind.FACT, listOf(AnswerCard.Evidence(rows.take(20), rows.size)))
            } ?: say("Không kết luận vậy được. Sổ chỉ cho biết bạn chưa ghi khoản ${q.category?.let { "$it nào" } ?: "nào"}. Có thể bạn không chi, cũng có thể đã chi mà chưa ghi.", PartKind.FACT)
            Reasoning.Claim.SAVED_IT_ALL -> say(when {
                income == 0L -> "Chưa. Tháng này sổ chưa có khoản thu nào nên chưa biết để dành được bao nhiêu."
                spent == 0L -> "Chưa đủ cơ sở. Sổ mới có phần thu ${money(income)}, chưa ghi khoản chi nào. Khi ghi đủ các khoản đã chi thì mới biết còn dư bao nhiêu."
                else -> "Không phải toàn bộ. Tháng này thu ${money(income)}, đã ghi chi ${money(spent)}, chênh lệch ${money(income - spent)}. Các khoản chưa ghi sẽ làm con số này nhỏ đi."
            }, PartKind.FACT)
            Reasoning.Claim.END_OF_MONTH -> say((if (income == 0L && spent == 0L) "Chưa nói trước được vì tháng này sổ còn trống."
                else "Chưa chắc. Thu trừ chi ${money(income - spent)} là tính tới hôm nay" + if (data.daysLeft > 0) ", tháng còn ${data.daysLeft} ngày nên khoản chi hay thu mới sẽ làm số này thay đổi." else ".") +
                " Muốn ước tính, bạn bấm “Dự báo cuối tháng”.", PartKind.FORECAST, next = listOf("Dự báo cuối tháng", "Chi tiêu tháng này"))
            Reasoning.Claim.OTHER -> say("Chỉ dựa vào sổ thì mình chưa khẳng định được. Sổ tháng này có ${data.rows.received().size} khoản thu và ${data.rows.spent().size} khoản chi; điều gì chưa ghi thì mình không biết.", PartKind.FACT)
        }
    }

    private fun goalGap(q: Reasoning.GoalGap, money: (Long) -> String): AssistantAnswer {
        fun each(goal: Turn.Goal): Long = ((goal.target - (goal.saved ?: 0)).coerceAtLeast(0) + requireNotNull(goal.months) - 1) / requireNotNull(goal.months)
        val (before, after) = each(q.before) to each(q.after)
        fun line(goal: Turn.Goal, amount: Long) = "${goal.months} tháng" + (if (q.before.target != q.after.target) ", giá ${money(goal.target)}" else "") + (if (q.before.saved != q.after.saved) ", đã có ${money(goal.saved ?: 0)}" else "") + ": ${money(amount)} mỗi tháng"
        val gap = kotlin.math.abs(before - after)
        return say("${line(q.before, before)}; ${line(q.after, after)}. " + if (gap == 0L) "Hai mức bằng nhau." else "Chênh nhau ${money(gap)} mỗi tháng.", cards = listOf(AnswerCard.Analysis("So hai mức để dành", listOf(
            Metric("${q.before.months} tháng", before), Metric("${q.after.months} tháng", after), Metric("Chênh lệch", gap)))))
    }

    private fun basis(data: ReasoningRows, goal: Turn.Goal?, money: (Long) -> String): AssistantAnswer {
        val months = finishedMonths(data.finished, data.zone)
        if (goal == null) return say("Các số mình đưa đều cộng từ khoản đã ghi trong sổ. Tháng này có ${data.rows.spent().size} khoản chi và ${data.rows.received().size} khoản thu.", PartKind.FACT)
        if (months.isEmpty()) return say("Chưa có tháng nào đã kết thúc mà ghi đủ cả thu lẫn chi, nên mình chỉ chia đều số tiền còn thiếu, chưa đánh giá được bạn góp nổi hay không.", PartKind.FACT, status = ReplyStatus.NO_DATA)
        val average = months.values.sum() / months.size
        return say("Mình xem ${months.size} tháng đã kết thúc có ghi cả thu lẫn chi: ${months.entries.joinToString(", ") { (month, left) -> "tháng ${month.monthValue} dư ${money(left)}" }}." +
            if (months.size == 1) " Mới một tháng nên chưa thể coi là mức dư đều đặn." else " Trung bình dư ${money(average)} mỗi tháng.", PartKind.FACT)
    }

    /** What each finished month left over, for months with both income and spending on record. */
    fun finishedMonths(rows: List<Transaction>, zone: ZoneId): Map<YearMonth, Long> = rows.filterNot { it.isDeleted }.groupBy { YearMonth.from(Instant.ofEpochMilli(it.timestampEpochMillis).atZone(zone)) }
        .mapNotNull { (month, all) -> if (all.received().isEmpty() || all.spent().isEmpty()) null else month to all.received().sum() - all.spent().sum() }.sortedBy { it.first }.toMap()

    private fun overIncome(period: Period, data: ReasoningRows, money: (Long) -> String): AssistantAnswer {
        val flow = FinanceTools.flow(data.rows.received().sum(), data.rows.spent().sum())
        val label = period.label()
        if (flow.income == 0L) return say(if (flow.expense == 0L) "${period.capital()} sổ chưa có khoản thu hay chi nào." else "Chưa so được: $label sổ chưa ghi khoản thu nào, còn chi là ${money(flow.expense)}.", PartKind.FACT, status = ReplyStatus.NO_DATA)
        val text = when {
            flow.net < 0 -> "Có. ${period.capital()} chi ${money(flow.expense)}, vượt phần thu ${money(flow.income)} là ${money(-flow.net)}."
            flow.net == 0L -> "Không vượt, vừa đúng bằng nhau: thu và chi $label đều ${money(flow.income)}."
            else -> "Không. ${period.capital()} thu ${money(flow.income)}, chi ${money(flow.expense)}, còn ${money(flow.net)}."
        }
        return say(text, cards = listOf(AnswerCard.Analysis("Thu trừ chi $label", listOf(Metric("Thu", flow.income), Metric("Chi", flow.expense), Metric("Chênh lệch", flow.net)))))
    }

    private fun groups(period: Period, data: ReasoningRows, money: (Long) -> String): AssistantAnswer {
        val totals = data.rows.spent().groupBy { it.categoryName }.map { it.key to it.value.sum() }.sortedByDescending { it.second }
        if (totals.isEmpty()) return say("${period.capital()} bạn chưa ghi khoản chi nào.", PartKind.FACT, status = ReplyStatus.NO_DATA)
        val whole = totals.sumOf { it.second }
        return say("${period.capital()} chi ${money(whole)}: ${totals.joinToString(", ") { (name, amount) -> "$name ${money(amount)}" }}.",
            cards = listOf(AnswerCard.Analysis("Chi theo nhóm ${period.label()}", totals.map { Metric(it.first, it.second) } + Metric("Tổng chi", whole))))
    }

    private fun recorded(q: Reasoning.Recorded, data: ReasoningRows, money: (Long) -> String): AssistantAnswer {
        val label = q.period.label()
        val income = data.rows.received()
        val spent = data.rows.spent()
        if (income.isEmpty() && spent.isEmpty()) return say(if (data.everything.any { !it.isDeleted }) "${q.period.capital()} sổ chưa có khoản nào." else "Chưa. Sổ của bạn chưa có giao dịch nào.", PartKind.FACT, next = listOf("Ghi giúp mình một khoản"), status = ReplyStatus.NO_DATA)
        fun part(rows: List<Transaction>, kind: String) = if (rows.isEmpty()) "chưa ghi khoản $kind nào" else "${rows.size} khoản $kind, tổng ${money(rows.sum())}"
        val list = (income + spent).sortedByDescending { it.timestampEpochMillis }
        val found = when (q.asked) { TransactionType.INCOME -> income.isNotEmpty(); TransactionType.EXPENSE -> spent.isNotEmpty(); null -> true }
        return say((if (q.any) { if (found) "Có. " else "Chưa. " } else "") + "${q.period.capital()} sổ có ${part(income, "thu")}" + (if (income.isEmpty() || spent.isEmpty()) "; " else " và ") + "${part(spent, "chi")}.", PartKind.FACT, listOf(AnswerCard.TransactionList("Đã ghi $label", list.take(10))))
    }

    private fun tracking(q: Reasoning.Tracking): AssistantAnswer = if (q.missing)
        say("Bạn mở lịch sử ngân hàng hoặc ví điện tử, dò từng dòng với tab Giao dịch. Khoản nào chưa có thì nhắn mình, ví dụ “ăn trưa 35k hôm qua”, mình soạn nháp để bạn lưu.", PartKind.ADVICE, next = listOf("Mấy giao dịch gần đây", "Ghi giúp mình một khoản"))
    // What the app really does: several entries in one message become one draft.
    else if (q.simpler) say("Vậy khỏi ghi từng lần. Cuối ngày bạn gom vào một tin, ví dụ “cơm 35k, cà phê 20k, xăng 50k”, mình tách sẵn từng khoản, bạn chỉ xem lại rồi lưu. Bận quá thì ghi mấy khoản lớn trước cũng được.", PartKind.ADVICE, next = listOf("Ghi giúp mình một khoản"))
    else {
        val (example, name) = when (q.category) {
            CategoryKeywordMatcher.ENTERTAINMENT -> "xem phim 80k" to "Giải trí"
            CategoryKeywordMatcher.FOOD -> "bún bò 35k" to "Ăn uống"
            CategoryKeywordMatcher.TRANSPORT -> "đổ xăng 50k" to "Di chuyển"
            else -> "bún bò 35k" to null
        }
        say("Mỗi lần chi, bạn nhắn ngay cho mình, ví dụ “$example”, rồi bấm Lưu trên nháp. Cuối tuần hỏi “${name ?: "Chi tiêu"} tuần này bao nhiêu” là thấy ngay.", PartKind.ADVICE, next = listOf("Ghi giúp mình một khoản", "${name ?: "Chi tiêu"} tuần này bao nhiêu"))
    }
}
