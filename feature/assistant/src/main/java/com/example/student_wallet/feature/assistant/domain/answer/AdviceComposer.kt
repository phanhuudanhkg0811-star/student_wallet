package com.example.student_wallet.feature.assistant.domain.answer

import com.example.student_wallet.feature.assistant.data.rules.CategoryKeywordMatcher
import com.example.student_wallet.feature.assistant.domain.AdviceEvidence
import com.example.student_wallet.feature.assistant.domain.AdvicePlan
import com.example.student_wallet.feature.assistant.domain.AdviceText
import com.example.student_wallet.feature.assistant.domain.AdviceTool
import com.example.student_wallet.feature.assistant.domain.AdviceFit
import com.example.student_wallet.feature.assistant.domain.Ask
import com.example.student_wallet.feature.assistant.domain.Avoid
import com.example.student_wallet.feature.assistant.domain.Strategy
import com.example.student_wallet.feature.assistant.domain.Concept
import com.example.student_wallet.feature.assistant.domain.Level
import com.example.student_wallet.feature.assistant.domain.Fact
import com.example.student_wallet.feature.assistant.domain.Figures
import com.example.student_wallet.feature.assistant.domain.FinanceTools
import com.example.student_wallet.feature.assistant.domain.Metric
import com.example.student_wallet.feature.assistant.domain.NextMove
import com.example.student_wallet.feature.assistant.domain.SemanticRequest
import com.example.student_wallet.feature.assistant.domain.Period
import com.example.student_wallet.feature.assistant.domain.Signal
import com.example.student_wallet.feature.assistant.domain.Tip
import com.example.student_wallet.feature.assistant.domain.Unfit
import com.example.student_wallet.feature.assistant.domain.label

/** [answer], what it was about, the advice from Gemini in it, and why the rest was left out. */
internal class Advised(val answer: AssistantAnswer, val group: String?, val used: List<Tip>, val unfit: List<Pair<Tip, Unfit>>, val usesLedger: Boolean, private val line: Boolean = false, val stated: Stated? = null) {
    /** Whether any of the wording is Gemini's. */
    val spoken get() = used.isNotEmpty() || line
}

/** What the user said they have, which is not what the ledger holds. The two are never put into one sum. */
internal data class Stated(val income: Long, val fixed: Long?) {
    fun sum(money: (Long) -> String): String? = fixed?.let {
        "Theo số bạn đưa: thu ${money(income)}, khoản cố định ${money(it)}, " + if (income >= it) "còn ${money(income - it)} cho các khoản khác." else "thiếu ${money(it - income)}."
    }
}

/**
 * Puts a reply to an open question together: what the ledger shows about it, in the device's words and figures, then the advice
 * that fits it. [round] only varies the wording, so that two replies in a row do not open the same way. Advice in [said] was
 * already given in this conversation and is not repeated.
 */
internal class AdviceComposer(private val money: (Long) -> String, private val round: Int = 0, private val said: Set<String> = emptySet(), private val recent: Set<Strategy> = emptySet()) {

