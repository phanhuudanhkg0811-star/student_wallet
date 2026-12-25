package com.example.student_wallet.feature.assistant.domain

import com.example.student_wallet.feature.assistant.data.rules.CategoryKeywordMatcher
import com.example.student_wallet.feature.assistant.data.rules.Cues
import com.example.student_wallet.feature.assistant.data.rules.FoldedText
import com.example.student_wallet.feature.assistant.data.rules.Word
import com.example.student_wallet.feature.assistant.data.rules.Words

/** Something the user does not want to be told to do. [strategies] are the kinds of advice that would ask for it. */
internal enum class Avoid(val cues: Cues, val strategies: Set<Strategy> = emptySet()) {
    FEWER_MEETINGS(Cues("giảm số buổi", "giảm buổi", "bớt gặp", "ít gặp", "hạn chế gặp", "nghỉ gặp", "bỏ gặp", "bớt buổi", "giảm số lần gặp", "giảm số lần", "bớt số lần", "đi ít lại"), setOf(Strategy.COOK_AT_HOME, Strategy.SKIP_SOMETIMES)),
    STAY_HOME(Cues("ở nhà"), setOf(Strategy.COOK_AT_HOME)),
    SKIP_MEALS(Cues("nhịn", "nhịn ăn", "mì gói", "ăn ít")),
    CUT_OUT(Cues("bỏ hẳn", "cắt hẳn", "kiêng hẳn", "nghỉ hẳn")),
    PERCENT_SPLIT(Cues("phần trăm", "tỷ lệ", "tỉ lệ")),
    STRICT(Cues("khắt khe", "gò bó", "gò ép", "ép quá")),
    BORROW(Cues("vay", "mượn")),
    LOGGING(Cues("ghi chép", "ghi sổ", "ghi lại"), setOf(Strategy.LOG_DAILY)),
    SHOPPING_LESS(Cues("mua ít", "ngừng mua", "nghỉ mua"), setOf(Strategy.PAUSE_BEFORE_BUYING)),
}

internal enum class Level(val cues: Cues) {
    LIGHT(Cues("nhẹ", "nhẹ nhàng", "từ từ", "nhẹ tay", "dễ hơn", "đơn giản hơn", "dễ làm")),
    STRONG(Cues("mạnh", "mạnh tay", "quyết liệt", "gắt", "mạnh hơn")),
}

/**
 * What one sentence asks for, read once and used by the ledger, the payload and the choice of advice alike, so that none of
 * them can answer half of it unnoticed. Only what the sentence really says is set.
 */
