package com.example.student_wallet.feature.assistant.domain

import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.feature.assistant.data.rules.CategoryKeywordMatcher
import com.example.student_wallet.feature.assistant.data.rules.Cues
import com.example.student_wallet.feature.assistant.data.rules.FoldedText
import com.example.student_wallet.feature.assistant.data.rules.VietnameseAmountParser
import com.example.student_wallet.feature.assistant.data.rules.VietnameseDateParser
import com.example.student_wallet.feature.assistant.data.rules.Word
import com.example.student_wallet.feature.assistant.data.rules.Words
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/** What a question about the ledger ranks. [NONE] means the sentence does not say. */
internal enum class RankTarget { CATEGORY, TRANSACTION, NONE }

/**
 * The evidence found in one sentence, shared by the on-device decision table and the check on Gemini's answer.
 * It records observations only; [LedgerDecision] decides what they mean together.
 */
internal class SemanticFrame(
    raw: String,
    categoryNames: List<String>,
    now: Long? = null,
    zone: ZoneId = ZoneId.of("Asia/Ho_Chi_Minh"),
    expenseNames: List<String> = categoryNames - CategoryKeywordMatcher.ALLOWANCE,
) {
    private val sentence = Words(raw)
    private val names = expenseNames

    /** "không tính tiền trọ": a condition on the figure, not a change of subject. */
    private val exclusion: Pair<IntRange, String>? = EXCLUDE.hits(sentence.items).sortedBy { it.first }.firstNotNullOfOrNull { hit ->
        val clause = sentence.items[hit.first].clause
        fun named(range: IntRange) = range.filter { it in sentence.items.indices && sentence.items[it].clause == clause }.takeIf { it.isNotEmpty() }?.let { near ->
            CategoryKeywordMatcher.match(sentence.source.substring(sentence.items[near.first()].start, sentence.items[near.last()].endExclusive), expenseNames, TransactionType.EXPENSE)
        }
        // "tách tiền trọ ra" names the category between the two words.
        named(hit)?.let { hit to it }
            ?: (hit.last + 1..hit.last + 5).firstNotNullOfOrNull { end -> named(hit.last + 1..end)?.let { (hit.first..end) to it } }
            ?: (1..4).firstNotNullOfOrNull { back -> named(hit.first - back until hit.first)?.let { (hit.first - back..hit.last) to it } }
    }
    /** "bớt 10% mua sắm, bỏ hẳn xem phim" cuts something; it does not ask for a total without it. */
    private val cutting = "%" in raw || CUT.matches(sentence.items)
    val excluded: String? = exclusion?.second?.takeIf { !isNet(sentence.items) && !cutting }

    // "đừng so sánh, chỉ xem..." must not count as evidence of a comparison.
    private val negated = if (excluded != null) requireNotNull(exclusion).first.toSet() else negatedWords(sentence)
    /** The user takes something back or corrects how the last message was read. */
    val corrects = excluded == null && negated.isNotEmpty() || CORRECTION.matches(sentence.items)
    private val words = sentence.items.filterIndexed { i, _ -> i !in negated }
    private val asserted = blank(sentence, negated)
    private val text = FoldedText(asserted)
    private fun has(cues: Cues) = cues.matches(words)

    val hasAmount = VietnameseAmountParser.findAllAmounts(FULL_DATE.find(FoldedText.fold(raw))?.let { FoldedText.fold(raw).removeRange(it.range) } ?: raw).isNotEmpty()
    val periods: List<Period>
    val unsupportedPeriod: Boolean
    /** "tính tới hôm nay" without saying since when. */
    val untilToday: Boolean
    /** A day was named that has not come yet, so the ledger cannot say anything about it. */
    val notYet: Boolean
    private val outsidePeriods: List<Word>

    /** "đến ngày 15", "15 ngày đầu tháng". */
    val throughDay: Int? = THROUGH_DAY.find(text.folded)?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() }?.toIntOrNull()?.takeIf { it in 1..31 }

    init {
        // The date of an entry is read where the entry is; here a day is what a question is about.
        val days = if (now == null || hasAmount) emptyList() else NamedDays.find(text, Instant.ofEpochMilli(now).atZone(zone).toLocalDate())
        fun apart(range: IntRange) = days.none { it.range.first <= range.last && range.first <= it.range.last }
        notYet = days.any { it.period == null }
        // "tháng 3" and "tháng ba" are last month while it is April; other months cannot be read yet.
        val named = MONTH.findAll(text.folded).map { hit -> Triple(text.originalRange(hit.range.first, hit.range.last + 1), hit.groupValues[1].toInt(), hit.groupValues[2].toIntOrNull()) } +
            SPELLED_MONTH.findAll(text.lower).map { hit -> Triple(hit.range, MONTH_NAMES.indexOf(hit.groupValues[1]) % 12 + 1, null) }
        val months = if (now == null) emptyList() else named.mapNotNull { (range, number, givenYear) ->
            val current = YearMonth.from(Instant.ofEpochMilli(now).atZone(zone))
            if (number !in 1..12) return@mapNotNull null
            when (YearMonth.of(givenYear ?: if (number <= current.monthValue) current.year else current.year - 1, number)) {
                current -> range to Period.ThisMonth
                current.minusMonths(1) -> range to Period.LastMonth
                else -> null
            }
        }.filter { apart(it.first) }.toList()
        // "tới hôm nay": today closes a range, it is not the period asked about.
        val until = UNTIL_TODAY.hits(words)
        val open = until.map { hit -> words[hit.last].endExclusive }
        val found = VietnameseDateParser.findPeriods(text).filter { apart(it.start until it.endExclusive) }
        val bounded = found.any { it.period == Period.Today && it.endExclusive in open }
        val spoken = if (bounded) found.filterNot { it.period == Period.Today && it.endExclusive in open } else found
        untilToday = bounded && spoken.isEmpty() && months.isEmpty() && days.isEmpty()
        // "từ đầu tháng tới" is the start of next month, not this month so far.
        val upcoming = START_OF_NEXT.containsMatchIn(text.folded)
        periods = (spoken.map { it.period } + months.map { it.second } + days.mapNotNull { it.period }).distinct().filterNot { upcoming && it == Period.ThisMonth }
        val otherwise = FoldedText((months.map { it.first } + days.map { it.range }).fold(text.original) { left, range -> left.replaceRange(range, " ".repeat(range.count())) })
        unsupportedPeriod = notYet || (UNSUPPORTED_PERIOD.containsMatchIn(otherwise.folded) || SPELLED_MONTH.containsMatchIn(otherwise.lower))
        val spans = spoken.map { it.start until it.endExclusive } + months.map { it.first } + days.map { it.range }
        outsidePeriods = words.filter { word -> spans.none { word.start in it } }
    }

    val period: Period? get() = periods.singleOrNull()

    /** "kỳ trước": the one before the period being talked about. */
    val periodBefore = PERIOD_BEFORE.containsMatchIn(text.folded)

    /** Nothing but a period and connecting words: "tháng 3 thì sao", "xem giống vậy nhưng của tháng trước". */
    val onlyPeriod = (periods.isNotEmpty() || periodBefore) && outsidePeriods.all { CONNECTING.matches(listOf(it)) }
    /** The same, also naming "nhóm nào", which only repeats the subject of a ranking. */
    val onlyPeriodAndGroup = (periods.isNotEmpty() || periodBefore) && outsidePeriods.all { CONNECTING.matches(listOf(it)) || GROUP_WORDS.matches(listOf(it)) }
    val nextPeriod = NEXT_PERIOD.containsMatchIn(text.folded)

    val category: String? = CategoryKeywordMatcher.match(asserted, categoryNames)
    val expenseCategory: String? = CategoryKeywordMatcher.match(asserted, expenseNames, TransactionType.EXPENSE)

    /** Something was named after "chi cho ..." or by a standard category, but the user has no such category. */
    val unknownCategory = expenseCategory == null &&
        (CategoryKeywordMatcher.match(asserted, STANDARD, TransactionType.EXPENSE) != null || NAMED_PURPOSE.containsMatchIn(text.folded))

    /** Narrower than a category, so a category total would be the wrong figure, unless the category is named as well. */
    val product = FinanceRequests.tags.filter { text.find(it, false).isNotEmpty() }.let { found ->
        found.isNotEmpty() && CategoryKeywordMatcher.match(found.fold(text.folded) { left, tag -> left.replace(FoldedText.fold(tag), " ") }, expenseNames, TransactionType.EXPENSE) == null
    }

    val spending = has(SPENDING)
    val income = has(INCOME)
    val highest: Boolean
    val lowest: Boolean

    init {
        // "tốn tiền mình nhất": whose money it is may stand between the adjective and "nhất".
        val adjectives = words.filterNot { PRONOUN.isWord(it) }
        val ranked = adjectives.indices.filter { i -> SUPERLATIVE.isWord(adjectives[i]) }.flatMap { listOfNotNull(adjectives.getOrNull(it - 1), adjectives.getOrNull(it - 2)?.takeIf(HIGH_IDIOM::isWord)) }
        lowest = words.indices.any { i -> SUPERLATIVE.isWord(words[i]) && words.subList((i - 2).coerceAtLeast(0), i).any { LOW.isWord(it) } }
        highest = !lowest && (ranked.isNotEmpty() && (has(RISING) || has(FALLING)) || ranked.any { HIGH.isWord(it) || spending && WHAT.isWord(it) } || has(LEADING) || has(WHERE_MONEY_GOES) && (spending || periods.isNotEmpty()))
    }

    /** Weaker than [highest]: enough to accept a ranking Gemini proposed, not enough to decide one here. */
    val ranking = !lowest && (highest || words.withIndex().any { (i, word) ->
        SUPERLATIVE.isWord(word) && words.getOrNull(i - 1)?.folded !in NOT_A_RANKING || MUCH.isWord(word) && words.getOrNull(i - 1)?.folded != "bao"
    })

    /** "nhóm", "danh mục": the question ranks groups even if it also says "khoản chi". */
    val namesGroups = has(GROUPS)
    /** "là nhóm nào": enough to accept a ranking of groups Gemini proposed for an unusual wording. */
    val asksWhichGroup = !lowest && has(WHICH_GROUP)
    val target: RankTarget = when {
        has(TRANSACTION) && (!namesGroups || expenseCategory != null) -> RankTarget.TRANSACTION
        namesGroups || has(PURPOSE) || has(WHERE_MONEY_GOES) -> RankTarget.CATEGORY
        spending && has(WHAT) -> RankTarget.CATEGORY
        else -> RankTarget.NONE
    }
    val future = has(FUTURE)
    /** "tháng trước, kể cả cuối tháng": the end of a month that is over is not ahead. */
    val ahead = future && periods.none { it in PREVIOUS || it is Period.Days }
    val rising = has(RISING)
    val falling = has(FALLING)
    /** The sentence opens with "so": "so hai tháng". */
    private val opensWithCompare = words.dropWhile { POLITE_OPENING.isWord(it) }.let { rest -> rest.firstOrNull()?.let { TO_COMPARE.isWord(it) } == true && rest.getOrNull(1)?.folded != "ra" }
    val twoPeriods = has(TWO_PERIODS)
    val comparison = has(COMPARISON) || twoPeriods && has(TO_COMPARE) || opensWithCompare && (twoPeriods || periods.isNotEmpty() || spending) || periods.toSet() in RUNNING_PAIRS || has(SAME_PERIOD) && (periods.size != 1 || has(DIFFERENCE) || period in PREVIOUS) ||
        has(DIFFERENCE) && periods.any { it in PREVIOUS }
    val wholePrevious = has(WHOLE_PREVIOUS)
    val why = has(WHY) || words.withIndex().any { (i, word) ->
        ASKS_WHY.isWord(word) && i != words.lastIndex && words.getOrNull(i - 1)?.folded !in HOW_WORDS && words[i + 1].clause == word.clause && words[i + 1].folded != "roi"
    }
    val advice = ADVICE.matches(words)
    val counting = has(COUNTING)
    val net = isNet(words)
    /** What may still be spent, as opposed to what has been spent. */
    val allowance = !hasAmount && (has(ALLOWANCE) || has(BUDGET) && has(LEFT_OVER)) && !has(PLANNING)
    /** Wants an opinion ("có ổn không", "đáng lo") that no single figure gives. */
    val judgement = has(JUDGEMENT)
    /** "... có cao không": a yes or no question, which a bare total leaves unanswered. */
    val yesOrNo = words.lastOrNull { !CLOSING.isWord(it) }?.let { ENDS_YES_NO.isWord(it) } == true && !has(AMOUNT_QUESTION)
    /** "nhóm nào", "khoản chi nào": asks to pick something out, so a total cannot be the answer. */
    val asksWhich = has(WHICH_ENTRY) || has(WHICH_GROUP)
    /** "bằng nhau", "cùng đứng số một". */
    val tieAsked = has(TIE)
    /** The figure wanted from a cut or a leave-out is what it saves. */
    val asksSaved = has(SAVED)
    /** "giảm 20% tiền ăn thì tổng chi còn bao nhiêu": which figure of the cut the sentence wants said first. */
    val focus = when {
        asksSaved || !has(LEFT_OVER) -> ScenarioFocus.SAVED
        has(WHOLE_SPENDING) -> ScenarioFocus.WHOLE_LEFT
        else -> ScenarioFocus.LEFT
    }
    /** "đội nào", "ai cao nhất": ranks things outside the wallet. */
    val worldly = !has(OWNER) && !has(CULPRIT) && (words.zipWithNext().any { (a, b) -> b.folded == "nao" && a.folded !in WALLET_HEADS && b.clause == a.clause } || has(WHO)) &&
        (words.any { SUPERLATIVE.isWord(it) } || has(WHO))
    val asksAmount = has(AMOUNT_QUESTION)
    val balance = has(BALANCE)
    val budget = has(BUDGET)
    val planning = has(PLANNING)
    val recent = has(RECENT)
    /** "Tính mua laptop tháng này" states a plan, it does not ask for a total. */
    val intending = has(INTENDING)

    /** Ranks days, months, shops or people, which the ledger answers cannot do yet. */
    val ranksSomethingElse = highest && has(OTHER_RANKING)
    val average = has(AVERAGE)

    /** "Tháng này tiêu quá 1 triệu chưa": the amount is a threshold, not an entry. */
    val threshold = hasAmount && (has(THRESHOLD) || has(SPENT_SO_FAR)) && ('?' in raw || words.lastOrNull()?.folded in setOf("chua", "khong"))

    /** Every expense category the sentence mentions. */
    val expenseCategories = expenseNames.filter { CategoryKeywordMatcher.match(asserted, listOf(it), TransactionType.EXPENSE) != null }

    fun expenseCategoriesIn(start: Int, endExclusive: Int): List<String> = sentence.source.substring(start, endExclusive).let { part ->
        names.filter { CategoryKeywordMatcher.match(part, listOf(it), TransactionType.EXPENSE) != null }
    }

    /** Words no cue, category or period accounts for. Several of them mean the sentence asks more than was understood. */
    val unexplained = outsidePeriods.filter { word ->
        word.folded.length > 1 && word.folded.none(Char::isDigit) && word.folded !in KNOWN && !CategoryKeywordMatcher.isKeyword(word.folded)
    }.map { it.folded }

    /** Too much of the question is unknown to answer it from a few matching words; Gemini may read it, or the app says it cannot. */
    val unfamiliar = !hasAmount && unexplained.size >= UNFAMILIAR_WORDS

    /** "tổng kết ví nay": both sides of the wallet. Naming one side ("tổng kết chi tiêu") or a category asks for that total instead. */
    val summary = has(SUMMARY) && !hasAmount && spending == income && category == null && !unknownCategory && !product && !comparison && !counting && !recent && !lowest &&
        !ahead && !intending && throughDay == null && (if (has(MONEY)) unexplained.size <= 1 else periods.isNotEmpty() && unexplained.isEmpty())

    /** Only a ranking and filler: "Cái nào nhiều nhất nhỉ?". */
    val bareRanking = words.all { it.folded in BARE_WORDS }
    val hypothetical = "%" in raw || HYPOTHETICAL.hits(words).any { hit -> FRAMING.hits(words).none { hit.first in it } } && !has(STEADY_PACE)

    /** "Tiền nong sao rồi?": wants a judgement but names no figure to base it on. */
    val vague = has(STATE) && !hasAmount && (has(MONEY) || has(DEICTIC) || outsidePeriods.all { CONNECTING.isWord(it) || VAGUE_WORDS.isWord(it) })

    /** Conditions a plain total would silently ignore, so the older rules must not answer with one. */
    val conditional = !hasAmount && (hypothetical || advice || unsupportedPeriod || nextPeriod || excluded != null || words.any { SUPERLATIVE.isWord(it) && !has(RECENT) })

    /**
     * A plain total answers the sentence only when nothing in it asks for another operation. "Tổng chi" used to be the
     * reply to anything with a spending word and a period, which made it the most common wrong answer.
     */
    val totalAnswers get() = !asksWhich && !judgement && !allowance && !net && !comparison && !highest && !lowest && !why && !advice && !ahead && !average && !untilToday &&
        !worldly && !intending && !conditional && !yesOrNo && !has(UP_TO)

    /** Open-ended enough that a model may help; anything partly understood is asked about instead. */
    val needsModel get() = advice || why || unfamiliar || has(SHIFT) || unexplained.size >= 2 && !asksWhich

    /** The evidence found, for tracing why a sentence was answered the way it was. Never shown or sent. */
    fun evidence(): List<String> = listOf("spending" to spending, "income" to income, "highest" to highest, "lowest" to lowest, "future" to future, "rising" to rising, "falling" to falling,
        "comparison" to comparison, "net" to net, "allowance" to allowance, "judgement" to judgement, "which" to asksWhich, "why" to why, "advice" to advice, "counting" to counting,
        "hypothetical" to hypothetical, "excluded" to (excluded != null), "corrects" to corrects, "amount" to hasAmount, "unfamiliar" to unfamiliar, "worldly" to worldly, "untilToday" to untilToday)
        .filter { it.second }.map { it.first } + periods.map { it.label() } + listOfNotNull(category)

    /** "so ra tháng trước thì mục nào": names groups but not what about them, so an earlier ranking still applies. */
    val onlyNamesGroups = !hasAmount && namesGroups && !highest && !lowest && !spending && !income && !comparison && !future && !why && !advice && !budget && !planning && !hypothetical && expenseCategory == null && unexplained.size <= 1

    /** No sign of what to compute; with a period and an earlier question it can only be a follow-up. */
    val noOperation = !hasAmount && !spending && !income && category == null && target == RankTarget.NONE && !comparison && !future && !balance && !budget && !net && !counting && !why && !advice &&
        !highest && !lowest && !planning && !recent && !hypothetical && !vague && unexplained.size <= 1

    /** A category the user believes went down ("ăn uống giảm rồi mà..."), looked for right next to the claim. */
    val claimedDrop: String? = BELIEVED_DROP.hits(words).takeIf { has(BUT) }.orEmpty().firstNotNullOfOrNull { hit ->
        listOf(words.subList((hit.first - 4).coerceAtLeast(0), hit.first), words.subList(hit.last + 1, (hit.last + 5).coerceAtMost(words.size)))
            .firstNotNullOfOrNull { near -> CategoryKeywordMatcher.match(near.joinToString(" ") { asserted.substring(it.start, it.endExclusive) }, expenseNames, TransactionType.EXPENSE) }
    }

    /** "top 5 danh mục", "3 khoản chi lớn nhất". */
    val limit: Int? = LIMIT.find(text.folded)?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() }?.toIntOrNull()?.takeIf { it in 1..10 }

    private val typedLoosely = sentence.loose
    /** Typed without marks, "mưa" reads as "mua", so one such word is not enough. */
    val surelyLedger get() = !typedLoosely || asksAmount || asksWhich || income || expenseCategory != null || has(MONEY)
    /** "tiền học tháng này": names the figure itself. */
    val namesFigure = expenseCategory != null && !hasAmount && (has(MONEY) && unexplained.size <= 1 || unexplained.isEmpty() && !counting && (!has(PURCHASE) || has(SHOPPING)))

    /** The sentence is about money, even if nothing more specific was recognised. */
    val finance = spending || income || net || budget || balance || category != null || target != RankTarget.NONE && highest || has(MONEY)

    companion object {
        /** Ordinary ledger questions in the tuning sets leave at most two words unexplained; open requests leave three or more. */
        private const val UNFAMILIAR_WORDS = 3

        /** The sentence without the parts it takes back ("không phải 35k", "đừng so sánh nữa"). */
        fun asserted(raw: String): String {
            val sentence = Words(raw)
            return blank(sentence, negatedWords(sentence))
        }

        /** "bỏ vụ so sánh đi", "quên chuyện tăng giảm": waving away an operation, whichever word does it. */
        private fun dismissals(words: List<Word>): List<IntRange> {
            val operations = OPERATION.hits(words)
            return DISMISS.hits(words).filter { hit -> operations.any { it.first in hit.last + 1..hit.last + 4 && words[it.first].clause == words[hit.first].clause } }
        }

        /** "mình có hỏi so sánh đâu": the denial comes last and covers its clause. */
        private fun deniedAfterwards(words: List<Word>) = words.indices.filter { i ->
            DENIAL.isWord(words[i]) && words.getOrNull(i + 1)?.clause != words[i].clause && ASKED.hits(words).any { it.first < i && words[it.first].clause == words[i].clause }
        }.map { i -> words.indexOfFirst { it.clause == words[i].clause }..i }

        private fun negatedWords(sentence: Words): Set<Int> = (NEGATION.hits(sentence.items) + dismissals(sentence.items) + deniedAfterwards(sentence.items)).flatMap { hit ->
            (hit.first..sentence.items.lastIndex).takeWhile {
                sentence.items[it].clause == sentence.items[hit.first].clause && (it <= hit.last || !CONTRAST.matches(listOf(sentence.items[it])))
            }
        }.toSet()

        private fun blank(sentence: Words, hidden: Set<Int>) = sentence.source.toCharArray().also { chars ->
            hidden.map { sentence.items[it] }.forEach { chars.fill(' ', it.start, it.endExclusive) }
        }.concatToString()

        /** Money in minus money out, in that order, however many words apart; or both named with a sign or a gap. */
        private fun isNet(words: List<Word>): Boolean {
            if (NET.matches(words)) return true
            val income = MONEY_IN.hits(words).minOfOrNull { it.first } ?: return false
            val expense = MONEY_OUT.hits(words).maxOfOrNull { it.last } ?: return false
            return income < expense && (MINUS.hits(words).any { it.first in income + 1 until expense } || GAP.matches(words))
        }

        /** Asks what to do, which no calculation on the ledger answers. */
        val ADVICE = Cues("nên", "=cách", "gợi ý", "tư vấn", "hai hướng", "phương án", "co giãn", "để cắt", "bất hợp lý", "hợp lý", "thắt lưng", "nhận xét", "đánh giá", "góp ý")

        private val STANDARD = with(CategoryKeywordMatcher) { listOf(FOOD, HOUSING, TRANSPORT, SHOPPING, ENTERTAINMENT, STUDY) }


        private fun combine(first: List<String>, second: List<String>) = first.flatMap { a -> second.map { b -> "$a $b" } }.toTypedArray()

        private val NEGATION = Cues(*combine(listOf("không", "không có", "không cần", "đừng", "đừng có", "khỏi", "khỏi cần", "đâu", "đâu có", "chẳng", "chứ không", "chứ đâu", "chứ đâu có"),
            listOf("hỏi", "nói", "kêu", "nhắc", "so", "so sánh", "dự báo", "dự đoán", "đoán", "phải", "xếp hạng", "giả sử", "giả định", "mô phỏng", "tính thử")),
            "=đừng", "đừng so", "đừng tính", "đừng cộng", "đừng gộp", "đừng lấy", "đừng sửa", "đừng ghi", "đừng nói", "đừng dự báo", "không riêng", "không kêu", "đâu có kêu",
            "đâu kêu", "=khỏi", "khỏi so", "khỏi tính", "khỏi cần",
            "không cần", "không phải", "không hỏi", "không có hỏi", "không nói", "không so", "không tính", "ko hỏi", "ko phải", "đâu hỏi", "đâu có hỏi", "đâu phải", "đâu cần", "đâu có nói",
            "chứ không", "chứ đâu", "chứ chẳng", "chẳng cần", "chẳng hỏi", "khoan so", "khoan tính", "khoan đã", "khoan hãy", "khoan nói", "khoan dự báo", "bỏ qua", "thôi so",
            "thôi khỏi", "thôi không", "quên chuyện", "quên vụ", "quên đi", "dẹp", "ngưng", "ngừng", "thay vì")
        private val CONTRAST = Cues("chỉ", "mà", "nhưng", "thì")
        private val DENIAL = Cues("=đâu")
        private val ASKED = Cues("hỏi", "nói", "kêu", "cần")
        private val DISMISS = Cues("bỏ", "quên", "kệ", "dẹp", "thôi", "khỏi", "ngưng", "khoan", "đừng", "không cần")
        private val OPERATION = Cues("so sánh", "đối chiếu", "so với", "so", "dự báo", "dự đoán", "tăng giảm", "nhóm", "xếp hạng", "ngân sách")
        private val MONEY_IN = Cues("thu", "thu nhập", "tiền vào", "tiền vô", "tiền thu", "lương")
        private val MONEY_OUT = Cues("chi", "chi tiêu", "tiền ra", "tiêu", "xài")
        private val MINUS = Cues("=trừ", "trừ đi")
        private val PRONOUN = Cues("mình", "tui", "tôi", "em", "tớ")
        private val CLOSING = Cues("ta", "nhỉ", "vậy", "ạ", "nha", "hả", "bạn")
        private val ENDS_YES_NO = Cues("không", "hông", "ko", "hong")
        private val GAP = Cues("=bù", "đủ bù", "dương", "=âm", "lệch", "chênh", "chênh lệch", "cân lại")
        private val UNTIL_TODAY = Cues("=tới hôm nay", "=đến hôm nay", "tính tới hôm nay", "tính đến hôm nay", "=tới cùng ngày hôm nay", "=đến cùng ngày hôm nay", "cho tới hôm nay", "cho đến hôm nay",
            "=tới bữa nay", "=đến bữa nay")
        private val POLITE_OPENING = Cues("hãy", "bạn", "giúp", "giùm", "dùm", "cho", "tui", "tôi", "mình", "em", "thử", "nhờ")
        private val TO_COMPARE = Cues("so", "so sánh", "đối chiếu")
        private val TWO_PERIODS = Cues("hai tháng", "2 tháng", "hai tuần", "2 tuần", "hai kỳ")
        private val LEFT_OVER = Cues("=còn", "còn lại", "còn dư")
        private val WHOLE_SPENDING = Cues("tổng chi", "tổng chi tiêu", "tổng cộng", "cả tháng", "tất cả", "toàn bộ")
        /** "tiêu bao nhiêu thì ...": how much would do, not how much it was. */
        private val UP_TO = Cues("bao nhiêu thì", "nhiêu thì", "bao nhiêu là", "nhiêu là")
        private val ALLOWANCE = Cues("không vượt", "không lố", "khỏi lố", "khỏi vượt", *combine(listOf("còn được", "còn có thể", "được phép", "còn được phép"), listOf("tiêu", "chi", "xài", "dùng", "mua")), "còn tiêu được", "còn chi được", "còn xài được",
            "tiêu thêm được", "chi thêm được", "xài thêm được", "tiêu được nữa", *combine(listOf("tiêu", "chi", "xài", "dùng"), listOf("tối đa", "thêm tối đa")), *combine(listOf("hạn mức", "ngân sách"), listOf("còn", ".. còn")), "hạn mức .. bao nhiêu", "hạn mức an toàn")
        private val JUDGEMENT = Cues("ổn không", "ổn chưa", "có ổn", "đáng lo", "đáng ngại", "nhiều quá không", "nhiều không", "quá tay không", "phí không", "hoang không", "tốt không", "tệ không", "có sao không",
            "để ý", "chú ý", "đáng chú ý", "lưu ý", "để mắt", "cao không", "có cao", "có nhiều không", "ít không")
        private val WHICH_ENTRY = Cues("khoản nào", "khoản chi nào", "giao dịch nào", "lần nào", "bữa nào", "món nào", "hóa đơn nào", "nhóm chi nào", "danh mục chi nào", "mục chi nào", "khoản mục nào", "mấy nhóm")
        private val TIE = Cues("đồng hạng", "bằng nhau", "cùng đứng", "cùng chia", "cùng hạng", "ngang nhau")
        private val SAVED = Cues("tiết kiệm", "để ra", "để dành", "dư thêm", "dư ra", "dư được", "dư bao nhiêu", "đỡ được", "bớt được", "giảm được")
        private val CUT = Cues("giảm", "bớt", "cắt", "một nửa", "phần trăm")
        private val OWNER = Cues("mình", "tui", "tôi", "tao", "tớ", "em", "của mình", "sổ", "ví", "nhóm", "danh mục", "khoản", "giao dịch")
        /** Money moving from one kind of spending to another: a trend over many months, which no single figure shows. */
        private val SHIFT = Cues("đổi hướng", "chuyển hướng", "từ .. sang")
        /** "thủ phạm là ai?" asks what took the money, not who a person is. */
        private val CULPRIT = Cues("thủ phạm")
        private val WHO = Cues("ai là", "là ai", "ai nhiều", "ai cao", "ai ghi")
        /** What "nào" can follow in a question about one's own ledger; "phim nào", "đội nào" and "xe nào" are about something else. */
        private val WALLET_HEADS = setOf("nhom", "muc", "khoan", "loai", "lan", "dich", "bua", "ngay", "hom", "tuan", "thang", "nam", "quan", "cho", "don", "bill", "thu", "cai", "mon", "gio", "nguon", "vi",
            "the", "ky", "dong", "hang", "mang", "viec", "cach", "khi", "luc", "noi", "cu", "phan", "tien", "chi", "tieu", "duoc", "co", "nguoi", "kieu", "chuyen", "gi", "tra", "xai", "mua", "an", "uong", "quet")
        private val CORRECTION = Cues("ý là", "ý mình", "ý tui", "ý tôi", "nhầm", "lộn", "mình hỏi", "tui hỏi", "tôi hỏi")
        private val EXCLUDE = Cues(*combine(listOf("không", "chưa", "đừng", "khỏi"), listOf("tính", "kể", "cộng", "gộp", "lấy", "gồm", "bao gồm", "đếm")), "=trừ", "gạt",
            *combine(listOf("loại", "bỏ", "trừ", "tách"), listOf("hết", "toàn bộ", "hẳn", "riêng", "nhóm", "phần", "hết tiền", "toàn bộ tiền")),
            "loại .. ra", "tách .. ra", "qua một bên", "sang một bên", "bỏ .. ra", "gạt .. ra", "mà không có", "không kèm",
            *combine(listOf("khỏi", "không phải", "miễn", "khỏi phải"), listOf("đóng", "trả", "nộp", "tốn")),
            "trừ tiền", "trừ khoản", "trừ .. ra", "ngoại trừ", "loại trừ",
            "loại tiền", "bỏ tiền", "bỏ khoản", "bỏ riêng", "ngoài tiền", "không thu", "miễn phí", "miễn tiền", "miễn .. tiền", "được miễn")
        /** "nếu chỉ xét tháng rồi", "nếu bằng nhau": how to present the answer, not a made-up situation. */
        private val FRAMING = Cues("nếu chỉ", "nếu xét", "nếu tính", "nếu xem", "nếu nhìn", "nếu bằng nhau", "nếu có", "nếu được", "nếu đồng hạng", "nếu trùng", "nếu là",
            "nếu lấy", "nếu đổi", "nếu lùi", "nếu quay", "nếu so")
        private val CONNECTING = Cues("thế", "vậy", "còn", "con", "thì", "sao", "nữa", "xem", "coi", "giống", "y", "chang", "như", "nhưng", "của", "cho", "tui", "tôi", "mình",
            "em", "bạn", "nhầm", "lộn", "ý", "là",
            "cũng", "cùng", "câu", "hỏi", "đó", "này", "kia", "đổi", "chuyển", "sang", "qua", "lùi", "lại", "về", "nha", "nhé", "đi", "thử", "giùm", "dùm", "giúp", "hả", "à", "ừ",
            "kỳ", "kì", "trước", "rồi", "muốn", "lần", "với", "chỉ", "mà", "ở", "trong", "thôi", "riêng", "làm", "hỏi", "vừa", "cả", "cơ", "ạ", "nè", "đấy")
        private val GROUP_WORDS = Cues("nhóm", "danh", "mục", "nào", "khoản", "xếp", "hạng", "nhất", "nhiều")
        private val STATE = Cues("sao rồi", "ổn không", "ổn chưa", "ổn áp", "thế nào", "ra sao", "được không", "nhiều quá không", "quá tay không", "căng không", "khá không",
            "tốt không", "tình hình")
        private val DEICTIC = Cues("khoản này", "khoản đó", "khoản ấy", "cái này", "cái đó", "vụ này", "vụ đó")
        private val VAGUE_WORDS = Cues("nhiều", "quá", "không", "có", "ổn", "tình", "hình", "được", "nào", "dạo", "này", "khá", "tốt", "căng")
        private val HIGH_IDIOM = Cues("nặng", "cháy", "tốn", "đau", "ngốn", "chiếm", "đứng")

        private val SPENDING = Cues("chi", "tiêu", "xài", "tốn", "hao", "ngốn", "đốt", "mất", "trả", "mua", "quẹt", "bay", "=bào", "tiền ra", "phung phí", "lãng phí",
            "tiêu pha", "chi phí", "hết", "bỏ ra", "đi tong", "đi đứt")
        private val INCOME = Cues("thu", "thu nhập", "nhận", "lương", "tiền vào", "tiền vô", "đổ về", "chảy vào", "về ví", "vào ví", "vô ví", "về túi", "rót vào", "kiếm được",
            "trợ cấp", "học bổng")
        private val MONEY = Cues("tiền", "ví", "tài chính", "khoản", "thắt lưng", "tiết kiệm", "giao dịch", "sổ", "hóa đơn", "đơn hàng", "bill", "túi tiền")
        private val SUPERLATIVE = Cues("nhất", "nhứt")
        private val HIGH = Cues("nhiều", "lớn", "cao", "tốn", "kém", "tiền", "hao", "ngốn", "đắt", "đỏ", "mạnh", "tay", "nặng", "bự", "to", "khủng", "đậm", "dữ", "khiếp", "ghê", "đứng", "mắc",
            "chát", "đau", "túi", "về", "hạng", "ví", "kém")
        private val LOW = Cues("ít", "thấp", "nhỏ", "rẻ", "bé")
        private val MUCH = Cues("nhiều", "nặng", "chính")
        private val NOT_A_RANKING = setOf("moi", "gan", "chu", "thu", "khoan", "dong", "it")
        private val LEADING = Cues("đứng đầu", "dẫn đầu", "hàng đầu", "cao nhất", "số một", "số 1", "vị trí đầu", "về đầu", "đầu bảng", "quán quân", "vô địch", "hạng nhất", "xếp hạng", "thứ hạng", "là chính", "nhiều hơn cả", "từ cao xuống", "từ cao đến",
            "từ lớn đến", "từ nhiều đến", "giảm dần", "top", "chủ yếu", "tiêu nhiều vào", "xài nhiều vào", "chi nhiều vào")
        private val WHERE_MONEY_GOES = Cues("tiền .. đi đâu", "tiền .. bay đâu", "tiền .. vào đâu", "tiền .. vô đâu", "tiền .. đổ vào đâu", "vào khoản mục nào")
        private val TRANSACTION = Cues("giao dịch", "lần chi", "lần trả", "lần quẹt", "lần tiêu", "lần mua", "lần nào", "cú chi", "phát chi", "cú", "vố", "một lần", "đơn lẻ",
            "dòng chi", "dòng nào", "hóa đơn", "đơn hàng", "bill", "khoản", "bữa", "bữa ăn", "bữa nào")
        private val GROUPS = Cues("danh mục", "nhóm", "khoản mục", "mục nào", "mục gì", "mảng", "hạng mục", "loại nào", "loại chi")
        private val WHICH_GROUP = Cues("nhóm nào", "danh mục nào", "mục nào", "hạng mục nào", "loại nào")
        private val PURPOSE = Cues("vào đâu", "vô đâu", "vào gì", "vô gì", "cho gì", "cho cái gì", "vào cái gì", "vào việc gì", "chỗ nào", "chỗ gì", "vào chỗ nào")
        private val WHAT = Cues("gì", "nào", "đâu")
        private val FUTURE = Cues("sẽ", "dự là", "dự đoán", "dự báo", "dự kiến", "ước tính", "đoán", "cuối tháng", "cuối tuần", "theo đà", "đà này", "giữ nhịp", "xu hướng",
            "cứ chi", "cứ tiêu", "cứ xài", "cứ thế", "liệu", "kết thúc tháng", "đến hết tháng", "tới hết tháng", "khi hết tháng", "lúc hết tháng", "hết tháng thì", "khả năng", "sắp tới")
        private val RISING = Cues("tăng", "đội", "phình", "nhích", "leo", "cao hơn", "nhiều hơn", "tốn hơn", "hao hơn", "lên cao", "vọt", "nhảy vọt", "tăng vọt", "bật lên")
        private val FALLING = Cues("giảm", "bớt", "ít đi", "ít hơn", "tụt", "thấp hơn", "co lại")
        private val BELIEVED_DROP = Cues("giảm", "bớt", "ít đi", "ít hơn", "tụt", "thấp hơn", "co lại", "tiết kiệm")
        private val BUT = Cues("mà", "nhưng", "vẫn", "nên", "sao")
        private val COMPARISON = Cues("so với", "so vs", "so sánh", "so cùng", "so tháng", "so tuần", "so lại")
        private val SAME_PERIOD = Cues("cùng kỳ", "cùng kì")
        private val PREVIOUS = setOf(Period.LastMonth, Period.LastWeek, Period.Yesterday)
        private val RUNNING_PAIRS = setOf(setOf(Period.ThisMonth, Period.LastMonth), setOf(Period.ThisWeek, Period.LastWeek), setOf(Period.Today, Period.Yesterday))
        private val DIFFERENCE = Cues("hơn", "lệch", "chênh", "chênh lệch", "tăng", "giảm")
        private val WHOLE_PREVIOUS = Cues("cả tháng trước", "trọn tháng trước", "nguyên tháng trước", "toàn bộ tháng trước", "hết tháng trước", "cả tuần trước", "trọn tuần trước")
        private val WHY = Cues("vì sao", "tại sao", "nguyên nhân", "lý do", "lí do", "do đâu", "cái gì đội", "cái gì làm .. tăng", "cái gì khiến", "cái gì kéo")
        private val ASKS_WHY = Cues("sao")
        private val HOW_WORDS = setOf("thi", "ra", "tinh", "chia", "lam", "noi", "xai")
        private val COUNTING = Cues("mấy lần", "mấy bữa", "bao nhiêu bữa", "nhiêu lần", "bao nhiêu lần", "mấy giao dịch", "nhiêu giao dịch", "bao nhiêu giao dịch",
            "mấy khoản", "nhiêu khoản", "bao nhiêu khoản", "đếm", "số lần")
        private val NET = Cues("thu .. trừ .. chi", "chênh lệch .. thu .. chi", "thu .. chi .. chênh", "tiền vào .. trừ .. ra", "tiền vô .. trừ .. ra", "dòng tiền ròng",
            "thu chi ròng", "biến động ròng", "thu chi cân", "cân đối thu chi", "lố thu nhập", "vượt thu nhập", "quá thu nhập", "hơn thu nhập", "chi hơn thu", "chi nhiều hơn thu", "thu nhiều hơn chi", "lãi hay lỗ", "lời hay lỗ", "âm hay dương", "dương hay âm", "dư hay thiếu", "thu chi .. còn")
        private val SUMMARY = Cues("tổng kết", "tóm tắt", "tổng quan", "báo cáo", "thống kê", "xem lại ngày", "tình hình ví", "tình hình thu chi", "ví .. sao rồi", "ví .. thế nào", "ví .. ra sao")
        private val PURCHASE = Cues("mua", "trả", "đóng", "nộp", "nạp", "đổ", "sửa", "đặt", "thuê", "đã", "vừa", "mới")
        private val SHOPPING = Cues("mua sắm")
        private val AMOUNT_QUESTION = Cues("bao nhiêu", "bi nhiêu", "nhiêu", "bn", "bnhiêu", "mấy đồng", "mấy tiền", "tổng", "cộng", "tính", "thống kê")
        private val BALANCE = Cues("số dư", "còn lại", "còn bao nhiêu", "còn nhiêu", "còn mấy", "còn dư", "còn được", "còn tiền", "tiết kiệm", "để dành", "dư được", "dư ra")
        private val BUDGET = Cues("ngân sách", "hạn mức", "giới hạn chi", "chi an toàn", "mức an toàn", "f07")
        private val PLANNING = Cues("kế hoạch", "phân bổ", "lập ngân sách", "mục tiêu", "sắp xếp chi")
        private val RECENT = Cues("gần đây", "mới nhất", "gần nhất", "vừa ghi", "vừa nhập", "vừa lưu", "mới ghi", "lịch sử")
        private val OTHER_RANKING = Cues("ngày nào", "hôm nào", "tuần nào", "tháng nào", "năm nào", "thứ mấy", "quán nào", "cửa hàng nào", "nơi nào", "người nào", "khi nào", "lúc nào")
        private val AVERAGE = Cues("trung bình", "bình quân")
        private val THRESHOLD = Cues("quá", "vượt", "hơn", "trên", "tới", "đến", "đủ")
        private val SPENT_SO_FAR = Cues("chi", "tiêu", "xài", "tốn")
        private val INTENDING = Cues("tính mua", "định", "dự định", "muốn mua", "sắp mua", "tính đổi", "muốn đổi")
        private val BARE_WORDS = setOf("cai", "nao", "gi", "la", "cho", "tui", "toi", "minh", "coi", "xem", "vay", "ta", "nhi", "the", "nhat", "nhut", "nhieu", "lon", "cao", "dat",
            "nang", "ban", "nghi", "theo", "thi", "con", "ha", "a", "nhe", "nha", "giup", "va")
        private val HYPOTHETICAL = Cues("nếu", "giả sử", "phần trăm", "một nửa", "giảm nửa", "cắt nửa", "thử giảm", "thử bớt", "thử cắt", "giả định", "giả dụ")
        private val STEADY_PACE = Cues("giữ nhịp", "cứ chi", "cứ tiêu", "cứ xài", "cứ thế", "như vậy", "như hiện tại", "theo đà")

        private val MONTH = Regex("""(?<!\d |\d)\bthang (\d{1,2})(?: nam (\d{4}))?\b(?! ?(?:trieu|tr|k|nghin|ngan)\b)""")
        /** Position modulo 12 is the month; "tháng sau" (next month) differs from "tháng sáu" only by its marks. */
        private val MONTH_NAMES = listOf("giêng", "hai", "ba", "tư", "năm", "sáu", "bảy", "tám", "chín", "mười", "mười một", "chạp", "một", "-", "-", "bốn", "-", "-", "-", "-",
            "-", "-", "-", "mười hai")
        private val SPELLED_MONTH = Regex("""(?<![\p{L}\d])tháng (mười một|mười hai|mười|giêng|hai|ba|tư|bốn|năm|sáu|bảy|tám|chín|chạp|một)(?![\p{L}])(?! (?:nay|ngoái|trước|triệu|trăm|củ|nghìn))""")
        private val PERIOD_BEFORE = Regex("""\bk[yi] (?:truoc|roi|vua roi|vua qua)\b""")
        private val PLAIN_WORDS = Cues("có", "không", "được", "gì", "nào", "bao", "nhiêu", "mấy", "hết", "ơi", "ạ", "ta", "nhỉ", "hông", "ko", "đã", "đang", "sẽ", "các", "những",
            "mọi", "tất", "cả", "một", "hai", "ba", "bốn", "năm",
            "tháng", "tuần", "ngày", "hôm", "nay", "bữa", "hồi", "giờ", "hiện", "tại", "đến", "tới", "từ", "đầu", "cuối", "khoảng", "tầm", "vào", "vô", "ra", "lên", "ai", "đâu",
            "bằng", "theo", "cái", "món", "việc", "số", "người", "ta",
            "biết", "thấy", "nói", "kể", "báo", "cáo", "liệt", "kê", "hiển", "thị", "xếp", "hãy", "nhanh", "gọn", "dữ", "liệu", "bị", "làm", "chưa", "luôn", "thật", "ghê", "quá",
            "lắm", "này", "đấy", "à", "ừ", "nên", "vì", "do", "tự", "hơi")
        private val KNOWN: Set<String> by lazy { listOf(SUMMARY, ADVICE, MONEY_IN, MONEY_OUT, MINUS, GAP, UNTIL_TODAY, POLITE_OPENING, TO_COMPARE, TWO_PERIODS, ALLOWANCE, LEFT_OVER, UP_TO, PRONOUN, CLOSING, WHICH_ENTRY, TIE, SAVED, CUT, NEGATION, CONTRAST, CORRECTION, EXCLUDE, FRAMING, CONNECTING, GROUP_WORDS, STATE, DEICTIC, VAGUE_WORDS, HIGH_IDIOM, SPENDING, INCOME, MONEY, SUPERLATIVE, HIGH, LOW, MUCH, LEADING, WHERE_MONEY_GOES, TRANSACTION, GROUPS, PURPOSE, WHAT, FUTURE, RISING, FALLING, BELIEVED_DROP, BUT, COMPARISON, SAME_PERIOD, DIFFERENCE, WHOLE_PREVIOUS, WHY, ASKS_WHY, COUNTING, NET, AMOUNT_QUESTION, BALANCE, BUDGET, PLANNING, RECENT, OTHER_RANKING, AVERAGE, THRESHOLD, INTENDING, HYPOTHETICAL, STEADY_PACE, PLAIN_WORDS).flatMap { it.folded }.toSet() }

        private val START_OF_NEXT = Regex("""\bdau thang (?:toi(?! (?:nay|gio|hom|bay|ngay))|sau)\b""")
        private val NEXT_PERIOD = Regex("""\b(?:thang|tuan) (?:toi(?! (?:nay|gio|hom|bay|ngay))|sau|tiep theo)\b""")
        private val UNSUPPORTED_PERIOD = Regex("""\b(?:nam (?:nay|ngoai|truoc|\d{4})|(?<!\d )thang \d{1,2}|(?:quy|hoc ky) (?:nay|truoc|\d)|\d{1,2}[./-]\d{1,2}(?:[./-]\d{4})?)\b""")
        private val FULL_DATE = Regex("""\b(\d{1,2}) thang (\d{1,2}) nam (\d{4})\b|\b(\d{1,2})[./-](\d{1,2})[./-](\d{4})\b""")
        private val THROUGH_DAY = Regex("""\b(?:den|toi|het) ngay (\d{1,2})\b|\b(\d{1,2}) ngay dau\b""")
        private val NAMED_PURPOSE = Regex("""\b(?:chi(?: tieu)?|tieu|ton|xai)\s+(?:cho|vao|vo|ve)\s+(?!(?:gi|cai gi|dau|viec gi|nhom|danh muc|muc|khoan|loai|thang|tuan|hom)\b)\p{L}""")
        private val LIMIT = Regex("""\btop\s*(\d{1,2})\b|\b(\d{1,2})\s*(?:danh muc|muc|khoan|loai|nhom|giao dich)\b""")
    }
}
