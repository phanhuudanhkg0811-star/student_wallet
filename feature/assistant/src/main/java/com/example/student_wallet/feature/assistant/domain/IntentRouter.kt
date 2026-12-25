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
    /** Gemini answered this earlier; nothing was sent now. */
    val cached: Boolean = false,
    /** The UI should ask for consent once, then route again. */
    val needsConsent: Boolean = false,
)

/**
 * On-device first. Escalates to [cloud] only for a [CloudNeed.CLOUD_CANDIDATE] that has a safe [CloudPayload], and
 * only when the caller allows it. The cloud is never called without consent.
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
            is AssistantIntent.ComparePeriods -> intent.type != TransactionType.EXPENSE || !asksForCategory || intent.categoryName != null
            is AssistantIntent.CountTransactions -> intent.type != TransactionType.EXPENSE || !asksForCategory || intent.categoryName != null
            else -> true
        }
        if (CloudInputGuard.isClearlyOutOfScope(text)) return RouteResult(unknown, IntentSource.ON_DEVICE)
        val local = safeParse(onDevice, text, context)
        val complexRequest = Regex("""\b(?:ngon tien|deu nhu lich|lap di lap lai|that chat|tiet che|han che|doi chieu)\b""").containsMatchIn(folded.folded)
        val frame = SemanticFrame(text, context.categoryNames, context.nowEpochMillis.takeIf { it > 0 }, context.zoneId)
        val localDraft = (local as? ProviderResult.Success)?.takeIf { it.confidence >= 0.6f && !complexRequest }
            ?.intent as? AssistantIntent.AddTransaction
        fun fallback() = RouteResult(localDraft ?: unknown, IntentSource.ON_DEVICE)

        // An entry holds a real amount and a note, so it never leaves the device. A missing category is picked from the chips.
        if (localDraft != null) return fallback()

        val open = SemanticRequest.isOpen(text, frame)
        val guessed = !open && SemanticRequest.mayBeAboutMoney(text, frame) && NaturalText.read(text, context.categoryNames) is NaturalText.Ready
        val inScope = open || guessed || CloudInputGuard.isFinanceRequest(text, context.categoryNames)
        val unfamiliar = frame.unfamiliar || frame.conditional
        if (!complexRequest && !unfamiliar && local is ProviderResult.Success && local.confidence >= threshold && preservesRequestedCategory(local.intent)) {
            // The parser does not know what today is, so it took "cuối tuần rồi" for last week.
            val intent = (frame.period as? Period.Days)?.let { days ->
                when (val read = local.intent) {
                    is AssistantIntent.SpendingQuery -> read.copy(period = days, assumedPeriod = false)
                    is AssistantIntent.TopCategories -> read.copy(period = days, assumedPeriod = false)
                    else -> null
                }
            } ?: local.intent
            // A total is an answer only when the sentence asks for nothing else.
            val unsupportedTotal = intent is AssistantIntent.SpendingQuery && !frame.hasAmount && !frame.totalAnswers || (intent is AssistantIntent.SpendingQuery && intent.categoryName == null || intent is AssistantIntent.TopCategories) && !inScope
            if (!unsupportedTotal && intent !is AssistantIntent.Unknown && !(open && intent == AssistantIntent.Help)) {
                return RouteResult(intent = intent, source = IntentSource.ON_DEVICE)
            }
        }
        val asks = frame.advice || frame.why || frame.judgement || complexRequest
        val isEntry = !asks && (local as? ProviderResult.Success)?.intent is AssistantIntent.AddTransaction
        val need = CloudNeed.ofUnanswered(text, frame, inScope, isEntry, worded = complexRequest || open || guessed)
        if (need != CloudNeed.CLOUD_CANDIDATE) return fallback()
        return askCloud(text, context, cloudAccess) {
            preservesRequestedCategory(it) && (!complexRequest || it is GuidedRequest || it is AdvicePlan || it is AssistantIntent.Unknown)
        }
    }

    /** For a sentence the device could answer, but only beside the point, see [SemanticRequest.beyond]. */
    internal suspend fun advise(text: String, context: ParseContext, cloudAccess: suspend () -> CloudAccess): RouteResult =
        if (CloudInputGuard.blockReason(text) != null) RouteResult(AssistantIntent.Unknown(""), IntentSource.ON_DEVICE)
        else askCloud(text, context.apply { wantsAdvice = true }, cloudAccess) { it is AdvicePlan }

    /** The user's own order to send this question together with [brief]. The same checks apply as for every other question. */
    internal suspend fun askLedger(text: String, context: ParseContext, brief: LedgerBrief, cloudAccess: suspend () -> CloudAccess): LedgerOutcome {
        fun no(reason: UnavailableReason, needsConsent: Boolean = false) = LedgerOutcome.Unavailable(reason, needsConsent)
        CloudInputGuard.blockReason(text)?.let { return no(it) }
        if (!cloudEnabled()) return no(UnavailableReason.DISABLED)
        if (CloudInputGuard.isInjection(text)) return no(UnavailableReason.INJECTION)
        when (CloudPayload.read(text, context)) {
            is CloudPayload.Read.Unfaithful -> return no(UnavailableReason.UNFAITHFUL)
            CloudPayload.Read.TooLittle -> return no(UnavailableReason.NO_SAFE_PAYLOAD)
            is CloudPayload.Read.Ready -> Unit
        }
        if (cloudAccess() != CloudAccess.ALLOWED) return no(UnavailableReason.NOT_CONSENTED, needsConsent = true)
        return try {
            (cloud as? LedgerReader)?.askLedger(text, context, brief) ?: no(UnavailableReason.NOT_CONFIGURED)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            no(UnavailableReason.ERROR)
        }
    }

    /** The only way to [cloud]: switched on, no orders in the sentence, something safe to send, and allowed. In that order. */
    private suspend fun askCloud(text: String, context: ParseContext, cloudAccess: suspend () -> CloudAccess, usable: (AssistantIntent) -> Boolean): RouteResult {
        val unknown = AssistantIntent.Unknown(text)
        fun fallback(reason: UnavailableReason? = null, needsConsent: Boolean = false) = RouteResult(unknown, IntentSource.ON_DEVICE, cloudFallbackReason = reason, needsConsent = needsConsent)
        if (!cloudEnabled()) return fallback(UnavailableReason.DISABLED)
        if (CloudInputGuard.isInjection(text)) return fallback(UnavailableReason.INJECTION)
        when (CloudPayload.read(text, context)) {
            is CloudPayload.Read.Unfaithful -> return fallback(UnavailableReason.UNFAITHFUL)
            CloudPayload.Read.TooLittle -> return fallback(UnavailableReason.NO_SAFE_PAYLOAD)
            is CloudPayload.Read.Ready -> Unit
        }
        return when (cloudAccess()) {
            CloudAccess.NEEDS_CONSENT -> fallback(UnavailableReason.NOT_CONSENTED, needsConsent = true)
            CloudAccess.DECLINED -> fallback(UnavailableReason.NOT_CONSENTED)
            CloudAccess.LOCAL_ONLY -> fallback()
            CloudAccess.ALLOWED -> when (val remote = safeParse(cloud, text, context)) {
                is ProviderResult.Success -> RouteResult(
                    intent = remote.intent.takeIf { remote.confidence >= threshold && usable(it) } ?: unknown,
                    source = remote.source,
                    cloudUsed = true,
                    cached = remote.cached,
                )
                is ProviderResult.Unavailable -> fallback(remote.reason)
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
