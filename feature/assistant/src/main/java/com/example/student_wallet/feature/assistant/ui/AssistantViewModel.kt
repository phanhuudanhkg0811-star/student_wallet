package com.example.student_wallet.feature.assistant.ui

import com.example.student_wallet.core.domain.repository.LedgerOperations
import com.example.student_wallet.feature.assistant.domain.ConversationContext
import com.example.student_wallet.feature.assistant.domain.Topic
import com.example.student_wallet.feature.assistant.domain.Hold
import com.example.student_wallet.feature.assistant.domain.RowReference
import com.example.student_wallet.feature.assistant.domain.Slot
import com.example.student_wallet.feature.assistant.domain.DialogueControl
import com.example.student_wallet.feature.assistant.domain.Cancelled
import com.example.student_wallet.feature.assistant.domain.ConversationResolver
import com.example.student_wallet.feature.assistant.domain.FinancialInsightEngine
import com.example.student_wallet.feature.assistant.domain.Turn
import com.example.student_wallet.feature.assistant.domain.ContextHint
import com.example.student_wallet.feature.assistant.domain.GuidedRequest
import com.example.student_wallet.feature.assistant.domain.toDateRange
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.repository.SettingsRepository
import com.example.student_wallet.core.domain.repository.TransactionEditor
import com.example.student_wallet.core.domain.repository.TransactionRepository
import com.example.student_wallet.feature.assistant.data.AssistantPreferences
import com.example.student_wallet.feature.assistant.data.ReportedMessage
import com.example.student_wallet.feature.assistant.data.rules.CategoryKeywordMatcher
import com.example.student_wallet.feature.assistant.data.rules.FoldedText
import com.example.student_wallet.feature.assistant.data.rules.VietnameseAmountParser
import com.example.student_wallet.feature.assistant.domain.ActionRequests
import com.example.student_wallet.feature.assistant.data.rules.Words
import com.example.student_wallet.feature.assistant.AppDestination
import com.example.student_wallet.feature.assistant.AppPlace
import com.example.student_wallet.feature.assistant.AssistantHost
import com.example.student_wallet.feature.assistant.DailySafe
import com.example.student_wallet.feature.assistant.domain.AdviceMemory
import com.example.student_wallet.feature.assistant.domain.AnalysisKind
import com.example.student_wallet.feature.assistant.domain.Strategy
import com.example.student_wallet.feature.assistant.domain.GoalSlots
import com.example.student_wallet.feature.assistant.domain.answer.PartKind
import com.example.student_wallet.feature.assistant.domain.answer.Stated
import com.example.student_wallet.feature.assistant.domain.Purpose
import com.example.student_wallet.feature.assistant.domain.AdvicePlan
import com.example.student_wallet.feature.assistant.domain.Concept
import com.example.student_wallet.feature.assistant.domain.TopicSwitch
import com.example.student_wallet.feature.assistant.domain.AdviceTool
import com.example.student_wallet.feature.assistant.domain.FinanceRequests
import com.example.student_wallet.feature.assistant.domain.SemanticRequest
import com.example.student_wallet.feature.assistant.domain.Ask
import com.example.student_wallet.feature.assistant.domain.AssistantIntent
import com.example.student_wallet.feature.assistant.domain.Period
import com.example.student_wallet.feature.assistant.domain.label
import com.example.student_wallet.feature.assistant.domain.CloudAccess
import com.example.student_wallet.feature.assistant.domain.CloudInputGuard
import com.example.student_wallet.feature.assistant.domain.CloudLimits
import com.example.student_wallet.feature.assistant.domain.CloudNeed
import com.example.student_wallet.feature.assistant.domain.EntryDay
import com.example.student_wallet.feature.assistant.domain.IntentRouter
import com.example.student_wallet.feature.assistant.domain.IntentSource
import com.example.student_wallet.feature.assistant.domain.LedgerBrief
import com.example.student_wallet.feature.assistant.domain.LedgerOutcome
import com.example.student_wallet.feature.assistant.domain.LedgerReply
import com.example.student_wallet.feature.assistant.domain.Metric
import com.example.student_wallet.feature.assistant.domain.LocalAssistantHelp
import com.example.student_wallet.feature.assistant.domain.ParseContext
import com.example.student_wallet.feature.assistant.domain.QuotaPolicy
import com.example.student_wallet.feature.assistant.domain.RouteResult
import com.example.student_wallet.feature.assistant.domain.ScenarioMath
import com.example.student_wallet.feature.assistant.domain.SemanticFrame
import com.example.student_wallet.feature.assistant.domain.SentencePurpose
import com.example.student_wallet.feature.assistant.domain.UnavailableReason
import com.example.student_wallet.feature.assistant.domain.answer.Advised
import com.example.student_wallet.feature.assistant.domain.answer.AdviceComposer
import com.example.student_wallet.feature.assistant.domain.answer.AnswerCard
import com.example.student_wallet.feature.assistant.domain.answer.AnswerEngine
import com.example.student_wallet.feature.assistant.domain.answer.AssistantAnswer
import com.example.student_wallet.feature.assistant.domain.answer.NextSteps
import com.example.student_wallet.feature.assistant.domain.answer.ReplyStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.ZoneId

internal const val DRAFT_CATEGORY_REQUIRED = "Vui lòng chọn danh mục."

