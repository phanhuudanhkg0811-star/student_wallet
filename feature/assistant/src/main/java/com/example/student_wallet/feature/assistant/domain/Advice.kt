package com.example.student_wallet.feature.assistant.domain

import com.example.student_wallet.feature.assistant.data.rules.Cues

/** What Gemini may ask the device to calculate. Every one only reads the ledger; there is none that writes. */
internal enum class AdviceTool { CASH_FLOW, CATEGORY_ANALYSIS, PERIOD_COMPARISON, SPENDING_PATTERN, BUDGET_ANALYSIS, SCENARIO, SAVING_GOAL }

/**
 * Something the ledger can show to be true, most pressing first. Gemini writes a piece of advice for a signal without knowing
 * whether it holds; the device checks and uses only the pieces that fit. How each one is decided is in [AdviceEvidence].
 *
 * [claims] are the statements about the user that are true whenever the signal holds, so advice may repeat them.
 * [figures] are the placeholders that have a value then.
 */
internal enum class Signal(val tool: AdviceTool?, val claims: Set<String> = emptySet(), val figures: Set<String> = emptySet()) {
    OVER_BUDGET(AdviceTool.BUDGET_ANALYSIS, setOf("vượt", "chi", "tiêu", "hết"), setOf("amount", "change")),
    SPENT_OVER_INCOME(AdviceTool.CASH_FLOW, setOf("vượt", "chi", "tiêu", "thiếu", "hết", "âm"), setOf("amount", "change")),
    INCOME_DOWN(AdviceTool.PERIOD_COMPARISON, setOf("giảm"), setOf("change")),
    BUDGET_RUNNING_FAST(AdviceTool.BUDGET_ANALYSIS, setOf("chi", "tiêu", "xài"), setOf("amount", "left")),
    FLEXIBLE_GROUP_UP(AdviceTool.PERIOD_COMPARISON, setOf("tăng", "tốn", "chi", "tiêu"), setOf("group", "amount", "change")),
    ESSENTIAL_GROUP_UP(AdviceTool.PERIOD_COMPARISON, setOf("tăng", "tốn"), setOf("group", "amount", "change")),
    MANY_SMALL_EXPENSES(AdviceTool.SPENDING_PATTERN, setOf("chi", "tiêu", "tốn"), setOf("amount")),
    UNUSUAL_EXPENSE(AdviceTool.SPENDING_PATTERN, setOf("chi", "tốn"), setOf("group", "amount")),
    FLEXIBLE_GROUP_LEADS(AdviceTool.CATEGORY_ANALYSIS, setOf("chi", "tiêu", "tốn"), setOf("group", "amount")),
    ESSENTIAL_GROUP_LEADS(AdviceTool.CATEGORY_ANALYSIS, setOf("chi", "tốn"), setOf("group", "amount")),
    GOAL_TIGHT(AdviceTool.SAVING_GOAL, setOf("thiếu"), setOf("amount", "left")),
    INCOME_MOSTLY_SPENT(AdviceTool.CASH_FLOW, setOf("chi", "tiêu", "hết"), setOf("amount", "left")),
    GOAL_FITS(AdviceTool.SAVING_GOAL, setOf("dư"), setOf("amount", "left")),
    MONEY_LEFT(AdviceTool.CASH_FLOW, setOf("dư", "còn"), setOf("amount", "left")),
    SPENDING_DOWN(AdviceTool.PERIOD_COMPARISON, setOf("giảm"), setOf("change")),

    /** Holds for everyone, so its advice may not say anything about this user. */
    ANY(null),
    ;

    companion object {
        /** The ones Gemini is told about. For the others the device's own sentence says it all, so describing them is not worth the tokens. */
        val OFFERED = entries - setOf(GOAL_FITS, SPENDING_DOWN, UNUSUAL_EXPENSE, ESSENTIAL_GROUP_LEADS, BUDGET_RUNNING_FAST)
    }
}

internal enum class NextMove { SIMULATE_CUT, VIEW_GROUP, COMPARE, PLAN_BUDGET, FORECAST }

