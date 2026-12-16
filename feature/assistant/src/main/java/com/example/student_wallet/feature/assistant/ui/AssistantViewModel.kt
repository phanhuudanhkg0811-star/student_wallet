package com.example.student_wallet.feature.assistant.ui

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
import com.example.student_wallet.feature.assistant.data.rules.FoldedText
import com.example.student_wallet.feature.assistant.data.rules.VietnameseAmountParser
import com.example.student_wallet.feature.assistant.domain.AssistantIntent
import com.example.student_wallet.feature.assistant.domain.CloudAccess
import com.example.student_wallet.feature.assistant.domain.CloudInputGuard
import com.example.student_wallet.feature.assistant.domain.IntentRouter
import com.example.student_wallet.feature.assistant.domain.IntentSource
import com.example.student_wallet.feature.assistant.domain.LocalAssistantHelp
import com.example.student_wallet.feature.assistant.domain.ParseContext
import com.example.student_wallet.feature.assistant.domain.QuotaPolicy
import com.example.student_wallet.feature.assistant.domain.RouteResult
import com.example.student_wallet.feature.assistant.domain.UnavailableReason
import com.example.student_wallet.feature.assistant.domain.answer.AnswerCard
import com.example.student_wallet.feature.assistant.domain.answer.AnswerEngine
import com.example.student_wallet.feature.assistant.domain.answer.AssistantAnswer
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
    private val dailyCap: () -> Int = { QuotaPolicy.DEFAULT_MAX_PER_DAY },
) : ViewModel() {

    private var messageCounter = 0L
    private var pendingConsentText: String? = null
    private var draftBaseline: DraftEditorState? = null
    private val quotaCalendar = QuotaPolicy(zoneId = zoneId, clock = clock)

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
        when (intent) {
            is AssistantUiIntent.UpdateInput -> localState.update { it.copy(input = intent.text) }
            is AssistantUiIntent.SendMessage -> send(intent.text)
            is AssistantUiIntent.SuggestionClicked -> send(intent.text, localOnly = true)
            AssistantUiIntent.OpenMealSuggestions ->
                localState.update { it.copy(mealBudget = AssistantDefaults.DEFAULT_MEAL_BUDGET) }
            AssistantUiIntent.DismissMealSuggestions -> localState.update { it.copy(mealBudget = null) }
            is AssistantUiIntent.VoiceResult -> intent.text?.takeIf { it.isNotBlank() }?.let(::send)
            is AssistantUiIntent.VoiceAvailabilityChanged ->
                localState.update { it.copy(voiceAvailable = intent.available) }
            is AssistantUiIntent.ConsentAnswered -> onConsentAnswered(intent.granted)
            is AssistantUiIntent.ReportMessage -> report(intent.messageId)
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
        if (text.isEmpty() || state.isThinking || state.showConsentDialog) return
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
                    it.messages + chatMessage(ChatRole.ASSISTANT, guidance)
                }
                it.copy(input = "", messages = messages)
            }
            return
        }
        if (MEAL_REQUEST.containsMatchIn(FoldedText.fold(text))) {
            val budget = VietnameseAmountParser.parse(text) ?: AssistantDefaults.DEFAULT_MEAL_BUDGET
            localState.update { it.copy(input = "", mealBudget = budget) }
            return
        }
        val previous = state.messages.lastOrNull { it.role == ChatRole.USER }
        if (previous != null && previous.text == text &&
            clock() - previous.timestampEpochMillis in 0L until REPEAT_WINDOW_MILLIS
        ) return
        val userMessage = chatMessage(ChatRole.USER, text)
        val helpReply = LocalAssistantHelp.answer(text)?.let { chatMessage(ChatRole.ASSISTANT, it, IntentSource.ON_DEVICE) }
        localState.update {
            it.copy(
                input = "",
                isThinking = helpReply == null,
                messages = it.messages + listOfNotNull(userMessage, helpReply),
            )
        }
        if (helpReply == null) {
            viewModelScope.launch { process(text, if (localOnly) CloudAccess.LOCAL_ONLY else null) }
        }
    }

    private suspend fun process(text: String, cloudAccess: CloudAccess? = null) {
        try {
            val categories = transactionRepository.observeCategories().first()
            val now = clock()
            val context = ParseContext(
                categoryNames = categories.map { it.name },
                nowEpochMillis = now,
                zoneId = zoneId,
            )
            val result = router.route(text, context) { cloudAccess ?: currentCloudAccess() }
            if (result.needsConsent) {
                pendingConsentText = text
                localState.update { it.copy(isThinking = false, showConsentDialog = true) }
                return
            }
            notifyFallback(result)
            val answer = buildAnswer(result.intent, categories, now)
            appendAssistant(answer, result)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            localState.update {
                it.copy(
                    isThinking = false,
                    messages = it.messages + chatMessage(
                        ChatRole.ASSISTANT,
                        "Xin lỗi, mình chưa xử lý được câu này. Bạn thử hỏi lại nhé.",
                    ),
                )
            }
        } finally {
            refreshCloudUsage()
        }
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
        val limit = runCatching(dailyCap).getOrDefault(QuotaPolicy.DEFAULT_MAX_PER_DAY)
        val usedToday = try {
            quotaCalendar.usedToday(preferences.quotaState())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        localState.update { it.copy(cloudCallsToday = usedToday, dailyCloudLimit = limit) }
    }

    private fun notifyFallback(result: RouteResult) {
        val message = when (result.cloudFallbackReason) {
            UnavailableReason.QUOTA_EXCEEDED -> "Hôm nay đã hết lượt hỏi Gemini."
            UnavailableReason.RATE_LIMITED -> "Gemini đang giới hạn lượt hỏi. Bạn thử lại sau nhé."
            UnavailableReason.OFFLINE -> "Đang ngoại tuyến nên chưa hỏi được Gemini."
            UnavailableReason.ERROR -> "Chưa kết nối được với Gemini. Bạn thử lại sau nhé."
            UnavailableReason.DISABLED, UnavailableReason.NOT_CONSENTED,
            UnavailableReason.SENSITIVE, UnavailableReason.INVALID_INPUT, null -> null
        }
        if (message != null) _effects.trySend(AssistantEffect.ShowSnackbar(message))
    }

    private suspend fun buildAnswer(
        intent: AssistantIntent,
        categories: List<Category>,
        now: Long,
    ): AssistantAnswer {
        val needsData = intent !is AssistantIntent.Unknown && intent != AssistantIntent.Help
        val transactions = if (needsData) transactionRepository.observeTransactions().first() else emptyList()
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

    private fun appendAssistant(answer: AssistantAnswer, result: RouteResult) {
        localState.update {
            it.copy(
                isThinking = false,
                messages = it.messages + ChatMessage(
                    id = nextId(),
                    role = ChatRole.ASSISTANT,
                    text = answer.text,
                    cards = answer.cards,
                    source = result.source,
                    timestampEpochMillis = clock(),
                ),
            )
        }
    }

    private fun onConsentAnswered(granted: Boolean) {
        val pending = pendingConsentText ?: return
        pendingConsentText = null
        localState.update { it.copy(showConsentDialog = false, isThinking = true) }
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
            process(pending, access)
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
        if (localState.value.draft != null) return
        val transaction = localState.value.messages.firstOrNull { it.id == messageId }
            ?.cards?.filterIsInstance<AnswerCard.DraftTransaction>()?.firstOrNull()?.draft ?: preview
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
        if (draft.isSaving) return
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
                )
                localState.update { state ->
                    val refreshed = state.messages.map { message ->
                        if (message.id == draft.messageId) {
                            message.copy(cards = message.cards.map { card ->
                                if (card is AnswerCard.DraftTransaction) card.copy(draft = saved) else card
                            })
                        } else message
                    }
                    state.copy(
                        draft = null,
                        messages = refreshed + reply,
                    )
                }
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
        val MEAL_REQUEST = Regex("""^(?:(?:hay|ban|giup minh)\s+)*(?:goi y (?:mon|bua|do an)|(?:hom nay |toi nay |trua nay )?an gi)\b""")
        const val MAX_NOTE_LENGTH = 200
        const val REPEAT_WINDOW_MILLIS = 1_200L
    }
}
