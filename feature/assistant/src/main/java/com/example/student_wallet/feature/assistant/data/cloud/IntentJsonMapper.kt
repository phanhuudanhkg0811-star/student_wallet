package com.example.student_wallet.feature.assistant.data.cloud

import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.feature.assistant.data.rules.takeSafeChars
import com.example.student_wallet.feature.assistant.domain.AssistantIntent
import com.example.student_wallet.feature.assistant.domain.Period
import com.example.student_wallet.feature.assistant.domain.AnalysisKind
import org.json.JSONException
import org.json.JSONObject
import java.text.Normalizer

/**
 * Validates the JSON a cloud model returned and converts it to an [AssistantIntent].
 * The model output is never trusted: every number is range-checked and category names
 * must match one of the user's own categories.
 */
object IntentJsonMapper {

    const val MAX_AMOUNT = 999_000_000L
    private const val MAX_NOTE_LENGTH = 100

    /** Null when [json] is not a parseable JSON object; [AssistantIntent.Unknown] when its content is invalid. */
    fun map(json: String, originalText: String, categoryNames: List<String>): AssistantIntent? {
        val obj = try {
            JSONObject(json.trim().removeCodeFence())
        } catch (e: JSONException) {
            return null
        }
        val unknown = AssistantIntent.Unknown(originalText)

        val intentName = obj.optStringOrNull("intent") ?: return unknown
        if (intentName == "TASKS") return GuidedRequestMapper.decode(obj, originalText, categoryNames) ?: unknown
        if (obj.has("actions") || obj.has("items")) return unknown
        val category = obj.optStringOrNull("category")?.let { matchCategory(it, categoryNames) }
        if (obj.has("category") && !obj.isNull("category") && category == null) return unknown

        return when (intentName.uppercase()) {
            "CASH_FLOW", "FORECAST", "INSIGHTS", "UNUSUAL", "PLAN_BUDGET" -> {
                if (obj.keys().asSequence().any { it != "intent" && it != "period" }) return unknown
                if (intentName.equals("PLAN_BUDGET", true)) {
                    return if (!obj.has("period")) AssistantIntent.PlanBudget else unknown
                }
                val period = if (obj.has("period")) parsePeriod(obj.optStringOrNull("period"), obj) ?: return unknown
                    else Period.ThisMonth
                AssistantIntent.Report(AnalysisKind.valueOf(intentName.uppercase()), period)
            }
            "ADD_TRANSACTION" -> {
                val amount = obj.optLongOrNull("amount")
                if (amount == null || amount !in 1..MAX_AMOUNT) return unknown
                AssistantIntent.AddTransaction(
                    amount = amount,
                    type = parseType(obj.optStringOrNull("type")) ?: TransactionType.EXPENSE,
                    categoryName = category,
                    note = obj.optStringOrNull("note").orEmpty().takeSafeChars(MAX_NOTE_LENGTH),
                    paymentMethod = parsePayment(obj.optStringOrNull("payment_method")) ?: PaymentMethod.CASH,
                    dayOffset = (obj.optLongOrNull("day_offset") ?: 0L).coerceIn(-30L, 0L).toInt(),
                )
            }
            "SPENDING_QUERY" -> {
                val period = parsePeriod(obj.optStringOrNull("period"), obj) ?: return unknown
                AssistantIntent.SpendingQuery(
                    period = period,
                    type = parseType(obj.optStringOrNull("type")) ?: TransactionType.EXPENSE,
                    categoryName = category,
                )
            }
            "TOP_TRANSACTIONS" -> AssistantIntent.TopTransactions(
                period = periodOrThisMonth(obj) ?: return unknown,
                type = parseType(obj.optStringOrNull("type")) ?: TransactionType.EXPENSE,
                categoryName = category,
                limit = (obj.optLongOrNull("limit") ?: 1L).coerceIn(1L, 10L).toInt(),
                assumedPeriod = !obj.has("period"),
            )
            "COUNT_TRANSACTIONS" -> AssistantIntent.CountTransactions(
                period = parsePeriod(obj.optStringOrNull("period"), obj) ?: return unknown,
                type = parseType(obj.optStringOrNull("type")) ?: TransactionType.EXPENSE,
                categoryName = category,
            )
            // The direction is read from the sentence by GroundedIntent, not trusted from the model.
            "TOP_CHANGE" -> AssistantIntent.TopChange()
            "FORECAST_TOP" -> AssistantIntent.ForecastTop
            "TOP_CATEGORIES" -> {
                val period = periodOrThisMonth(obj) ?: return unknown
                AssistantIntent.TopCategories(
                    period = period,
                    limit = (obj.optLongOrNull("limit") ?: 3L).coerceIn(1L, 20L).toInt(),
                    assumedPeriod = !obj.has("period"),
                )
            }
            "COMPARE_PERIODS" -> {
                val current = parsePeriod(obj.optStringOrNull("period"), obj) ?: return unknown
                val previous = parsePeriod(obj.optStringOrNull("previous_period"), obj) ?: return unknown
                AssistantIntent.ComparePeriods(current, previous, category, parseType(obj.optStringOrNull("type")) ?: TransactionType.EXPENSE)
            }
            "RECENT_TRANSACTIONS" -> AssistantIntent.RecentTransactions(
                limit = (obj.optLongOrNull("limit") ?: 5L).coerceIn(1L, 20L).toInt(),
            )
            "HELP" -> AssistantIntent.Help
            else -> unknown
        }
    }

