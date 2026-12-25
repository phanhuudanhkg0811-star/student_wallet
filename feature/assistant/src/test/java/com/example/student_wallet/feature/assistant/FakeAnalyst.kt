package com.example.student_wallet.feature.assistant

import com.example.student_wallet.feature.assistant.domain.CloudPayload
import com.example.student_wallet.feature.assistant.domain.SemanticFrame
import com.example.student_wallet.feature.assistant.domain.SemanticRequest
import org.json.JSONArray
import org.json.JSONObject

/**
 * Stands in for Gemini. It sees only the payload, like the real one, and picks from prepared sentences by what the payload is
 * about, what it asks to avoid and how many ways it wants. It shows that a payload carries enough to answer by and that a
 * well-formed reply is used properly, not that Gemini would write one.
 *
 * It cannot read Vietnamese. A sentence is turned into codes with the app's own [SemanticRequest] first, so whatever the app
 * misses in a sentence this misses too. Nothing here says how well Gemini reads one.
 */
internal object FakeAnalyst {
    private class Line(val signal: String, val how: String, val text: String)

    /** For any ledger, by the kind of advice. */
    private val general = listOf(
        Line("ANY", "PAUSE_BEFORE_BUYING", "Trước khi mua món không gấp, bạn thử để qua một đêm rồi quyết định. Nhiều khi sáng hôm sau không còn muốn nữa."),
        Line("ANY", "BUY_FROM_LIST", "Bạn thử viết sẵn danh sách món cần rồi mới mở app mua sắm, món nào nằm ngoài thì để kỳ sau."),
        Line("ANY", "SEPARATE_POT", "Bạn thử để riêng một khoản nhỏ cho những thứ mua vì thích, dùng hết thì thôi."),
        Line("ANY", "LIMIT_PER_TIME", "Bạn thử chốt trước mức chi cho mỗi lần đi, lúc gọi món cứ nhìn theo mức đó."),
        Line("ANY", "CHEAPER_CHOICE", "Bạn thử rủ cả nhóm chọn chỗ vừa túi hơn, gặp nhau vẫn vui như cũ."),
        Line("ANY", "SWAP_ACTIVITY", "Bạn thử xen kẽ vài lần đi dạo hoặc chơi thứ miễn phí, vẫn có không khí mà nhẹ ví."),
        Line("ANY", "SKIP_SOMETIMES", "Bạn thử gom vài việc vào một chuyến, hoặc đi xe buýt những hôm rảnh giờ, đi thưa ra một chút là nhẹ hẳn."),
        Line("ANY", "SPLIT_BY_PURPOSE", "Khi tiền về, bạn thử chia theo việc: phần phải trả, phần tiêu hằng ngày và phần để dành, mỗi phần nằm một chỗ."),
        Line("ANY", "SET_ASIDE_FIRST", "Bạn thử tách một phần để dành ngay khi tiền về, phần còn lại mới tính chuyện tiêu."),
        Line("ANY", "LOG_DAILY", "Bạn thử ghi lại ngay sau khi trả tiền, vài hôm là quen tay và dễ thấy chỗ hao."),
        Line("ANY", "WEEKLY_LIMIT", "Bạn thử đặt một mức cho mỗi tuần, tuần nào lỡ tay thì tuần sau bù lại."),
    )

    /** For what a ledger may show. */
    private val shown = listOf(
        Line("SPENT_OVER_INCOME", "PAUSE_BEFORE_BUYING", "Trước mắt bạn thử hoãn những món chưa gấp sang kỳ sau rồi quyết định, phần còn lại sẽ dễ thở hơn."),
        Line("INCOME_DOWN", "EASE_THE_GOAL", "Khi tiền vào ít đi thì mục tiêu tiết kiệm cũng nên nhẹ lại một chút, đừng ép mình quá."),
        Line("FLEXIBLE_GROUP_UP", "WEEKLY_LIMIT", "Tiền {group} tăng {change} so với cùng kỳ đó. Bạn thử đặt một mức cho mỗi tuần, vẫn có khoản để thoải mái mà không bị cuốn đi."),
        Line("ESSENTIAL_GROUP_UP", "EASE_THE_GOAL", "Khoản này khó thay đổi ngay, nên bạn thử nới thời hạn mục tiêu ra thay vì ép các khoản khác."),
        Line("MANY_SMALL_EXPENSES", "SEPARATE_POT", "Bạn thử gom các khoản lặt vặt vào một khoản riêng mỗi tuần, hết thì thôi. Cách này dễ duy trì hơn việc kiêng hẳn."),
        Line("FLEXIBLE_GROUP_LEADS", "CHEAPER_CHOICE", "Phần này nhiều nhất nên chỉ cần đổi vài lần sang lựa chọn rẻ hơn là thấy khác ngay."),
        Line("INCOME_MOSTLY_SPENT", "SET_ASIDE_FIRST", "Lần tới có tiền vào, bạn thử chuyển phần để dành ra trước rồi mới tiêu phần còn lại."),
        Line("MONEY_LEFT", "SET_ASIDE_FIRST", "Bạn đang còn dư {left}, thử tách luôn một phần nhỏ sang tiết kiệm trước khi tiêu tiếp nhé."),
    )

    private val byTopic = mapOf(
        "IMPULSE_SPENDING" to listOf("PAUSE_BEFORE_BUYING", "BUY_FROM_LIST", "SEPARATE_POT"),
        "KEEP_SOCIAL" to listOf("LIMIT_PER_TIME", "CHEAPER_CHOICE", "SWAP_ACTIVITY"),
        "BUDGETING" to listOf("SPLIT_BY_PURPOSE", "SET_ASIDE_FIRST", "WEEKLY_LIMIT"),
        "SMALL_EXPENSES" to listOf("SEPARATE_POT", "PAUSE_BEFORE_BUYING", "LOG_DAILY"),
        "AVOID_BORROWING" to listOf("SET_ASIDE_FIRST", "WEEKLY_LIMIT", "SEPARATE_POT"),
    )