    fun compose(plan: AdvicePlan, question: SemanticRequest, evidence: AdviceEvidence, percent: Int? = null, stated: Stated? = null): Advised {
        val label = evidence.period.label()
        val topics = AdviceFit.topics(question)
        // What is left to look at when the user ruled something out.
        val rest = if (question.untouched.isEmpty() || topics.isNotEmpty()) emptyList() else evidence.groups.filter { it.first !in question.spared }
        val target = question.categories.singleOrNull() ?: plan.category?.takeIf { it !in question.spared } ?: rest.firstOrNull { it.first in AdviceText.FLEXIBLE }?.first ?: rest.singleOrNull()?.first
        val (fitting, unfit) = AdviceFit.rank(if (stated == null) plan.tips else plan.tips.filter { it.signal == Signal.ANY }, question, evidence.signals, said, target, recent) { AdviceText.fill(it.text, values(it.signal, evidence.signals[it.signal], target ?: evidence.groups.firstOrNull { (name, _) -> name in AdviceText.FLEXIBLE && name !in question.spared }?.first)) }
        fun written(tip: Tip): String? = AdviceText.fill(tip.text, values(tip.signal, evidence.signals[tip.signal], target ?: evidence.groups.firstOrNull { (name, _) -> name in AdviceText.FLEXIBLE && name !in question.spared }?.first))
            // Shown alone, "Hoặc mình ..." has lost what it was the alternative to.
            ?.let { text -> CONNECTIVE.replace(text, "").replaceFirstChar(Char::uppercaseChar) }
            ?.let { text -> if (plan.local && question.levels.size > 1) AdviceFit.weightLabel(tip) + text.replaceFirstChar(Char::lowercaseChar) else text }
        val wanted = question.count?.takeIf { !question.parts } ?: if (question.several && !question.parts) 2 else 1
        val tips = if (question.figuresOnly) emptyList() else AdviceFit.oneOfEach(fitting.distinctBy { it.strategy ?: it.text }, question).take(wanted.coerceAtMost(AdvicePlan.MAX_TIPS))
            // "một nhẹ một mạnh": in the order they were written, which is the order they were asked for.
            .sortedBy(plan.tips::indexOf).let { AdviceFit.lightFirst(it, question) }
        val left = unfit + fitting.filter { it !in tips }.map { it to Unfit.LESS_FITTING }
        val planned = Concept.BUDGETING in topics && Ask.PLAN in question.asks && plan.tools.isNotEmpty()
        // The split below already is the answer; an opening line would say the same once more.
        val say = plan.say?.takeIf { it !in said && !question.figuresOnly && !(planned && question.parts) }
        // Gemini saw no use in figures and the question does not need them either: then it is a chat, not a report.
        if (stated != null && (stated.fixed != null || tips.isNotEmpty() || say != null) || plan.tools.isEmpty() && !question.needsLedger && question.untouched.isEmpty() && !question.figuresOnly) return talk(say, tips, left, plan, question, wanted, evidence, stated, ::written)
        if (evidence.expense == 0L && evidence.income == 0L || evidence.expense == 0L && question.needsLedger) return empty(say, tips, left, question, label)

        val order = (listOfNotNull(tips.firstOrNull()?.signal?.takeIf { it != Signal.ANY }) + relevant(question)).distinct().filter { it in evidence.signals }
        // A tip that names the figures itself has already said the finding.
        val told = tips.filter { tip -> AdviceText.placeholders(tip.text).let { "group" in it && ("amount" in it || "change" in it) || "left" in it } }.map { it.signal }
        val named = question.categories.mapNotNull { name -> evidence.groups.firstOrNull { it.first == name } }
        val shift = if (question.asks.contains(Ask.FIND_CAUSE) && question.concepts.any { it == Concept.LESS_LEFT || it == Concept.INCOME_UNCHANGED }) evidence.shift(money) else null
        val shown = if (shift != null) emptyList() else pick(order - told.toSet(), evidence).take(if (told.isEmpty()) 2 else 1).filter { signal ->
            val group = evidence.signals[signal]?.group
            // Figures about something else than the topic only look like an answer.
            (named.isEmpty() || group == null) && group !in question.spared && (topics.isEmpty() || signal == Signal.MANY_SMALL_EXPENSES && Concept.SMALL_EXPENSES in topics || Concept.AVOID_BORROWING in topics) && question.item == null
        }
        val group = (tips.map { it.signal } + shown).firstNotNullOfOrNull { evidence.signals[it]?.group } ?: named.maxByOrNull { it.second }?.first
            ?: rest.firstOrNull { it.first in AdviceText.FLEXIBLE }?.first ?: evidence.leaders.singleOrNull()?.first?.takeIf { it !in question.untouched && topics.isEmpty() }

        val parts = mutableListOf<AnswerPart>()
        if (question.verdict && VERDICTS.none { it in evidence.signals } && evidence.expense > 0) parts += AnswerPart(PartKind.FACT, say("Chưa đủ căn cứ để nói là nhiều quá.", "Nhìn vào sổ thì chưa thể kết luận là quá mức."))
        val item = question.item?.let { evidence.item(it, question.categories.firstOrNull(), money) }
        when {
            shift != null -> parts += AnswerPart(PartKind.CALCULATION, shift.text)
            item != null -> parts += AnswerPart(PartKind.FACT, item)
            named.isNotEmpty() && told.none { evidence.signals[it]?.group == named.singleOrNull()?.first } -> parts += AnswerPart(PartKind.CALCULATION, asked(named, evidence, label))
        }
        if (Concept.BUDGETING in topics && Ask.PLAN in question.asks) split(question.count.takeIf { question.parts }, evidence, label, question.nextMonth)?.let { parts += it }
        if (rest.isNotEmpty()) parts += AnswerPart(PartKind.CALCULATION, remaining(rest, label))
        val findings = findings(shown, evidence, label)
        parts += findings.ifEmpty { if (parts.isEmpty() && told.isEmpty() && topics.isEmpty()) listOfNotNull(plain(evidence, label)) else emptyList() }
        val filled = tips.mapNotNull(::written)
        val asksLevel = if (Level.STRONG in question.levels) STRONG_PERCENT else null
        val cut = if ((asksLevel != null || AdviceTool.SCENARIO in plan.tools || percent != null) && topics.isEmpty() && !question.perOccasion && shift == null && !question.figuresOnly && (question.count == null || filled.isEmpty())) cut(group.takeIf { it !in question.spared }, evidence, percent ?: asksLevel) else null
        parts += filled.map { AnswerPart(PartKind.ADVICE, it) }
        val silent = parts.isEmpty()
        // "Khá đều" would be untrue when a group did rise, so what stands out is said first.
        if (silent && plan.tips.isEmpty()) parts += findings(pick(relevant(question).filter { it in evidence.signals && evidence.signals[it]?.group !in question.spared }, evidence).take(1), evidence, label).ifEmpty { listOfNotNull(plain(evidence, label)) }
        parts += listOfNotNull(quick(question))
        val gap = gap(plan, question, filled.size, wanted, silent).takeIf { cut == null || question.rejected.isNotEmpty() }
        parts += listOfNotNull(cut, gap)

        // The same figure twice in a row says nothing new, unless it is all there is to say.
        if (filled.isNotEmpty()) parts.removeAll { it.kind != PartKind.ADVICE && it.text in said }
        val figures = parts.filter { it.kind == PartKind.FACT || it.kind == PartKind.CALCULATION }
        return Advised(
            AssistantAnswer(
                text = (listOf(say.orEmpty(), figures.joinToString(" ") { it.text }) + advice(filled, question) + listOfNotNull(cut?.text, quick(question)?.text, gap?.text).joinToString(" ")).filter { it.isNotBlank() }.joinToString("\n\n"),
                cards = shift?.cards ?: card(shown + told, named.ifEmpty { rest.take(4) }, evidence, label),
                facts = listOf(Fact("income", evidence.income), Fact("expense", evidence.expense)),
                parts = listOfNotNull(say?.let { AnswerPart(PartKind.ADVICE, it) }) + parts,
                next = next(plan.next, question, evidence, group),
            ),
            group, tips, left, usesLedger = figures.isNotEmpty() || told.isNotEmpty() || cut != null, line = say != null,
        )
    }

