package com.example.student_wallet.feature.assistant.domain

import java.time.ZoneId

/** Where an intent came from; shown as a small badge on each assistant reply. */
enum class IntentSource {
    ON_DEVICE,
    CLOUD,

    /** Gemini chose what to look at or wrote the advice, and the figures come from the ledger. */
    CLOUD_AND_LEDGER,

    /** Advice Gemini wrote for an earlier question, used again without a request. */
    CLOUD_SAVED,
}

/** Context every provider receives so it can resolve relative dates and category names. */
data class ParseContext(
    /** Names of the user's categories as stored in Room (e.g. "Ăn uống", "Di chuyển"). */
    val categoryNames: List<String>,
    val nowEpochMillis: Long,
    val zoneId: ZoneId = ZoneId.of("Asia/Ho_Chi_Minh"),
    val hint: ContextHint? = null,
) {
    /** What is asked when the sentence alone does not say it ("cách khác đi"), worked out from the conversation. */
    internal var request: SemanticRequest? = null
    /** What the advice before this sentence was about, when this one only makes sense after it. */
    internal var before: AdviceMemory? = null
    /** The device already knows that a single figure would miss the point. */
    internal var wantsAdvice: Boolean = false
}

enum class UnavailableReason {
    OFFLINE,

    /** This phone's own daily limits. */
    QUOTA_EXCEEDED,
    TOKEN_BUDGET,

    /** The same question again too soon. */
    DUPLICATE,

    /** This phone asked too often in a short time. */
    RATE_LIMITED,

    /** Google answered 429: its quota for the model or the Firebase project is used up for now. */
    SERVICE_BUSY,
    DISABLED,
    NOT_CONSENTED,
    SENSITIVE,

    /** Part of the sentence gives orders to the assistant itself. The rest is not sent either. */
    INJECTION,

    /** Part of the sentence that matters could not be passed on, so what would be sent means something else. */
    UNFAITHFUL,

    /** Too little of the sentence is left once everything that could be personal is taken out. */
    NO_SAFE_PAYLOAD,
    INVALID_INPUT,
    TIMEOUT,
    SERVICE_DOWN,

    /** App Check did not accept this copy of the app. */
    NOT_VERIFIED,
    NOT_CONFIGURED,
    MODEL_UNAVAILABLE,
    INVALID_REPLY,
    ERROR,
}

sealed interface ProviderResult {
    data class Success(
        val intent: AssistantIntent,
        /** 0.0..1.0. The router escalates to the cloud below its threshold. */
        val confidence: Float,
        val source: IntentSource,
        /** Taken from an earlier reply, without a request. */
        val cached: Boolean = false,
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
