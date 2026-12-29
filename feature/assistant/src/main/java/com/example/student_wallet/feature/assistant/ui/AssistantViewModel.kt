package com.example.student_wallet.feature.assistant.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.student_wallet.core.data.locale.AppLocaleRuntime
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.AppLanguage
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.repository.LedgerOperations
import com.example.student_wallet.core.domain.repository.SettingsRepository
import com.example.student_wallet.core.domain.repository.TransactionEditor
import com.example.student_wallet.core.domain.repository.TransactionRepository
import com.example.student_wallet.feature.assistant.AppDestination
import com.example.student_wallet.feature.assistant.AppPlace
import com.example.student_wallet.feature.assistant.AssistantHost
import com.example.student_wallet.feature.assistant.R
import com.example.student_wallet.feature.assistant.data.AssistantPreferences
import com.example.student_wallet.feature.assistant.data.ReportedMessage
import com.example.student_wallet.feature.assistant.data.rules.CategoryKeywordMatcher
import com.example.student_wallet.feature.assistant.data.rules.FoldedText
import com.example.student_wallet.feature.assistant.data.rules.takeSafeChars
import com.example.student_wallet.feature.assistant.data.rules.VietnameseAmountParser
import com.example.student_wallet.feature.assistant.domain.ActionRequests
import com.example.student_wallet.feature.assistant.domain.AdviceMemory
import com.example.student_wallet.feature.assistant.domain.AdvicePlan
import com.example.student_wallet.feature.assistant.domain.AdviceTool
import com.example.student_wallet.feature.assistant.domain.AfterBillsAllowanceParser
import com.example.student_wallet.feature.assistant.domain.AnalysisKind
import com.example.student_wallet.feature.assistant.domain.answer.AnswerCard
import com.example.student_wallet.feature.assistant.domain.answer.AnswerEngine
import com.example.student_wallet.feature.assistant.domain.answer.AssistantAnswer
import com.example.student_wallet.feature.assistant.domain.answer.ReplyStatus
import com.example.student_wallet.feature.assistant.domain.AssistantIntent
import com.example.student_wallet.feature.assistant.domain.CloudAccess
import com.example.student_wallet.feature.assistant.domain.CloudInputGuard
import com.example.student_wallet.feature.assistant.domain.CloudLimits
import com.example.student_wallet.feature.assistant.domain.Concept
import com.example.student_wallet.feature.assistant.domain.ContextHint
import com.example.student_wallet.feature.assistant.domain.ConversationContext
import com.example.student_wallet.feature.assistant.domain.ConversationResolver
import com.example.student_wallet.feature.assistant.domain.DialogueControl
import com.example.student_wallet.feature.assistant.domain.EntryDay
import com.example.student_wallet.feature.assistant.domain.FinancialInsightEngine
import com.example.student_wallet.feature.assistant.domain.GuidedRequest
import com.example.student_wallet.feature.assistant.domain.IntentRouter
import com.example.student_wallet.feature.assistant.domain.IntentSource
import com.example.student_wallet.feature.assistant.domain.LocalAssistantHelp
import com.example.student_wallet.feature.assistant.domain.ParseContext
import com.example.student_wallet.feature.assistant.domain.Period
import com.example.student_wallet.feature.assistant.domain.RouteResult
import com.example.student_wallet.feature.assistant.domain.SemanticFrame
import com.example.student_wallet.feature.assistant.domain.SemanticRequest
import com.example.student_wallet.feature.assistant.domain.SentencePurpose
import com.example.student_wallet.feature.assistant.domain.Topic
import com.example.student_wallet.feature.assistant.domain.TopicSwitch
import com.example.student_wallet.feature.assistant.domain.Turn
import com.example.student_wallet.feature.assistant.domain.UnavailableReason
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal const val DRAFT_CATEGORY_REQUIRED = "Vui lòng chọn danh mục."

