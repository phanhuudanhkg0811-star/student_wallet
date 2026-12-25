package com.example.student_wallet.feature.assistant.domain

import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.feature.assistant.data.rules.CategoryKeywordMatcher
import com.example.student_wallet.feature.assistant.data.rules.Cues
import com.example.student_wallet.feature.assistant.data.rules.VietnameseDateParser
import com.example.student_wallet.feature.assistant.data.rules.Words

/**
 * Turns what Gemini wrote about the ledger into a reply, or into null when it does not hold. Gemini points at figures of the
 * [LedgerBrief]; here they get their amounts, and the words around them have to say the same: the days, money in or out, the
 * category, more or less, over the limit or not. A right amount under a wrong name is the mistake a reader would not notice.
 */
internal object LedgerReply {
    data class Reply(val text: String, val figures: List<BriefFigure>)

    fun read(written: String, brief: LedgerBrief, said: String, money: (Long) -> String): Reply? {
        val text = written.trim()
        if (text.length !in MIN_CHARS..MAX_CHARS) return null
        val used = linkedSetOf<BriefFigure>()
        var current: Period? = null
        // "Cuối tuần từ 19/12 đến 20/12" is copied from what was sent. Those are the only digits that may be there.
        val days = (brief.asked as? Period.Days)?.name
        val sentences = SENTENCE.split(text).map(String::trim).filter(String::isNotEmpty).map { raw ->
            val ids = PLACEHOLDER.findAll(raw).map { it.groupValues[1] }.toList()
            // An unknown figure, or one written out, makes the rest just as doubtful.
            if (ids.any { it !in brief.figures && it !in brief.names }) return null
            val plain = PLACEHOLDER.replace(raw, " ").let { if (days == null) it else it.replace(days, " ", ignoreCase = true) }
            if (plain.any(Char::isDigit) || !AdviceText.harmless(plain, said)) return null
            val named = PLACEHOLDER.replace(raw) { hit -> brief.names[hit.groupValues[1]] ?: hit.value }
            if (!claimsHold(named, brief) || !silenceHolds(named, brief)) return null
            val out = StringBuilder()
            var from = 0
            for (hit in PLACEHOLDER.findAll(named)) {
                val figure = brief.figures.getValue(hit.groupValues[1])
                val before = named.substring(from, hit.range.first)
                val after = named.substring(hit.range.last + 1).let { rest -> rest.substring(0, PLACEHOLDER.find(rest)?.range?.first ?: rest.length) }
                if (!fits(figure, before, after, brief)) return null
                val mentioned = if (days != null && figure.period == brief.asked && named.contains(days, ignoreCase = true)) true else figure.period?.let { period -> period(named, hit.range.first, if (figure.id.startsWith("change.")) COMPARED else setOf(period)) }
                if (mentioned == false) return null
                out.append(before).append(value(figure, money))
                // "Bạn chi 755.000 đ" right after a sentence about today has to say that this is the whole month.
                if (mentioned == null && figure.period != null && figure.period != current && !figure.id.startsWith("change.")) out.append(" (").append(figure.period.label()).append(")")
                // Part of last month and all of it are easily taken for one another.
                val part = SAME_DAYS.matches(Words(named).items)
                if (figure.id.startsWith("last_month.") && part && brief.change(null) != null) return null
                if (figure.id.startsWith("${LedgerBrief.BEFORE}.") && !part) out.append(" (tính cùng số ngày)")
                if (figure.period != null) current = figure.period
                used += figure
                from = hit.range.last + 1
            }
            out.append(named, from, named.length).toString()
        }
        if (sentences.isEmpty() || brief.asked != null && !answers(brief.asked, used)) return null
        return Reply(sentences.joinToString(" "), used.toList())
    }

    /** Asked about the weekend and answered with this week: every amount is right and the reply still misses the question. */
    private fun answers(asked: Period, used: Set<BriefFigure>): Boolean {
        val shown = used.mapNotNull { it.period }
        return shown.isEmpty() || asked in shown || asked == Period.LastMonth && used.any { it.id.startsWith("change.") }
    }