    /** What the app itself can do about "mình lười ghi chép". Gemini cannot know it, and it is the most useful part. */
    private fun quick(question: SemanticRequest): AnswerPart? =
        if (Avoid.LOGGING in question.avoid && !question.figuresOnly && QUICK_ENTRY !in said) AnswerPart(PartKind.ADVICE, QUICK_ENTRY) else null

    /** Only what Gemini wrote, without a figure next to it. */
    private fun talk(say: String?, tips: List<Tip>, left: List<Pair<Tip, Unfit>>, plan: AdvicePlan, question: SemanticRequest, wanted: Int, evidence: AdviceEvidence, stated: Stated?, written: (Tip) -> String?): Advised {
        val filled = tips.mapNotNull(written)
        val sum = stated?.sum(money)?.takeIf { it !in said }?.let { AnswerPart(PartKind.CALCULATION, it) }
        val gap = gap(plan, question, filled.size, wanted, silent = sum == null)
        val parts = listOfNotNull(say).map { AnswerPart(PartKind.ADVICE, it) } + listOfNotNull(sum) + filled.map { AnswerPart(PartKind.ADVICE, it) } + listOfNotNull(quick(question), gap)
        val text = listOf(say.orEmpty(), sum?.text.orEmpty(), advice(filled, question), quick(question)?.text.orEmpty(), gap?.text.orEmpty()).filter { it.isNotBlank() }.joinToString("\n\n")
        return Advised(AssistantAnswer(text, parts = parts, next = next(plan.next, question, evidence, null)), null, tips, left, usesLedger = false, line = say != null, stated = stated)
    }

