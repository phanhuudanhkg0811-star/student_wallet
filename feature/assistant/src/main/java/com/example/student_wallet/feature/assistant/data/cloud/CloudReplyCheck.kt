package com.example.student_wallet.feature.assistant.data.cloud

import com.example.student_wallet.feature.assistant.domain.AdvicePlan
import com.example.student_wallet.feature.assistant.domain.AdviceText
import com.example.student_wallet.feature.assistant.domain.AdviceTool
import com.example.student_wallet.feature.assistant.domain.NextMove
import com.example.student_wallet.feature.assistant.domain.Period
import com.example.student_wallet.feature.assistant.domain.Signal
import com.example.student_wallet.feature.assistant.domain.Strategy
import com.example.student_wallet.feature.assistant.domain.TOPICS
import com.example.student_wallet.feature.assistant.domain.Tip
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * The first look at a reply, before any of it is given a meaning. A model may only pick from these lists, and only to say
 * what the device should calculate: there is no name here for writing, editing or deleting a transaction, for a query, or
 * for a setting. A single unknown name or value rejects the whole reply. Nothing is asked again.
 */
internal object CloudReplyCheck {
    const val MAX_OPERATIONS = 4
    private const val MAX_CHARS = 2_000
    const val ADVISE = "ADVISE"
    const val ASK = "ASK"
    private val ADVICE_KEYS = setOf("intent", "ops", "period", "advice", "next", "say", "topic", "category")
    /** The codes Gemini names categories by; their Vietnamese names would cost more tokens. */
    val CATEGORIES = com.example.student_wallet.feature.assistant.domain.CloudPayload.CATEGORY_CODES.entries.associate { (name, code) -> code to name }
    val ADVICE_PERIODS = mapOf("TODAY" to Period.Today, "YESTERDAY" to Period.Yesterday, "THIS_WEEK" to Period.ThisWeek, "LAST_WEEK" to Period.LastWeek, "THIS_MONTH" to Period.ThisMonth, "LAST_MONTH" to Period.LastMonth)

    /** Understood when they come back. [OFFERED] is what Gemini is told about; the device reads the others off the sentence itself. */
    val INTENTS = listOf(
        "TASKS", "SPENDING_QUERY", "TOP_CATEGORIES", "TOP_TRANSACTIONS", "COUNT_TRANSACTIONS", "TOP_CHANGE", "FORECAST_TOP", "COMPARE_PERIODS",
        "RECENT_TRANSACTIONS", "CASH_FLOW", "INSIGHTS", "FORECAST", "UNUSUAL", "PLAN_BUDGET", "HELP", "UNKNOWN",
    )
    val OFFERED = listOf(ADVISE, ASK, "UNKNOWN")
    val OPERATIONS = listOf("SPENDING_QUERY", "COMPARE_PERIODS", "SIMULATE_REDUCTION", "RECURRING")
    val PERIODS = listOf("TODAY", "YESTERDAY", "THIS_WEEK", "LAST_WEEK", "THIS_MONTH", "LAST_MONTH")
    val TYPES = listOf("EXPENSE", "INCOME")

    fun accepts(json: String, categories: List<String>, said: String = ""): Boolean {
        val reply = read(json) ?: return false
        if (reply.opt("intent") == ADVISE || reply.opt("intent") == ASK) return advice(reply, said) != null
        // Every field has to be filled in, also when there is nothing to say; here the rest means nothing.
        if (reply.opt("intent") == "UNKNOWN") return reply.keys().asSequence().all { it in ADVICE_KEYS + "type" + "previous_period" }
        val allowed = mapOf("intent" to INTENTS, "period" to PERIODS, "previous_period" to PERIODS, "type" to TYPES, "category" to categories + CATEGORIES.keys)
        return reply.has("intent") && reply.keys().asSequence().all { key ->
            // A line next to a figure is not needed: the device says what it found.
            if (key == "say" || key == "topic") reply.opt(key) is String else if (key == "actions") operations(reply.opt(key)) else reply.opt(key) in allowed[key].orEmpty()
        }
    }