    private fun value(figure: BriefFigure, money: (Long) -> String) = when (figure.unit) {
        BriefFigure.Unit.MONEY -> money(figure.value)
        BriefFigure.Unit.PERCENT -> "${figure.value}%"
        BriefFigure.Unit.DAYS -> "${figure.value}"
    }

    /** Whether the words next to a figure name the same side and category as the figure. Only the clause it stands in counts. */
    private fun fits(figure: BriefFigure, before: String, after: String, brief: LedgerBrief): Boolean {
        val near = before.substring(before.indexOfLast { it in CLAUSE_ENDS } + 1)
        val next = after.substring(0, after.indexOfFirst { it in CLAUSE_ENDS }.takeIf { it >= 0 } ?: after.length)
        if (figure.side != null) {
            val words = Words(near).items
            val lastIn = MONEY_IN.hits(words).maxOfOrNull { it.last } ?: -1
            val lastOut = MONEY_OUT.hits(words).maxOfOrNull { it.last } ?: -1
            if (figure.side == BriefFigure.Side.IN && lastOut > lastIn || figure.side == BriefFigure.Side.OUT && lastIn > lastOut) return false
        }
        if (figure.unit != BriefFigure.Unit.MONEY || figure.side != BriefFigure.Side.OUT) return true
        val named = categories(near, brief).ifEmpty { categories(next, brief) }
        // "Ăn uống và đi lại, tổng cộng {month.out}" names parts of a total; a clause that names one alone means that one.
        // On a day with a single category the total is that category as well.
        val alone = named.singleOrNull()?.let { name -> brief.figures.values.any { it.category == name && it.value == figure.value && it.id.substringBefore('.') == figure.id.substringBefore('.') } } == true
        return if (figure.category == null) named.size != 1 || alone || TOTAL.matches(Words(near).items) else named.isEmpty() || figure.category in named
    }

    private fun categories(text: String, brief: LedgerBrief): List<String> = (CategoryKeywordMatcher.STANDARD - CategoryKeywordMatcher.ALLOWANCE).filter { CategoryKeywordMatcher.match(text, listOf(it), TransactionType.EXPENSE) != null } +
        brief.names.values.filter { text.contains(it, ignoreCase = true) }

    /** True when the days named closest to [at] are those of the figure, false when they are others, null when none are named. */
    private fun period(sentence: String, at: Int, wanted: Set<Period>): Boolean? {
        val found = VietnameseDateParser.findPeriods(PLACEHOLDER.replace(sentence) { " ".repeat(it.value.length) })
        if (found.isEmpty()) return null
        val before = found.lastOrNull { it.endExclusive <= at }?.period
        val after = found.firstOrNull { it.start > at }?.period
        return before in wanted || after in wanted
    }

    /** Sentences may also state things without a figure: more, less, over, left. Those are checked against the ledger as well. */
    private fun claimsHold(sentence: String, brief: LedgerBrief): Boolean {
        val words = Words(PLACEHOLDER.replace(sentence, " ")).items
        fun advised(at: Int) = words.subList(maxOf(0, at - 3), at).any { it.clause == words[at].clause && ADVISING.isWord(it) }
        fun denied(at: Int) = words.subList(maxOf(0, at - 3), at).any { it.clause == words[at].clause && DENYING.isWord(it) }
        // "chưa nói được là lố hay chưa" leaves it open and states nothing.
        fun open(hit: IntRange) = words.getOrNull(hit.last + 1)?.let { it.clause == words[hit.last].clause && it.folded == "hay" } == true || UNSURE.matches(words.take(hit.first).filter { it.clause == words[hit.first].clause })
        val named = categories(sentence, brief)
        for ((cues, more) in listOf(MORE to true, LESS to false)) for (hit in cues.hits(words)) {
            if (advised(hit.first) || open(hit)) continue
            val holds = if (named.size == 2 && hit.count() > 1) {
                // "Ăn uống nhiều hơn đi lại": two categories next to each other instead of two months.
                val (first, second) = named.sortedBy { name -> position(sentence, name) }.map { name -> brief.figures.values.filter { it.category == name && it.id.startsWith("${LedgerBrief.MONTH}.") }.sumOf { it.value } }
                if (more) first > second else first < second
            } else brief.change(named.singleOrNull())?.let { if (more) it > 0 else it < 0 } ?: return false
            if (holds == denied(hit.first)) return false
        }
        for (hit in OVER.hits(words)) {
            if (advised(hit.first) || open(hit) || words.take(hit.first).any { CONDITION.isWord(it) }) continue
            val earned = brief.amount(LedgerBrief.MONTH, "in") ?: 0
            val spent = brief.amount(LedgerBrief.MONTH, "out") ?: 0
            val over = if (EARNED.matches(words)) (earned > 0).takeIf { it }?.let { spent > earned } else brief.budget?.let { it.left < 0 } ?: (earned > 0).takeIf { it }?.let { spent > earned }
            if (over == null || over == denied(hit.first)) return false
        }
        return true
    }

