package com.example.student_wallet.feature.assistant.domain

import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.feature.assistant.data.rules.CategoryKeywordMatcher
import com.example.student_wallet.feature.assistant.data.rules.FoldedText
import kotlin.coroutines.cancellation.CancellationException

/** What the caller allows for the cloud provider on this request. */
enum class CloudAccess {
    ALLOWED,

    /** The user has never answered the consent prompt. */
    NEEDS_CONSENT,

    /** The user explicitly declined sending questions to the cloud. */
    DECLINED,

    /** This action is handled on the device regardless of the consent preference. */
    LOCAL_ONLY,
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

    suspend fun route(text: String, context: ParseContext, cloudAccess: CloudAccess): RouteResult =
        route(text, context) { cloudAccess }

    internal suspend fun route(text: String, context: ParseContext, cloudAccess: suspend () -> CloudAccess): RouteResult {
        val blocked = CloudInputGuard.blockReason(text)
        if (blocked != null) return RouteResult(
            intent = AssistantIntent.Unknown(""),
            source = IntentSource.ON_DEVICE,
            cloudFallbackReason = blocked,
        )

        val unknown = AssistantIntent.Unknown(text)
        val folded = FoldedText(text)
        val asksForCategory = EXPLICIT_CATEGORY.containsMatchIn(folded.folded) ||
            CategoryKeywordMatcher.match(folded, SEEDED_EXPENSE_CATEGORIES, TransactionType.EXPENSE) != null
        fun preservesRequestedCategory(intent: AssistantIntent): Boolean = when (intent) {
            is AssistantIntent.SpendingQuery -> intent.type != TransactionType.EXPENSE ||
                !asksForCategory || intent.categoryName != null
            is AssistantIntent.ComparePeriods -> !asksForCategory || intent.categoryName != null
            else -> true
        }
        if (CloudInputGuard.isClearlyOutOfScope(text)) return RouteResult(unknown, IntentSource.ON_DEVICE)
        val local = safeParse(onDevice, text, context)
        val complexRequest = context.batch || Regex("""\b(?:ngon tien|deu nhu lich|lap di lap lai|that chat|tiet che|han che|doi chieu)\b""").containsMatchIn(folded.folded)
        val localDraft = (local as? ProviderResult.Success)?.takeIf { it.confidence >= 0.6f && !complexRequest }
            ?.intent as? AssistantIntent.AddTransaction
        fun fallback(reason: UnavailableReason? = null, needsConsent: Boolean = false) = RouteResult(
            intent = localDraft ?: unknown,
            source = IntentSource.ON_DEVICE,
            cloudFallbackReason = reason,
            needsConsent = needsConsent,
        )

        val inScope = CloudInputGuard.isFinanceRequest(text, context.categoryNames)
        if (!complexRequest && local is ProviderResult.Success && local.confidence >= threshold && preservesRequestedCategory(local.intent)) {
            val intent = local.intent
            val unsupportedTotal = intent is AssistantIntent.SpendingQuery && intent.categoryName == null && !inScope
            if (!unsupportedTotal && intent !is AssistantIntent.Unknown) {
                return RouteResult(intent = intent, source = IntentSource.ON_DEVICE)
            }
        }
        if (!inScope) return fallback()
        if (!cloudEnabled()) return fallback(UnavailableReason.DISABLED)

        return when (cloudAccess()) {
            CloudAccess.NEEDS_CONSENT -> fallback(UnavailableReason.NOT_CONSENTED, needsConsent = true)
            CloudAccess.DECLINED -> fallback(UnavailableReason.NOT_CONSENTED)
            CloudAccess.LOCAL_ONLY -> fallback()
            CloudAccess.ALLOWED -> {
                val remote = safeParse(cloud, text, context)
                when (remote) {
                    is ProviderResult.Success -> if (remote.intent is AssistantIntent.Unknown && localDraft != null) {
                        fallback().copy(cloudUsed = true)
                    } else RouteResult(
                        intent = remote.intent.takeIf {
                            remote.confidence >= threshold && preservesRequestedCategory(it) &&
                                (!complexRequest || it is GuidedRequest || it is AssistantIntent.Unknown)
                        } ?: unknown,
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
        private val EXPLICIT_CATEGORY = Regex("""\b(?:chi(?: tieu)?|tieu|ton|xai)\s+(?:cho|vao|ve)\s+\p{L}""")
        private val SEEDED_EXPENSE_CATEGORIES = listOf(
            CategoryKeywordMatcher.FOOD,
            CategoryKeywordMatcher.HOUSING,
            CategoryKeywordMatcher.TRANSPORT,
            CategoryKeywordMatcher.SHOPPING,
            CategoryKeywordMatcher.ENTERTAINMENT,
            CategoryKeywordMatcher.STUDY,
        )
        const val DEFAULT_THRESHOLD = 0.75f
    }
}