    /** The category by the name the app uses, and nothing the figure itself does not need. */
    fun named(json: String): String = read(json)?.let { reply ->
        reply.remove("say"); reply.remove("topic")
        CATEGORIES[reply.opt("category")]?.let { reply.put("category", it) }
        reply.toString()
    } ?: json

    fun read(json: String): JSONObject? = if (json.length > MAX_CHARS) null else try {
        JSONObject(json)
    } catch (_: JSONException) {
        null
    }

    /**
     * An [AdvicePlan], or null when any name in it is unknown or there is too much of it. Advice whose wording is not fit to be
     * shown is dropped on its own, because the calculations next to it are still good.
     */
    fun advice(reply: JSONObject, said: String = ""): AdvicePlan? {
        if (reply.keys().asSequence().any { it !in ADVICE_KEYS }) return null
        val category = if (!reply.has("category")) null else CATEGORIES[reply.opt("category")] ?: return null
        val asks = reply.opt("intent") == ASK
        val line = if (!reply.has("say")) null else reply.opt("say") as? String ?: return null
        // Only used later on, so a topic that is not on the list is no reason to throw good advice away.
        val topic = TOPICS.firstOrNull { it.name == reply.opt("topic") }
        // A question that may not be shown leaves nothing to say.
        if (asks) return line?.takeIf { AdviceText.acceptsLine(it, question = true, said) }?.let { AdvicePlan(emptyList(), say = it.trim(), asks = true, topic = topic) }
        val say = line?.trim()?.takeIf { AdviceText.acceptsLine(it, question = false, said) }
        val tools = (if (reply.has("ops")) strings(reply.opt("ops")) else emptyList())?.map { name -> AdviceTool.entries.firstOrNull { it.name == name } ?: return null } ?: return null
        if (tools.size !in 0..AdvicePlan.MAX_TOOLS || tools.distinct().size != tools.size) return null
        val period = if (!reply.has("period")) null else ADVICE_PERIODS[reply.opt("period")] ?: return null
        val next = if (!reply.has("next")) null else NextMove.entries.firstOrNull { it.name == reply.opt("next") } ?: return null
        val written = if (!reply.has("advice")) JSONArray() else reply.optJSONArray("advice") ?: return null
        if (written.length() > AdvicePlan.MAX_TIPS) return null
        val tips = (0 until written.length()).map { at ->
            val item = written.optJSONObject(at) ?: return null
            if (item.keys().asSequence().toSet() - "how" != setOf("when", "text")) return null
            val text = item.opt("text") as? String ?: return null
            val how = if (!item.has("how")) Strategy.of(text) else Strategy.entries.firstOrNull { it.name == item.opt("how") } ?: return null
            Tip(Signal.entries.firstOrNull { it.name == item.opt("when") } ?: return null, text, how)
        }
        // Advice needs its condition checked, which may take a calculation the reply forgot to ask for.
        val all = tips.filter { AdviceText.accepts(it, said) }.fold(tools) { sum, tip -> if (tip.signal.tool == null || tip.signal.tool in sum || sum.size == AdvicePlan.MAX_TOOLS) sum else sum + tip.signal.tool }
        if (all.isEmpty() && tips.none { AdviceText.accepts(it, said) }) return null
        return AdvicePlan(all, period, tips.filter { AdviceText.accepts(it, said) && (it.signal.tool == null || it.signal.tool in all) }, next, say, topic = topic, category = category)
    }

    private fun strings(value: Any?): List<String>? = (value as? JSONArray)?.let { array -> (0 until array.length()).map { array.opt(it) as? String ?: return null } }

    private fun operations(value: Any?): Boolean {
        val names = (value as? JSONArray)?.let { array -> (0 until array.length()).map(array::opt) } ?: return false
        return names.size in 1..MAX_OPERATIONS && names.distinct().size == names.size && names.all { it in OPERATIONS }
    }
}