    /** "Hôm đó bạn chưa ghi khoản nào" has to be true of the days it speaks about. */
    private fun silenceHolds(sentence: String, brief: LedgerBrief): Boolean {
        val words = Words(PLACEHOLDER.replace(sentence, " ")).items
        val clause = words[(NOTHING.hits(words).firstOrNull() ?: return true).first].clause
        val near = words.filter { it.clause == clause }
        val period = VietnameseDateParser.findPeriods(sentence).firstOrNull()?.period ?: brief.asked ?: return true
        val side = if (MONEY_IN.matches(near) && !MONEY_OUT.matches(near)) BriefFigure.Side.IN else BriefFigure.Side.OUT
        val named = categories(sentence.split(',', ';').firstOrNull { NOTHING.matches(Words(it).items) }.orEmpty(), brief)
        return brief.figures.values.filter { it.period == period && it.side == side && !it.id.startsWith("${LedgerBrief.BEFORE}.") && !it.id.startsWith("change.") && (named.isEmpty() || it.category in named) }.all { it.value == 0L }
    }

    private fun position(sentence: String, category: String): Int = sentence.indices.firstOrNull { end -> CategoryKeywordMatcher.match(sentence.substring(0, end + 1), listOf(category), TransactionType.EXPENSE) != null || sentence.substring(0, end + 1).contains(category, ignoreCase = true) } ?: sentence.length

    private const val MIN_CHARS = 10
    private const val MAX_CHARS = 600
    private const val CLAUSE_ENDS = ",;:()–"
    private val PLACEHOLDER = Regex("""\{([a-z_]+\d?(?:\.[a-z_]+\d?)?)\}""")
    private val SENTENCE = Regex("""(?<=[.!?])\s+|\n+""")
    private val MONEY_IN = Cues("thu", "thu nhập", "thu về", "nhận", "kiếm", "tiền vào", "lương")
    private val MONEY_OUT = Cues("chi", "chi tiêu", "tiêu", "xài", "tốn", "hết", "mua", "trả", "tiền ra")
    private val TOTAL = Cues("tổng", "tổng cộng", "tất cả", "cả thảy")
    private val MORE = Cues("tăng", "nhiều hơn", "cao hơn", "tốn hơn")
    private val LESS = Cues("giảm", "ít hơn", "thấp hơn", "đỡ hơn", "bớt")
    private val OVER = Cues("vượt", "lố", "quá hạn mức", "quá ngân sách", "âm")
    private val EARNED = Cues("thu nhập", "số thu", "khoản thu", "tiền thu", "phần thu")
    /** A change belongs to both months it compares. */
    private val COMPARED = setOf<Period>(Period.ThisMonth, Period.LastMonth)
    private val SAME_DAYS = Cues("cùng kỳ", "cùng ngày", "cùng số ngày", "cùng thời điểm", "tới ngày này")
    private val NOTHING = Cues("không có ghi chép", "chưa ghi khoản", "không ghi khoản", "chưa có khoản", "không có khoản", "chưa ghi gì", "không ghi gì", "chưa có ghi chép")
    private val DENYING = Cues("chưa", "không", "chẳng", "đâu")
    private val UNSURE = Cues("chưa nói được", "không nói được", "chưa biết", "không biết", "chưa rõ", "không rõ", "chưa chắc", "chưa thể nói", "không thể nói")
    private val ADVISING = Cues("nên", "thử", "hãy", "muốn", "để", "cần", "có thể", "thể", "giúp", "nếu", "tránh")
    private val CONDITION = Cues("nếu", "tránh", "kẻo", "để")
}