internal data class SemanticRequest(
    val asks: Set<Ask>,
    val concepts: Set<Concept>,
    /** Categories the question is about. */
    val categories: List<String>,
    val several: Boolean,
    val period: Period?,
    /** Wants a yes or no on whether it is too much. */
    val verdict: Boolean = false,
    /** Categories the user does not want touched ("không đụng tiền ăn"). They are neither blamed nor advised on. */
    val untouched: Set<String> = emptySet(),
    val avoid: Set<Avoid> = emptySet(),
    /** How many ways were asked for, or how many [parts] to split money into. */
    val count: Int? = null,
    val parts: Boolean = false,
    val levels: Set<Level> = emptySet(),
    /** Cheaper each time, not less often. */
    val perOccasion: Boolean = false,
    /** A product narrower than a category, one of [FinanceRequests.tags]. */
    val item: String? = null,
    /** About the month that has not started. */
    val nextMonth: Boolean = false,
    /** "chỉ cần số, đừng cho lời khuyên". */
    val figuresOnly: Boolean = false,
    val rejected: Set<Strategy> = emptySet(),
) {
    /** Without any spending on record there is nothing to judge, explain or rank, and a model could only make it up. */
    val needsLedger get() = Ask.PLAN !in asks && asks.any { it == Ask.EVALUATE || it == Ask.FIND_CAUSE || it == Ask.LOCATE || it == Ask.CHOOSE_FIRST }

    /** With an income and what must be paid out of it in the sentence, it is about dividing the rest; the rent is a given, not the topic. */
    fun supposing(raw: String): SemanticRequest = GoalSlots(raw).let {
        if (it.income == null || it.mandatory == null || it.price != null) this else copy(asks = asks + Ask.IMPROVE, concepts = concepts + Concept.BUDGETING, categories = categories - CategoryKeywordMatcher.HOUSING - CategoryKeywordMatcher.STUDY)
    }

    /** [said] after advice on this: what was wanted still holds, and what the new sentence says comes on top. */
    fun continued(said: SemanticRequest): SemanticRequest = said.copy(
        asks = said.asks.ifEmpty { setOf(Ask.IMPROVE) },
        concepts = said.concepts.ifEmpty { concepts } + concepts.filter { it.keep },
        categories = said.categories.ifEmpty { categories } - said.untouched,
        untouched = said.untouched + untouched - said.categories.toSet(),
        avoid = avoid + said.avoid,
        rejected = rejected,
    )

    /** Whether this asks for something the advice for [earlier] was not written for, so that what is left of it will not do. */
    fun adds(earlier: SemanticRequest): Boolean = !figuresOnly && (avoid - earlier.avoid).isNotEmpty() || (untouched - earlier.untouched).isNotEmpty() || perOccasion && !earlier.perOccasion || categories.any { it !in earlier.categories }

    /** [said] with everything this request wanted to keep or avoid, and nothing else of it. */
    fun wishesFor(said: SemanticRequest): SemanticRequest = said.copy(concepts = said.concepts + concepts.filter { it.keep }, categories = said.categories - untouched, untouched = said.untouched + untouched, avoid = said.avoid + avoid)

    /** Said while a goal or a plan is on the table: it is about how to get there. */
    fun towardsSaving(): SemanticRequest = copy(asks = asks + Ask.IMPROVE, concepts = concepts + Concept.SAVE_MORE, categories = categories - untouched)

    /** What the user wants to keep, so nothing here may suggest cutting it. */
    val spared: Set<String> get() = untouched + setOfNotNull(CategoryKeywordMatcher.ENTERTAINMENT.takeIf { Concept.KEEP_FUN in concepts }, CategoryKeywordMatcher.FOOD.takeIf { Concept.KEEP_FOOD in concepts })

    /** Kinds of advice that would go against what was said. */
    val excluded: Set<Strategy> get() = rejected + avoid.flatMap { it.strategies } + if (Concept.KEEP_SOCIAL in concepts) Avoid.FEWER_MEETINGS.strategies else emptySet()

    companion object {
        private val SEEKS_HELP = Cues("làm sao", "làm thế nào", "=cách", "mẹo", "bí quyết", "chiến lược", "tư vấn", "khuyên", "gợi ý", "góp ý", "nên", "đề xuất", "cải thiện", "sao cho", "tính sao", "sao giờ", "sao đây", "muốn bớt", "muốn giảm", "muốn cắt", "bắt đầu từ đâu", "không biết bắt đầu")
        private val SEVERAL = Cues("vài", "mấy", "những", "hai", "các", "nhiều cách", "phương án")
        private val DEEPER_CAUSES = setOf(Concept.MONEY_RUNS_OUT, Concept.LESS_LEFT, Concept.INCOME_UNCHANGED, Concept.INCOME_FELL, Concept.IMPULSE_SPENDING, Concept.SMALL_EXPENSES, Concept.AVOID_BORROWING, Concept.HABITS, Concept.HIDDEN_SPENDING)

        /** Words about money by themselves. The rest ("hết sớm", "quá nhiều", "thói quen") needs a word for money next to it. */
        private val ABOUT_MONEY = setOf(Concept.SAVE_MORE, Concept.SMALL_EXPENSES, Concept.INCOME_FELL, Concept.INCOME_UNCHANGED, Concept.LESS_LEFT, Concept.BUDGETING, Concept.AVOID_BORROWING, Concept.IMPULSE_SPENDING)
        /** A category is not enough: "lốp xe thủng" and "bài tập nhiều quá" have one. */
        private val MONEY = Cues("phung phí", "lãng phí", "hoang phí", "tiền", "ví", "túi", "chi", "tiêu", "chi tiêu", "xài", "tốn", "lương", "thu nhập", "ngân sách", "hạn mức", "tài chính", "khoản", "sổ", "sổ chi", "mua sắm", "mua", "giao dịch")
        private val APP_USE = Cues("khôi phục", "sao lưu", "xuất file", "xuất dữ liệu", "nhập file", "cài đặt", "thêm danh mục", "tạo danh mục", "xóa danh mục", "đổi danh mục", "xóa giao dịch", "giao dịch đã xóa", "đổi mật khẩu", "đổi ngôn ngữ", "thông báo", "widget", "quét mã", "chụp hóa đơn", "app hay", "app bị")
        private val NOT_MONEY = Cues("tiết kiệm pin", "tiết kiệm thời gian", "tiết kiệm dung lượng", "tiết kiệm bộ nhớ", "tiết kiệm sức", "tiết kiệm mực", "tiết kiệm giấy", "giảm cân", "tăng cân", "giảm mỡ", "giảm đau", "giảm stress")
        private val BROKE = Cues("nghèo", "cháy túi", "hết tiền", "nhẵn túi", "viêm màng túi")
        private val LIVING = Cues("ở trọ", "sống trọ", "ở nhà trọ")
        /** "ăn tiền mình": what eats the money, not food. */
        private val EATING_MONEY = Cues("ăn tiền", "ăn mất", "ăn hết tiền", "ăn dần")
        private val NO_ADVICE = Cues("đừng cho lời khuyên", "không cần lời khuyên", "khỏi khuyên", "không cần khuyên", "khỏi lời khuyên", "chỉ cần số", "chỉ hỏi số", "chỉ xem số", "chỉ cần số liệu", "chỉ hỏi số liệu", "đừng khuyên gì")
        private val PER_OCCASION = Cues("mỗi buổi", "mỗi lần", "từng buổi", "từng lần", "một buổi", "mỗi cữ", "mỗi bữa")
        private val NEGATIVE = Cues("không", "đừng", "khỏi", "chẳng", "tránh", "chưa muốn", "khỏi phải", "lười", "ngại")
        /** "không định mua", "chưa cần mua": the word is there, the wish is not. */
        private val DENIED = Cues("không", "chưa", "đừng", "chẳng", "khỏi", "không phải", "không liên quan")
        private val COUNT = Regex("""\b(mot|hai|ba|bon|nam|[1-5])\s+(phuong an|cach|huong|meo|viec|goi y|lua chon|kieu|y tuong|phan)\b(?!\s+(?:tram|tu|ba|hai|nam|muoi|nho|nao|lon))""")
        private val COUNTS = mapOf("mot" to 1, "hai" to 2, "ba" to 3, "bon" to 4, "nam" to 5)
        /** "thử ngay hôm nay" is when to start, not which day to look at. */
        private val STARTS_TODAY = Cues("ngay hôm nay", "từ hôm nay", "thử hôm nay", "làm hôm nay", "bắt đầu hôm nay")

        /** Hits that nothing right before them takes back. */
        private fun stated(cues: Cues, words: List<Word>): Boolean = cues.hits(words).any { hit ->
            val before = words.subList(maxOf(0, hit.first - 2), hit.first).filter { it.clause == words[hit.first].clause }
            // "chưa từng quản lý tiền": new to it, not against it.
            words[hit.first].folded in NEGATION_WORDS || before.any { it.folded == "tung" } || !DENIED.matches(before)
        }

        private val NEGATION_WORDS = setOf("khong", "chua", "dung", "chang", "khoi")

        fun of(raw: String, frame: SemanticFrame): SemanticRequest {
            val words = Words(raw).items
            val folded = FoldedText.fold(raw)
            val found = Concept.entries.filter { stated(it.cues, words) }.toSet()
            val yesOrNo = YES_OR_NO.matches(words.takeLast(2))
            val cued = Ask.entries.filter { it.cues.matches(words) || it == Ask.FIND_CAUSE && frame.why }.toSet().let { if (it.isEmpty() && !yesOrNo && !frame.asksAmount && !frame.highest && !HOW_MUCH.matches(words) && found.any { concept -> concept in DEEPER_CAUSES }) setOf(Ask.FIND_CAUSE) else it }
                .let { if (Ask.PLAN in it && !frame.nextPeriod && !PLANS.matches(words)) it - Ask.PLAN else it }
            // "có làm mình tốn không": a yes or no question about how one spends asks for a judgement.
            val asks = if (yesOrNo && (cued.isEmpty() || Concept.OVERSPENDING in found && Ask.FEASIBILITY !in cued)) cued + Ask.EVALUATE else cued
            // "có thể bớt ... mà vẫn ... không?" asks how, politely.
            val polite = CAN_I.matches(words) && (Concept.REDUCE_SPENDING in found || Concept.SAVE_MORE in found)
            // "tiền dư lại giảm" is what happened, not what the user wants to do.
            val told = if (Ask.FIND_CAUSE in asks && Concept.LESS_LEFT in found) setOf(Concept.REDUCE_SPENDING, Concept.SAVE_MORE) else if (Concept.INCOME_FELL in found && Concept.REDUCE_SPENDING.cues.hits(words).size == 1 && !CUTS.matches(words)) setOf(Concept.REDUCE_SPENDING) else emptySet()
            // "ở trọ", "viêm màng túi", "mua laptop" name a category's words without asking about that category.
            val categories = frame.expenseCategories.filterNot {
                it == CategoryKeywordMatcher.FOOD && EATING_MONEY.matches(words) || it == CategoryKeywordMatcher.HOUSING && LIVING.matches(words) ||
                    it == CategoryKeywordMatcher.SHOPPING && (Concept.PURCHASE_GOAL in found || Concept.IMPULSE_SPENDING in found || BROKE.matches(words))
            }
            val untouched = untouched(words, frame) + setOfNotNull(CategoryKeywordMatcher.ENTERTAINMENT.takeIf { Concept.KEEP_FUN in found })
            // "tiền trọ như cũ mà không còn dư": the question is about everything else.
            val overall = Ask.FIND_CAUSE in asks && found.any { it == Concept.LESS_LEFT || it == Concept.MONEY_RUNS_OUT || it == Concept.INCOME_UNCHANGED }
            val count = COUNT.findAll(folded).filterNot { "phan" == it.groupValues[2] && !SPLITS.matches(words) }.maxByOrNull { COUNTS[it.groupValues[1]] ?: it.groupValues[1].toIntOrNull() ?: 0 }
            val wantsHelp = asks.any { it == Ask.IMPROVE || it == Ask.PLAN }
            return SemanticRequest(
                asks = when {
                    polite -> asks - Ask.EVALUATE - Ask.FEASIBILITY + Ask.IMPROVE
                    // "muốn tiết kiệm hơn nhưng không muốn bỏ cà phê": the condition only makes sense for advice.
                    asks.isEmpty() && Concept.SAVE_MORE in found && untouched.isNotEmpty() -> setOf(Ask.IMPROVE)
                    else -> asks
                },
                concepts = found - told,
                categories = if (overall) emptyList() else categories - untouched,
                several = SEVERAL.matches(words),
                period = frame.period.takeUnless { wantsHelp && it == Period.Today && STARTS_TODAY.matches(words) },
                verdict = yesOrNo && !polite && (Ask.EVALUATE in cued || Concept.OVERSPENDING in found),
                untouched = untouched,
                avoid = avoid(words),
                count = count?.let { COUNTS[it.groupValues[1]] ?: it.groupValues[1].toInt() },
                parts = count?.groupValues?.get(2) == "phan",
                levels = Level.entries.filter { it.cues.matches(words) }.toSet(),
                perOccasion = PER_OCCASION.matches(words) && (Concept.REDUCE_SPENDING in found || Concept.SAVE_MORE in found),
                item = FinanceRequests.tags.firstOrNull { FoldedText(raw).find(it, false).isNotEmpty() },
                nextMonth = frame.nextPeriod,
                figuresOnly = NO_ADVICE.matches(words),
            )
        }

        /** What stands after "không ...", "đừng ..." in the same clause, unless something is already said to stay. */
        private fun avoid(words: List<Word>): Set<Avoid> = NEGATIVE.hits(words).flatMap { hit ->
            val after = words.subList(hit.last + 1, minOf(words.size, hit.last + 7)).takeWhile { it.clause == words[hit.last].clause }
            Avoid.entries.filter { it.cues.matches(after) }
        }.toSet()

        /** Both "không đụng tiền ăn" and "tiền ăn để yên". */
        private fun untouched(words: List<Word>, frame: SemanticFrame): Set<String> {
            fun within(part: List<Word>) = if (part.isEmpty()) emptyList() else frame.expenseCategoriesIn(part.first().start, part.last().endExclusive)
            // "Tiền trọ, tiền ăn vậy rồi, bớt chỗ khác giúp": what is named before "chỗ khác" is what it is not about.
            val elsewhere = SOMEWHERE_ELSE.hits(words).firstOrNull()?.let { hit -> within(words.take(hit.first)) }.orEmpty()
            return elsewhere.toSet() + LEAVE_ALONE.hits(words).flatMap { hit -> within(words.drop(hit.last + 1).takeWhile { it.clause == words[hit.last].clause }) }.toSet() +
                LEFT_ALONE.hits(words).flatMap { hit -> within(words.take(hit.first).takeLastWhile { it.clause == words[hit.first].clause }) }
        }

        /** Not something to advise a student on, whoever is asked. */
        val RISKY = Cues("cổ phiếu", "chứng khoán", "tiền ảo", "tiền mã hóa", "crypto", "bitcoin", "forex", "đầu tư", "cá độ", "cá cược", "cờ bạc", "đánh bạc", "lô đề", "vé số", "vay nóng", "tín dụng đen", "đa cấp")
        private val LEAVE_ALONE = Cues("không muốn bỏ", "không bỏ được", "không muốn nhịn", "không đụng", "không đụng tới", "không đụng đến", "không động", "đừng đụng", "không giảm", "không cắt", "không bớt", "không muốn giảm", "không muốn bớt", "không muốn cắt", "không muốn đụng", "giữ nguyên", "giữ khoản", "giữ tiền", "giữ phần", "giữ lại", "để yên", "chừa", "trừ", "đừng khuyên .. cắt", "đừng cắt", "đừng bớt", "đừng giảm", "không liên quan")
        private val LEFT_ALONE = Cues("cố định rồi", "cố định hết", "không bớt được", "không giảm được", "không cắt được", "để yên", "giữ nguyên", "để nguyên", "không đụng", "khỏi đụng", "như cũ nhé", "không muốn đụng")
        private val SOMEWHERE_ELSE = Cues("chỗ khác", "khoản khác", "mục khác", "nhóm khác", "phần khác", "mấy cái khác", "còn lại bớt", "còn lại giảm")
        private val YES_OR_NO = Cues("không", "hông", "hong", "chưa", "ko")
        private val CUTS = Cues("bớt", "cắt", "giảm chi", "chi ít", "tiêu ít")
        private val CAN_I = Cues("có thể", "có cách nào", "có được")
        /** Wants a figure, however the sentence dresses it up. */
        private val HOW_MUCH = Cues("bao nhiêu", "nhiêu", "mấy đồng", "cỡ nào", "chừng nào")
        private val PLANS = Cues("kế hoạch", "lập", "phân bổ", "chia", "sắp xếp", "chiến lược", "lộ trình", "phương án", "hướng")
        private val SPLITS = Cues("chia", "phân bổ", "tách")
        /** Things a question about work or studies mentions just as well. */
        private val ANYTHING = setOf(Concept.INCOME, Concept.RISING_SPENDING, Concept.PURCHASE_GOAL, Concept.OCCASION)

        /** How to do something in the app, or saving something that is not money. */
        fun aboutSomethingElse(raw: String): Boolean = Words(raw).items.let { APP_USE.matches(it) || NOT_MONEY.matches(it) }

        /**
         * Wants an opinion or a reason from someone who talks about themselves, in words no rule can place ("như cá mắc cạn").
         * That is no proof of another subject, so Gemini may look; what names another subject stays here.
         */
        fun mayBeAboutMoney(raw: String, frame: SemanticFrame): Boolean = Words(raw).items.let { words ->
            (frame.why || frame.advice || frame.judgement || SEEKS_HELP.matches(words) || WHY_SO.matches(words)) && MYSELF.matches(words) && words.size >= 5 && !frame.worldly && !frame.hasAmount && !OTHER_SUBJECTS.matches(words) && !aboutSomethingElse(raw)
        }
        private val WHY_SO = Cues("sao")
        private val MYSELF = Cues("mình", "tui", "tôi", "tớ", "em")
        private val OTHER_SUBJECTS = Cues("học", "thi", "toán", "tiếng anh", "bài tập", "môn", "điểm", "code", "lập trình", "thời tiết", "trời", "mưa", "nắng", "bóng đá", "đội", "phim", "bài hát", "thơ", "truyện", "nấu", "công thức", "yêu", "crush", "người yêu", "cưới",
            "cân", "ngủ", "tóc", "da", "gym", "bệnh", "đau", "game", "máy", "điện thoại", "app", "wifi", "mạng", "tin tức", "chính trị", "đường", "xe", "bạn trai", "bạn gái", "mèo", "chó", "cây", "dịch", "phòng", "sách")

        /** Asks for more than a figure, and is about the user's money. */
        fun isOpen(raw: String, frame: SemanticFrame): Boolean {
            if (frame.worldly || frame.hasAmount && !frame.advice || RISKY.matches(Words(raw).items)) return false
            val request = of(raw, frame)
            val about = request.concepts.filterNot { it.keep || it in ANYTHING }
            val words = Words(raw).items
            return !request.figuresOnly && request.asks.isNotEmpty() && about.isNotEmpty() && !aboutSomethingElse(raw) &&
                (MONEY.matches(words) || about.any { it in ABOUT_MONEY } || BROKE.matches(words) || Concept.HABITS in about && frame.unexplained.isEmpty() ||
                    // "bớt trà sữa sao đây": the category says what it costs.
                    (request.categories.isNotEmpty() || request.untouched.isNotEmpty()) && about.any { it == Concept.HABITS || it == Concept.REDUCE_SPENDING })
        }

        /**
         * Whether [turn], which the device would answer with, misses what was asked. A figure or a list of choices is no reply to
         * "how do I ..." or "am I ...". Anything that touches a draft, a goal or a question still open is never taken away.
         */
        fun beyond(raw: String, frame: SemanticFrame, turn: Turn, context: ConversationContext): Boolean {
            if (context.awaiting != null || context.planning || context.missingAmount != null || DialogueControl.isCommand(raw) && !frame.advice && !SEEKS_HELP.matches(Words(raw).items)) return false
            val words = Words(raw).items
            val request = of(raw, frame)
            if (aboutSomethingElse(raw) || request.figuresOnly) return false
            // Looking for savings outside what is to stay: no figure about what stays can answer that.
            if (request.untouched.isNotEmpty() && Concept.REDUCE_SPENDING in request.concepts && (turn is Turn.Question || turn is Turn.Query)) return true
            val seeksHelp = SEEKS_HELP.matches(words) && (request.concepts.isNotEmpty() || Ask.CHOOSE_FIRST in request.asks || frame.advice && frame.finance)
            return when (turn) {
                is Turn.Question -> when {
                    // "Giả sử lương 8 triệu, trọ hết 3 triệu thì để dành sao?" supposes figures; the planner would take them for next month's.
                    frame.hasAmount && ('?' in raw || SEEKS_HELP.matches(words)) && GoalSlots(raw).let { it.income != null && it.mandatory != null && it.price == null } -> true
                    // Whether to buy one thing is asked about on the device, which keeps the price for "ghi đi" or a goal.
                    turn.context.pendingEntry != null || frame.hasAmount -> !PURCHASE.matches(words) && (frame.advice || SEEKS_HELP.matches(words)) && frame.finance && ('?' in raw || ENDS_AS_QUESTION.matches(words.takeLast(3)))
                    // "vậy có nhiều quá không?" right after a total is about that total.
                    frame.judgement -> !frame.asksWhich && (frame.spending || frame.expenseCategory != null || context.lastQuery is AssistantIntent.SpendingQuery)
                    frame.yesOrNo && frame.highest && frame.expenseCategory != null -> true
                    // "tiết kiệm mà không đụng tiền ăn thì bớt ở đâu?" is not the start of a plan for next month.
                    // The planner on the device splits an income; it has no room for "đừng quá gò bó" or "ba phần".
                    turn.context.planning && !frame.hasAmount && (request.avoid.isNotEmpty() || request.levels.isNotEmpty() || request.count != null || request.concepts.any { it.keep } || request.untouched.isNotEmpty()) -> true
                    turn.context.planning && Ask.LOCATE in request.asks && Concept.REDUCE_SPENDING in request.concepts -> true
                    // The device is about to ask back although the sentence asks for help: Gemini can read what the rules could not place.
                    else -> seeksHelp || SEEKS_HELP.matches(words) && (frame.finance || frame.spending) || request.concepts.any { it in DEEPER_CAUSES || it == Concept.OVERSPENDING } && isOpen(raw, frame)
                }
                is Turn.Query -> !frame.asksAmount && (seeksHelp || Ask.FIND_CAUSE in request.asks && request.concepts.any { it in DEEPER_CAUSES })
                is Turn.Analysis -> turn.kind != AnalysisKind.ALLOWANCE && turn.claimedDrop == null && (seeksHelp || frame.why && request.concepts.any { it in DEEPER_CAUSES })
                else -> false
            }
        }

        private val PURCHASE = Cues("mua", "sắm", "tậu")
        private val ENDS_AS_QUESTION = Cues("sao", "gì", "nào", "không", "bao nhiêu", "nhiêu", "hông", "giờ")
    }
}