    /** Numbered only when the user asked for more than one. */
    private fun advice(filled: List<String>, question: SemanticRequest): String = if (filled.size > 1 && (question.count != null && !question.parts || question.several && !question.parts)) filled.mapIndexed { i, text -> "${i + 1}. $text" }.joinToString("\n") else filled.joinToString(" ")

    /** Says so when fewer ways fit than were asked for, instead of filling up with ones that do not. */
    private fun gap(plan: AdvicePlan, question: SemanticRequest, found: Int, wanted: Int, silent: Boolean): AnswerPart? {
        val conditions = question.excluded.isNotEmpty() || question.avoid.isNotEmpty() || question.untouched.isNotEmpty()
        val text = when {
            question.figuresOnly -> null
            found in 1 until wanted && question.count != null -> "Mình mới có $found cách hợp với điều bạn cần."
            found > 0 -> null
            // "Còn mục nào co lại được?" is answered by the figures alone.
            !silent && question.rejected.isEmpty() && question.asks.any { it == Ask.LOCATE || it == Ask.CHOOSE_FIRST } -> null
            question.rejected.isNotEmpty() -> "Mình chưa có cách nào khác hợp với điều bạn vừa nói. Bạn thấy vướng nhất ở đâu, mình nghĩ tiếp theo hướng đó?"
            silent && plan.tips.isEmpty() -> "Đây mới là số trong sổ, mình chưa có lời khuyên riêng cho câu này."
            silent || plan.tips.isNotEmpty() && conditions -> "Mình chưa có gợi ý nào vừa với điều bạn muốn. Bạn kể thêm lúc nào khó giữ tiền nhất nhé?"
            else -> null
        }
        return text?.let { AnswerPart(PartKind.CLARIFICATION, it) }
    }

    private fun remaining(rest: List<Pair<String, Long>>, label: String): String {
        val easiest = rest.firstOrNull { it.first in AdviceText.FLEXIBLE }
        return "Ngoài phần bạn muốn giữ, $label còn ${rest.take(4).joinToString(", ") { (name, amount) -> "$name ${money(amount)}" }}." + when {
            easiest != null && rest.any { it.first == CategoryKeywordMatcher.TRANSPORT && it.second > easiest.second } -> " Lớn nhất trong số này là ${rest.first().first}, còn dễ xoay hơn là ${easiest.first}."
            rest.size == 1 -> ""
            easiest == null -> " Các khoản này đều khó bớt ngay."
            else -> " Dễ xoay nhất là ${easiest.first}."
        }
    }

    /** What the money of the period already splits into. Taken from the ledger, not from a rule about how it should be split. */
    private fun split(parts: Int?, evidence: AdviceEvidence, label: String, nextMonth: Boolean = false): AnswerPart? {
        if (evidence.expense == 0L || parts != null && parts !in 2..3) return null
        val (flexible, fixed) = evidence.groups.partition { it.first in AdviceText.FLEXIBLE }
        fun part(name: String, groups: List<Pair<String, Long>>) = "$name ${money(groups.sumOf { it.second })}" + if (groups.isEmpty()) "" else " (${groups.joinToString(", ") { it.first }})"
        val left = evidence.income - evidence.expense
        val saved = if (evidence.income > 0 && left > 0) "để dành ${money(left)}" else "để dành, hiện chưa có phần dư"
        val spending = if (parts == 2) "chi tiêu ${money(evidence.expense)}" else part("cần thiết", fixed) + ", " + part("linh hoạt", flexible)
        return AnswerPart(PartKind.CALCULATION, "Nhìn theo số ${label} thì chia được ${if (parts == 2) "hai" else "ba"} phần: $spending, $saved." + if (nextMonth) " Tháng tới thu chi khác đi thì bạn chỉnh lại theo số thật nhé." else "")
    }

    private fun say(vararg ways: String) = ways[Math.floorMod(round, ways.size)]

