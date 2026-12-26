package com.example.student_wallet.feature.assistant.ui

import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.repository.SettingsRepository
import com.example.student_wallet.core.domain.repository.TransactionRepository
import com.example.student_wallet.feature.assistant.domain.AssistantIntent
import com.example.student_wallet.feature.assistant.domain.CloudAccess
import com.example.student_wallet.feature.assistant.domain.FinancialInsightEngine
import com.example.student_wallet.feature.assistant.domain.IntentRouter
import com.example.student_wallet.feature.assistant.domain.IntentSource
import com.example.student_wallet.feature.assistant.domain.LedgerBrief
import com.example.student_wallet.feature.assistant.domain.LedgerOutcome
import com.example.student_wallet.feature.assistant.domain.LedgerReply
import com.example.student_wallet.feature.assistant.domain.Metric
import com.example.student_wallet.feature.assistant.domain.ParseContext
import com.example.student_wallet.feature.assistant.domain.RouteResult
import com.example.student_wallet.feature.assistant.domain.SemanticFrame
import com.example.student_wallet.feature.assistant.domain.answer.AnswerCard
import com.example.student_wallet.feature.assistant.domain.answer.AssistantAnswer
import com.example.student_wallet.feature.assistant.domain.answer.ReplyStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** "Hỏi Gemini" under a reply: the same question again, read by Gemini together with the totals of the ledger. */
internal class LedgerQuestion(
    private val session: ChatSession,
    private val usage: GeminiUsage,
    private val transactionRepository: TransactionRepository,
    private val settingsRepository: SettingsRepository,
    private val router: IntentRouter,
    private val insights: FinancialInsightEngine?,
) {
    /** The reply whose question waits for the same consent. */
    var pending: String? = null

    fun start(messageId: String) {
        val state = session.state.value
        val asked = state.messages.firstOrNull { it.id == messageId }?.question ?: return
        if (state.isThinking || state.showConsentDialog || state.draft?.isSaving == true) return
        session.state.update { it.copy(isThinking = true) }
        session.scope.launch { ask(messageId, asked) }
    }

    /** The question again, this time read by Gemini together with the totals. The reply of the device stays above. */
    suspend fun ask(messageId: String, asked: String) {
        fun fail(text: String, detail: String? = null) = session.append(AssistantAnswer(text, status = ReplyStatus.CLOUD_UNAVAILABLE), RouteResult(AssistantIntent.Unknown(asked), IntentSource.ON_DEVICE), detail ?: "Câu trả lời trên máy ở trên vẫn dùng được.")
        session.question = null
        session.reasoning = "tap -> ledger question"
        try {
            val now = session.clock()
            val categories = transactionRepository.observeCategories().first()
            val names = categories.map { it.name }
            val money = settingsRepository.observeSettings().first().currency.let { currency -> { amount: Long -> MoneyFormatter.format(amount, currency) } }
            val safe = try { session.dailySafe?.invoke() } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
            val brief: LedgerBrief = kotlinx.coroutines.withContext(session.computeDispatcher) { requireNotNull(insights).brief(now, session.zoneId, SemanticFrame(asked, names, now, session.zoneId).period, safe) }
            val outcome = router.askLedger(asked, ParseContext(categoryNames = names, nowEpochMillis = now, zoneId = session.zoneId), brief) {
                usage.access().also { access -> if (access == CloudAccess.ALLOWED) session.state.update { it.copy(isUsingCloud = true) } }
            }
            if (outcome is LedgerOutcome.Unavailable && outcome.needsConsent) {
                pending = messageId
                session.state.update { it.copy(isThinking = false, showConsentDialog = true) }
                return
            }
            // One question, one reply: the button goes once it was used.
            session.state.update { state -> state.copy(messages = state.messages.map { if (it.id == messageId) it.copy(question = null) else it }) }
            when (outcome) {
                is LedgerOutcome.Written -> {
                    val reply = LedgerReply.read(outcome.text, brief, asked, money)
                    if (reply == null) return fail("Câu trả lời của Gemini không khớp với sổ nên mình không hiện. Bạn xem câu trả lời trên máy ở trên nhé.", "Gemini đã phản hồi nhưng có chỗ không khớp với sổ. Câu này vẫn được tính một lượt.")
                    val rows = reply.figures.filter { it.unit == com.example.student_wallet.feature.assistant.domain.BriefFigure.Unit.MONEY }.map { Metric(it.label, it.value) }
                    session.append(AssistantAnswer(reply.text, if (rows.isEmpty()) emptyList() else listOf(AnswerCard.Analysis("Số theo sổ", rows))), RouteResult(AssistantIntent.Unknown(asked), IntentSource.CLOUD_AND_LEDGER, cloudUsed = true),
                        "Gemini đọc câu hỏi cùng số tổng hợp của sổ rồi viết câu trả lời, nên có thể hiểu sai ý. Số tiền do ứng dụng điền từ sổ. Ghi chú, tên và từng giao dịch không được gửi.")
                }
                is LedgerOutcome.NotInLedger -> session.append(AssistantAnswer(LedgerReply.read(outcome.text, brief, asked, money)?.text ?: "Số tổng hợp của sổ không có phần này. Bạn mở tab Giao dịch để xem từng khoản nhé.", status = ReplyStatus.NO_DATA),
                    RouteResult(AssistantIntent.Unknown(asked), IntentSource.CLOUD_AND_LEDGER, cloudUsed = true), "Gemini chỉ được xem tổng thu, tổng chi, từng nhóm và ngân sách. Câu này vẫn được tính một lượt.")
                LedgerOutcome.OffTopic -> session.append(AssistantAnswer("Câu này không hỏi về thu chi nên mình không trả lời từ sổ được. Bạn thử hỏi về tiền thu, tiền chi hoặc ngân sách nhé.", status = ReplyStatus.NOT_SUPPORTED),
                    RouteResult(AssistantIntent.Unknown(asked), IntentSource.CLOUD_AND_LEDGER, cloudUsed = true), "Gemini đã đọc câu hỏi và thấy không liên quan tới thu chi. Câu này vẫn được tính một lượt.")
                is LedgerOutcome.Unavailable -> RouteResult(AssistantIntent.Unknown(asked), IntentSource.ON_DEVICE, cloudFallbackReason = outcome.reason).let { result ->
                    fail(describeCloudProblem(result)?.text ?: "Chưa hỏi được Gemini. Bạn xem câu trả lời trên máy ở trên nhé.", describeRoutingDetail(result))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            fail("Chưa hỏi được Gemini. Bạn xem câu trả lời trên máy ở trên nhé.")
        } finally {
            session.state.update { it.copy(isUsingCloud = false) }
            usage.refresh()
        }
    }
}