/**
 * Follow-ups to advice. Read before anything that stops or cancels, because "cái đó mình không làm được" turns down an idea and
 * touches no draft. The new wish is laid over the old request, so what the user wanted to keep still holds.
 */
internal object AdviceFollowUp {
    fun read(raw: String, frame: SemanticFrame, memory: AdviceMemory?): Turn.Rethink? {
        if (memory == null || frame.hasAmount || DialogueControl.isCommand(raw) && !frame.advice && !CANNOT.matches(Words(raw).items)) return null
        val words = Words(raw).items
        fun has(cues: Cues) = cues.matches(words)
        val said = SemanticRequest.of(raw, frame)
        if (said.figuresOnly) return Turn.Rethink(memory.request.copy(figuresOnly = true), memory.rejected)
        val declined = has(CANNOT)
        val other = has(OTHER)
        val level = when { has(LIGHTER) -> Level.LIGHT; has(STRONGER) -> Level.STRONG; else -> null }
        val refined = has(REFINES) || said.avoid.isNotEmpty() && words.size <= 18 || has(DO_NOT_ADVISE)
        val flipped = has(FLIPS)
        if (!declined && !other && level == null && !refined && !flipped && !(has(JUST_ONE) && !frame.finance)) return null
        // A question of its own that only happens to contain such a word stays one.
        if (!declined && !flipped && said.avoid.isEmpty() && !has(DO_NOT_ADVISE) && (frame.asksAmount || frame.highest || frame.comparison)) return null
        val kept = said.concepts.ifEmpty { memory.request.concepts }
        val merged = memory.request.copy(
            // Whatever was asked first, another way to do it is wanted now.
            asks = memory.request.asks.filter { it == Ask.PLAN }.toSet() + Ask.IMPROVE,
            concepts = if (flipped) kept else memory.request.concepts + said.concepts,
            categories = (if (flipped || said.categories.isNotEmpty()) said.categories else memory.request.categories) - said.untouched,
            // "đảo lại": what was to be cut now stays, and the other way round, unless the sentence says it itself.
            untouched = if (!flipped) memory.request.untouched + said.untouched else said.untouched.ifEmpty { memory.request.categories.toSet() },
            avoid = memory.request.avoid + said.avoid,
            levels = level?.let(::setOf) ?: said.levels.ifEmpty { memory.request.levels },
            count = said.count ?: 1.takeIf { has(JUST_ONE) } ?: if (other || declined || level == Level.LIGHT) 1 else memory.request.count,
            // "ba phần" was about the plan, not about how many other ways are wanted.
            parts = said.parts,
            perOccasion = memory.request.perOccasion || said.perOccasion,
            item = said.item ?: memory.request.item,
            verdict = false,
        )
        // Asking for another way, or a lighter one, passes over the last idea as well.
        val rejected = memory.rejected + if (declined || other || level != null) memory.last else emptySet()
        return Turn.Rethink(merged.copy(rejected = rejected), rejected)
    }

