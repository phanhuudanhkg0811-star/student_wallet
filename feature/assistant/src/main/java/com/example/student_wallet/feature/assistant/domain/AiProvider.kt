package com.example.student_wallet.feature.assistant.domain

import java.time.ZoneId

/** Where an intent came from; shown as a small badge on each assistant reply. */
enum class IntentSource {
    ON_DEVICE,
    CLOUD,
}

/** Context every provider receives so it can resolve relative dates and category names. */
data class ParseContext(
    /** Names of the user's categories as stored in Room (e.g. "Ăn uống", "Di chuyển"). */
    val categoryNames: List<String>,
    val nowEpochMillis: Long,
    val zoneId: ZoneId = ZoneId.of("Asia/Ho_Chi_Minh"),
    val hint: ContextHint? = null,
    val batch: Boolean = false,
)

enum class UnavailableReason {
    OFFLINE,
    QUOTA_EXCEEDED,
    RATE_LIMITED,
    DISABLED,
    NOT_CONSENTED,
    SENSITIVE,
    INVALID_INPUT,
    ERROR,
}

sealed interface ProviderResult {
    data class Success(
        val intent: AssistantIntent,
        /** 0.0..1.0. The router escalates to the cloud below its threshold. */
        val confidence: Float,
        val source: IntentSource,
    ) : ProviderResult

    data class Unavailable(
        val reason: UnavailableReason,
    ) : ProviderResult
}

/** Turns free Vietnamese text into an [AssistantIntent]. Implementations never touch transaction data. */
interface AiProvider {
    val source: IntentSource

    suspend fun parse(text: String, context: ParseContext): ProviderResult
}