    /** Exact match ignoring case and diacritics; returns the user's canonical spelling. */
    fun matchCategory(candidate: String, categoryNames: List<String>): String? {
        val key = normalize(candidate)
        if (key.isEmpty()) return null
        return categoryNames.firstOrNull { normalize(it) == key }
    }

    private fun parseType(value: String?): TransactionType? = when (value?.uppercase()) {
        "EXPENSE" -> TransactionType.EXPENSE
        "INCOME" -> TransactionType.INCOME
        else -> null
    }

    private fun parsePayment(value: String?): PaymentMethod? =
        PaymentMethod.entries.firstOrNull { it.name == value?.uppercase() }

    private fun periodOrThisMonth(obj: JSONObject): Period? =
        if (obj.has("period")) parsePeriod(obj.optStringOrNull("period"), obj) else Period.ThisMonth

    private fun parsePeriod(code: String?, obj: JSONObject): Period? = when (code?.uppercase()) {
        "TODAY" -> Period.Today
        "YESTERDAY" -> Period.Yesterday
        "THIS_WEEK" -> Period.ThisWeek
        "LAST_WEEK" -> Period.LastWeek
        "THIS_MONTH" -> Period.ThisMonth
        "LAST_MONTH" -> Period.LastMonth
        "LAST_N_DAYS" -> obj.optLongOrNull("days")?.let { Period.LastNDays(it.coerceIn(1L, 90L).toInt()) }
        else -> null
    }

    private fun normalize(value: String): String =
        Normalizer.normalize(value.trim().lowercase(), Normalizer.Form.NFD)
            .replace("\\p{Mn}+".toRegex(), "")
            .replace('đ', 'd')
            .replace("\\s+".toRegex(), " ")

    private fun String.removeCodeFence(): String =
        removePrefix("```json").removePrefix("```").removeSuffix("```").trim()

    private fun JSONObject.optStringOrNull(key: String): String? =
        if (isNull(key)) null else (opt(key) as? String)?.trim()?.takeIf { it.isNotEmpty() }

    private fun JSONObject.optLongOrNull(key: String): Long? {
        if (isNull(key)) return null
        return when (val v = opt(key)) {
            is Int -> v.toLong()
            is Long -> v
            is Double -> if (v % 1.0 == 0.0) v.toLong() else null
            else -> null
        }
    }
}