class AssistantViewModel(
    private val transactionRepository: TransactionRepository,
    transactionEditor: TransactionEditor,
    private val settingsRepository: SettingsRepository,
    private val router: IntentRouter,
    answerEngine: AnswerEngine,
    private val preferences: AssistantPreferences,
    private val clock: () -> Long,
    private val zoneId: ZoneId,
    limits: () -> CloudLimits = { CloudLimits() },
    private val ledger: LedgerOperations? = null,
    private val insights: FinancialInsightEngine? = null,
    /** Whether this copy of the app is set up for Gemini and it is not switched off for everyone. */
    cloudConfigured: () -> Boolean = { true },
    online: () -> Boolean = { true },
    computeDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val allowanceStrings: AllowanceStrings = DefaultAllowanceStrings,
) : ViewModel() {
    /** Shared by the parts below. Everything a user can do comes in through [onIntent] and is handed to one of them. */
    internal val session = ChatSession(settingsRepository, transactionRepository, viewModelScope, clock, zoneId, hasInsights = insights != null, computeDispatcher = computeDispatcher)
    private val usage = GeminiUsage(session, preferences, limits, cloudConfigured, online)
    private val drafts = DraftActions(session, transactionRepository, settingsRepository, ledger, insights)
    private val editor = DraftEditor(session, drafts, transactionRepository, transactionEditor, ledger)
    private val turns = TurnReplies(session, drafts, editor, transactionRepository, settingsRepository, router, answerEngine, ledger, insights, allowanceStrings)
    private val advice = AdviceReplies(session, usage, turns, settingsRepository, router, ledger, insights)
    private val ledgerQuestion = LedgerQuestion(session, usage, transactionRepository, settingsRepository, router, insights)

    val uiState: StateFlow<AssistantUiState> = session.uiState
    val effects = session.effects.receiveAsFlow()

    /** Called by whichever screen shows the chat. One chat serves the sheet over the wallet and the full screen. */
    internal fun connect(host: AssistantHost) {
        session.places = host.places
        session.dailySafe = host.dailySafe
        session.dailySafeAfterBills = host.dailySafeAfterBills
        session.scope.launch { usage.refresh() }
    }

    /** The categories the memory was built on; another set means another ledger. */
    private var knownCategories: Map<Long, String> = emptyMap()

    private fun clearChat() {
        if (session.state.value.isThinking || session.state.value.draft?.isSaving == true) return
        session.conversation = ConversationContext()
        advice.given = emptySet()
        session.reasoning = ""
        session.question = null
        turns.gapNoted = false
        session.cleared += session.state.value.messages.map { it.id }
        session.state.update { it.copy(messages = listOf(session.chatMessage(ChatRole.ASSISTANT, AssistantDefaults.WELCOME_TEXT)), suggestions = AssistantDefaults.SUGGESTIONS, draft = null, canUndo = false, input = "") }
    }

    init {
        session.scope.launch { usage.refresh() }
    }

    fun onIntent(intent: AssistantUiIntent) {
        if (session.state.value.busyMessage != null) return
        if (session.state.value.isThinking && (intent is AssistantUiIntent.SaveBatch || intent is AssistantUiIntent.EditRow ||
                intent is AssistantUiIntent.RemoveRow || intent is AssistantUiIntent.OpenDraft || intent is AssistantUiIntent.CancelDraft)) return
        when (intent) {
            is AssistantUiIntent.EditRow -> editor.editRow(intent.id, intent.index)
            is AssistantUiIntent.RemoveRow -> drafts.removeRow(intent.id, intent.index)
            is AssistantUiIntent.SaveBatch -> drafts.saveBatch(intent.id, intent.seen)
            is AssistantUiIntent.CancelDraft -> drafts.cancel(intent.id)
            is AssistantUiIntent.ApplyPlan -> drafts.applyPlan(intent)
            is AssistantUiIntent.ShareTaskLabel -> session.state.update { it.copy(shareTaskLabel = intent.allow && it.cloudConsent == true) }
            // Turning Gemini on shows what is sent first; turning it off takes effect at once.
            is AssistantUiIntent.SetConsent -> if (intent.allow) session.state.update { it.copy(showConsentDialog = true) } else session.scope.launch {
                session.state.update { it.copy(shareTaskLabel = false) }
                try {
                    preferences.setCloudConsent(false)
                    usage.refresh()
                } catch (e: java.io.IOException) {
                    session.effects.trySend(AssistantEffect.ShowSnackbar("Chưa cập nhật được lựa chọn Gemini."))
                }
            }
            AssistantUiIntent.ClearChat -> clearChat()
            is AssistantUiIntent.OpenPlace -> if (intent.destination.place in session.places) session.effects.trySend(AssistantEffect.Open(intent.destination))
            is AssistantUiIntent.UpdateInput -> session.state.update { it.copy(input = intent.text) }
            is AssistantUiIntent.SendMessage -> send(intent.text)
            is AssistantUiIntent.SuggestionClicked -> send(intent.text, localOnly = true)
            AssistantUiIntent.OpenMealSuggestions ->
                openMeals(AssistantDefaults.DEFAULT_MEAL_BUDGET)
            AssistantUiIntent.DismissMealSuggestions -> session.state.update { it.copy(mealBudget = null) }
            is AssistantUiIntent.VoiceResult -> intent.text?.takeIf { it.isNotBlank() }?.let(::send)
            is AssistantUiIntent.VoiceAvailabilityChanged ->
                session.state.update { it.copy(voiceAvailable = intent.available) }
            is AssistantUiIntent.ConsentAnswered -> onConsentAnswered(intent.granted)
            is AssistantUiIntent.ReportMessage -> report(intent.messageId)
            is AssistantUiIntent.AskGemini -> ledgerQuestion.start(intent.messageId)
            is AssistantUiIntent.OpenDraft -> editor.open(intent.messageId, intent.draft)
            is AssistantUiIntent.StartExpense -> editor.startExpense(intent.categoryName, intent.note)
            is AssistantUiIntent.UpdateDraftAmount -> editor.update {
                it.copy(amountText = intent.text, error = null)
            }
            is AssistantUiIntent.UpdateDraftType -> editor.update { draft ->
                if (draft.type == intent.type) {
                    draft
                } else {
                    draft.copy(
                        type = intent.type,
                        categoryId = null,
                        error = null,
                    )
                }
            }
            is AssistantUiIntent.UpdateDraftCategory -> editor.update { it.copy(categoryId = intent.categoryId, error = null) }
            is AssistantUiIntent.UpdateDraftNote -> editor.update { it.copy(note = intent.note.takeSafeChars(MAX_NOTE_LENGTH)) }
            is AssistantUiIntent.UpdateDraftPaymentMethod -> editor.update { it.copy(paymentMethod = intent.method) }
            AssistantUiIntent.ConfirmDraft -> editor.confirm()
            AssistantUiIntent.DismissDraft -> session.state.update {
                if (it.draft?.isSaving == true) it else it.copy(draft = null)
            }
        }
    }

    private fun send(rawText: String, localOnly: Boolean = false) {
        val text = rawText.trim()
        val state = session.state.value
        if (text.isEmpty() || state.isThinking || state.showConsentDialog || state.draft?.isSaving == true) return
        val guidance = when (CloudInputGuard.blockReason(text)) {
            UnavailableReason.SENSITIVE ->
                "Câu hỏi có thể chứa thông tin riêng tư. Bạn hãy bỏ thông tin đó rồi hỏi lại nhé."
            UnavailableReason.INVALID_INPUT -> if (text.length > CloudInputGuard.MAX_CHARS) {
                "Bạn hãy rút gọn câu hỏi xuống tối đa ${CloudInputGuard.MAX_CHARS} ký tự rồi gửi lại nhé."
            } else {
                "Bạn hãy viết thành một câu hỏi rõ ràng, ví dụ ‘Chi tiêu tháng này’."
            }
            else -> null
        }
        if (guidance != null) {
            session.state.update {
                val messages = if (it.messages.lastOrNull()?.text == guidance) {
                    it.messages
                } else {
                    it.messages + session.chatMessage(ChatRole.ASSISTANT, guidance).copy(status = ReplyStatus.BLOCKED)
                }
                it.copy(input = "", messages = messages)
            }
            return
        }
        session.expireIfIdle()
        if (MEAL_REQUEST.containsMatchIn(FoldedText.fold(text))) {
            val budget = VietnameseAmountParser.parse(text) ?: AssistantDefaults.DEFAULT_MEAL_BUDGET
            session.state.update { it.copy(input = "") }
            openMeals(budget)
            return
        }
        val previous = state.messages.lastOrNull { it.role == ChatRole.USER }
        if (previous != null && previous.text == text &&
            session.clock() - previous.timestampEpochMillis in 0L until REPEAT_WINDOW_MILLIS
        ) return
        val userMessage = session.chatMessage(ChatRole.USER, text)
        // "Tạm dừng chuyện chia tiền, ghi bánh cuốn 37k": from here on only what the user turned to is read. Drafts stay.
        val turnedTo = TopicSwitch.rest(rawText.trim())
        if (turnedTo != null) session.remember(session.conversation.left().copy(advice = null))
        val asked = turnedTo ?: text
        if (asked.isEmpty()) {
            session.state.update { it.copy(input = "", messages = it.messages + userMessage + session.chatMessage(ChatRole.ASSISTANT, "Ok, để chuyện đó sau. " + DialogueControl.waiting(session.conversation.screen(), session.pendingRows()), IntentSource.ON_DEVICE).copy(status = ReplyStatus.ASKED)) }
            return
        }
        val names = session.categoriesState.value?.takeIf { it.isNotEmpty() }?.map { it.name }
        val frame = SemanticFrame(asked, names ?: CategoryKeywordMatcher.STANDARD, session.clock(), session.zoneId)
        val evidence = frame.evidence().joinToString(",")
        session.wantsOpinion = frame.advice || frame.why || frame.judgement
        val purpose = SentencePurpose(asked, names ?: CategoryKeywordMatcher.STANDARD).purpose
        session.reasoning = "[$evidence] $purpose"
        session.question = asked.takeIf { !frame.hasAmount && !frame.worldly && !CloudInputGuard.isInjection(asked) && !CloudInputGuard.isClearlyOutOfScope(asked) &&
            (frame.finance || frame.periods.isNotEmpty() || CloudInputGuard.isFinanceRequest(asked, names ?: CategoryKeywordMatcher.STANDARD) || SemanticRequest.mayBeAboutMoney(asked, frame)) }
        // "Ba triệu", "thôi bỏ đi": an answer to this conversation is never a request for help or a transfer.
        val inContext = names != null && ConversationResolver.contextual(asked, session.conversation.copy(now = session.clock(), zone = session.zoneId), session.categoriesState.value.orEmpty(), session.pendingRows()) != null
        val afterBillsAllowance = !inContext && AfterBillsAllowanceParser.isAfterBillsAllowanceQuestion(asked)
        if (afterBillsAllowance) session.question = null
        val helpReply = if (inContext || afterBillsAllowance) null else (if (names == null) ActionRequests.answer(asked) else ActionRequests.answer(asked, names))?.let { session.chatMessage(ChatRole.ASSISTANT, it, IntentSource.ON_DEVICE).copy(status = ReplyStatus.NOT_SUPPORTED, trace = "${session.reasoning} -> action") }
            ?: (if (names == null) LocalAssistantHelp.answer(asked) else LocalAssistantHelp.answer(asked, names, session.clock(), session.zoneId))
                ?.takeUnless { session.conversation.planning }?.let { session.chatMessage(ChatRole.ASSISTANT, it, IntentSource.ON_DEVICE).copy(trace = "${session.reasoning} -> help") }
        val safeToSpend = !afterBillsAllowance && session.dailySafe != null && !inContext && DAILY_SAFE.containsMatchIn(FoldedText.fold(asked))
        val shownHelp = helpReply.takeUnless { safeToSpend }?.let { led(asked, it) }
        session.state.update {
            it.copy(
                input = "",
                isThinking = shownHelp == null,
                messages = it.messages + listOfNotNull(userMessage, shownHelp?.first),
            )
        }
        shownHelp?.second?.let { session.effects.trySend(AssistantEffect.Open(it)) }
        if (afterBillsAllowance) {
            session.reasoning += " -> daily safe after bills"
            session.scope.launch {
                try {
                    turns.handle(
                        Turn.Analysis(AnalysisKind.ALLOWANCE, Period.Today, afterRecurringBills = true),
                        session.categoriesState.value.orEmpty(),
                        session.clock(),
                        said = asked,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    val language = runCatching { settingsRepository.observeSettings().first().language }
                        .getOrDefault(AppLanguage.SYSTEM)
                        .let { if (it == AppLanguage.SYSTEM) AppLocaleRuntime.currentLanguage else it }
                    session.append(
                        AssistantAnswer(
                            allowanceStrings.format(language, R.string.assistant_allowance_after_bills_error),
                            status = ReplyStatus.FAILED,
                        ),
                        RouteResult(AssistantIntent.Help, IntentSource.ON_DEVICE),
                    )
                } finally {
                    session.state.update { it.copy(isThinking = false) }
                }
            }
        } else if (safeToSpend) {
            session.reasoning += " -> daily safe"
            session.scope.launch {
                try {
                    turns.handle(Turn.Analysis(AnalysisKind.ALLOWANCE, Period.Today), session.categoriesState.value.orEmpty(), session.clock(), said = asked)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    session.append(
                        AssistantAnswer("Mình chưa kiểm tra được mức chi an toàn lúc này. Bạn thử lại nhé.", status = ReplyStatus.FAILED),
                        RouteResult(AssistantIntent.Help, IntentSource.ON_DEVICE),
                    )
                } finally {
                    session.state.update { it.copy(isThinking = false) }
                }
            }
        } else if (helpReply == null) {
            session.scope.launch { process(asked, if (localOnly) CloudAccess.LOCAL_ONLY else null) }
        }
    }

    /**
     * [help] with a button to the screen it talks about, and that screen itself when the user ordered to go there. Without such
     * a screen in the app around it the reply stays a description of the way.
     */
    private fun led(asked: String, help: ChatMessage): Pair<ChatMessage, AppDestination?> {
        val (destination, order) = ActionRequests.destination(asked, help.text)
            ?: (AppDestination(AppPlace.BUDGET) to false).takeIf { "Ngân sách" in help.text && help.status != ReplyStatus.NOT_SUPPORTED }
            ?: (AppDestination(AppPlace.QR_SCAN) to false).takeIf { "Quét QR thanh toán" in help.text }
            ?: session.mentioned(help.text)?.let { AppDestination(it) to false }
            ?: return help to null
        if (destination.place !in session.places) return help to null
        val amount = destination.amount?.let { MoneyFormatter.format(it, session.currency) }
        val text = if (!order) help.text else when (destination.place) {
            AppPlace.SCANNER -> "Mình mở phần quét nhé."
            AppPlace.RECEIPT_CAPTURE -> "Mình mở máy quét hóa đơn. Chụp xong bạn xem lại số tiền rồi mới lưu."
            AppPlace.QR_SCAN -> "Mình mở phần quét QR. Quét xong bạn kiểm tra lại, ứng dụng chỉ ghi sổ chứ không chuyển tiền."
            AppPlace.RECEIPT_LIBRARY -> "Mình mở thư viện hóa đơn nhé."
            AppPlace.PAYMENT_REQUEST -> "Mình mở phần Thu nợ bằng QR" + when {
                amount != null && destination.note != null -> ", đã điền $amount và nội dung “${destination.note}”. Bạn thêm tên người trả"
                amount != null -> ", đã điền $amount. Bạn thêm tên người trả và nội dung"
                destination.note != null -> ", đã điền nội dung “${destination.note}”. Bạn nhập số tiền và tên người trả"
                else -> ". Bạn nhập số tiền và tên người trả"
            } + ", sửa nếu cần rồi mới tạo mã. Mình chưa tạo mã và chưa ghi gì vào sổ."
            AppPlace.BUDGET -> "Mình mở Ngân sách nhé."
            AppPlace.GROUP -> "Mình mở tab Nhóm nhé."
            AppPlace.TRANSACTIONS -> "Mình mở tab Giao dịch nhé."
        }
        return help.copy(text = text, status = if (order) ReplyStatus.ANSWERED else help.status, cards = listOf(AnswerCard.OpenPlace(destination))) to destination.takeIf { order }
    }

    private suspend fun process(typed: String, cloudAccess: CloudAccess? = null) {
        try {
            val categories = transactionRepository.observeCategories().first()
            val now = session.clock()
            val text = EntryDay.expand(typed, now, session.zoneId, categories.map { it.name }, editing = session.pendingRows().isNotEmpty())
            val ids = categories.associate { it.id to it.name }
            if (knownCategories.any { (id, name) -> ids[id] != name }) session.forget()
            knownCategories = ids
            val turn = ConversationResolver.resolve(text, session.conversation.copy(now = now, zone = session.zoneId), categories, session.pendingRows())
            val frame = SemanticFrame(text, categories.map { it.name }, now, session.zoneId)
            // A suggestion the user tapped was written for the device, so it is never sent anywhere.
            // "Giờ góp ý cho mình một việc" right after figures is about those figures.
            val contextual = turn == null && cloudAccess != CloudAccess.LOCAL_ONLY && insights != null && frame.advice && !frame.hasAmount && !frame.worldly && frame.expenseCategory == null &&
                (session.conversation.topic == Topic.LEDGER || session.conversation.topic == Topic.SCENARIO) && !SemanticRequest.isOpen(text, frame) && !SemanticRequest.aboutSomethingElse(text) && frame.unexplained.size < 3
            // "Nhưng mình không giảm tiền ăn được", "cách khác?" after a goal or a plan: neither a new figure nor another subject.
            val towards = turn == null && !contextual && cloudAccess != CloudAccess.LOCAL_ONLY && insights != null && !frame.hasAmount && !frame.worldly && (session.conversation.topic == Topic.GOAL || session.conversation.topic == Topic.PLANNING) &&
                !SemanticRequest.isOpen(text, frame) && !SemanticRequest.aboutSomethingElse(text) && frame.unexplained.size < 3 && SemanticRequest.of(text, frame).let { frame.advice || it.untouched.isNotEmpty() || it.avoid.isNotEmpty() }
            // Whatever comes right after advice and is no request of its own goes on about it: "nghe khó ghê, lúc bận thì sao?"
            val after = session.conversation.advice.takeIf { turn == null && !contextual && cloudAccess != CloudAccess.LOCAL_ONLY && insights != null && (it?.plan?.asks == true || !SemanticRequest.isOpen(text, frame)) && advice.continuesAdvice(text, frame) }
            val beyond = turn != null && cloudAccess != CloudAccess.LOCAL_ONLY && insights != null && SemanticRequest.beyond(text, frame, turn, session.conversation)
            val stated = session.conversation.advice?.stated
            if (turn is Turn.Question && turn.context.planning && turn.context.income == null && stated != null) turn.context.saving?.let { saving ->
                session.reasoning += " -> stated"
                return session.append(advice.fromStated(stated, saving), RouteResult(AssistantIntent.Unknown(text), IntentSource.ON_DEVICE))
            }
            if (turn is Turn.Rethink) return advice.rethink(turn, frame, categories, text, now, cloudAccess)
            if (turn != null && !beyond) {
                session.reasoning += " -> " + turns.describe(turn)
                turns.handle(turn, categories, now, said = text)
                return
            }
            val hint = if (!session.state.value.shareTaskLabel) null else when {
                session.conversation.topic == Topic.PLANNING -> ContextHint.BUDGET
                session.conversation.topic == Topic.DRAFT -> ContextHint.DRAFT
                session.conversation.lastQuery is AssistantIntent.SpendingQuery ->
                    if ((session.conversation.lastQuery as AssistantIntent.SpendingQuery).type == TransactionType.INCOME) ContextHint.INCOME else ContextHint.SPENDING
                else -> null
            }
            val context = ParseContext(
                categoryNames = categories.map { it.name },
                nowEpochMillis = now,
                zoneId = session.zoneId,
                hint = hint,
            )
            val question = SemanticRequest.of(text, frame).supposing(text).let { if (it.concepts.isEmpty() && contextual) it.copy(concepts = setOf(Concept.SPENDING)).let { asked -> session.conversation.advice?.request?.wishesFor(asked) ?: asked } else if (towards) it.towardsSaving() else after?.request?.continued(it) ?: it }
            if (contextual) {
                context.request = question
                // What was to stay in the advice before still stays: "vậy nên bắt đầu từ đâu?" changes the question, not the wish.
                // The sentence only says "góp ý đi"; what about has to come from the figures just shown.
                context.before = AdviceMemory(question.copy(categories = listOfNotNull(session.conversation.subject?.category ?: session.conversation.subject?.referent) - question.untouched))
            }
            if (towards) context.request = question
            if (after != null) context.before = after
            if (beyond && question.needsLedger) {
                // Nothing to judge or explain yet: say so without spending a request on it.
                val evidence = requireNotNull(insights).evidence(listOf(AdviceTool.CASH_FLOW), advice.adviceRange(question, null), now, session.zoneId)
                if (evidence.expense == 0L) return advice.showAdvice(AdvicePlan.local(question), question, text, now, RouteResult(AssistantIntent.Unknown(text), IntentSource.ON_DEVICE))
            }
            val access = suspend {
                val access = cloudAccess ?: usage.access()
                if (access == CloudAccess.ALLOWED) session.state.update { it.copy(isUsingCloud = true) }
                access
            }
            val result = if (beyond || contextual || towards || after != null) router.advise(text, context, access) else router.route(text, context, access)
            session.reasoning += " -> ${result.source} ${result.intent::class.simpleName}" + result.cloudFallbackReason?.let { " ($it)" }.orEmpty()
            if (result.needsConsent) {
                session.pendingConsentText = text
                session.state.update { it.copy(isThinking = false, showConsentDialog = true) }
                return
            }
            (result.intent as? AdvicePlan)?.let { return advice.showAdvice(it, question, text, now, result) }
            val undecided = result.intent is AssistantIntent.Unknown && result.cloudFallbackReason != UnavailableReason.UNFAITHFUL && (beyond || contextual || towards || after != null || result.cloudUsed || describeCloudProblem(result) != null || result.cloudFallbackReason == UnavailableReason.NOT_CONSENTED || result.cloudFallbackReason == UnavailableReason.DISABLED)
            // Without Gemini the ledger still has something to say about most open questions.
            if (undecided && insights != null && advice.showOwnView(turn, question, categories, text, now, result)) return
            val financialTurn = when (val intent = result.intent) {
                is GuidedRequest -> intent.turn
                is AssistantIntent.Report -> Turn.Analysis(intent.kind, intent.period)
                AssistantIntent.PlanBudget -> Turn.Question("Thu nhập dự kiến tháng tới là bao nhiêu?", ConversationContext(planning = true))
                else -> null
            }
            if (financialTurn != null) {
                turns.handle(financialTurn, categories, now, result, text)
                return
            }
            val drafts = session.pendingRows()
            val notUnderstood = result.intent is AssistantIntent.Unknown && result.source == IntentSource.ON_DEVICE && session.conversation.topic != Topic.NONE
            session.remember(session.conversation.after(result.intent))
            val answer = describeCloudProblem(result) ?: if (notUnderstood) AssistantAnswer("Mình chưa hiểu câu này, mình chỉ hỗ trợ chuyện thu chi. " + DialogueControl.waiting(session.conversation, drafts), status = ReplyStatus.NOT_UNDERSTOOD)
                else turns.askForCategory(turns.buildAnswer(result.intent, categories, now), categories)
            session.append(turns.noteGap(answer), result)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            session.state.update {
                it.copy(
                    isThinking = false,
                    messages = it.messages + session.chatMessage(
                        ChatRole.ASSISTANT,
                        "Xin lỗi, mình chưa xử lý được câu này. Bạn thử hỏi lại nhé.",
                    ).copy(status = ReplyStatus.FAILED),
                )
            }
        } finally {
            session.state.update { it.copy(isUsingCloud = false) }
            usage.refresh()
        }
    }

    private fun openMeals(budget: Long) {
        session.state.update { it.copy(mealBudget = budget) }
        session.scope.launch {
            try {
                val history = ledger?.between(session.clock() - 90L * 86_400_000, session.clock()).orEmpty()
                val meals = history.filter {
                    it.type == TransactionType.EXPENSE && it.categoryName == "Ăn uống" &&
                        it.note.length in 2..38 && CloudInputGuard.blockReason(it.note) == null
                }.groupBy { it.note }.entries.sortedByDescending { it.value.size }.take(10)
                    .map { (note, rows) -> note to rows.map { it.amount }.sorted()[rows.size / 2] }
                session.state.update { it.copy(recentMeals = meals) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The built-in menu remains available when the ledger cannot be read.
            }
        }
    }

    private fun onConsentAnswered(granted: Boolean) {
        if (!session.state.value.showConsentDialog) return
        val pending = session.pendingConsentText
        session.pendingConsentText = null
        val asked = ledgerQuestion.pending
        ledgerQuestion.pending = null
        // Refused: the reply of the device is still there, and so is the button.
        session.state.update { it.copy(showConsentDialog = false, isThinking = pending != null || asked != null && granted) }
        session.scope.launch {
            val access = try {
                preferences.setCloudConsent(granted)
                if (granted) CloudAccess.ALLOWED else CloudAccess.DECLINED
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                session.effects.trySend(AssistantEffect.ShowSnackbar("Chưa lưu được lựa chọn Gemini. Mình sẽ tiếp tục trên máy."))
                CloudAccess.DECLINED
            }
            // Opened from the settings, there is no question waiting.
            val question = asked?.takeIf { access == CloudAccess.ALLOWED }?.let { id -> session.state.value.messages.firstOrNull { it.id == id }?.question }
            when {
                pending != null -> process(pending, access)
                question != null -> ledgerQuestion.ask(requireNotNull(asked), question)
                else -> {
                    session.state.update { it.copy(isThinking = false) }
                    usage.refresh()
                }
            }
        }
    }

    private fun report(messageId: String) {
        val messages = session.state.value.messages
        val index = messages.indexOfFirst { it.id == messageId }
        if (index < 0) return
        val message = messages[index]
        if (message.role != ChatRole.ASSISTANT || message.source == null) return
        val question = messages.subList(0, index).lastOrNull { it.role == ChatRole.USER }?.text
            ?.let(CloudInputGuard::mask)
        val answer = CloudInputGuard.mask(message.text)
        val text = if (question != null) "Hỏi: $question\nĐáp: $answer" else answer
        session.scope.launch {
            try {
                preferences.addReport(ReportedMessage(id = message.id, text = text, timestampEpochMillis = session.clock()))
                session.effects.send(AssistantEffect.ShowSnackbar("Cảm ơn bạn đã báo cáo"))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                session.effects.trySend(AssistantEffect.ShowSnackbar("Chưa gửi được báo cáo. Bạn thử lại nhé."))
            }
        }
    }

    private companion object {
        val MEAL_REQUEST = Regex("""^(?:(?:hay|ban|giup minh)\s+)*(?:goi y (?:mon|bua|do an)|(?:hom nay |toi nay |trua nay )?an gi|nen an gi (?:voi|tam|khoang|duoi|trua nay|toi nay|hom nay))\b""")
        val DAILY_SAFE = Regex("""\b(?:muc chi an toan|chi an toan|an toan moi ngay|moi ngay (?:nen|duoc|con duoc) (?:chi|tieu|xai))\b""")
        const val MAX_NOTE_LENGTH = 200
        const val REPEAT_WINDOW_MILLIS = 1_200L
    }
}
