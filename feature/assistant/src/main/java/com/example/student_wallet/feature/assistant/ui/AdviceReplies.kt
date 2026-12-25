package com.example.student_wallet.feature.assistant.ui

import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.repository.LedgerOperations
import com.example.student_wallet.core.domain.repository.SettingsRepository
import com.example.student_wallet.feature.assistant.data.rules.CategoryKeywordMatcher
import com.example.student_wallet.feature.assistant.data.rules.FoldedText
import com.example.student_wallet.feature.assistant.data.rules.Words
import com.example.student_wallet.feature.assistant.domain.AdviceMemory
import com.example.student_wallet.feature.assistant.domain.AdvicePlan
import com.example.student_wallet.feature.assistant.domain.AdviceTool
import com.example.student_wallet.feature.assistant.domain.Ask
import com.example.student_wallet.feature.assistant.domain.AssistantIntent
import com.example.student_wallet.feature.assistant.domain.CloudAccess
import com.example.student_wallet.feature.assistant.domain.DialogueControl
import com.example.student_wallet.feature.assistant.domain.FinanceRequests
import com.example.student_wallet.feature.assistant.domain.FinancialInsightEngine
import com.example.student_wallet.feature.assistant.domain.GoalSlots
import com.example.student_wallet.feature.assistant.domain.IntentRouter
import com.example.student_wallet.feature.assistant.domain.IntentSource
import com.example.student_wallet.feature.assistant.domain.ParseContext
import com.example.student_wallet.feature.assistant.domain.Period
import com.example.student_wallet.feature.assistant.domain.Purpose
import com.example.student_wallet.feature.assistant.domain.RouteResult
import com.example.student_wallet.feature.assistant.domain.SemanticFrame
import com.example.student_wallet.feature.assistant.domain.SemanticRequest
import com.example.student_wallet.feature.assistant.domain.SentencePurpose
import com.example.student_wallet.feature.assistant.domain.Strategy
import com.example.student_wallet.feature.assistant.domain.Turn
import com.example.student_wallet.feature.assistant.domain.UnavailableReason
import com.example.student_wallet.feature.assistant.domain.answer.AdviceComposer
import com.example.student_wallet.feature.assistant.domain.answer.Advised
import com.example.student_wallet.feature.assistant.domain.answer.AssistantAnswer
import com.example.student_wallet.feature.assistant.domain.answer.PartKind
import com.example.student_wallet.feature.assistant.domain.answer.ReplyStatus
import com.example.student_wallet.feature.assistant.domain.answer.Stated
import com.example.student_wallet.feature.assistant.domain.label
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update

