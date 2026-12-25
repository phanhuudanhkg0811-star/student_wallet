package com.example.student_wallet.feature.assistant.domain

import com.example.student_wallet.feature.assistant.data.rules.CategoryKeywordMatcher
import com.example.student_wallet.feature.assistant.data.rules.Cues
import com.example.student_wallet.feature.assistant.data.rules.Words

/** Why a piece of advice was passed over. Kept with the reply for tests and reports. */
internal enum class Unfit { CONDITION_NOT_TRUE, NO_VALUE, ALREADY_SAID, AGAINST_A_WISH, ABOUT_WHAT_STAYS, NAMES_ANOTHER_CATEGORY, OFF_TOPIC, LESS_FITTING }

/**
 * Whether a piece of advice answers this request, and how well. That a signal is true is not enough: "đặt mức mỗi tuần" is
 * true for anyone whose food spending rose and still no answer to someone who asked how to stop at the checkout.
 */
internal object AdviceFit {
    /** Topics that only some kinds of advice speak to. A request without any of them is open to every kind. */
    private val TOPICS = mapOf(
        Concept.IMPULSE_SPENDING to setOf(Strategy.PAUSE_BEFORE_BUYING, Strategy.BUY_FROM_LIST, Strategy.SEPARATE_POT, Strategy.LIMIT_PER_TIME),
        Concept.KEEP_SOCIAL to setOf(Strategy.LIMIT_PER_TIME, Strategy.CHEAPER_CHOICE, Strategy.SWAP_ACTIVITY, Strategy.SEPARATE_POT),
        Concept.SMALL_EXPENSES to setOf(Strategy.SEPARATE_POT, Strategy.WEEKLY_LIMIT, Strategy.LOG_DAILY, Strategy.PAUSE_BEFORE_BUYING),
        Concept.BUDGETING to setOf(Strategy.SPLIT_BY_PURPOSE, Strategy.SET_ASIDE_FIRST, Strategy.SEPARATE_POT, Strategy.WEEKLY_LIMIT, Strategy.LOG_DAILY),
        Concept.AVOID_BORROWING to setOf(Strategy.SET_ASIDE_FIRST, Strategy.WEEKLY_LIMIT, Strategy.SEPARATE_POT, Strategy.EASE_THE_GOAL, Strategy.PAUSE_BEFORE_BUYING),
    )
    /** Putting money aside does not make anything cost less. */
    private val NOT_A_CUT = setOf(Strategy.SET_ASIDE_FIRST, Strategy.EASE_THE_GOAL, Strategy.LOG_DAILY, Strategy.SPLIT_BY_PURPOSE)
    private val GENTLE = setOf(Strategy.CHEAPER_CHOICE, Strategy.SWAP_ACTIVITY, Strategy.PAUSE_BEFORE_BUYING, Strategy.SEPARATE_POT)
    private val FIRM = setOf(Strategy.WEEKLY_LIMIT, Strategy.SKIP_SOMETIMES, Strategy.BUY_FROM_LIST)
    /** What usually helps with one kind of spending. Holding back at the checkout does little for a cinema ticket. */
    private val SUITS = with(CategoryKeywordMatcher) {
        mapOf(
            SHOPPING to setOf(Strategy.PAUSE_BEFORE_BUYING, Strategy.BUY_FROM_LIST, Strategy.SEPARATE_POT, Strategy.CHEAPER_CHOICE),
            FOOD to setOf(Strategy.COOK_AT_HOME, Strategy.CHEAPER_CHOICE, Strategy.WEEKLY_LIMIT, Strategy.LIMIT_PER_TIME, Strategy.SWAP_ACTIVITY, Strategy.SEPARATE_POT),
            ENTERTAINMENT to setOf(Strategy.SWAP_ACTIVITY, Strategy.CHEAPER_CHOICE, Strategy.LIMIT_PER_TIME, Strategy.SEPARATE_POT, Strategy.WEEKLY_LIMIT, Strategy.SKIP_SOMETIMES),
            TRANSPORT to setOf(Strategy.CHEAPER_CHOICE, Strategy.WEEKLY_LIMIT, Strategy.SKIP_SOMETIMES),
            HOUSING to setOf(Strategy.CHEAPER_CHOICE),
            STUDY to setOf(Strategy.CHEAPER_CHOICE, Strategy.BUY_FROM_LIST),
        )
    }
    private val NEGATION = Cues("thay vì", "ngoài", "không", "đừng", "chẳng", "khỏi", "không cần", "không phải")

    /** The topics of [request] that narrow down what may be suggested; empty when any advice will do. */
    fun topics(request: SemanticRequest): Set<Concept> = request.concepts.filter { it in TOPICS }.toSet()

    /** The [tips] that fit, best first, and why each of the others does not. [target] is the group the reply is about, [recent] the kinds given earlier in this chat, which come last. [filled] is null when a figure is missing. */
    fun rank(tips: List<Tip>, request: SemanticRequest, signals: Map<Signal, Figures>, said: Set<String>, target: String?, recent: Set<Strategy> = emptySet(), filled: (Tip) -> String?): Pair<List<Tip>, List<Pair<Tip, Unfit>>> {
        val reasons = mutableListOf<Pair<Tip, Unfit>>()
        val scored = tips.mapNotNull { tip ->
            val problem = problem(tip, request, signals[tip.signal], target, filled(tip), said)
            if (problem != null) { reasons += tip to problem; null } else tip to score(tip, request, signals[tip.signal], target) - if (tip.strategy in recent) 2 else 0
        }
        // Between equals the more pressing signal goes first, as the ledger sees it.
        return scored.sortedWith(compareByDescending<Pair<Tip, Int>> { it.second }.thenBy { it.first.signal }).map { it.first } to reasons
    }