class AssistantViewModel(
    private val transactionRepository: TransactionRepository,
    private val transactionEditor: TransactionEditor,
    private val settingsRepository: SettingsRepository,
    private val router: IntentRouter,
    private val answerEngine: AnswerEngine,
    private val preferences: AssistantPreferences,
    private val clock: () -> Long,
    private val zoneId: ZoneId,
    private val limits: () -> CloudLimits = { CloudLimits() },
    private val ledger: LedgerOperations? = null,
    private val insights: FinancialInsightEngine? = null,
    /** Whether this copy of the app is set up for Gemini and it is not switched off for everyone. */
    private val cloudConfigured: () -> Boolean = { true },
    private val online: () -> Boolean = { true },
) : ViewModel() {
    private var places: Set<AppPlace> = emptySet()

    /** Messages of chats the user threw away. Their drafts cannot be opened any more, not even by a tap that was already on its way. */
    private val cleared = mutableSetOf<String>()
    private var dailySafe: (suspend () -> DailySafe?)? = null

    /** Called by whichever screen shows the chat. One chat serves the sheet over the wallet and the full screen. */
    internal fun connect(host: AssistantHost) {
        places = host.places
        dailySafe = host.dailySafe
        viewModelScope.launch { refreshCloudUsage() }
    }

    /** The whole memory of the conversation. It lives and dies with this screen and is written only by [remember]. */
    private var conversation = ConversationContext()
    private var lastActivity = 0L
    /** Kinds of advice already given in this chat, so that the next question does not get the same idea again. */
    private var given: Set<Strategy> = emptySet()
    private var reasoning = ""
    /** A hold on its way from an old draft card to the one that replaces it. */
    private var carriedHold: Hold? = null
    /** The categories the memory was built on; another set means another ledger. */
    private var knownCategories: Map<Long, String> = emptyMap()

    /**
     * Stores [next], with the draft taken from the cards that can still be saved. The cards are the only record of a
     * draft, so the memory can never hold one that is gone or miss one that is still there.
     */
    private fun remember(next: ConversationContext) {
        val open = openDraft(next.draftMessageId)
        val same = open != null && open == next.draftMessageId
        conversation = if (same || open == null && next.undo.isNotEmpty() && next.draftMessageId == null) next
            else next.copy(draftMessageId = open, draftFocus = false, undo = emptyList(), lastRow = null, lastEdit = null)
        localState.update { it.copy(canUndo = conversation.canUndo) }
    }

    private fun openDrafts() = localState.value.messages.filter { message -> message.cards.firstOrNull().let { it is AnswerCard.Batch && it.rows.any { row -> row.id == 0L } || it is AnswerCard.DraftTransaction && it.draft.id == 0L } }.map { it.id }

    private fun openDraft(preferred: String?) = openDrafts().let { open -> preferred?.takeIf { it in open } ?: open.lastOrNull() }

    private fun expireIfIdle() {
        if (clock() - lastActivity > ConversationContext.EXPIRES_AFTER) forget()
        lastActivity = clock()
    }

    private fun clearChat() {
        if (localState.value.isThinking || localState.value.draft?.isSaving == true) return
        conversation = ConversationContext()
        given = emptySet()
        reasoning = ""
        question = null
        gapNoted = false
        cleared += localState.value.messages.map { it.id }
        localState.update { it.copy(messages = listOf(chatMessage(ChatRole.ASSISTANT, AssistantDefaults.WELCOME_TEXT)), suggestions = AssistantDefaults.SUGGESTIONS, draft = null, canUndo = false, input = "") }
    }

    /** Only the drafts on screen stay. After a pause the first instruction about them is confirmed instead of applied. */
    private fun forget() {
        // Time passing does not make an unclear order clear.
        remember(ConversationContext(holds = conversation.holds))
        if (conversation.draftMessageId != null) conversation = conversation.copy(stale = true)
    }

    private var messageCounter = 0L
    private var pendingConsentText: String? = null
    /** The reply whose question waits for the same consent. */
    private var pendingLedgerQuestion: String? = null
    /** What the user just asked, for the reply that is being worked out. */
    private var question: String? = null
    /** The days without an entry are pointed out once in a chat, not under every figure. */
    private var gapNoted = false
    private var wantsOpinion = false
    private var draftBaseline: DraftEditorState? = null

    private val localState = MutableStateFlow(
        AssistantUiState(
            messages = listOf(
                ChatMessage(
                    id = nextId(),
                    role = ChatRole.ASSISTANT,
                    text = AssistantDefaults.WELCOME_TEXT,
                    timestampEpochMillis = clock(),
                ),
            ),
        ),
    )

    private val _effects = Channel<AssistantEffect>(Channel.BUFFERED)
    val effects = _effects.receiveAsFlow()

    private val categoriesState: StateFlow<List<Category>?> = transactionRepository.observeCategories()
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val uiState: StateFlow<AssistantUiState> = combine(
        localState,
        categoriesState,
        settingsRepository.observeSettings(),
    ) { local, categories, settings ->
        local.copy(categories = categories.orEmpty(), currency = settings.currency)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = localState.value,
    )

    init {
        viewModelScope.launch { refreshCloudUsage() }
    }

    fun onIntent(intent: AssistantUiIntent) {
        if (localState.value.busyMessage != null) return
        if (localState.value.isThinking && (intent is AssistantUiIntent.SaveBatch || intent is AssistantUiIntent.EditRow ||
                intent is AssistantUiIntent.RemoveRow || intent is AssistantUiIntent.OpenDraft || intent is AssistantUiIntent.CancelDraft)) return
        when (intent) {
            is AssistantUiIntent.EditRow -> editRow(intent.id, intent.index)
            is AssistantUiIntent.RemoveRow -> removeRow(intent.id, intent.index)
            is AssistantUiIntent.SaveBatch -> saveBatch(intent.id, intent.seen)
            is AssistantUiIntent.CancelDraft -> cancelDraft(intent.id)
            is AssistantUiIntent.ApplyPlan -> applyPlan(intent)
            is AssistantUiIntent.ShareTaskLabel -> localState.update { it.copy(shareTaskLabel = intent.allow && it.cloudConsent == true) }
            // Turning Gemini on shows what is sent first; turning it off takes effect at once.
            is AssistantUiIntent.SetConsent -> if (intent.allow) localState.update { it.copy(showConsentDialog = true) } else viewModelScope.launch {
                localState.update { it.copy(shareTaskLabel = false) }
                try {
                    preferences.setCloudConsent(false)
                    refreshCloudUsage()
                } catch (e: java.io.IOException) {
                    _effects.trySend(AssistantEffect.ShowSnackbar("Chưa cập nhật được lựa chọn Gemini."))
                }
            }
            AssistantUiIntent.ClearChat -> clearChat()
            is AssistantUiIntent.OpenPlace -> if (intent.destination.place in places) _effects.trySend(AssistantEffect.Open(intent.destination))
            is AssistantUiIntent.UpdateInput -> localState.update { it.copy(input = intent.text) }
            is AssistantUiIntent.SendMessage -> send(intent.text)
            is AssistantUiIntent.SuggestionClicked -> send(intent.text, localOnly = true)
            AssistantUiIntent.OpenMealSuggestions ->
                openMeals(AssistantDefaults.DEFAULT_MEAL_BUDGET)
            AssistantUiIntent.DismissMealSuggestions -> localState.update { it.copy(mealBudget = null) }
            is AssistantUiIntent.VoiceResult -> intent.text?.takeIf { it.isNotBlank() }?.let(::send)
            is AssistantUiIntent.VoiceAvailabilityChanged ->
                localState.update { it.copy(voiceAvailable = intent.available) }
            is AssistantUiIntent.ConsentAnswered -> onConsentAnswered(intent.granted)
            is AssistantUiIntent.ReportMessage -> report(intent.messageId)
            is AssistantUiIntent.AskGemini -> askGemini(intent.messageId)
            is AssistantUiIntent.OpenDraft -> openDraft(intent.messageId, intent.draft)
            is AssistantUiIntent.StartExpense -> startExpense(intent.categoryName, intent.note)
            is AssistantUiIntent.UpdateDraftAmount -> updateDraft {
                it.copy(amountText = intent.text, error = null)
            }
            is AssistantUiIntent.UpdateDraftType -> updateDraft { draft ->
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
            is AssistantUiIntent.UpdateDraftCategory -> updateDraft { it.copy(categoryId = intent.categoryId, error = null) }
            is AssistantUiIntent.UpdateDraftNote -> updateDraft { it.copy(note = intent.note.take(MAX_NOTE_LENGTH)) }
            is AssistantUiIntent.UpdateDraftPaymentMethod -> updateDraft { it.copy(paymentMethod = intent.method) }
            AssistantUiIntent.ConfirmDraft -> confirmDraft()
            AssistantUiIntent.DismissDraft -> localState.update {
                if (it.draft?.isSaving == true) it else it.copy(draft = null)
            }
        }
    }

    private fun send(rawText: String, localOnly: Boolean = false) {
        val text = rawText.trim()
        val state = localState.value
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
            localState.update {
                val messages = if (it.messages.lastOrNull()?.text == guidance) {
                    it.messages
                } else {
                    it.messages + chatMessage(ChatRole.ASSISTANT, guidance).copy(status = ReplyStatus.BLOCKED)
                }
                it.copy(input = "", messages = messages)
            }
            return
        }
        expireIfIdle()
        if (MEAL_REQUEST.containsMatchIn(FoldedText.fold(text))) {
            val budget = VietnameseAmountParser.parse(text) ?: AssistantDefaults.DEFAULT_MEAL_BUDGET
            localState.update { it.copy(input = "") }
            openMeals(budget)
            return
        }
        val previous = state.messages.lastOrNull { it.role == ChatRole.USER }
        if (previous != null && previous.text == text &&
            clock() - previous.timestampEpochMillis in 0L until REPEAT_WINDOW_MILLIS
        ) return
        val userMessage = chatMessage(ChatRole.USER, text)
        // "Tạm dừng chuyện chia tiền, ghi bánh cuốn 37k": from here on only what the user turned to is read. Drafts stay.
        val turnedTo = TopicSwitch.rest(rawText.trim())
        if (turnedTo != null) remember(conversation.left().copy(advice = null))
        val asked = turnedTo ?: text
        if (asked.isEmpty()) {
            localState.update { it.copy(input = "", messages = it.messages + userMessage + chatMessage(ChatRole.ASSISTANT, "Ok, để chuyện đó sau. " + DialogueControl.waiting(conversation.screen(), pendingRows()), IntentSource.ON_DEVICE).copy(status = ReplyStatus.ASKED)) }
            return
        }
        val names = categoriesState.value?.takeIf { it.isNotEmpty() }?.map { it.name }
        val frame = SemanticFrame(asked, names ?: CategoryKeywordMatcher.STANDARD, clock(), zoneId)
        val evidence = frame.evidence().joinToString(",")
        wantsOpinion = frame.advice || frame.why || frame.judgement
        val purpose = SentencePurpose(asked, names ?: CategoryKeywordMatcher.STANDARD).purpose
        reasoning = "[$evidence] $purpose"
        question = asked.takeIf { !frame.hasAmount && !frame.worldly && !CloudInputGuard.isInjection(asked) && !CloudInputGuard.isClearlyOutOfScope(asked) &&
            (frame.finance || frame.periods.isNotEmpty() || CloudInputGuard.isFinanceRequest(asked, names ?: CategoryKeywordMatcher.STANDARD) || SemanticRequest.mayBeAboutMoney(asked, frame)) }
        // "Ba triệu", "thôi bỏ đi": an answer to this conversation is never a request for help or a transfer.
        val inContext = names != null && ConversationResolver.contextual(asked, conversation.copy(now = clock(), zone = zoneId), categoriesState.value.orEmpty(), pendingRows()) != null
        val helpReply = if (inContext) null else (if (names == null) ActionRequests.answer(asked) else ActionRequests.answer(asked, names))?.let { chatMessage(ChatRole.ASSISTANT, it, IntentSource.ON_DEVICE).copy(status = ReplyStatus.NOT_SUPPORTED, trace = "$reasoning -> action") }
            ?: (if (names == null) LocalAssistantHelp.answer(asked) else LocalAssistantHelp.answer(asked, names, clock(), zoneId))
                ?.takeUnless { conversation.planning }?.let { chatMessage(ChatRole.ASSISTANT, it, IntentSource.ON_DEVICE).copy(trace = "$reasoning -> help") }
        val safeToSpend = dailySafe != null && !inContext && DAILY_SAFE.containsMatchIn(FoldedText.fold(asked))
        val shownHelp = helpReply.takeUnless { safeToSpend }?.let { led(asked, it) }
        localState.update {
            it.copy(
                input = "",
                isThinking = shownHelp == null,
                messages = it.messages + listOfNotNull(userMessage, shownHelp?.first),
            )
        }
        shownHelp?.second?.let { _effects.trySend(AssistantEffect.Open(it)) }
        if (safeToSpend) {
            reasoning += " -> daily safe"
            viewModelScope.launch { handleTurn(Turn.Analysis(AnalysisKind.ALLOWANCE, Period.Today), categoriesState.value.orEmpty(), clock(), said = asked) }
        } else if (helpReply == null) {
            viewModelScope.launch { process(asked, if (localOnly) CloudAccess.LOCAL_ONLY else null) }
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
            ?: mentioned(help.text)?.let { AppDestination(it) to false }
            ?: return help to null
        if (destination.place !in places) return help to null
        val amount = destination.amount?.let { MoneyFormatter.format(it, uiState.value.currency) }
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

    /** The tab a reply sends the user to. Without a button they would have to find it on their own. */
    private fun mentioned(text: String): AppPlace? = when {
        "tab Giao dịch" in text -> AppPlace.TRANSACTIONS
        "tab Nhóm" in text -> AppPlace.GROUP
        else -> null
    }

    private suspend fun process(typed: String, cloudAccess: CloudAccess? = null) {
        try {
            val categories = transactionRepository.observeCategories().first()
            val now = clock()
            val text = EntryDay.expand(typed, now, zoneId, categories.map { it.name }, editing = pendingRows().isNotEmpty())
            val ids = categories.associate { it.id to it.name }
            if (knownCategories.any { (id, name) -> ids[id] != name }) forget()
            knownCategories = ids
            val turn = ConversationResolver.resolve(text, conversation.copy(now = now, zone = zoneId), categories, pendingRows())
            val frame = SemanticFrame(text, categories.map { it.name }, now, zoneId)
            // A suggestion the user tapped was written for the device, so it is never sent anywhere.
            // "Giờ góp ý cho mình một việc" right after figures is about those figures.
            val contextual = turn == null && cloudAccess != CloudAccess.LOCAL_ONLY && insights != null && frame.advice && !frame.hasAmount && !frame.worldly && frame.expenseCategory == null &&
                (conversation.topic == Topic.LEDGER || conversation.topic == Topic.SCENARIO) && !SemanticRequest.isOpen(text, frame) && !SemanticRequest.aboutSomethingElse(text) && frame.unexplained.size < 3
            // "Nhưng mình không giảm tiền ăn được", "cách khác?" after a goal or a plan: neither a new figure nor another subject.
            val towards = turn == null && !contextual && cloudAccess != CloudAccess.LOCAL_ONLY && insights != null && !frame.hasAmount && !frame.worldly && (conversation.topic == Topic.GOAL || conversation.topic == Topic.PLANNING) &&
                !SemanticRequest.isOpen(text, frame) && !SemanticRequest.aboutSomethingElse(text) && frame.unexplained.size < 3 && SemanticRequest.of(text, frame).let { frame.advice || it.untouched.isNotEmpty() || it.avoid.isNotEmpty() }
            // Whatever comes right after advice and is no request of its own goes on about it: "nghe khó ghê, lúc bận thì sao?"
            val after = conversation.advice.takeIf { turn == null && !contextual && cloudAccess != CloudAccess.LOCAL_ONLY && insights != null && (it?.plan?.asks == true || !SemanticRequest.isOpen(text, frame)) && continuesAdvice(text, frame) }
            val beyond = turn != null && cloudAccess != CloudAccess.LOCAL_ONLY && insights != null && SemanticRequest.beyond(text, frame, turn, conversation)
            val stated = conversation.advice?.stated
            if (turn is Turn.Question && turn.context.planning && turn.context.income == null && stated != null) turn.context.saving?.let { saving ->
                reasoning += " -> stated"
                return appendAssistant(fromStated(stated, saving), RouteResult(AssistantIntent.Unknown(text), IntentSource.ON_DEVICE))
            }
            if (turn is Turn.Rethink) return rethink(turn, frame, categories, text, now, cloudAccess)
            if (turn != null && !beyond) {
                reasoning += " -> " + describe(turn)
                handleTurn(turn, categories, now, said = text)
                return
            }
            val hint = if (!localState.value.shareTaskLabel) null else when {
                conversation.topic == Topic.PLANNING -> ContextHint.BUDGET
                conversation.topic == Topic.DRAFT -> ContextHint.DRAFT
                conversation.lastQuery is AssistantIntent.SpendingQuery ->
                    if ((conversation.lastQuery as AssistantIntent.SpendingQuery).type == TransactionType.INCOME) ContextHint.INCOME else ContextHint.SPENDING
                else -> null
            }
            val context = ParseContext(
                categoryNames = categories.map { it.name },
                nowEpochMillis = now,
                zoneId = zoneId,
                hint = hint,
            )
            val question = SemanticRequest.of(text, frame).supposing(text).let { if (it.concepts.isEmpty() && contextual) it.copy(concepts = setOf(Concept.SPENDING)).let { asked -> conversation.advice?.request?.wishesFor(asked) ?: asked } else if (towards) it.towardsSaving() else after?.request?.continued(it) ?: it }
            if (contextual) {
                context.request = question
                // What was to stay in the advice before still stays: "vậy nên bắt đầu từ đâu?" changes the question, not the wish.
                // The sentence only says "góp ý đi"; what about has to come from the figures just shown.
                context.before = AdviceMemory(question.copy(categories = listOfNotNull(conversation.subject?.category ?: conversation.subject?.referent) - question.untouched))
            }
            if (towards) context.request = question
            if (after != null) context.before = after
            if (beyond && question.needsLedger) {
                // Nothing to judge or explain yet: say so without spending a request on it.
                val evidence = requireNotNull(insights).evidence(listOf(AdviceTool.CASH_FLOW), adviceRange(question, null), now, zoneId)
                if (evidence.expense == 0L) return showAdvice(AdvicePlan.local(question), question, text, now, RouteResult(AssistantIntent.Unknown(text), IntentSource.ON_DEVICE))
            }
            val access = suspend {
                val access = cloudAccess ?: currentCloudAccess()
                if (access == CloudAccess.ALLOWED) localState.update { it.copy(isUsingCloud = true) }
                access
            }
            val result = if (beyond || contextual || towards || after != null) router.advise(text, context, access) else router.route(text, context, access)
            reasoning += " -> ${result.source} ${result.intent::class.simpleName}" + result.cloudFallbackReason?.let { " ($it)" }.orEmpty()
            if (result.needsConsent) {
                pendingConsentText = text
                localState.update { it.copy(isThinking = false, showConsentDialog = true) }
                return
            }
            (result.intent as? AdvicePlan)?.let { return showAdvice(it, question, text, now, result) }
            val undecided = result.intent is AssistantIntent.Unknown && result.cloudFallbackReason != UnavailableReason.UNFAITHFUL && (beyond || contextual || towards || after != null || result.cloudUsed || cloudProblem(result) != null || result.cloudFallbackReason == UnavailableReason.NOT_CONSENTED || result.cloudFallbackReason == UnavailableReason.DISABLED)
            // Without Gemini the ledger still has something to say about most open questions.
            if (undecided && insights != null && showOwnView(turn, question, categories, text, now, result)) return
            val financialTurn = when (val intent = result.intent) {
                is GuidedRequest -> intent.turn
                is AssistantIntent.Report -> Turn.Analysis(intent.kind, intent.period)
                AssistantIntent.PlanBudget -> Turn.Question("Thu nhập dự kiến tháng tới là bao nhiêu?", ConversationContext(planning = true))
                else -> null
            }
            if (financialTurn != null) {
                handleTurn(financialTurn, categories, now, result, text)
                return
            }
            val drafts = pendingRows()
            val notUnderstood = result.intent is AssistantIntent.Unknown && result.source == IntentSource.ON_DEVICE && conversation.topic != Topic.NONE
            remember(conversation.after(result.intent))
            val answer = cloudProblem(result) ?: if (notUnderstood) AssistantAnswer("Mình chưa hiểu câu này, mình chỉ hỗ trợ chuyện thu chi. " + DialogueControl.waiting(conversation, drafts), status = ReplyStatus.NOT_UNDERSTOOD)
                else askForCategory(buildAnswer(result.intent, categories, now), categories)
            appendAssistant(noteGap(answer), result)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            localState.update {
                it.copy(
                    isThinking = false,
                    messages = it.messages + chatMessage(
                        ChatRole.ASSISTANT,
                        "Xin lỗi, mình chưa xử lý được câu này. Bạn thử hỏi lại nhé.",
                    ).copy(status = ReplyStatus.FAILED),
                )
            }
        } finally {
            localState.update { it.copy(isUsingCloud = false) }
            refreshCloudUsage()
        }
    }

    /** "Còn nếu muốn để dành 1 triệu thì sao?" after the user named their own income: the same figures, not a new plan. */
    private fun fromStated(stated: Stated, saving: Long): AssistantAnswer {
        val money = { amount: Long -> MoneyFormatter.format(amount, uiState.value.currency) }
        val left = stated.income - (stated.fixed ?: 0) - saving
        return AssistantAnswer("Vẫn theo số bạn đưa: thu ${money(stated.income)}" + stated.fixed?.let { ", khoản cố định ${money(it)}" }.orEmpty() + ", để dành ${money(saving)}" +
            (if (left >= 0) " thì còn ${money(left)} mỗi tháng cho các khoản khác." else " thì thiếu ${money(-left)}. Bạn cần giảm phần để dành hoặc khoản cố định.") + " Mình chưa ghi gì vào sổ.")
    }

    /** The period talked about, unless it is a single day: that says nothing about how to save. */
    private fun adviceRange(question: SemanticRequest, plan: AdvicePlan?): Period = question.period ?: conversation.subject?.period.takeIf { plan?.period == null && (it != Period.Today && it != Period.Yesterday || Ask.IMPROVE !in question.asks) } ?: plan?.period ?: Period.ThisMonth

    /**
     * "Cách khác đi", "cái đó mình không làm được", "mạnh hơn nữa". What Gemini wrote last time and was not shown yet is tried
     * first; only when none of it fits the new wish is Gemini asked again.
     */
    private suspend fun rethink(turn: Turn.Rethink, frame: SemanticFrame, categories: List<Category>, text: String, now: Long, cloudAccess: CloudAccess?) {
        val memory = requireNotNull(conversation.advice)
        val question = turn.request
        reasoning += " -> Rethink"
        val earlier = memory.plan?.takeIf { it.tips.isNotEmpty() }
        val left = earlier?.let { advised(it, question, text, now, again = true) }
        // What was written before a new condition was known does not answer it; it is only better than nothing.
        if (earlier != null && left != null && (question.figuresOnly || !question.adds(memory.request) && left.used.size >= (question.count ?: 1))) return finish(left, earlier, question, reused(text, left, earlier))
        val context = ParseContext(categoryNames = categories.map { it.name }, nowEpochMillis = now, zoneId = zoneId)
        context.request = question
        context.before = memory
        val result = if (cloudAccess == CloudAccess.LOCAL_ONLY) RouteResult(AssistantIntent.Unknown(text), IntentSource.ON_DEVICE) else router.advise(text, context) {
            val access = cloudAccess ?: currentCloudAccess()
            if (access == CloudAccess.ALLOWED) localState.update { it.copy(isUsingCloud = true) }
            access
        }
        if (result.needsConsent) {
            pendingConsentText = text
            localState.update { it.copy(isThinking = false, showConsentDialog = true) }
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
            requireNotNull(insights).evidence(plan.tools + listOfNotNull(AdviceTool.PERIOD_COMPARISON.takeIf { Ask.FIND_CAUSE in question.asks && it !in plan.tools && plan.tools.size < AdvicePlan.MAX_TOOLS }), adviceRange(question, plan), now, zoneId, conversation.goal, question.categories, question.untouched)
        }
        val messages = localState.value.messages
        val said = messages.flatMap { it.parts }.map { it.text }.toSet()
        return AdviceComposer({ MoneyFormatter.format(it, currency) }, messages.count { it.role == ChatRole.ASSISTANT }, said, given)
            .compose(plan, question, evidence, FoldedText.fold(text).takeIf { PERCENT.containsMatchIn(it) }?.let(FinanceRequests::rate), stated ?: conversation.advice?.stated?.takeIf { again })
    }

    /** Afterwards "nếu giảm nó 20%?" and "còn tháng trước?" are about the group and period that were just discussed. */
    private fun rememberAdvice(advised: Advised, question: SemanticRequest, plan: AdvicePlan) {
        val period = adviceRange(question, plan)
        val memory = AdviceMemory(question, plan.takeIf { it.tips.isNotEmpty() } ?: conversation.advice?.plan, advised.used.mapNotNull { it.strategy }.toSet(), question.rejected, advised.stated)
        // Advice without a figure leaves the figure talked about before in place.
        val figures = if (advised.group == null && !advised.usesLedger) conversation else conversation.left().copy(lastQuery = AssistantIntent.SpendingQuery(period, categoryName = advised.group), referent = advised.group)
        remember(figures.copy(advice = memory))
    }

    private fun reused(text: String, left: Advised, plan: AdvicePlan) = (left.used.isNotEmpty() && !plan.local).let { cloud -> RouteResult(AssistantIntent.Unknown(text), if (cloud) IntentSource.CLOUD else IntentSource.ON_DEVICE, cloudUsed = cloud, cached = cloud) }

    /** The last reply was advice, and this is neither an entry, an order, nor a plain "ok". */
    private fun continuesAdvice(text: String, frame: SemanticFrame): Boolean {
        val last = localState.value.messages.lastOrNull { it.role == ChatRole.ASSISTANT } ?: return false
        val open = last.source != null && (last.source != IntentSource.ON_DEVICE || last.parts.any { it.kind == PartKind.ADVICE })
        return open && !frame.hasAmount && !frame.worldly && !DialogueControl.isCommand(text) && !SemanticRequest.aboutSomethingElse(text) && Words(text).items.size >= 4 && SentencePurpose(text, CategoryKeywordMatcher.STANDARD).purpose != Purpose.ENTRY
    }

    private suspend fun showAdvice(plan: AdvicePlan, question: SemanticRequest, text: String, now: Long, result: RouteResult, again: Boolean = false) {
        if (plan.asks) {
            // Gemini needs one thing first. The answer goes back to it together with the topic.
            remember(conversation.copy(advice = AdviceMemory(question, plan, rejected = question.rejected)))
            return appendAssistant(AssistantAnswer(requireNotNull(plan.say), status = ReplyStatus.ASKED), result.copy(source = IntentSource.CLOUD))
        }
        finish(advised(plan, question, text, now, again), plan, question, result)
    }

    private fun finish(advised: Advised, plan: AdvicePlan, question: SemanticRequest, result: RouteResult) {
        given = given + advised.used.mapNotNull { it.strategy }
        rememberAdvice(advised, question, plan)
        reasoning += advised.unfit.joinToString(prefix = " {", postfix = "}") { (tip, reason) -> "${tip.strategy ?: tip.signal} $reason" }.takeIf { advised.unfit.isNotEmpty() }.orEmpty()
        // Which label is true depends on what ended up in the reply, not on what was asked for.
        val source = when {
            plan.local -> IntentSource.ON_DEVICE
            result.cached && advised.spoken -> IntentSource.CLOUD_SAVED
            !advised.spoken && result.source != IntentSource.CLOUD_AND_LEDGER -> IntentSource.ON_DEVICE
            advised.spoken && !advised.usesLedger -> IntentSource.CLOUD
            else -> result.source.takeIf { it == IntentSource.ON_DEVICE } ?: IntentSource.CLOUD_AND_LEDGER
        }
        appendAssistant(advised.answer, result.copy(source = source))
    }

    /**
     * The device's own reply to an open question when Gemini did not answer it: first an answer it already had, then what the
     * ledger shows. False when neither says anything. The reply is never labelled as Gemini's.
     */
    private suspend fun showOwnView(turn: Turn?, question: SemanticRequest, categories: List<Category>, text: String, now: Long, result: RouteResult, again: Boolean = false): Boolean {
        val local = result.copy(source = IntentSource.ON_DEVICE, cloudUsed = false, cloudFallbackReason = result.cloudFallbackReason ?: UnavailableReason.INVALID_REPLY.takeIf { result.cloudUsed })
        // A report on what changed does answer "why", but not "how do I".
        if (turn != null && turn !is Turn.Question && Ask.FIND_CAUSE in question.asks) {
            handleTurn(turn, categories, now, local, text)
            return true
        }
        val plan = AdvicePlan.local(question)
        val advised = advised(plan, question, text, now, again)
        if (advised.answer.status == ReplyStatus.NO_DATA) {
            if (turn == null) return false
            handleTurn(turn, categories, now, local, text)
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
        appendAssistant(if (notice == null) advised.answer else advised.answer.copy(text = advised.answer.text + "\n\n" + notice, cards = emptyList(), status = ReplyStatus.CLOUD_UNAVAILABLE), local)
        return true
    }

    private fun describe(turn: Turn): String = when (turn) {
        is Turn.Query -> turn.intent::class.simpleName.orEmpty()
        is Turn.Analysis -> turn.kind.name
        else -> turn::class.simpleName.orEmpty()
    }

    /** Says that Gemini could not be reached instead of pretending the sentence itself was unclear. */
    private fun cloudProblem(result: RouteResult): AssistantAnswer? {
        if (result.intent !is AssistantIntent.Unknown) return null
        val text = when (result.cloudFallbackReason) {
            UnavailableReason.OFFLINE -> "Hiện chưa có kết nối mạng. Mình vẫn có thể hỗ trợ các thao tác trên máy."
            UnavailableReason.QUOTA_EXCEEDED, UnavailableReason.TOKEN_BUDGET -> "Bạn đã dùng hết lượt Gemini hôm nay. Mình vẫn có thể giúp bạn ghi chép và xem thống kê."
            UnavailableReason.DUPLICATE -> "Bạn vừa hỏi câu này. Bạn đợi một chút, hoặc đổi câu hỏi rồi gửi lại nhé."
            UnavailableReason.RATE_LIMITED -> "Mình cần nghỉ vài giây giữa các câu hỏi Gemini. Bạn đợi một chút rồi gửi lại nhé."
            UnavailableReason.INJECTION -> "Câu này có phần ra lệnh cho trợ lý nên mình không gửi cho Gemini. Bạn hỏi lại riêng phần chi tiêu nhé."
            UnavailableReason.UNFAITHFUL -> "Mình chưa chắc hiểu đúng điều kiện trong câu này nên chưa trả lời. Bạn nói rõ phần muốn giữ hoặc muốn tránh thành một câu ngắn nhé."
            UnavailableReason.NO_SAFE_PAYLOAD -> "Câu này có nhiều chi tiết riêng nên mình không gửi cho Gemini. Bạn thử hỏi chung hơn, ví dụ “Mình nên bớt nhóm chi nào trước?”."
            UnavailableReason.SERVICE_BUSY, UnavailableReason.TIMEOUT, UnavailableReason.SERVICE_DOWN, UnavailableReason.NOT_VERIFIED, UnavailableReason.NOT_CONFIGURED,
            UnavailableReason.MODEL_UNAVAILABLE, UnavailableReason.INVALID_REPLY, UnavailableReason.ERROR ->
                "Gemini đang tạm thời không khả dụng. Bạn có thể thử lại sau hoặc tiếp tục dùng trên máy."
            UnavailableReason.DISABLED, UnavailableReason.NOT_CONSENTED, UnavailableReason.SENSITIVE, UnavailableReason.INVALID_INPUT, null -> return null
        }
        return AssistantAnswer(text, status = if (result.cloudFallbackReason == UnavailableReason.UNFAITHFUL) ReplyStatus.ASKED else ReplyStatus.CLOUD_UNAVAILABLE)
    }

    /** Shown when the user taps the label under a reply. Says what went wrong without technical wording. */
    private fun routingDetail(result: RouteResult): String = when {
        result.source == IntentSource.CLOUD_SAVED -> "Dùng lại gợi ý Gemini đã viết trước đó, không tốn thêm lượt. Số liệu vừa được tính lại trên máy."
        result.cloudUsed && result.intent is AssistantIntent.Unknown -> "Gemini đã phản hồi nhưng dữ kiện chưa đủ để thực hiện. Hãy ghi rõ kỳ, số tiền hoặc danh mục."
        result.source == IntentSource.CLOUD_AND_LEDGER -> "Gemini chọn cách phân tích và gợi ý lời khuyên. Số liệu được tính từ dữ liệu trên thiết bị, không gửi cho Gemini."
        result.cloudUsed -> "Gemini hỗ trợ hiểu câu hỏi. Số liệu được tính từ dữ liệu trên thiết bị."
        else -> when (result.cloudFallbackReason) {
            UnavailableReason.OFFLINE -> "Máy đang ngoại tuyến. Chưa gọi Gemini."
            UnavailableReason.QUOTA_EXCEEDED -> "Đã hết lượt Gemini trong ngày. Lượt mới có lúc 0 giờ, giờ Việt Nam."
            UnavailableReason.TOKEN_BUDGET -> "Đã hết lượt Gemini trong ngày vì các câu trước khá dài. Lượt mới có lúc 0 giờ, giờ Việt Nam."
            UnavailableReason.DUPLICATE -> "Câu giống hệt vừa được gửi nên không gọi Gemini lần nữa."
            UnavailableReason.RATE_LIMITED -> "Bạn hỏi Gemini hơi nhanh. Chưa gọi Gemini cho câu này."
            UnavailableReason.SERVICE_BUSY -> "Gemini đang quá tải hoặc hết lượt chung của ứng dụng. Đây không phải lượt riêng của bạn."
            UnavailableReason.INJECTION -> "Chưa gọi Gemini và không tính lượt."
            UnavailableReason.UNFAITHFUL -> "Chưa gọi Gemini vì một điều kiện trong câu chưa chuyển được đúng nghĩa."
            UnavailableReason.NO_SAFE_PAYLOAD -> "Chưa gọi Gemini. Phần còn lại sau khi bỏ chi tiết riêng quá ít để hiểu câu hỏi."
            UnavailableReason.TIMEOUT -> "Gemini trả lời quá lâu nên mình đã dừng. Câu này vẫn được tính một lượt."
            UnavailableReason.INVALID_REPLY -> "Câu trả lời của Gemini không dùng được nên mình bỏ qua và tự xem trên máy. Câu này vẫn được tính một lượt."
            UnavailableReason.NOT_VERIFIED -> "Gemini chưa xác nhận được bản cài này của ứng dụng."
            UnavailableReason.NOT_CONFIGURED, UnavailableReason.MODEL_UNAVAILABLE -> "Bản này chưa được cài đặt đúng để dùng Gemini."
            UnavailableReason.SERVICE_DOWN, UnavailableReason.ERROR -> "Không nhận được kết quả từ Gemini. Có thể câu này đã được tính một lượt."
            UnavailableReason.NOT_CONSENTED -> "Bạn đang tắt quyền dùng Gemini."
            UnavailableReason.DISABLED -> "Bản này đang tắt kết nối Gemini."
            UnavailableReason.SENSITIVE, UnavailableReason.INVALID_INPUT, null -> "Câu hỏi này được xử lý trực tiếp trên thiết bị và không sử dụng lượt Gemini."
        }
    }

    /** A draft without a category gets one-tap choices; it is never sent to Gemini just to guess one. */
    private fun askForCategory(answer: AssistantAnswer, categories: List<Category>): AssistantAnswer {
        val rows = when (val card = answer.cards.firstOrNull()) {
            is AnswerCard.DraftTransaction -> listOf(card.draft)
            is AnswerCard.Batch -> card.rows
            else -> return answer
        }
        val open = rows.withIndex().filter { it.value.categoryId == 0L }
        if (open.isEmpty()) return answer
        val row = open.first()
        val question = when {
            rows.size == 1 -> "Mình chưa rõ danh mục. Bạn chọn danh mục rồi kiểm tra trước khi lưu nhé."
            open.size == 1 -> "Mình tìm thấy ${rows.size} khoản, khoản ${row.index + 1} chưa rõ danh mục. Bạn chọn danh mục cho khoản đó nhé."
            else -> "Mình tìm thấy ${rows.size} khoản, ${open.size} khoản chưa rõ danh mục. Bạn chạm từng dòng để chọn nhé."
        }
        val names = categories.filter { it.id > 0 && it.type == row.value.type }.map { it.name }.take(6)
        val choices = if (open.size == 1 && names.isNotEmpty()) listOf(AnswerCard.Choices(names)) else emptyList()
        return answer.copy(text = question, cards = answer.cards + choices, status = ReplyStatus.ASKED)
    }

    private suspend fun currentCloudAccess(): CloudAccess = try {
        when (preferences.cloudConsent.first()) {
            null -> CloudAccess.NEEDS_CONSENT
            false -> CloudAccess.DECLINED
            true -> CloudAccess.ALLOWED
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        CloudAccess.DECLINED
    }

    private suspend fun refreshCloudUsage() {
        val policy = QuotaPolicy(runCatching(limits).getOrDefault(CloudLimits()), clock = clock)
        val stored = try {
            preferences.quotaState()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        val consent = runCatching { preferences.cloudConsent.first() }.getOrNull()
        localState.update {
            it.copy(cloudCallsToday = stored?.let(policy::usedToday), cloudCallsLeft = stored?.let { state -> policy.check(state, runCatching { preferences.recentCloudTokens() }.getOrDefault(emptyList())).remaining },
                dailyCloudLimit = policy.limits.requestsPerDay, cloudConsent = consent)
        }
        val left = localState.value.cloudCallsLeft
        val status = when {
            !runCatching(cloudConfigured).getOrDefault(false) -> CloudStatus.NOT_CONFIGURED
            consent != true -> CloudStatus.OFF
            left == 0 -> CloudStatus.USED_UP
            !runCatching(online).getOrDefault(true) -> CloudStatus.OFFLINE
            else -> CloudStatus.READY
        }
        localState.update { it.copy(cloudStatus = status) }
    }


    private fun openMeals(budget: Long) {
        localState.update { it.copy(mealBudget = budget) }
        viewModelScope.launch {
            try {
                val history = ledger?.between(clock() - 90L * 86_400_000, clock()).orEmpty()
                val meals = history.filter {
                    it.type == TransactionType.EXPENSE && it.categoryName == "Ăn uống" &&
                        it.note.length in 2..38 && CloudInputGuard.blockReason(it.note) == null
                }.groupBy { it.note }.entries.sortedByDescending { it.value.size }.take(10)
                    .map { (note, rows) -> note to rows.map { it.amount }.sorted()[rows.size / 2] }
                localState.update { it.copy(recentMeals = meals) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The built-in menu remains available when the ledger cannot be read.
            }
        }
    }

    private fun card(id: String?) = localState.value.messages.firstOrNull { it.id == id }?.cards?.firstOrNull()

    private fun pendingRows() = draftRows(conversation.draftMessageId)

    private fun draftRows(id: String?): List<Transaction> = when (val current = card(id)) {
        is AnswerCard.Batch -> current.rows.filter { it.id == 0L }
        is AnswerCard.DraftTransaction -> listOf(current.draft).filter { it.id == 0L }
        else -> emptyList()
    }

    private fun replaceCard(id: String, replacement: AnswerCard, text: String? = null) {
        localState.update { state ->
            state.copy(messages = state.messages.map {
                if (it.id == id) it.copy(cards = listOf(replacement), text = text ?: it.text) else it
            })
        }
    }

    private fun updateRows(id: String, rows: List<Transaction>) {
        val replacement = if (rows.size == 1) AnswerCard.DraftTransaction(rows.single()) else AnswerCard.Batch(rows)
        replaceCard(id, replacement, if (rows.size == 1) "Bạn kiểm tra lại khoản này nhé." else "Bạn kiểm tra ${rows.size} khoản trước khi lưu nhé.")
    }

    private fun editRow(id: String, index: Int) {
        val row = (card(id) as? AnswerCard.Batch)?.rows?.getOrNull(index) ?: return
        if (row.id != 0L || localState.value.draft != null) return
        val editor = editorState(id, row).copy(batchIndex = index)
        draftBaseline = editor
        localState.update { it.copy(draft = editor) }
    }

    private fun removeRow(id: String, index: Int) {
        val batch = card(id) as? AnswerCard.Batch ?: return
        if (batch.rows.any { it.id > 0 } || index !in batch.rows.indices) return
        val left = batch.rows.filterIndexed { i, _ -> i != index }
        updateRows(id, left)
        remember(changed(id, batch.rows, null).let { it.copy(holds = settled(it.holds, id, batch.rows, left)) })
    }

    /** The memory after a draft changed: how to undo it and which row was touched. */
    private fun changed(id: String?, before: List<Transaction>, row: Int?, edit: String? = null): ConversationContext {
        val undo = if (id != null && id != conversation.draftMessageId && conversation.draftMessageId != null) emptyList() else conversation.undo
        return conversation.dropped().copy(draftMessageId = id, draftFocus = id != null, undo = (undo + listOf(before)).takeLast(MAX_UNDO), lastRow = row, lastEdit = edit)
    }

    /** Doing what was unclear settles it: a removal opens a draft held for a removal, a change one held for a change. */
    private fun settled(holds: Map<String, Hold>, id: String?, before: List<Transaction>, after: List<Transaction>): Map<String, Hold> {
        val hold = holds[id] ?: return holds
        return if (after.size < before.size && hold != Hold.CHANGE || after.size == before.size && after != before && hold == Hold.CHANGE) holds - id!! else holds
    }

    /** The Cancel button of a draft card does what "hủy nháp" does, for exactly that card. */
    private fun cancelDraft(id: String) {
        if (id !in openDrafts() || localState.value.isThinking || localState.value.draft?.isSaving == true) return
        viewModelScope.launch {
            val currency = settingsRepository.observeSettings().first().currency
            if (id !in openDrafts() || localState.value.busyMessage != null) return@launch
            reasoning = "tap -> Cancel"
            appendAssistant(dropDrafts(listOf(id)) { MoneyFormatter.format(it, currency) }, RouteResult(AssistantIntent.Help, IntentSource.ON_DEVICE))
        }
    }

    /** Asks for the confirmation that opens Save again, naming what would be written. Returns whether Save is closed. */
    private fun heldBack(id: String): Boolean {
        val hold = conversation.holds[id] ?: return false
        val text = holdText(hold, draftRows(id)) + " Mình chưa lưu gì."
        reasoning = "tap -> held"
        if (localState.value.messages.last().text != text) appendAssistant(AssistantAnswer(text, status = ReplyStatus.ASKED), RouteResult(AssistantIntent.Help, IntentSource.ON_DEVICE))
        return true
    }

    private fun holdText(hold: Hold, rows: List<Transaction>): String {
        val left = "Nháp đang có ${rows.size} khoản: ${RowReference.list(rows) { MoneyFormatter.format(it, uiState.value.currency) }}."
        return when (hold) {
            Hold.CANCEL -> "Bạn muốn hủy cả nháp hay chỉ bỏ vài món? $left Nút Lưu tạm khóa cho tới khi bạn chọn."
            Hold.REMOVE -> "Mình chưa bỏ dòng nào vì chưa rõ bạn muốn bỏ dòng nào. $left Bạn ghi số thứ tự, ví dụ “bỏ dòng 2”, hoặc chọn “${DialogueControl.KEEP_CHIP}” để lưu được."
            Hold.CHANGE -> "Mình chưa đổi dòng nào vì chưa rõ dòng cần sửa. $left Bạn ghi số thứ tự và giá mới, ví dụ “Sửa dòng 2 thành 80k”, hoặc chọn “${DialogueControl.KEEP_CHIP}” để lưu được."
        }
    }

    private fun saveBatch(id: String, seen: List<Transaction>?) {
        val batch = card(id) as? AnswerCard.Batch ?: return
        val rows = batch.rows
        if (rows.any { it.id > 0 } || rows.size < 2 || localState.value.busyMessage != null || localState.value.isThinking) return
        if (seen != null && seen != rows) {
            _effects.trySend(AssistantEffect.ShowSnackbar("Nháp vừa thay đổi. Bạn xem lại rồi lưu nhé."))
            return
        }
        if (heldBack(id)) return
        runWrite(id) {
            val categories = transactionRepository.observeCategories().first()
            require(rows.all { row ->
                row.amount in 1..AssistantDefaults.MAX_AMOUNT && categories.any { it.id == row.categoryId && it.type == row.type }
            }) { "Bạn kiểm tra số tiền và danh mục của từng dòng nhé." }
            val ids = requireNotNull(ledger).addTransactions(rows)
            val saved = rows.zip(ids) { row, key -> row.copy(id = key) }
            replaceCard(id, AnswerCard.TransactionList("Đã ghi vào sổ", saved), "Đã ghi ${saved.size} khoản, tổng ${saved.groupBy { it.type }.entries.joinToString(" và ") { (type, group) -> (if (type == TransactionType.INCOME) "thu " else "chi ") + MoneyFormatter.format(group.sumOf { it.amount }, uiState.value.currency) }}.")
            localState.update { state -> state.copy(messages = state.messages.map { if (it.id == id) it.copy(saved = true) else it }) }
            saved(id, ids)
            _effects.trySend(AssistantEffect.ShowSnackbar("Đã lưu giao dịch"))
        }
    }

    private fun applyPlan(intent: AssistantUiIntent.ApplyPlan) {
        val preview = (card(intent.id) as? AnswerCard.Plan)?.preview ?: return
        if (preview.applied || preview.existing || intent.amounts.size != preview.limits.size) return
        val adjusted = preview.copy(limits = preview.limits.zip(intent.amounts) { limit, value -> limit.copy(amount = value) })
        runWrite(intent.id) {
            requireNotNull(insights).apply(adjusted)
            replaceCard(intent.id, AnswerCard.Plan(adjusted.copy(applied = true)), "Đã tạo ngân sách tháng tới.")
            _effects.trySend(AssistantEffect.ShowSnackbar("Đã tạo ngân sách"))
        }
    }

    private fun runWrite(id: String, write: suspend () -> Unit) {
        if (localState.value.busyMessage != null || localState.value.isThinking || localState.value.draft != null) return
        localState.update { it.copy(busyMessage = id) }
        viewModelScope.launch {
            try {
                write()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = (e as? IllegalArgumentException)?.message ?: "Chưa lưu được. Bạn thử lại nhé."
                _effects.trySend(AssistantEffect.ShowSnackbar(message))
            } finally {
                localState.update { it.copy(busyMessage = null) }
            }
        }
    }

    /** The draft [id] became ledger rows: nothing of it can be edited, undone or drafted again. */
    private fun saved(id: String, ids: List<Long>) {
        val next = if (conversation.draftMessageId == id) conversation.dropped().copy(draftMessageId = null, undo = emptyList()) else conversation
        remember(next.copy(savedIds = ids, cancelled = emptyList(), holds = next.holds - id))
        // Nothing is left to cancel or change, so the chips for a draft go with it.
        if (openDrafts().isEmpty()) localState.update { it.copy(suggestions = AFTER_SAVING) }
    }

    /** Removes the cards, so neither a tap on an old button nor an open editor can still save them. */
    private fun withdraw(ids: List<String>) {
        localState.update { state ->
            state.copy(draft = state.draft?.takeUnless { it.messageId in ids && it.transactionId == null },
                messages = state.messages.map { if (it.id in ids) it.copy(cards = emptyList(), text = "Nháp này đã hủy.") else it })
        }
    }

    private fun dropDrafts(ids: List<String>, money: (Long) -> String): AssistantAnswer {
        val before = conversation
        val rows = ids.flatMap(::draftRows)
        withdraw(ids)
        // A question the draft was waiting on goes with it; another topic stays.
        val left = if (before.topic == Topic.DRAFT || before.unfinished != null || before.appending) before.dropped() else before
        remember(left.copy(draftMessageId = null, undo = emptyList(), cancelled = rows, holds = before.holds - ids.toSet()))
        val names = rows.take(3).joinToString { "${it.note.ifBlank { it.categoryName }} ${money(it.amount)}" } + if (rows.size > 3) "…" else ""
        return AssistantAnswer("Đã hủy nháp ${rows.size} khoản ($names). Sổ không thay đổi." + pendingRows().size.let { if (it > 0) " Còn một nháp $it khoản đang mở." else "" })
    }

    private suspend fun cancel(turn: Turn.Cancel, categories: List<Category>, now: Long, route: RouteResult, money: (Long) -> String): AssistantAnswer {
        val before = conversation
        val text = when (turn.what) {
            Cancelled.DRAFT -> dropDrafts(if (turn.all) openDrafts() else listOfNotNull(before.draftMessageId), money).text
            Cancelled.ENTRY -> {
                remember(before.dropped().copy(draftFocus = before.appending))
                val what = before.missingAmount?.let { "“$it”" } ?: before.pendingEntry?.let { "khoản ${money(it.amount)}" }.orEmpty()
                "Đã bỏ $what, chưa ghi gì vào sổ."
            }
            Cancelled.GOAL -> {
                remember(before.dropped())
                "Đã dừng mục tiêu ${before.goal?.name.orEmpty()}".trimEnd() + "." + pendingRows().size.let { if (it > 0) " Nháp $it khoản vẫn giữ." else "" }
            }
            Cancelled.PLAN -> { remember(before.dropped()); "Đã dừng lập kế hoạch, chưa thay đổi ngân sách nào." }
            Cancelled.QUESTION -> { remember(before.left()); "Đã dừng câu vừa hỏi. Sổ không thay đổi." }
            Cancelled.EVERYTHING -> {
                remember(before.screen().copy(cancelled = emptyList()))
                "Mình bắt đầu lại nhé." + pendingRows().size.let { if (it > 0) " Nháp $it khoản trên màn hình vẫn giữ." else "" }
            }
            Cancelled.NOTHING -> if (before.savedIds.isNotEmpty()) "Khoản vừa lưu vẫn nằm trong sổ. Muốn xóa, bạn mở tab Giao dịch nhé." else "Hiện không có nháp hay mục tiêu nào đang mở để hủy."
        }
        if (turn.rest == null) return AssistantAnswer(text)
        // The rest of the sentence is a request of its own and is answered in the same reply.
        val next = turn.then?.let { reply(it, categories, now, route, turn.rest, money) }
            ?: askForCategory(buildAnswer(router.route(turn.rest, ParseContext(categoryNames = categories.map { it.name }, nowEpochMillis = now, zoneId = zoneId)) { CloudAccess.LOCAL_ONLY }.intent
                .also { remember(conversation.after(it)) }, categories, now), categories)
        return next.copy(text = "${text.substringBefore(". ")}. ${next.text}")
    }

    /** Text and any cards for a change to the draft; the old card gives way to a new one below it. */
    private fun revise(turn: Turn, rows: List<Transaction>, before: List<Transaction>, said: String): AssistantAnswer {
        val id = conversation.draftMessageId
        val row = when (turn) {
            is Turn.Edit -> turn.index
            is Turn.Append -> rows.lastIndex
            is Turn.Revised -> rows.indices.filter { rows.size == before.size && rows[it] != before[it] }.singleOrNull()
            else -> null
        }
        val next = when {
            // Nothing really changed, so there is nothing more to undo.
            turn != Turn.Undo && rows == before -> conversation.dropped()
            turn == Turn.Undo -> conversation.dropped().copy(undo = conversation.undo.dropLast(1))
            turn is Turn.UndoSteps -> conversation.dropped().copy(undo = conversation.undo.dropLast(turn.count))
            turn is Turn.Revised && turn.replacesLast -> conversation.dropped().copy(lastRow = row, lastEdit = conversation.lastEdit)
            else -> changed(id, before, row, conversation.unfinished?.takeIf { conversation.awaiting == Slot.ROW } ?: said)
        }
        localState.update { state -> state.copy(messages = state.messages.map {
            if (it.id == id) it.copy(cards = emptyList(), text = "Đã cập nhật ở dưới.") else it
        }) }
        // The hold follows the draft to its new card, unless this change was the one that had been unclear.
        val holds = if (turn == Turn.Undo || turn is Turn.UndoSteps) next.holds else settled(next.holds, id, before, rows)
        carriedHold = holds[id]
        conversation = next.copy(draftMessageId = null, draftFocus = false, holds = if (id == null) holds else holds - id)
        localState.update { it.copy(canUndo = conversation.canUndo) }
        val prompt = when {
            turn == Turn.Undo -> "Đã hoàn tác chỉnh sửa."
            turn is Turn.UndoSteps -> conversation.undo.size.let { done -> "Đã hoàn tác ${minOf(turn.count, done)} lần chỉnh sửa." + if (done < turn.count) " Nháp chỉ có bấy nhiêu lần sửa." else "" }
            rows.isEmpty() -> "Đã bỏ các dòng nháp. Sổ vẫn giữ nguyên."
            rows.size == before.size - 1 -> before.first { it !in rows || before.count(it::equals) > rows.count(it::equals) }.let { gone ->
                "Đã cập nhật nháp, bỏ ${gone.note.ifBlank { gone.categoryName }} ${MoneyFormatter.format(gone.amount)}, còn ${rows.size} khoản."
            }
            row != null -> "Đã cập nhật ${rows.size} khoản nháp, khoản ${row + 1} là ${rows[row].note.ifBlank { rows[row].categoryName }} ${MoneyFormatter.format(rows[row].amount)}. Bạn kiểm tra trước khi lưu nhé."
            else -> "Đã cập nhật ${rows.size} khoản nháp. Bạn kiểm tra trước khi lưu nhé."
        }
        return AssistantAnswer(prompt, listOfNotNull(draftCard(rows)))
    }

    private fun draftCard(rows: List<Transaction>): AnswerCard? = when (rows.size) {
        0 -> null
        1 -> AnswerCard.DraftTransaction(rows.single())
        else -> AnswerCard.Batch(rows)
    }

    private fun toDraft(entry: AssistantIntent.AddTransaction, categories: List<Category>, now: Long): Transaction {
        val category = categories.find { it.type == entry.type && it.name == entry.categoryName }
        return Transaction(
            amount = entry.amount, type = entry.type, note = entry.note,
            categoryId = category?.id ?: 0L, categoryName = category?.name.orEmpty(), categoryEmoji = category?.emoji.orEmpty(),
            paymentMethod = entry.paymentMethod,
            timestampEpochMillis = java.time.Instant.ofEpochMilli(now).atZone(zoneId).plusDays(entry.dayOffset.toLong()).toInstant().toEpochMilli(),
        )
    }

    private suspend fun handleTurn(
        turn: Turn, categories: List<Category>, now: Long,
        route: RouteResult = RouteResult(AssistantIntent.Help, IntentSource.ON_DEVICE),
        said: String,
    ) {
        val currency = settingsRepository.observeSettings().first().currency
        val money = { amount: Long -> MoneyFormatter.format(amount, currency) }
        appendAssistant(noteGap(reply(turn, categories, now, route, said, money)), route)
    }

    /** A total up to today says less when nothing was written down for days. Only the user knows whether something is missing. */
    private suspend fun noteGap(answer: AssistantAnswer): AssistantAnswer {
        val total = answer.facts.any { it.id == "total" || it.id == "expense" || it.id == "top_category" }
        val period = conversation.period
        if (gapNoted || !total || answer.status != ReplyStatus.ANSWERED || ledger == null || !(period == Period.ThisWeek || period == Period.ThisMonth || period is Period.LastNDays)) return answer
        val now = clock()
        val last = ledger.between(now - GAP_LOOKBACK, now).filterNot { it.isDeleted }.maxOfOrNull { it.timestampEpochMillis }
        val days = FinancialInsightEngine.idleDays(last, now, zoneId)
        if (days < GAP_DAYS) return answer
        gapNoted = true
        return answer.copy(text = "${answer.text} $days ngày gần đây chưa ghi khoản nào nên số này có thể thiếu.")
    }

    private fun askGemini(messageId: String) {
        val state = localState.value
        val asked = state.messages.firstOrNull { it.id == messageId }?.question ?: return
        if (state.isThinking || state.showConsentDialog || state.draft?.isSaving == true) return
        localState.update { it.copy(isThinking = true) }
        viewModelScope.launch { askLedger(messageId, asked) }
    }

    /** The question again, this time read by Gemini together with the totals. The reply of the device stays above. */
    private suspend fun askLedger(messageId: String, asked: String) {
        fun fail(text: String, detail: String? = null) = appendAssistant(AssistantAnswer(text, status = ReplyStatus.CLOUD_UNAVAILABLE), RouteResult(AssistantIntent.Unknown(asked), IntentSource.ON_DEVICE), detail ?: "Câu trả lời trên máy ở trên vẫn dùng được.")
        question = null
        reasoning = "tap -> ledger question"
        try {
            val now = clock()
            val categories = transactionRepository.observeCategories().first()
            val names = categories.map { it.name }
            val money = settingsRepository.observeSettings().first().currency.let { currency -> { amount: Long -> MoneyFormatter.format(amount, currency) } }
            val safe = try { dailySafe?.invoke() } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
            val brief: LedgerBrief = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { requireNotNull(insights).brief(now, zoneId, SemanticFrame(asked, names, now, zoneId).period, safe) }
            val outcome = router.askLedger(asked, ParseContext(categoryNames = names, nowEpochMillis = now, zoneId = zoneId), brief) {
                currentCloudAccess().also { access -> if (access == CloudAccess.ALLOWED) localState.update { it.copy(isUsingCloud = true) } }
            }
            if (outcome is LedgerOutcome.Unavailable && outcome.needsConsent) {
                pendingLedgerQuestion = messageId
                localState.update { it.copy(isThinking = false, showConsentDialog = true) }
                return
            }
            // One question, one reply: the button goes once it was used.
            localState.update { state -> state.copy(messages = state.messages.map { if (it.id == messageId) it.copy(question = null) else it }) }
            when (outcome) {
                is LedgerOutcome.Written -> {
                    val reply = LedgerReply.read(outcome.text, brief, asked, money)
                    if (reply == null) return fail("Câu trả lời của Gemini không khớp với sổ nên mình không hiện. Bạn xem câu trả lời trên máy ở trên nhé.", "Gemini đã phản hồi nhưng có chỗ không khớp với sổ. Câu này vẫn được tính một lượt.")
                    val rows = reply.figures.filter { it.unit == com.example.student_wallet.feature.assistant.domain.BriefFigure.Unit.MONEY }.map { Metric(it.label, it.value) }
                    appendAssistant(AssistantAnswer(reply.text, if (rows.isEmpty()) emptyList() else listOf(AnswerCard.Analysis("Số theo sổ", rows))), RouteResult(AssistantIntent.Unknown(asked), IntentSource.CLOUD_AND_LEDGER, cloudUsed = true),
                        "Gemini đọc câu hỏi cùng số tổng hợp của sổ rồi viết câu trả lời, nên có thể hiểu sai ý. Số tiền do ứng dụng điền từ sổ. Ghi chú, tên và từng giao dịch không được gửi.")
                }
                is LedgerOutcome.NotInLedger -> appendAssistant(AssistantAnswer(LedgerReply.read(outcome.text, brief, asked, money)?.text ?: "Số tổng hợp của sổ không có phần này. Bạn mở tab Giao dịch để xem từng khoản nhé.", status = ReplyStatus.NO_DATA),
                    RouteResult(AssistantIntent.Unknown(asked), IntentSource.CLOUD_AND_LEDGER, cloudUsed = true), "Gemini chỉ được xem tổng thu, tổng chi, từng nhóm và ngân sách. Câu này vẫn được tính một lượt.")
                LedgerOutcome.OffTopic -> appendAssistant(AssistantAnswer("Câu này không hỏi về thu chi nên mình không trả lời từ sổ được. Bạn thử hỏi về tiền thu, tiền chi hoặc ngân sách nhé.", status = ReplyStatus.NOT_SUPPORTED),
                    RouteResult(AssistantIntent.Unknown(asked), IntentSource.CLOUD_AND_LEDGER, cloudUsed = true), "Gemini đã đọc câu hỏi và thấy không liên quan tới thu chi. Câu này vẫn được tính một lượt.")
                is LedgerOutcome.Unavailable -> RouteResult(AssistantIntent.Unknown(asked), IntentSource.ON_DEVICE, cloudFallbackReason = outcome.reason).let { result ->
                    fail(cloudProblem(result)?.text ?: "Chưa hỏi được Gemini. Bạn xem câu trả lời trên máy ở trên nhé.", routingDetail(result))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            fail("Chưa hỏi được Gemini. Bạn xem câu trả lời trên máy ở trên nhé.")
        } finally {
            localState.update { it.copy(isUsingCloud = false) }
            refreshCloudUsage()
        }
    }

    private suspend fun reply(turn: Turn, categories: List<Category>, now: Long, route: RouteResult, said: String, money: (Long) -> String): AssistantAnswer {
        val changesDraft = turn is Turn.Edit || turn is Turn.Revised || turn is Turn.Append || turn == Turn.Undo || turn is Turn.UndoSteps
        if (changesDraft && conversation.stale) {
            conversation = conversation.copy(stale = false, draftFocus = true).held(if (turn is Turn.Revised && turn.rows.size < pendingRows().size) Hold.REMOVE else Hold.CHANGE)
            return AssistantAnswer("Nháp ${pendingRows().size} khoản này đã để hơn 10 phút nên mình chưa đổi gì. Nếu vẫn muốn sửa nháp này, bạn nhắn lại nhé.", status = ReplyStatus.ASKED)
        }
        return when (turn) {
            is Turn.Reasoned -> {
                val goal = conversation.goal
                remember(conversation.after(turn))
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { requireNotNull(insights).reason(turn.question, now, zoneId, goal, money) }
            }
            is Turn.Rethink -> error("Handled before")
            is Turn.Cancel -> cancel(turn, categories, now, route, money)
            is Turn.Resume -> {
                remember(turn.context.copy(draftMessageId = conversation.draftMessageId))
                reply(turn.again, categories, now, route, said, money)
            }
            Turn.Redraft -> {
                val rows = conversation.cancelled
                remember(conversation.dropped().copy(cancelled = emptyList()))
                askForCategory(AssistantAnswer("Mình đã soạn lại nháp. Bạn kiểm tra trước khi lưu nhé.", listOfNotNull(draftCard(rows))), categories)
            }
            is Turn.OpenSaved -> openSaved(turn.ids)
            is Turn.Unclear -> {
                remember(conversation.held(turn.hold).copy(draftFocus = true, unfinished = null, awaiting = null))
                AssistantAnswer(holdText(turn.hold, pendingRows()), status = ReplyStatus.ASKED)
            }
            Turn.Keep -> {
                remember(conversation.copy(draftFocus = true, unfinished = null, awaiting = null, stale = false, holds = conversation.holds - conversation.draftMessageId.orEmpty()))
                AssistantAnswer("Mình giữ nguyên nháp ${pendingRows().size} khoản: ${RowReference.list(pendingRows(), money)}. Bạn bấm Lưu trên thẻ khi đã đúng.", status = ReplyStatus.ASKED)
            }
            is Turn.Query -> {
                remember(conversation.after(turn))
                buildAnswer(turn.intent, categories, now)
            }
            is Turn.Question -> {
                remember(conversation.after(turn))
                val estimate = if (turn.context.planning && turn.context.income == null) {
                    insights?.suggestedIncome(now, zoneId)
                } else null
                val question = if (estimate == null) turn.text else
                    turn.text + " Trung bình ${estimate.second} tháng có thu gần đây là ${money(estimate.first)}."
                val options = buildList {
                    addAll(turn.options)
                    if (estimate != null) add("Thu nhập ${estimate.first}đ")
                    if (turn.context.planning && turn.context.income != null) add("0")
                    if (turn.context.missingAmount != null || turn.context.planning) add("Hủy")
                }
                AssistantAnswer(question, if (options.isEmpty()) emptyList() else listOf(AnswerCard.Choices(options)), ReplyStatus.ASKED)
            }
            is Turn.Reply -> {
                // A refusal or a digression settles nothing, so what was being asked still stands.
                remember(conversation.copy(pendingEntry = null))
                AssistantAnswer(turn.text, status = turn.status)
            }
            is Turn.Drafts -> {
                val rows = turn.entries.rows.map { toDraft(it, categories, now) }
                if (conversation.appending && pendingRows().isNotEmpty()) return revise(Turn.Append(turn.entries.rows), pendingRows() + rows, pendingRows(), said)
                remember(conversation.left())
                val result = requireNotNull(draftCard(rows))
                val prompt = if (rows.size == 1) "Bạn kiểm tra khoản này nhé." else "Mình tìm thấy ${rows.size} khoản. Chạm từng dòng để chỉnh."
                askForCategory(AssistantAnswer(turn.entries.explanation ?: prompt, listOf(result)), categories)
            }
            is Turn.Edit, is Turn.Revised, is Turn.Append, Turn.Undo, is Turn.UndoSteps -> {
                val before = pendingRows()
                val rows = when (turn) {
                    is Turn.Edit -> before.toMutableList().also { it[turn.index] = turn.row }
                    is Turn.Revised -> turn.rows
                    is Turn.Append -> before + turn.rows.map { toDraft(it, categories, now) }
                    is Turn.UndoSteps -> conversation.undo.let { it.getOrNull((it.size - turn.count).coerceAtLeast(0)) }
                    else -> conversation.undo.lastOrNull()
                }
                if (rows == null) {
                    AssistantAnswer("Không còn thao tác sửa nháp để hoàn tác.")
                } else {
                    revise(turn, rows, before, said)
                }
            }
            is Turn.Goal -> {
                remember(conversation.after(turn))
                val reading = if (turn.missing != null) null else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    insights?.evidence(listOf(AdviceTool.SAVING_GOAL), Period.ThisMonth, now, zoneId, turn)?.reading
                }
                ScenarioMath.goal(turn, money).let { it.copy(text = it.text + ScenarioMath.goalRoom(turn, reading?.usualLeft, reading?.monthsSeen ?: 0, money)) }
            }
            is Turn.Analysis, is Turn.Plan, Turn.Recurring, is Turn.Scenario -> {
                remember(conversation.after(turn))
                if (turn is Turn.Analysis && turn.kind == AnalysisKind.ALLOWANCE && turn.category == null) allowance(turn, now, money)?.let { return it }
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    requireNotNull(insights).answer(turn, categories, now, zoneId, money)
                }
            }
        }
    }

    /** Safe to spend is the budget feature's own figure. What was spent today and what the budget has left are said apart from it. */
    private suspend fun allowance(turn: Turn.Analysis, now: Long, money: (Long) -> String): AssistantAnswer? {
        val safe = if (turn.period != Period.Today) null else try {
            dailySafe?.invoke()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        val button = listOf(AnswerCard.OpenPlace(AppDestination(AppPlace.BUDGET))).filter { AppPlace.BUDGET in places }
        if (safe == null) return if (button.isEmpty()) null else requireNotNull(insights).answer(turn, emptyList(), now, zoneId, money).let { it.copy(cards = it.cards + button) }
        val today = Period.Today.toDateRange(now, zoneId).let { range -> ledger?.between(range.startInclusive, range.endExclusive).orEmpty() }.filter { it.type == TransactionType.EXPENSE && !it.isDeleted }.sumOf { it.amount }
        val spent = if (today == 0L) "Hôm nay bạn chưa ghi khoản chi nào." else "Hôm nay bạn đã chi ${money(today)}."
        val text = if (safe.remaining <= 0) "Ngân sách kỳ này đã dùng hết" + (if (safe.remaining < 0) " và vượt ${money(-safe.remaining)}" else "") + ", nên mức chi an toàn là 0 đ. $spent"
            else "Mức chi an toàn theo Ngân sách là ${money(safe.perDay)} mỗi ngày, tính từ hôm nay. Ngân sách còn ${money(safe.remaining)} cho ${safe.daysLeft} ngày. $spent"
        return AssistantAnswer(text, button)
    }

    /** Opens the entry the user just saved. Changing it still takes their own tap on Save. */
    private suspend fun openSaved(ids: List<Long>): AssistantAnswer {
        val shown = localState.value.messages.flatMap { it.cards }.flatMap { card -> when (card) { is AnswerCard.DraftTransaction -> listOf(card.draft); is AnswerCard.TransactionList -> card.items; else -> emptyList() } }.associateBy { it.id }
        // After a restore the same id can be someone else's entry. An edited one still shares its price, note or time.
        val rows = transactionRepository.observeTransactions().first().filter { row ->
            row.id in ids && !row.isDeleted && shown[row.id].let { it != null && (it.amount == row.amount || it.note == row.note || it.timestampEpochMillis == row.timestampEpochMillis) }
        }
        val message = localState.value.messages.lastOrNull { m -> m.cards.any { it is AnswerCard.DraftTransaction && it.draft.id in ids || it is AnswerCard.TransactionList && it.items.any { row -> row.id in ids } } }
        return when {
            rows.isEmpty() -> AssistantAnswer("Khoản đó không còn trong sổ.", status = ReplyStatus.NO_DATA)
            rows.size > 1 || message == null -> AssistantAnswer("Bạn vừa lưu ${rows.size} khoản. Chạm vào khoản cần mở trên thẻ “Đã ghi vào sổ”, hoặc xem ở tab Giao dịch.", status = ReplyStatus.ASKED)
            else -> {
                val editor = editorState(message.id, rows.single())
                localState.update { it.copy(draft = editor) }
                AssistantAnswer("Mình mở lại khoản vừa lưu. Đổi xong bạn bấm Lưu, hoặc xem ở tab Giao dịch.")
            }
        }
    }

    private suspend fun buildAnswer(
        intent: AssistantIntent,
        categories: List<Category>,
        now: Long,
    ): AssistantAnswer {
        val needsData = intent !is AssistantIntent.Unknown && intent != AssistantIntent.Help
        val period = when (intent) {
            is AssistantIntent.SpendingQuery -> intent.period
            is AssistantIntent.TopCategories -> intent.period
            is AssistantIntent.TopTransactions -> intent.period
            is AssistantIntent.CountTransactions -> intent.period
            AssistantIntent.ForecastTop -> Period.ThisMonth
            else -> null
        }
        val transactions = when {
            !needsData || intent is AssistantIntent.AddTransaction -> emptyList()
            ledger != null && period != null -> period.toDateRange(now, zoneId).let { ledger.between(it.startInclusive, it.endExclusive) }
            else -> transactionRepository.observeTransactions().first()
        }
        val currency = if (needsData) settingsRepository.observeSettings().first().currency else uiState.value.currency
        return answerEngine.answer(
            intent = intent,
            transactions = transactions,
            categories = categories,
            nowEpochMillis = now,
            zoneId = zoneId,
            formatMoney = { MoneyFormatter.format(it, currency) },
        )
    }

    private fun appendAssistant(answer: AssistantAnswer, result: RouteResult, detail: String? = null) {
        val messageId = nextId()
        val draft = answer.cards.firstOrNull()
        val priceHint = if (draft is AnswerCard.DraftTransaction || draft is AnswerCard.Batch) {
            val raw = localState.value.messages.lastOrNull { it.role == ChatRole.USER }?.text.orEmpty()
            val input = java.text.Normalizer.normalize(raw, java.text.Normalizer.Form.NFC)
            VietnameseAmountParser.findAllAmounts(input).mapNotNull { amount ->
                val phrase = input.substring(amount.start, amount.endExclusive)
                if (Regex("""\b(?:lop|lit|xi|xich|cu|chai|canh)\b""").containsMatchIn(FoldedText.fold(phrase))) {
                    "$phrase = ${MoneyFormatter.format(amount.amount)}"
                } else null
            }.distinct().take(3).joinToString(" · ")
        } else ""
        val suggestions = when {
            answer.next.isNotEmpty() -> answer.next
            draft is AnswerCard.Batch -> listOf("Bỏ món cuối", "Hủy nháp", "Chi tiêu tháng này")
            draft is AnswerCard.DraftTransaction -> listOf("Hủy nháp", "Chi tiêu tháng này")
            conversation.holds[conversation.draftMessageId] != null -> listOf(DialogueControl.KEEP_CHIP, "Hủy nháp") + if (conversation.awaiting == Slot.ROW) pendingRows().indices.take(4).map { "Dòng ${it + 1}" } else emptyList()
            conversation.awaiting == Slot.ROW -> pendingRows().indices.take(4).map { "Dòng ${it + 1}" } + "Hủy nháp"
            conversation.awaiting == Slot.CATEGORY -> latestCategories().filter { it.type == TransactionType.EXPENSE }.take(4).map { it.name }
            conversation.topic == Topic.DRAFT -> listOf("Hoàn tác").filter { conversation.canUndo } + listOf("Hủy nháp", "Chi tiêu tháng này")
            conversation.planning || conversation.topic == Topic.ENTRY -> listOf("Hủy")
            conversation.cancelled.isNotEmpty() && conversation.topic == Topic.NONE -> listOf(DialogueControl.REDRAFT_CHIP, "Chi tiêu tháng này")
            conversation.scenario != null -> requireNotNull(conversation.scenario).period.let { period ->
                listOfNotNull(NextSteps.neighbour(period)?.let { "Còn ${it.label()}?" }, "Chi tiêu ${period.label()}")
            }
            conversation.goal != null -> when (conversation.awaiting) {
                Slot.PRICE -> listOf("Hủy")
                Slot.SAVED -> listOf("Chưa có gì", "Dừng mục tiêu")
                Slot.MONTHS -> listOf("3 tháng", "6 tháng", "12 tháng")
                else -> listOfNotNull(conversation.goal?.months?.let { "Nếu ${it + 2} tháng?" }, "Dừng mục tiêu", "Lập kế hoạch tháng tới")
            }
            draft is AnswerCard.Plan -> listOf("Dự báo cuối tháng", "Khoản chi định kỳ")
            // A question, a refusal or an error did not answer anything, so no figure is there to follow up on.
            answer.status == ReplyStatus.ANSWERED || answer.status == ReplyStatus.NO_DATA ->
                NextSteps.after(conversation.lastQuery, answer, conversation.comparing) ?: AssistantDefaults.SUGGESTIONS
            else -> AssistantDefaults.SUGGESTIONS
        }
        localState.update {
            it.copy(
                isThinking = false,
                suggestions = suggestions,
                messages = it.messages + ChatMessage(
                    id = messageId,
                    role = ChatRole.ASSISTANT,
                    text = if (priceHint.isEmpty()) answer.text else "${answer.text}\n$priceHint",
                    cards = answer.cards + listOfNotNull(mentioned(answer.text)?.takeIf { place -> place in places && answer.cards.none { it is AnswerCard.OpenPlace } }?.let { AnswerCard.OpenPlace(AppDestination(it)) }),
                    status = answer.status,
                    trace = "$reasoning / ${if (result.cloudUsed) CloudNeed.CLOUD_CANDIDATE else CloudNeed.of(answer.status, wantsOpinion)}",
                    source = result.source,
                    routingDetail = detail ?: routingDetail(result),
                    timestampEpochMillis = clock(),
                    parts = answer.parts,
                    question = question.takeIf { mayAskAgain(answer) },
                ),
            )
        }
        question = null
        named(answer)?.let { conversation = conversation.copy(referent = it) }
        // Only now does the card exist that the memory points to.
        remember(if (draft is AnswerCard.Batch || draft is AnswerCard.DraftTransaction && draft.draft.id == 0L) conversation.copy(draftMessageId = messageId, draftFocus = true, holds = conversation.holds + listOfNotNull(carriedHold?.let { messageId to it })) else conversation)
        carriedHold = null
    }

    /** This was a question about the ledger, answered without Gemini seeing any figure, and nothing is open that a second reply would get in the way of. */
    private fun mayAskAgain(answer: AssistantAnswer): Boolean = insights != null && answer.status in setOf(ReplyStatus.ANSWERED, ReplyStatus.ASKED, ReplyStatus.NO_DATA, ReplyStatus.NOT_UNDERSTOOD) && conversation.topic in setOf(Topic.NONE, Topic.LEDGER, Topic.SCENARIO) &&
        answer.cards.none { it is AnswerCard.DraftTransaction || it is AnswerCard.Batch || it is AnswerCard.Plan }

    /** The one category an answer points out, which "nhóm đó" can mean next. A tie points out none. */
    private fun named(answer: AssistantAnswer): String? = when (conversation.lastQuery) {
        is AssistantIntent.TopCategories, AssistantIntent.ForecastTop -> answer.cards.filterIsInstance<AnswerCard.CategoryBreakdown>().firstOrNull()?.items
            ?.takeIf { items -> items.isNotEmpty() && items.count { it.amount == items[0].amount } == 1 }?.first()?.name
        is AssistantIntent.TopTransactions -> answer.cards.filterIsInstance<AnswerCard.TransactionList>().firstOrNull()?.items?.singleOrNull()?.categoryName
        is AssistantIntent.SpendingQuery -> answer.cards.filterIsInstance<AnswerCard.Analysis>().firstOrNull()?.takeIf { conversation.comparing && conversation.category == null && answer.facts.any { it.id == "top_change" } }?.rows?.firstOrNull()?.label
        else -> null
    }

    private fun onConsentAnswered(granted: Boolean) {
        if (!localState.value.showConsentDialog) return
        val pending = pendingConsentText
        pendingConsentText = null
        val asked = pendingLedgerQuestion
        pendingLedgerQuestion = null
        // Refused: the reply of the device is still there, and so is the button.
        localState.update { it.copy(showConsentDialog = false, isThinking = pending != null || asked != null && granted) }
        viewModelScope.launch {
            val access = try {
                preferences.setCloudConsent(granted)
                if (granted) CloudAccess.ALLOWED else CloudAccess.DECLINED
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _effects.trySend(AssistantEffect.ShowSnackbar("Chưa lưu được lựa chọn Gemini. Mình sẽ tiếp tục trên máy."))
                CloudAccess.DECLINED
            }
            // Opened from the settings, there is no question waiting.
            val question = asked?.takeIf { access == CloudAccess.ALLOWED }?.let { id -> localState.value.messages.firstOrNull { it.id == id }?.question }
            when {
                pending != null -> process(pending, access)
                question != null -> askLedger(requireNotNull(asked), question)
                else -> {
                    localState.update { it.copy(isThinking = false) }
                    refreshCloudUsage()
                }
            }
        }
    }

    private fun report(messageId: String) {
        val messages = localState.value.messages
        val index = messages.indexOfFirst { it.id == messageId }
        if (index < 0) return
        val message = messages[index]
        if (message.role != ChatRole.ASSISTANT || message.source == null) return
        val question = messages.subList(0, index).lastOrNull { it.role == ChatRole.USER }?.text
            ?.let(CloudInputGuard::mask)
        val answer = CloudInputGuard.mask(message.text)
        val text = if (question != null) "Hỏi: $question\nĐáp: $answer" else answer
        viewModelScope.launch {
            preferences.addReport(ReportedMessage(id = message.id, text = text, timestampEpochMillis = clock()))
            _effects.send(AssistantEffect.ShowSnackbar("Cảm ơn bạn đã báo cáo"))
        }
    }

    private fun openDraft(messageId: String, preview: Transaction) {
        if (localState.value.draft != null || messageId in cleared) return
        val message = localState.value.messages.firstOrNull { it.id == messageId }
        val transaction = message?.cards?.filterIsInstance<AnswerCard.DraftTransaction>()?.firstOrNull()?.draft
            ?: preview.takeIf { message == null || it.id != 0L } ?: return
        if (transaction.id == 0L) {
            val draft = editorState(messageId, transaction)
            localState.update { it.copy(draft = draft) }
            return
        }
        viewModelScope.launch {
            try {
                val stored = transactionRepository.observeTransactions().first()
                    .firstOrNull { it.id == transaction.id && !it.isDeleted }
                if (stored == null) {
                    _effects.send(AssistantEffect.ShowSnackbar("Giao dịch không còn trong sổ."))
                } else if (localState.value.draft == null) {
                    val draft = editorState(messageId, stored)
                    localState.update { it.copy(draft = draft) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _effects.send(AssistantEffect.ShowSnackbar("Chưa mở được giao dịch. Bạn thử lại nhé."))
            }
        }
    }

    private fun startExpense(categoryName: String?, note: String) {
        if (localState.value.draft != null) return
        val categories = categoriesState.value
        if (categories == null) {
            viewModelScope.launch {
                categoriesState.filterNotNull().first()
                startExpense(categoryName, note)
            }
            return
        }
        val type = TransactionType.EXPENSE
        val categoryId = resolveCategoryId(categories, type, null, categoryName)
        val category = categories.firstOrNull { it.id == categoryId }
        val transaction = Transaction(
            amount = 0,
            type = type,
            categoryId = category?.id ?: 0,
            categoryName = category?.name.orEmpty(),
            categoryEmoji = category?.emoji.orEmpty(),
            note = note.take(MAX_NOTE_LENGTH),
            paymentMethod = PaymentMethod.CASH,
            timestampEpochMillis = clock(),
        )
        val message = ChatMessage(
            id = nextId(),
            role = ChatRole.ASSISTANT,
            text = "Bạn nhập số tiền thực trả rồi kiểm tra trước khi lưu nhé.",
            cards = listOf(AnswerCard.DraftTransaction(transaction)),
            timestampEpochMillis = clock(),
        )
        val draft = editorState(message.id, transaction)
        localState.update { it.copy(mealBudget = null, draft = draft, messages = it.messages + message) }
        remember(conversation.left().copy(draftMessageId = message.id, draftFocus = true, undo = emptyList()))
    }

    private fun editorState(messageId: String, transaction: Transaction) = DraftEditorState(
        messageId = messageId,
        amountText = transaction.amount.takeIf { it > 0 }?.toString().orEmpty(),
        type = transaction.type,
        categoryId = resolveCategoryId(latestCategories(), transaction.type, transaction.categoryId, transaction.categoryName),
        note = transaction.note,
        paymentMethod = transaction.paymentMethod,
        timestampEpochMillis = if (transaction.id > 0 || transaction.timestampEpochMillis > 0) {
            transaction.timestampEpochMillis
        } else clock(),
        transactionId = transaction.id.takeIf { it > 0 },
    ).also { draftBaseline = it }

    private fun confirmDraft() {
        val draft = localState.value.draft ?: return
        // A chat message may be changing or cancelling this very draft.
        if (draft.isSaving || localState.value.isThinking) return
        if (draft.transactionId == null && localState.value.messages.any { it.id == draft.messageId } && draft.messageId !in openDrafts()) {
            localState.update { it.copy(draft = null) }
            _effects.trySend(AssistantEffect.ShowSnackbar("Nháp này đã hủy hoặc đã lưu."))
            return
        }
        if (draft.transactionId == null && draft.batchIndex == null && heldBack(draft.messageId)) {
            updateDraft { it.copy(error = "Nháp này đang chờ bạn xác nhận trong khung chat.") }
            return
        }
        val amountInput = DraftAmountInput.parse(draft.amountText)
        val amount = amountInput.amount
        if (amount == null) {
            updateDraft { it.copy(error = amountInput.error) }
            return
        }
        val category = latestCategories().firstOrNull { it.id == draft.categoryId && it.type == draft.type }
        if (category == null) {
            updateDraft { it.copy(error = DRAFT_CATEGORY_REQUIRED) }
            return
        }
        updateDraft { it.copy(isSaving = true, error = null) }
        viewModelScope.launch {
            try {
                val transaction = Transaction(
                    id = draft.transactionId ?: 0,
                    amount = amount,
                    type = draft.type,
                    categoryId = category.id,
                    categoryName = category.name,
                    categoryEmoji = category.emoji,
                    note = draft.note.trim(),
                    paymentMethod = draft.paymentMethod,
                    timestampEpochMillis = draft.timestampEpochMillis,
                )
                if (draft.batchIndex != null) {
                    val batch = requireNotNull(card(draft.messageId) as? AnswerCard.Batch)
                    val revised = batch.rows.toMutableList()
                    revised[draft.batchIndex] = transaction
                    updateRows(draft.messageId, revised)
                    remember(changed(draft.messageId, batch.rows, draft.batchIndex).let { it.copy(holds = settled(it.holds, draft.messageId, batch.rows, revised)) })
                    localState.update { it.copy(draft = null) }
                    return@launch
                }
                val editing = draft.transactionId != null
                if (editing && !transactionEditor.update(transaction)) {
                    showSaveError(draft, "Giao dịch không còn trong sổ.")
                    return@launch
                }
                val saved = if (editing) transaction else transaction.copy(id = transactionRepository.addTransaction(transaction))
                val kind = if (draft.type == TransactionType.EXPENSE) "khoản chi" else "khoản thu"
                val action = if (editing) "Đã cập nhật" else "Đã lưu"
                val reply = ChatMessage(
                    id = nextId(),
                    role = ChatRole.ASSISTANT,
                    text = "$action $kind ${MoneyFormatter.format(amount, uiState.value.currency)} " +
                        "vào ${category.emoji} ${category.name}.",
                    timestampEpochMillis = clock(),
                    saved = true,
                )
                localState.update { state ->
                    val refreshed = state.messages.map { message ->
                        if (message.id == draft.messageId) {
                            message.copy(cards = message.cards.map { card ->
                                when (card) {
                                    is AnswerCard.DraftTransaction -> card.copy(draft = saved)
                                    is AnswerCard.TransactionList -> card.copy(items = card.items.map { if (it.id == saved.id) saved else it })
                                    else -> card
                                }
                            })
                        } else message
                    }
                    state.copy(
                        draft = null,
                        messages = refreshed + reply,
                    )
                }
                if (!editing) saved(draft.messageId, listOf(saved.id))
                _effects.send(AssistantEffect.ShowSnackbar("$action giao dịch"))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showSaveError(draft, "Không lưu được giao dịch, vui lòng thử lại.")
            }
        }
    }

    private fun updateDraft(transform: (DraftEditorState) -> DraftEditorState) {
        localState.update { state ->
            val current = state.draft?.takeUnless { it.isSaving } ?: return@update state
            val updated = transform(current)
            val fields = updated.copy(error = null, isSaving = false, hasUnsavedChanges = false)
            state.copy(draft = updated.copy(hasUnsavedChanges = fields != draftBaseline))
        }
    }

    private fun showSaveError(draft: DraftEditorState, message: String) {
        localState.update { it.copy(draft = draft.copy(error = message, isSaving = false)) }
    }

    private fun latestCategories(): List<Category> = categoriesState.value.orEmpty()

    private fun resolveCategoryId(
        categories: List<Category>,
        type: TransactionType,
        preferredId: Long?,
        preferredName: String?,
    ): Long? {
        val ofType = categories.filter { it.type == type && it.id > 0 }
        if (preferredId != null && preferredId > 0) {
            return ofType.firstOrNull { it.id == preferredId }?.id
        }
        val name = preferredName?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return ofType.firstOrNull { it.name.equals(name, ignoreCase = true) }?.id
    }

    private fun nextId(): String = "msg-${messageCounter++}"

    private fun chatMessage(role: ChatRole, text: String, source: IntentSource? = null) = ChatMessage(
        id = nextId(),
        role = role,
        text = text,
        source = source,
        timestampEpochMillis = clock(),
    )

    private companion object {
        private val PERCENT = Regex("""\d\s*%|\d\s*phan tram""")
        val MEAL_REQUEST = Regex("""^(?:(?:hay|ban|giup minh)\s+)*(?:goi y (?:mon|bua|do an)|(?:hom nay |toi nay |trua nay )?an gi|nen an gi (?:voi|tam|khoang|duoi|trua nay|toi nay|hom nay))\b""")
        private val DAILY_SAFE = Regex("""\b(?:muc chi an toan|chi an toan|an toan moi ngay|moi ngay (?:nen|duoc|con duoc) (?:chi|tieu|xai))\b""")
        private val AFTER_SAVING = listOf("Hôm nay tiêu bao nhiêu?", "Chi tiêu tháng này")
        const val MAX_NOTE_LENGTH = 200
        const val MAX_UNDO = 20
        const val GAP_DAYS = 3
        const val GAP_LOOKBACK = 60L * 86_400_000
        const val REPEAT_WINDOW_MILLIS = 1_200L
    }
}
