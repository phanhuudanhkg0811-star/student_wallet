package com.example.student_wallet.feature.assistant.domain

import kotlin.coroutines.cancellation.CancellationException

/** What the caller allows for the cloud provider on this request. */
enum class CloudAccess {
    ALLOWED,

    /** The user has never answered the consent prompt. */
    NEEDS_CONSENT,

    /** The user explicitly declined sending questions to the cloud. */
    DECLINED,
    QUOTA_EXCEEDED,
}

data class RouteResult(
    val intent: AssistantIntent,
    val source: IntentSource,
    /** True only when the cloud provider was called and its result is used. */
    val cloudUsed: Boolean = false,
    /** Why the cloud was not used although the on-device result was not confident enough. */
    val cloudFallbackReason: UnavailableReason? = null,
    /** The UI should ask for consent once, then route again. */
    val needsConsent: Boolean = false,
)

/**
 * On-device first. Escalates to [cloud] only when the on-device result is missing or below
 * [threshold] and the caller allows it. The cloud is never called without consent.
 */
class IntentRouter(
    private val onDevice: AiProvider,
    private val cloud: AiProvider,
    private val threshold: Float = DEFAULT_THRESHOLD,
    /** Evaluated per request (remote switch); when false, consent and cloud calls are skipped entirely. */
    private val cloudEnabled: () -> Boolean = { true },
) {

    suspend fun route(text: String, context: ParseContext, cloudAccess: CloudAccess): RouteResult {
        val local = safeParse(onDevice, text, context)

        if (local is ProviderResult.Success && local.confidence >= threshold) {
            return RouteResult(intent = local.intent, source = IntentSource.ON_DEVICE)
        }

        val fallbackIntent = (local as? ProviderResult.Success)?.intent ?: AssistantIntent.Unknown(text)
        fun fallback(reason: UnavailableReason, needsConsent: Boolean = false) = RouteResult(
            intent = fallbackIntent,
            source = IntentSource.ON_DEVICE,
            cloudFallbackReason = reason,
            needsConsent = needsConsent,
        )

        if (!cloudEnabled()) return fallback(UnavailableReason.DISABLED)

        return when (cloudAccess) {
            CloudAccess.NEEDS_CONSENT -> fallback(UnavailableReason.NOT_CONSENTED, needsConsent = true)
            CloudAccess.DECLINED -> fallback(UnavailableReason.NOT_CONSENTED)
            CloudAccess.QUOTA_EXCEEDED -> fallback(UnavailableReason.QUOTA_EXCEEDED)
            CloudAccess.ALLOWED -> {
                val remote = safeParse(cloud, text, context)
                when (remote) {
                    is ProviderResult.Success -> RouteResult(
                        intent = remote.intent,
                        source = IntentSource.CLOUD,
                        cloudUsed = true,
                    )
                    is ProviderResult.Unavailable -> fallback(remote.reason)
                }
            }
        }
    }

    private suspend fun safeParse(provider: AiProvider, text: String, context: ParseContext): ProviderResult =
        try {
            provider.parse(text, context)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ProviderResult.Unavailable(UnavailableReason.ERROR)
        }

    companion object {
        const val DEFAULT_THRESHOLD = 0.75f
    }
}
