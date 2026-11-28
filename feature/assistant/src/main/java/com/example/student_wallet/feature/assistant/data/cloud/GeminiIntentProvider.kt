package com.example.student_wallet.feature.assistant.data.cloud

import com.example.student_wallet.feature.assistant.domain.AiProvider
import com.example.student_wallet.feature.assistant.domain.IntentSource
import com.example.student_wallet.feature.assistant.domain.ParseContext
import com.example.student_wallet.feature.assistant.domain.ProviderResult
import com.example.student_wallet.feature.assistant.domain.UnavailableReason
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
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
    private val timeoutMillis: Long = TIMEOUT_MILLIS,
    private val modelCall: GeminiCall = ::callFirebaseModel,
) : AiProvider {

    override val source: IntentSource = IntentSource.CLOUD

    override suspend fun parse(text: String, context: ParseContext): ProviderResult {
        if (!isOnline()) return ProviderResult.Unavailable(UnavailableReason.OFFLINE)

        val json = try {
            withTimeout(timeoutMillis) {
                modelCall(modelNameProvider(), buildSystemInstruction(context), text)
            }
        } catch (e: TimeoutCancellationException) {
            return ProviderResult.Unavailable(UnavailableReason.ERROR)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return ProviderResult.Unavailable(mapError(e))
        }

        val intent = IntentJsonMapper.map(json, text, context.categoryNames)
            ?: return ProviderResult.Unavailable(UnavailableReason.ERROR)
        return ProviderResult.Success(intent, CONFIDENCE, IntentSource.CLOUD)
    }

    companion object {
        const val TIMEOUT_MILLIS = 12_000L
        const val CONFIDENCE = 0.85f

        /** Quota and rate limiting are told apart from every other failure; App Check/permission is a plain error. */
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
            return if (quota) UnavailableReason.QUOTA_EXCEEDED else UnavailableReason.ERROR
        }

        internal fun buildSystemInstruction(context: ParseContext): String {
            val today = Instant.ofEpochMilli(context.nowEpochMillis).atZone(context.zoneId)
            val date = DateTimeFormatter.ofPattern("EEEE, yyyy-MM-dd", Locale.ENGLISH).format(today)
            val categories = context.categoryNames.joinToString(", ") { "\"$it\"" }.ifEmpty { "(none)" }
            return """
                You classify one Vietnamese sentence from a student's personal finance app into a JSON intent.
                Only classify. Never compute totals, never invent amounts, never answer the question itself.
                Today is $date (timezone ${context.zoneId}).

                Intents:
                - ADD_TRANSACTION: the user records a spending or income (e.g. "bún bò 35k", "nhận lương 3tr hôm qua"). Needs amount in VND as an integer ("35k" = 35000, "3tr" = 3000000, "1 củ" = 1000000).
                - SPENDING_QUERY: asks how much was spent or received in a period. Needs period.
                - TOP_CATEGORIES: asks which categories have the highest spending in a period. Needs period.
                - COMPARE_PERIODS: compares two periods. Needs period (current) and previous_period.
                - RECENT_TRANSACTIONS: asks for the latest transactions.
                - HELP: asks what the assistant can do.
                - UNKNOWN: anything else, or when unsure.

                Period codes: TODAY, YESTERDAY, THIS_WEEK, LAST_WEEK, THIS_MONTH, LAST_MONTH, LAST_N_DAYS (also set days, 1 to 90).
                type is EXPENSE or INCOME (default EXPENSE). payment_method is CASH, BANK_TRANSFER, MOMO or OTHER.
                day_offset is 0 for today, -1 for yesterday, and so on (never positive).
                category must be exactly one of these names, otherwise omit it: $categories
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
                            "RECENT_TRANSACTIONS", "HELP", "UNKNOWN",
                        ),
                    ),
                    "amount" to Schema.integer(),
                    "type" to Schema.enumeration(listOf("EXPENSE", "INCOME")),
                    "category" to Schema.string(),
                    "note" to Schema.string(),
                    "payment_method" to Schema.enumeration(listOf("CASH", "BANK_TRANSFER", "MOMO", "OTHER")),
                    "day_offset" to Schema.integer(),
                    "period" to Schema.enumeration(periods),
                    "previous_period" to Schema.enumeration(periods),
                    "days" to Schema.integer(),
                    "limit" to Schema.integer(),
                ),
                optionalProperties = listOf(
                    "amount", "type", "category", "note", "payment_method", "day_offset",
                    "period", "previous_period", "days", "limit",
                ),
            )
        }

        private suspend fun callFirebaseModel(modelName: String, systemInstruction: String, userText: String): String {
            val schema = responseSchema
            val model = Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
                modelName = modelName,
                generationConfig = generationConfig {
                    responseMimeType = "application/json"
                    responseSchema = schema
                    temperature = 0f
                },
                systemInstruction = content { text(systemInstruction) },
            )
            return model.generateContent(userText).text.orEmpty()
        }
    }
}