    private fun empty(say: String?, tips: List<Tip>, unfit: List<Pair<Tip, Unfit>>, question: SemanticRequest, label: String): Advised {
        val general = tips.filter { it.signal == Signal.ANY && !question.needsLedger }
        val text = "Bạn chưa ghi khoản chi nào $label" + if (general.isEmpty()) " nên mình chưa đánh giá được. Bạn ghi thử một khoản vừa chi nhé, ví dụ “bún bò 35k”." else ", nên đây là gợi ý chung."
        return Advised(AssistantAnswer((listOfNotNull(say, text) + general.map { it.text }).joinToString("\n\n"), status = if (general.isEmpty()) ReplyStatus.NO_DATA else ReplyStatus.ANSWERED, next = listOf("Ghi giúp mình một khoản"),
            parts = listOf(AnswerPart(PartKind.FACT, text)) + general.map { AnswerPart(PartKind.ADVICE, it.text) }), null, general, unfit, usesLedger = general.isEmpty(), line = say != null)
    }

    private fun values(signal: Signal, figures: Figures?, target: String?): Map<String, String> = if (signal == Signal.ANY) listOfNotNull(target?.let { "group" to it.replaceFirstChar(Char::lowercaseChar) }).toMap() else if (figures == null) emptyMap() else buildMap {
        figures.group?.let { put("group", it.replaceFirstChar(Char::lowercaseChar)) }
        figures.amount?.let { put("amount", money(it)) }
        figures.change?.let { put("change", money(it)) }
        figures.left?.let { put("left", money(it)) }
    }.filterKeys { it in signal.figures }

    /** What answers the question that was asked, most telling first. */
    private fun relevant(question: SemanticRequest): List<Signal> = when {
        Concept.INCOME_FELL in question.concepts -> listOf(Signal.INCOME_DOWN, Signal.SPENT_OVER_INCOME, Signal.INCOME_MOSTLY_SPENT, Signal.MONEY_LEFT, Signal.FLEXIBLE_GROUP_LEADS)
        Ask.EVALUATE in question.asks -> VERDICTS + listOf(Signal.INCOME_MOSTLY_SPENT, Signal.MONEY_LEFT, Signal.FLEXIBLE_GROUP_UP, Signal.ESSENTIAL_GROUP_UP) + LEADS
        Ask.FIND_CAUSE in question.asks -> listOf(Signal.INCOME_DOWN, Signal.FLEXIBLE_GROUP_UP, Signal.ESSENTIAL_GROUP_UP, Signal.UNUSUAL_EXPENSE, Signal.MANY_SMALL_EXPENSES) + LEADS + VERDICTS
        Ask.PLAN in question.asks -> listOf(Signal.OVER_BUDGET, Signal.SPENT_OVER_INCOME, Signal.INCOME_MOSTLY_SPENT, Signal.MONEY_LEFT) + LEADS
        else -> listOf(Signal.GOAL_TIGHT, Signal.GOAL_FITS, Signal.FLEXIBLE_GROUP_UP, Signal.FLEXIBLE_GROUP_LEADS, Signal.MANY_SMALL_EXPENSES, Signal.SPENT_OVER_INCOME, Signal.ESSENTIAL_GROUP_LEADS, Signal.ESSENTIAL_GROUP_UP, Signal.INCOME_MOSTLY_SPENT, Signal.MONEY_LEFT)
    }

    /** Two findings at most, and never the same money twice. */
    private fun pick(order: List<Signal>, evidence: AdviceEvidence): List<Signal> {
        val first = order.firstOrNull() ?: return emptyList()
        val same = order.drop(1).firstOrNull { evidence.signals[it]?.group != null && evidence.signals[it]?.group == evidence.signals[first]?.group }
        return listOf(first) + listOfNotNull(same ?: order.drop(1).firstOrNull { it.tool != first.tool })
    }

    private fun findings(shown: List<Signal>, evidence: AdviceEvidence, label: String): List<AnswerPart> {
        val up = shown.firstOrNull { it == Signal.FLEXIBLE_GROUP_UP || it == Signal.ESSENTIAL_GROUP_UP }?.let(evidence.signals::getValue)
        val top = shown.firstOrNull { it in LEADS }?.let(evidence.signals::getValue)
        if (up != null && top != null && up.group == top.group) {
            val (group, amount, change) = Triple(up.group, money(requireNotNull(up.amount)), money(requireNotNull(up.change)))
            return listOf(AnswerPart(PartKind.CALCULATION, say("$group đang là khoản nặng nhất $label, $amount, và tăng $change so với cùng kỳ.", "Tiền ${group?.lower()} $label đã lên $amount, nhiều hơn cùng kỳ $change.",
                "So với cùng kỳ, $group tốn thêm $change và đang đứng đầu với $amount.")))
        }
        return shown.map { AnswerPart(PartKind.CALCULATION, finding(it, evidence.signals.getValue(it), evidence, label)) }
    }