/** The kind of thing a piece of advice suggests, so that "cách khác" and "cái đó mình không làm được" can refer to it. */
internal enum class Strategy(val cues: Cues) {
    PAUSE_BEFORE_BUYING(Cues("qua một đêm", "để đó", "chờ một", "đợi một", "khoan mua", "rồi quyết định", "trước khi mua", "trước khi bấm")),
    BUY_FROM_LIST(Cues("danh sách", "viết sẵn", "ghi sẵn")),
    LIMIT_PER_TIME(Cues("mỗi lần", "mỗi buổi", "từng buổi", "từng lần")),
    CHEAPER_CHOICE(Cues("rẻ hơn", "vừa túi", "bình dân", "giá mềm", "ưu đãi", "món nhỏ")),
    SWAP_ACTIVITY(Cues("xen kẽ", "miễn phí", "không tốn", "đi dạo", "đổi sang")),
    COOK_AT_HOME(Cues("tự nấu", "nấu ăn", "ở nhà", "mang theo")),
    SKIP_SOMETIMES(Cues("bớt số lần", "thưa ra", "cách ngày", "bỏ bớt", "giảm số")),
    WEEKLY_LIMIT(Cues("mỗi tuần", "theo tuần", "từng tuần")),
    SEPARATE_POT(Cues("khoản riêng", "để riêng", "ví riêng", "phong bì")),
    SET_ASIDE_FIRST(Cues("để dành ra trước", "tách luôn", "để dành trước", "tách một phần")),
    SPLIT_BY_PURPOSE(Cues("chia theo", "theo việc", "chia thành", "từng mục đích")),
    LOG_DAILY(Cues("ghi lại", "ghi chép", "ghi sổ", "ghi ngay")),
    EASE_THE_GOAL(Cues("nới thời hạn", "nhẹ lại", "kéo dài thời hạn")),
    ;

    companion object {
        /** From the wording, for advice that does not name its strategy. */
        fun of(text: String): Strategy? = com.example.student_wallet.feature.assistant.data.rules.Words(text).items.let { words -> entries.firstOrNull { it.cues.matches(words) } }
    }
}

internal data class Tip(val signal: Signal, val text: String, val strategy: Strategy? = Strategy.of(text))

/** What stays in mind after advice was given: enough to find another way, never the chat itself. */
internal data class AdviceMemory(val request: SemanticRequest, val plan: AdvicePlan? = null, val last: Set<Strategy> = emptySet(), val rejected: Set<Strategy> = emptySet(),
    /** The figures the user gave. A follow-up is still about them and not about the ledger. */ val stated: com.example.student_wallet.feature.assistant.domain.answer.Stated? = null)

/** How to look into an open question. From Gemini, or from [local] with the app's own [LocalTips] when Gemini is not used. */
internal data class AdvicePlan(
    val tools: List<AdviceTool>, val period: Period? = null, val tips: List<Tip> = emptyList(), val next: NextMove? = null,
    /** One line that answers the user directly, in Gemini's words, or the question it wants to ask first when it [asks]. */
    val say: String? = null,
    val asks: Boolean = false,
    /** What the question was about as Gemini read it, so that "cách khác đi" can be understood later. */
    val topic: Concept? = null,
    /** The category Gemini read out of wording the device does not know ("mấy buổi quẩy"). */
    val category: String? = null,
    /** Written by the app itself, see [LocalTips]. */
    val local: Boolean = false,
) : AssistantIntent {
    companion object {
        const val MAX_TOOLS = 4
        const val MAX_TIPS = 3

        fun local(question: SemanticRequest): AdvicePlan = AdvicePlan(local = true, tips = LocalTips.of(question), tools = when {
            Ask.EVALUATE in question.asks || Ask.PLAN in question.asks -> listOf(AdviceTool.CASH_FLOW, AdviceTool.BUDGET_ANALYSIS, AdviceTool.CATEGORY_ANALYSIS, AdviceTool.PERIOD_COMPARISON)
            else -> listOf(AdviceTool.PERIOD_COMPARISON, AdviceTool.CATEGORY_ANALYSIS, AdviceTool.SPENDING_PATTERN, AdviceTool.CASH_FLOW)
        })
    }
}