/** Replies to open questions: what Gemini or the app itself suggests, held against the ledger. */
internal class AdviceReplies(
    private val session: ChatSession,
    private val usage: GeminiUsage,
    private val turns: TurnReplies,
    private val settingsRepository: SettingsRepository,
    private val router: IntentRouter,
    private val ledger: LedgerOperations?,
    private val insights: FinancialInsightEngine?,
) {
    /** Kinds of advice already given in this chat, so that the next question does not get the same idea again. */
    var given: Set<Strategy> = emptySet()

    /** "Còn nếu muốn để dành 1 triệu thì sao?" after the user named their own income: the same figures, not a new plan. */
    fun fromStated(stated: Stated, saving: Long): AssistantAnswer {
        val money = { amount: Long -> MoneyFormatter.format(amount, session.currency) }
        val left = stated.income - (stated.fixed ?: 0) - saving
        return AssistantAnswer("Vẫn theo số bạn đưa: thu ${money(stated.income)}" + stated.fixed?.let { ", khoản cố định ${money(it)}" }.orEmpty() + ", để dành ${money(saving)}" +
            (if (left >= 0) " thì còn ${money(left)} mỗi tháng cho các khoản khác." else " thì thiếu ${money(-left)}. Bạn cần giảm phần để dành hoặc khoản cố định.") + " Mình chưa ghi gì vào sổ.")
    }

    /** The period talked about, unless it is a single day: that says nothing about how to save. */
    fun adviceRange(question: SemanticRequest, plan: AdvicePlan?): Period = question.period ?: session.conversation.subject?.period.takeIf { plan?.period == null && (it != Period.Today && it != Period.Yesterday || Ask.IMPROVE !in question.asks) } ?: plan?.period ?: Period.ThisMonth

    /**
     * "Cách khác đi", "cái đó mình không làm được", "mạnh hơn nữa". What Gemini wrote last time and was not shown yet is tried
     * first; only when none of it fits the new wish is Gemini asked again.
     */
    suspend fun rethink(turn: Turn.Rethink, frame: SemanticFrame, categories: List<Category>, text: String, now: Long, cloudAccess: CloudAccess?) {
        val memory = requireNotNull(session.conversation.advice)
        val question = turn.request
        session.reasoning += " -> Rethink"
        val earlier = memory.plan?.takeIf { it.tips.isNotEmpty() }
        val left = earlier?.let { advised(it, question, text, now, again = true) }
        // What was written before a new condition was known does not answer it; it is only better than nothing.
        if (earlier != null && left != null && (question.figuresOnly || !question.adds(memory.request) && left.used.size >= (question.count ?: 1))) return finish(left, earlier, question, reused(text, left, earlier))
        val context = ParseContext(categoryNames = categories.map { it.name }, nowEpochMillis = now, zoneId = session.zoneId)
        context.request = question
        context.before = memory
        val result = if (cloudAccess == CloudAccess.LOCAL_ONLY) RouteResult(AssistantIntent.Unknown(text), IntentSource.ON_DEVICE) else router.advise(text, context) {
            val access = cloudAccess ?: usage.access()
            if (access == CloudAccess.ALLOWED) session.state.update { it.copy(isUsingCloud = true) }
            access
        }
        if (result.needsConsent) {
            session.pendingConsentText = text
            session.state.update { it.copy(isThinking = false, showConsentDialog = true) }
            return
        }
        val plan = result.intent as? AdvicePlan
        if (plan != null) return showAdvice(plan, question, text, now, result, again = true)
        if (earlier != null && left != null && left.used.isNotEmpty()) return finish(left, earlier, question, reused(text, left, earlier))
        showOwnView(null, question, categories, text, now, result, again = true)
    }

    private suspend fun advised(plan: AdvicePlan, question: SemanticRequest, text: String, now: Long, again: Boolean = false): Advised {
        val currency = settingsRepository.observeSettings().first().currency
        val stated = GoalSlots(text).let { said -> said.income?.let { Stated(it, said.mandatory) } }
        val evidence = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            requireNotNull(insights).evidence(plan.tools + listOfNotNull(AdviceTool.PERIOD_COMPARISON.takeIf { Ask.FIND_CAUSE in question.asks && it !in plan.tools && plan.tools.size < AdvicePlan.MAX_TOOLS }), adviceRange(question, plan), now, session.zoneId, session.conversation.goal, question.categories, question.untouched)
        }
        val messages = session.state.value.messages
        val said = messages.flatMap { it.parts }.map { it.text }.toSet()
        return AdviceComposer({ MoneyFormatter.format(it, currency) }, messages.count { it.role == ChatRole.ASSISTANT }, said, given)
            .compose(plan, question, evidence, FoldedText.fold(text).takeIf { PERCENT.containsMatchIn(it) }?.let(FinanceRequests::rate), stated ?: session.conversation.advice?.stated?.takeIf { again })
    }

    /** Afterwards "nếu giảm nó 20%?" and "còn tháng trước?" are about the group and period that were just discussed. */
    private fun rememberAdvice(advised: Advised, question: SemanticRequest, plan: AdvicePlan) {
        val period = adviceRange(question, plan)
        val memory = AdviceMemory(question, plan.takeIf { it.tips.isNotEmpty() } ?: session.conversation.advice?.plan, advised.used.mapNotNull { it.strategy }.toSet(), question.rejected, advised.stated)
        // Advice without a figure leaves the figure talked about before in place.
        val figures = if (advised.group == null && !advised.usesLedger) session.conversation else session.conversation.left().copy(lastQuery = AssistantIntent.SpendingQuery(period, categoryName = advised.group), referent = advised.group)
        session.remember(figures.copy(advice = memory))
    }

    private fun reused(text: String, left: Advised, plan: AdvicePlan) = (left.used.isNotEmpty() && !plan.local).let { cloud -> RouteResult(AssistantIntent.Unknown(text), if (cloud) IntentSource.CLOUD else IntentSource.ON_DEVICE, cloudUsed = cloud, cached = cloud) }

    /** The last reply was advice, and this is neither an entry, an order, nor a plain "ok". */
    fun continuesAdvice(text: String, frame: SemanticFrame): Boolean {
        val last = session.state.value.messages.lastOrNull { it.role == ChatRole.ASSISTANT } ?: return false
        val open = last.source != null && (last.source != IntentSource.ON_DEVICE || last.parts.any { it.kind == PartKind.ADVICE })
        return open && !frame.hasAmount && !frame.worldly && !DialogueControl.isCommand(text) && !SemanticRequest.aboutSomethingElse(text) && Words(text).items.size >= 4 && SentencePurpose(text, CategoryKeywordMatcher.STANDARD).purpose != Purpose.ENTRY
    }

    suspend fun showAdvice(plan: AdvicePlan, question: SemanticRequest, text: String, now: Long, result: RouteResult, again: Boolean = false) {
        if (plan.asks) {
            // Gemini needs one thing first. The answer goes back to it together with the topic.
            session.remember(session.conversation.copy(advice = AdviceMemory(question, plan, rejected = question.rejected)))
            return session.append(AssistantAnswer(requireNotNull(plan.say), status = ReplyStatus.ASKED), result.copy(source = IntentSource.CLOUD))
        }
        finish(advised(plan, question, text, now, again), plan, question, result)
    }

    private fun finish(advised: Advised, plan: AdvicePlan, question: SemanticRequest, result: RouteResult) {
        given = given + advised.used.mapNotNull { it.strategy }
        rememberAdvice(advised, question, plan)
        session.reasoning += advised.unfit.joinToString(prefix = " {", postfix = "}") { (tip, reason) -> "${tip.strategy ?: tip.signal} $reason" }.takeIf { advised.unfit.isNotEmpty() }.orEmpty()
        // Which label is true depends on what ended up in the reply, not on what was asked for.
        val source = when {
            plan.local -> IntentSource.ON_DEVICE
            result.cached && advised.spoken -> IntentSource.CLOUD_SAVED
            !advised.spoken && result.source != IntentSource.CLOUD_AND_LEDGER -> IntentSource.ON_DEVICE
            advised.spoken && !advised.usesLedger -> IntentSource.CLOUD
            else -> result.source.takeIf { it == IntentSource.ON_DEVICE } ?: IntentSource.CLOUD_AND_LEDGER
        }
        session.append(advised.answer, result.copy(source = source))
    }

    /**
     * The device's own reply to an open question when Gemini did not answer it: first an answer it already had, then what the
     * ledger shows. False when neither says anything. The reply is never labelled as Gemini's.
     */
    suspend fun showOwnView(turn: Turn?, question: SemanticRequest, categories: List<Category>, text: String, now: Long, result: RouteResult, again: Boolean = false): Boolean {
        val local = result.copy(source = IntentSource.ON_DEVICE, cloudUsed = false, cloudFallbackReason = result.cloudFallbackReason ?: UnavailableReason.INVALID_REPLY.takeIf { result.cloudUsed })
        // A report on what changed does answer "why", but not "how do I".
        if (turn != null && turn !is Turn.Question && Ask.FIND_CAUSE in question.asks) {
            turns.handle(turn, categories, now, local, text)
            return true
        }
        val plan = AdvicePlan.local(question)
        val advised = advised(plan, question, text, now, again)
        if (advised.answer.status == ReplyStatus.NO_DATA) {
            if (turn == null) return false
            turns.handle(turn, categories, now, local, text)
            return true
        }
        // Said only when it helps the user decide what to do next. Other failures are explained behind the label.
        val notice = when (local.cloudFallbackReason) {
            UnavailableReason.OFFLINE -> "Hiện chưa có kết nối mạng nên đây là phần mình tự xem trên máy."
            UnavailableReason.QUOTA_EXCEEDED, UnavailableReason.TOKEN_BUDGET -> "Bạn đã dùng hết lượt Gemini hôm nay nên đây là phần mình tự xem trên máy."
            else -> null
        }
        given = given + advised.used.mapNotNull { it.strategy }
        rememberAdvice(advised, question, plan)
        session.append(if (notice == null) advised.answer else advised.answer.copy(text = advised.answer.text + "\n\n" + notice, cards = emptyList(), status = ReplyStatus.CLOUD_UNAVAILABLE), local)
        return true
    }

    private companion object {
        val PERCENT = Regex("""\d\s*%|\d\s*phan tram""")
    }
}