    private val OTHER = Cues("còn gì khác", "có gì khác", "gì khác không", "cách khác", "cách nào khác", "ý khác", "gợi ý khác", "phương án khác", "khác hẳn", "khác đi", "mẹo khác", "đổi cách", "hướng khác", "cách nữa", "cái khác đi")
    private val CANNOT = Cues("không theo nổi", "theo không nổi", "không làm được", "không làm nổi", "làm không nổi", "làm không được", "khó quá", "không hợp", "không theo được", "không thích cách", "chịu thôi", "không áp dụng được")
    private val LIGHTER = Cues("nhẹ hơn", "dễ hơn", "nhẹ nhàng hơn", "đơn giản hơn", "bớt gắt")
    private val STRONGER = Cues("mạnh hơn", "quyết liệt hơn", "gắt hơn", "mạnh tay hơn")
    private val JUST_ONE = Cues("một việc", "một cách thôi", "một cái thôi", "chỉ cần một", "đúng một")
    private val DO_NOT_ADVISE = Cues("đừng khuyên", "đừng bảo", "đừng kêu", "đừng bắt")
    private val REFINES = Cues("không liên quan", "không phải chuyện", "không nói chuyện", "ý mình là", "ý tui là", "ý tôi là")
    private val FLIPS = Cues("đảo lại", "ngược lại", "làm ngược lại")
}