    /** "Một nhẹ một mạnh": the light one first, by its own words when it says so, else by its kind. */
    fun lightFirst(tips: List<Tip>, request: SemanticRequest): List<Tip> {
        if (request.levels.size < 2 || tips.size < 2) return tips
        fun weight(tip: Tip): Int = Words(tip.text).items.let { words ->
            when { Level.STRONG.cues.matches(words) -> 2; Level.LIGHT.cues.matches(words) -> 0; tip.strategy in FIRM -> 2; tip.strategy in GENTLE -> 0; else -> 1 }
        }
        return tips.sortedBy(::weight)
    }

    fun weightLabel(tip: Tip) = if (tip.strategy in FIRM) "Mạnh: " else "Nhẹ: "

    /** One of each, when both were asked for and there is a choice. */
    fun oneOfEach(tips: List<Tip>, request: SemanticRequest): List<Tip> {
        if (request.levels.size < 2) return tips
        val light = tips.firstOrNull { it.strategy in GENTLE } ?: return tips
        val strong = tips.firstOrNull { it.strategy in FIRM } ?: return tips
        return listOf(light, strong) + (tips - light - strong)
    }

    private fun problem(tip: Tip, request: SemanticRequest, figures: Figures?, target: String?, filled: String?, said: Set<String>): Unfit? = when {
        tip.signal != Signal.ANY && figures == null -> Unfit.CONDITION_NOT_TRUE
        filled == null -> Unfit.NO_VALUE
        filled in said -> Unfit.ALREADY_SAID
        tip.strategy in request.excluded || asksFor(tip.text, request) -> Unfit.AGAINST_A_WISH
        figures?.group != null && figures.group in request.untouched -> Unfit.ABOUT_WHAT_STAYS
        // With no category in the question, Gemini may bring one up, as long as it is not one to be left alone.
        !AdviceText.fits(tip.text, figures?.group, if (tip.signal == Signal.ANY && request.categories.isEmpty()) CategoryKeywordMatcher.STANDARD - request.spared else request.categories) -> Unfit.NAMES_ANOTHER_CATEGORY
        // Advice for anyone was written with the whole question in view, which the topics here only sum up; see [score].
        tip.signal != Signal.ANY && (!speaksTo(tip, request, figures) || meantForAnother(tip, figures?.group ?: target)) -> Unfit.OFF_TOPIC
        else -> null
    }

    /** The wording itself suggests what the user ruled out. "không cần bỏ hẳn" does not. */
    private fun asksFor(text: String, request: SemanticRequest): Boolean {
        val words = Words(text).items
        val ruledOut = request.avoid + if (Concept.KEEP_SOCIAL in request.concepts) setOf(Avoid.FEWER_MEETINGS, Avoid.STAY_HOME) else emptySet()
        return ruledOut.any { avoid -> avoid.cues.hits(words).any { hit -> !NEGATION.matches(words.subList(maxOf(0, hit.first - 3), hit.first)) } }
    }

    /** "Để qua một đêm rồi mua" for someone who wants to spend less on films: true for shopping, no help here. */
    private fun meantForAnother(tip: Tip, target: String?): Boolean = SUITS[target]?.let { tip.strategy !in it && SUITS.values.any { others -> tip.strategy in others } } == true

    private fun speaksTo(tip: Tip, request: SemanticRequest, figures: Figures?): Boolean {
        val topics = topics(request)
        if (topics.isNotEmpty()) {
            if (topics.none { tip.strategy in TOPICS.getValue(it) }) return false
            // "săn mã rồi mua thêm đồ": what food costs is beside the point.
            if (Concept.IMPULSE_SPENDING in topics && figures?.group != null && figures.group != CategoryKeywordMatcher.SHOPPING && figures.group !in request.categories) return false
        }
        if (request.perOccasion && tip.strategy == Strategy.WEEKLY_LIMIT) return false
        return !(Concept.REDUCE_SPENDING in request.concepts && Concept.SAVE_MORE !in request.concepts && topics.isEmpty() && tip.strategy in NOT_A_CUT)
    }

    private fun score(tip: Tip, request: SemanticRequest, figures: Figures?, target: String?): Int {
        var score = if (tip.signal == Signal.ANY) 1 else 2
        // The device splits the money itself, so of two pieces the one that adds something goes first.
        if (Concept.BUDGETING in request.concepts && request.parts && tip.strategy == Strategy.SPLIT_BY_PURPOSE) score -= 2
        if (tip.signal == Signal.ANY && (!speaksTo(tip, request, figures) || meantForAnother(tip, target))) score -= 3
        // "mua gì đó ở ăn uống": a sentence written without a blank reads better.
        if (tip.signal == Signal.ANY && "{group}" in tip.text) score -= 4
        if (figures?.group != null && figures.group in request.categories) score += 3
        if (topics(request).any { tip.strategy in TOPICS.getValue(it) }) score += 2
        // The lists above start with what answers the topic best, and the topics with the most telling one.
        TOPICS.entries.firstOrNull { it.key in request.concepts }?.let { (_, kinds) -> if (tip.strategy in kinds.take(2)) score += 1 }
        SUITS[figures?.group ?: target]?.let { if (tip.strategy in it) score += 2 }
        if (request.perOccasion && tip.strategy == Strategy.LIMIT_PER_TIME) score += 2
        if (Level.LIGHT in request.levels && tip.strategy in GENTLE || Level.STRONG in request.levels && tip.strategy in FIRM) score += 2
        return score
    }
}