    private fun String.lower() = replaceFirstChar(Char::lowercaseChar)

    private fun finding(signal: Signal, f: Figures, evidence: AdviceEvidence, label: String): String {
        val amount = f.amount?.let(money).orEmpty()
        val change = f.change?.let(money).orEmpty()
        val left = f.left?.let(money).orEmpty()
        val whole = label.replaceFirstChar(Char::uppercaseChar)
        return when (signal) {
            Signal.OVER_BUDGET -> say("Bạn đã chi $amount, vượt hạn mức tháng này $change.", "Hạn mức tháng này đã bị vượt $change, tổng chi là $amount.")
            Signal.BUDGET_RUNNING_FAST -> say("Hạn mức đang vơi nhanh hơn số ngày đã qua: đã chi $amount, còn $left.", "Đã chi $amount trong hạn mức, chỉ còn $left cho những ngày tới.")
            Signal.SPENT_OVER_INCOME -> say("$whole bạn chi $amount, nhiều hơn phần thu đã ghi $change.", "Khoản chi $label đang vượt phần thu đã ghi $change.")
            Signal.INCOME_MOSTLY_SPENT -> say("$whole đã chi $amount, còn lại $left so với phần thu.", "Phần thu $label gần như đã dùng hết, còn $left.")
            Signal.MONEY_LEFT -> say("$whole chi $amount, thu nhiều hơn chi $left.", "Tính tới giờ, thu trừ chi $label còn $left.")
            Signal.INCOME_DOWN -> say("Tiền vào tính tới giờ ít hơn cùng kỳ $change.", "So với cùng kỳ, phần thu hụt đi $change.")
            Signal.SPENDING_DOWN -> say("Bạn đang chi ít hơn cùng kỳ $change.", "So với cùng kỳ, tổng chi giảm $change.")
            Signal.FLEXIBLE_GROUP_UP, Signal.ESSENTIAL_GROUP_UP -> say("${f.group} tăng $change so với cùng kỳ, lên $amount.", "So với cùng kỳ, ${f.group} tốn thêm $change.")
            Signal.FLEXIBLE_GROUP_LEADS, Signal.ESSENTIAL_GROUP_LEADS -> say("Khoản nặng nhất $label là ${f.group}, $amount.", "${f.group} đang là khoản lớn nhất $label, $amount.")
            Signal.MANY_SMALL_EXPENSES -> say("${f.count} khoản nhỏ cộng lại đã thành $amount.", "Riêng ${f.count} khoản lặt vặt $label đã là $amount.")
            Signal.UNUSUAL_EXPENSE -> say("Có một khoản ${f.group} $amount lớn hơn hẳn thường lệ.", "Khoản ${f.group} $amount cao hơn mức bạn hay chi cho nhóm này.")
            Signal.GOAL_TIGHT -> say("Mục tiêu cần $amount mỗi tháng, trong khi các tháng trước thường chỉ dư $left.", "Mỗi tháng cần để dành $amount, cao hơn mức dư trung bình $left của bạn.")
            Signal.GOAL_FITS -> say("Mục tiêu cần $amount mỗi tháng, vẫn trong mức dư trung bình $left.", "Mỗi tháng để dành $amount là vừa với mức dư trung bình $left.")
            Signal.ANY -> ""
        }
    }

    /** The categories the question names, before anything else is said. */
    private fun asked(named: List<Pair<String, Long>>, evidence: AdviceEvidence, label: String): String = if (named.size > 1) {
        named.sortedByDescending { it.second }.joinToString(", ") { (name, amount) -> "$name ${money(amount)}" } + " $label."
    } else named.single().let { (name, amount) ->
        val change = evidence.changes[name]
        "$name $label là ${money(amount)}" + when {
            change == null || change == 0L -> "."
            change > 0 -> ", nhiều hơn cùng kỳ ${money(change)}."
            else -> ", ít hơn cùng kỳ ${money(-change)}."
        }
    }