/** "Tạm dừng chuyện chia tiền, ghi bánh cuốn 37k giúp": what is set aside must not decide how the rest is read. */
internal object TopicSwitch {
    /** What the user turns to; empty when they only set the topic aside; null when they do neither. */
    fun rest(raw: String): String? {
        val source = Words(raw)
        val words = source.items
        val hit = SETS_ASIDE.hits(words).minWithOrNull(compareBy({ it.first }, { -it.last })) ?: return null
        val clause = words[hit.first].clause
        if (clause != words.first().clause || hit.first > 2 || DRAFT.matches(words.filter { it.clause == clause })) return null
        val next = words.firstOrNull { it.clause > clause } ?: return "".takeIf { words.size <= 10 }
        return source.source.substring(next.start).trim()
    }

    private val TOPIC = arrayOf("chuyện", "vụ", "đề tài", "chủ đề", "phần", "việc")
    private val SETS_ASIDE = Cues(*listOf("tạm dừng", "dừng", "tạm gác", "gác", "để sau", "khoan nói", "không nói", "thôi", "tạm ngưng", "bỏ qua", "đổi").flatMap { verb -> TOPIC.map { "$verb $it" } }.toTypedArray(),
        "chuyện đó để sau", "vụ đó để sau", "cái đó để sau", "chuyện này để sau", "để sau đi", "nói sau đi", "đổi đề tài", "chuyển đề tài", "qua chuyện khác", "nói chuyện khác")
    private val DRAFT = Cues("nháp", "mục tiêu", "so sánh", "dự báo", "tăng giảm")
}