    private val byCategory = mapOf(
        "ENTERTAINMENT" to listOf("SWAP_ACTIVITY", "CHEAPER_CHOICE", "LIMIT_PER_TIME"),
        "TRANSPORT" to listOf("SKIP_SOMETIMES", "WEEKLY_LIMIT"),
        "SHOPPING" to listOf("PAUSE_BEFORE_BUYING", "BUY_FROM_LIST"),
        "FOOD" to listOf("CHEAPER_CHOICE", "WEEKLY_LIMIT", "SWAP_ACTIVITY"),
    )

    /** The payload in codes, whichever way it was written. */
    private fun coded(sent: JSONObject): JSONObject {
        if (!sent.has("request")) return sent
        val text = Regex("""\[[A-Z_]+]""").replace(sent.getString("request"), " ")
        val read = SemanticRequest.of(text, SemanticFrame(text, CloudWorld.STANDARD))
        val before = sent.optJSONObject("before") ?: JSONObject()
        fun old(key: String) = before.optJSONArray(key)?.let { array -> (0 until array.length()).map(array::getString) }.orEmpty()
        fun new(key: String, own: List<String>, merge: Boolean = false) = JSONArray(if (merge) (own + old(key)).distinct() else own.ifEmpty { old(key) })
        val names = CloudPayload.CATEGORY_CODES
        return JSONObject().put("ask", JSONArray(read.asks.map { it.name })).put("about", new("about", read.concepts.filterNot { it.keep }.map { it.name })).put("keep", new("keep", read.concepts.filter { it.keep }.map { it.name }, true))
            .put("protect", new("protect", read.untouched.mapNotNull(names::get), true)).put("categories", new("categories", read.categories.mapNotNull(names::get)))
            .put("avoid", JSONArray(new("avoid", read.avoid.map { it.name }, true).let { a -> (0 until a.length()).map(a::getString) } + (sent.optJSONArray("tried")?.let { a -> (0 until a.length()).map(a::getString) }.orEmpty())))
            .apply { if (read.perOccasion) put("per", "OCCASION") }
    }

    fun reply(payload: String): String {
        val asked = coded(JSONObject(payload))
        fun codes(key: String) = asked.optJSONArray(key)?.let { array -> (0 until array.length()).map(array::getString) }.orEmpty()
        val asks = codes("ask")
        val avoid = codes("avoid").toSet()
        val (ops, signals, next) = when {
            "PLAN" in asks -> Triple(listOf("CASH_FLOW", "CATEGORY_ANALYSIS"), listOf("MONEY_LEFT", "INCOME_MOSTLY_SPENT"), "PLAN_BUDGET")
            "EVALUATE" in asks -> Triple(listOf("CASH_FLOW", "BUDGET_ANALYSIS", "PERIOD_COMPARISON", "CATEGORY_ANALYSIS"), listOf("SPENT_OVER_INCOME", "FLEXIBLE_GROUP_UP"), "SIMULATE_CUT")
            "FIND_CAUSE" in asks || "LOCATE" in asks -> Triple(listOf("PERIOD_COMPARISON", "CATEGORY_ANALYSIS", "SPENDING_PATTERN"), listOf("FLEXIBLE_GROUP_UP", "MANY_SMALL_EXPENSES"), "VIEW_GROUP")
            else -> Triple(listOf("CATEGORY_ANALYSIS", "PERIOD_COMPARISON", "SCENARIO"), listOf("FLEXIBLE_GROUP_UP", "FLEXIBLE_GROUP_LEADS"), "SIMULATE_CUT")
        }
        val topical = (codes("about") + codes("keep")).firstNotNullOfOrNull(byTopic::get)
        val fitting = general.filter { it.how !in avoid && (topical == null || it.how in topical) }.sortedBy { line -> topical?.indexOf(line.how) ?: 0 }
        val protect = codes("protect")
        val suited = (codes("categories").ifEmpty { if (protect.isEmpty()) emptyList() else byCategory.keys.filter { it !in protect } }).firstNotNullOfOrNull(byCategory::get)
        fun rank(line: Line) = (if (asked.has("per") && line.how == "LIMIT_PER_TIME") -1 else suited?.indexOf(line.how)?.takeIf { it >= 0 }) ?: 9
        val lines = if (topical != null || avoid.isNotEmpty()) fitting.sortedBy(::rank).take(3) else if (protect.isNotEmpty() || asked.has("per")) shown.filter { it.signal == "FLEXIBLE_GROUP_LEADS" && it.how !in avoid } + fitting.sortedBy(::rank).take(2) else shown.filter { it.signal in signals && it.how !in avoid }.take(2) + fitting.sortedBy(::rank).take(1)
        return plan(ops, lines, next)
    }

    private fun plan(ops: List<String>, lines: List<Line>, next: String): String = JSONObject(plan(ops, lines.map { it.signal to it.text }, next)).also { reply ->
        val advice = reply.getJSONArray("advice")
        lines.forEachIndexed { i, line -> advice.getJSONObject(i).put("how", line.how) }
    }.toString()

    fun plan(ops: List<String>, advice: List<Pair<String, String>> = emptyList(), next: String? = null, period: String? = null): String = JSONObject().put("intent", "ADVISE").put("ops", JSONArray(ops))
        .put("advice", JSONArray(advice.map { (condition, text) -> JSONObject().put("when", condition).put("text", text) }))
        .apply { next?.let { put("next", it) }; period?.let { put("period", it) } }.toString()
}
