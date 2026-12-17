package com.example.student_wallet.feature.assistant.data.cloud

import com.example.student_wallet.feature.assistant.data.rules.CategoryKeywordMatcher
import com.example.student_wallet.feature.assistant.domain.AiProvider
import com.example.student_wallet.feature.assistant.domain.CloudInputGuard
import com.example.student_wallet.feature.assistant.domain.IntentSource
import com.example.student_wallet.feature.assistant.domain.ParseContext
import com.example.student_wallet.feature.assistant.domain.ProviderResult
import com.example.student_wallet.feature.assistant.domain.UnavailableReason
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.GenerationConfig
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.content
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException

/** Sends model name, system instruction and the user's sentence; returns the raw JSON text. */
typealias GeminiCall = suspend (modelName: String, systemInstruction: String, userText: String) -> String

/**
 * Cloud [AiProvider] using Gemini through Firebase AI Logic (Gemini Developer API, free tier).
 * It only classifies a sentence; it never receives transactions and never computes numbers.
 */
class GeminiIntentProvider(
    private val modelNameProvider: () -> String,
    private val isOnline: () -> Boolean,
    private val reserveCloudCall: suspend (String) -> UnavailableReason?,
    private val recordCloudRateLimit: suspend () -> Unit = {},
    private val timeoutMillis: Long = TIMEOUT_MILLIS,
    private val modelCall: GeminiCall? = null,
    private val recordTokens: suspend (Long) -> Unit = {},
) : AiProvider {

    override val source: IntentSource = IntentSource.CLOUD

    override suspend fun parse(text: String, context: ParseContext): ProviderResult {
        CloudInputGuard.blockReason(text)?.let { return ProviderResult.Unavailable(it) }
        if (!isOnline()) return ProviderResult.Unavailable(UnavailableReason.OFFLINE)

        val modelName = modelNameProvider()
        val instruction = buildSystemInstruction(context)
        val blocked = try {
            reserveCloudCall(text)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return ProviderResult.Unavailable(UnavailableReason.ERROR)
        }
        if (blocked != null) return ProviderResult.Unavailable(blocked)

        val json = try {
            withTimeoutOrNull(timeoutMillis) {
                modelCall?.invoke(modelName, instruction, text) ?: callFirebaseModel(modelName, instruction, text, recordTokens)
            }
                ?: return ProviderResult.Unavailable(UnavailableReason.ERROR)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val reason = mapError(e)
            if (reason == UnavailableReason.RATE_LIMITED) {
                try {
                    recordCloudRateLimit()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // The cooldown is still active in memory if it could not be saved.
                }
            }
            return ProviderResult.Unavailable(reason)
        }

        val cloudCategories = context.categoryNames.filter {
            IntentJsonMapper.matchCategory(it, standardCategories) != null
        }
        val intent = IntentJsonMapper.map(json, text, cloudCategories)
            ?: return ProviderResult.Unavailable(UnavailableReason.ERROR)
        val grounded = GroundedIntent.validate(intent, text, context.categoryNames)
        return ProviderResult.Success(grounded, CONFIDENCE, IntentSource.CLOUD)
    }

    companion object {
        const val TIMEOUT_MILLIS = 12_000L
        const val CONFIDENCE = 0.85f
        private const val MAX_OUTPUT_TOKENS = 1_024
        private val standardCategories = listOf(
            CategoryKeywordMatcher.FOOD, CategoryKeywordMatcher.HOUSING, CategoryKeywordMatcher.TRANSPORT,
            CategoryKeywordMatcher.SHOPPING, CategoryKeywordMatcher.ENTERTAINMENT,
            CategoryKeywordMatcher.STUDY, CategoryKeywordMatcher.ALLOWANCE,
        )

        /** Remote service capacity errors trigger a cooldown. */
        fun mapError(error: Throwable): UnavailableReason {
            val chain = generateSequence(error) { it.cause }.take(5).toList()
            val quota = chain.any {
                val name = it.javaClass.simpleName
                val message = it.message.orEmpty().lowercase()
                name == "QuotaExceededException" ||
                    "429" in message ||
                    "quota" in message ||
                    "resource_exhausted" in message ||
                    "resource exhausted" in message
            }
            return if (quota) UnavailableReason.RATE_LIMITED else UnavailableReason.ERROR
        }

        internal fun buildSystemInstruction(context: ParseContext): String {
            val today = Instant.ofEpochMilli(context.nowEpochMillis).atZone(context.zoneId)
            val date = DateTimeFormatter.ofPattern("EEEE, yyyy-MM-dd", Locale.ENGLISH).format(today)
            val categories = standardCategories.joinToString(", ") { "\"$it\"" }
            return """
                You classify one Vietnamese sentence from a student's personal finance app into a JSON intent.
                Only classify. Never compute totals, never invent amounts, never answer the question itself.
                Today is $date (timezone ${context.zoneId}).

                ${context.hint?.let { "Previous task label only: ${it.name}. Extract evidence exclusively from the current message." }.orEmpty()}

                Intents:
                - TASKS: for combined spending analysis, return actions only (1-3 distinct codes SPENDING_QUERY, COMPARE_PERIODS, SIMULATE_REDUCTION), or ["RECURRING"] to detect recurring expenses. Never provide totals or percentages.
                - TASKS: for 2-4 entries return items only, each with fragment (exact contiguous text including price, in order) and optional standard category. Cover all entries. Never mix entries with queries.
                - ADD_TRANSACTION: the user records a spending or income (e.g. "bún bò 35k", "nhận lương 3tr hôm qua"). Needs amount in VND as an integer ("35k" = 35000, "3tr" = 3000000, "1 củ" = 1000000).
                - SPENDING_QUERY: asks how much was spent or received in a period. Needs period.
                - TOP_CATEGORIES: asks which categories have the highest spending in a period. Needs period.
                - COMPARE_PERIODS: compares two periods. Needs period (current) and previous_period.
                - RECENT_TRANSACTIONS: asks for the latest transactions.
                - CASH_FLOW: asks for net change (income minus expenses), not just spending. Include period.
                - INSIGHTS: asks what drove changes in spending this month.
                - FORECAST: asks how far the current balance will stretch this month.
                - UNUSUAL: asks to identify outlier expenses this month.
                - PLAN_BUDGET: asks for a budget for next month.
                For INSIGHTS, FORECAST, UNUSUAL and PLAN_BUDGET output only intent. Do not suggest numbers.
                - HELP: asks what the assistant can do.
                - UNKNOWN: anything else, or when unsure.

                Period codes: TODAY, YESTERDAY, THIS_WEEK, LAST_WEEK, THIS_MONTH, LAST_MONTH, LAST_N_DAYS (also set days, 1 to 90).
                type is EXPENSE or INCOME (default EXPENSE). payment_method is CASH, BANK_TRANSFER, MOMO or OTHER.
                day_offset is 0 for today, -1 for yesterday, and so on (never positive).
                Set category only when supported by the sentence, using exactly one of these standard names: $categories
                Omit every field that does not apply. Keep note short and in the user's own words.
            """.trimIndent()
        }

        private val responseSchema: Schema by lazy {
            val periods = listOf(
                "TODAY", "YESTERDAY", "THIS_WEEK", "LAST_WEEK", "THIS_MONTH", "LAST_MONTH", "LAST_N_DAYS",
            )
            Schema.obj(
                mapOf(
                    "intent" to Schema.enumeration(
                        listOf(
                            "ADD_TRANSACTION", "SPENDING_QUERY", "TOP_CATEGORIES", "COMPARE_PERIODS",
                            "TASKS", "RECENT_TRANSACTIONS", "CASH_FLOW", "INSIGHTS", "FORECAST", "UNUSUAL", "PLAN_BUDGET", "HELP", "UNKNOWN",
                        ),
                    ),
                    "actions" to Schema.array(Schema.enumeration(
                        listOf("SPENDING_QUERY", "COMPARE_PERIODS", "SIMULATE_REDUCTION", "RECURRING"),
                    )),
                    "items" to Schema.array(Schema.obj(
                        mapOf("fragment" to Schema.string(), "category" to Schema.enumeration(standardCategories)),
                        optionalProperties = listOf("category"),
                    )),
                    "amount" to Schema.integer(),
                    "type" to Schema.enumeration(listOf("EXPENSE", "INCOME")),
                    "category" to Schema.enumeration(standardCategories),
                    "note" to Schema.string(),
                    "payment_method" to Schema.enumeration(listOf("CASH", "BANK_TRANSFER", "MOMO", "OTHER")),
                    "day_offset" to Schema.integer(),
                    "period" to Schema.enumeration(periods),
                    "previous_period" to Schema.enumeration(periods),
                    "days" to Schema.integer(),
                    "limit" to Schema.integer(),
                ),
                optionalProperties = listOf(
                    "actions", "items", "amount", "type", "category", "note", "payment_method", "day_offset",
                    "period", "previous_period", "days", "limit",
                ),
            )
        }

        internal fun generationConfigBuilder(): GenerationConfig.Builder = GenerationConfig.Builder().apply {
            responseMimeType = "application/json"
            responseSchema = GeminiIntentProvider.responseSchema
            temperature = 0f
            maxOutputTokens = MAX_OUTPUT_TOKENS
        }

        private suspend fun callFirebaseModel(modelName: String, systemInstruction: String, userText: String, recordTokens: suspend (Long) -> Unit): String {
            val model = Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
                modelName = modelName,
                generationConfig = generationConfigBuilder().build(),
                systemInstruction = content { text(systemInstruction) },
            )
            val response = model.generateContent(userText)
            response.usageMetadata?.totalTokenCount?.let { total ->
                try {
                    recordTokens(total.toLong())
                } catch (e: CancellationException) {
                    throw e
                } catch (_: java.io.IOException) {
                    // A missing usage sample should not discard a valid response.
                }
            }
            return response.text.orEmpty()
        }
    }
}