    /** When nothing stands out, that is said with the largest group instead of making something of it. */
    private fun plain(evidence: AdviceEvidence, label: String): AnswerPart? {
        if (evidence.expense == 0L) return null
        val leaders = evidence.leaders
        val top = when {
            leaders.size > 1 -> "${leaders.take(3).joinToString(" và ") { it.first }} ngang nhau, mỗi nhóm ${money(leaders.first().second)}."
            else -> leaders.firstOrNull()?.let { "Nhiều nhất là ${it.first}, ${money(it.second)}." }.orEmpty()
        }
        return AnswerPart(PartKind.FACT, say("Chưa có nhóm nào nổi bật hẳn $label.", "Chi tiêu $label khá đều, chưa thấy điểm nào lạ.") + " $top")
    }

    private fun cut(group: String?, evidence: AdviceEvidence, percent: Int?): AnswerPart? {
        val amount = group?.takeIf { it in AdviceText.FLEXIBLE }?.let { name -> evidence.groups.firstOrNull { it.first == name } }?.second ?: return null
        val share = percent?.takeIf { it in 1..100 } ?: TRY_PERCENT
        return AnswerPart(PartKind.SCENARIO, "Bớt $share% tiền ${group.lower()} là có thêm ${money(FinanceTools.percentOf(amount, share))}.")
    }

    /** Only when there is more than one figure to look at; a single one is already in the sentence. */
    private fun card(shown: List<Signal>, named: List<Pair<String, Long>>, evidence: AdviceEvidence, label: String): List<AnswerCard> {
        val rows = buildList {
            if (shown.any { it.tool == AdviceTool.CASH_FLOW } && evidence.income > 0) {
                add(Metric("Thu", evidence.income))
                add(Metric("Chi", evidence.expense))
            }
            for ((name, amount) in named) {
                add(Metric(name, amount))
                if (named.size == 1) evidence.changes[name]?.takeIf { it != 0L }?.let { add(Metric("$name so với cùng kỳ", it)) }
            }
            for (signal in shown) evidence.signals[signal]?.let { f ->
                if (f.group != null && f.amount != null && none { it.label == f.group }) {
                    add(Metric(f.group, f.amount))
                    f.change?.let { add(Metric("${f.group} so với cùng kỳ", it)) }
                }
            }
        }
        return if (rows.size < 2) emptyList() else listOf(AnswerCard.Analysis("Thu chi $label", rows.take(5)))
    }

    /** Sentences the device understands without Gemini, about the group just discussed. */
    private fun next(move: NextMove?, question: SemanticRequest, evidence: AdviceEvidence, group: String?): List<String> {
        val label = evidence.period.label()
        val current = evidence.period == Period.ThisMonth
        fun chip(move: NextMove?): String? = when (move) {
            NextMove.SIMULATE_CUT -> "Nếu giảm $TRY_PERCENT%?".takeIf { group in AdviceText.FLEXIBLE && group !in question.spared }
            NextMove.VIEW_GROUP -> group?.let { "Khoản $it lớn nhất $label" }
            NextMove.COMPARE -> "${group ?: "Chi tiêu"} tháng này so với tháng trước".takeIf { current }
            NextMove.PLAN_BUDGET -> "Lập kế hoạch tháng tới"
            NextMove.FORECAST -> "Dự báo cuối tháng".takeIf { current }
            null -> null
        }
        val usual = if (Ask.PLAN in question.asks) listOf(NextMove.PLAN_BUDGET, NextMove.VIEW_GROUP) else listOf(NextMove.SIMULATE_CUT, NextMove.VIEW_GROUP, NextMove.COMPARE)
        return (listOf(move) + usual).mapNotNull(::chip).distinct().take(3)
    }

    companion object {
        private val CONNECTIVE = Regex("""^(?:Hoặc(?: là)?|Ngoài ra|Bên cạnh đó|Còn nữa),? """)
        private const val QUICK_ENTRY = "Còn chuyện ghi thì cuối ngày bạn nhắn một tin là đủ, ví dụ “cơm 35k, cà phê 20k”, mình tách sẵn từng khoản."
        private const val TRY_PERCENT = 10
        private const val STRONG_PERCENT = 25
        private val VERDICTS = listOf(Signal.OVER_BUDGET, Signal.SPENT_OVER_INCOME, Signal.BUDGET_RUNNING_FAST)
        private val LEADS = listOf(Signal.FLEXIBLE_GROUP_LEADS, Signal.ESSENTIAL_GROUP_LEADS)
    }
}
