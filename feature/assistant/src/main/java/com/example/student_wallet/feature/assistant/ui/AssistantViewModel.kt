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
import com.example.student_wallet.feature.assistant.domain.IntentRouter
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.ZoneId

class AssistantViewModel(
    private val transactionRepository: TransactionRepository,
    private val transactionEditor: TransactionEditor,
    private val settingsRepository: SettingsRepository,
    private val router: IntentRouter,
    private val answerEngine: AnswerEngine,
    private val preferences: AssistantPreferences,
    private val clock: () -> Long,
    private val zoneId: ZoneId,
    private val quotaPolicy: QuotaPolicy = QuotaPolicy(zoneId = zoneId, clock = clock),
) : ViewModel() {

    private var messageCounter = 0L
    private var pendingConsentText: String? = null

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

    private val categoriesState: StateFlow<List<Category>> = transactionRepository.observeCategories()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val uiState: StateFlow<AssistantUiState> = combine(
        localState,
        categoriesState,
        settingsRepository.observeSettings(),
    ) { local, categories, settings ->
        local.copy(categories = categories, currency = settings.currency)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = localState.value,
    )

    fun onIntent(intent: AssistantUiIntent) {
        when (intent) {
            is AssistantUiIntent.UpdateInput -> localState.update { it.copy(input = intent.text) }
            is AssistantUiIntent.SendMessage -> send(intent.text)
            is AssistantUiIntent.SuggestionClicked -> send(intent.text)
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
                it.copy(amountText = intent.text.filter(Char::isDigit).take(MAX_AMOUNT_DIGITS), error = null)
            }
            is AssistantUiIntent.UpdateDraftType -> updateDraft { draft ->
                if (draft.type == intent.type) {
                    draft
                } else {
                    val categories = latestCategories()
                    val currentName = categories.firstOrNull { it.id == draft.categoryId }?.name
                    draft.copy(
                        type = intent.type,
                        categoryId = resolveCategoryId(categories, intent.type, null, currentName),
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

    private fun send(rawText: String) {
        val text = rawText.trim()
        val state = localState.value
        if (text.isEmpty() || state.isThinking || state.showConsentDialog) return
        if (MEAL_REQUEST.containsMatchIn(FoldedText.fold(text))) {
            val budget = VietnameseAmountParser.parse(text) ?: AssistantDefaults.DEFAULT_MEAL_BUDGET
            localState.update { it.copy(input = "", mealBudget = budget) }
            return
        }
        localState.update {
            it.copy(
                input = "",
                isThinking = true,
                messages = it.messages + ChatMessage(
                    id = nextId(),
                    role = ChatRole.USER,
                    text = text,
                    timestampEpochMillis = clock(),
                ),
            )
        }
        viewModelScope.launch { process(text) }
    }

    private suspend fun process(text: String) {
        try {
            val categories = transactionRepository.observeCategories().first()
            val now = clock()
            val context = ParseContext(
                categoryNames = categories.map { it.name },
                nowEpochMillis = now,
                zoneId = zoneId,
            )
            val result = router.route(text, context, currentCloudAccess())
            if (result.needsConsent) {
                pendingConsentText = text
                localState.update { it.copy(isThinking = false, showConsentDialog = true) }
                return
            }
            if (result.cloudUsed) {
                preferences.saveQuotaState(quotaPolicy.consume(preferences.quotaState()))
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
                    messages = it.messages + ChatMessage(
                        id = nextId(),
                        role = ChatRole.ASSISTANT,
                        text = "Xin lỗi, mình chưa xử lý được câu này. Bạn thử hỏi lại nhé.",
                        timestampEpochMillis = clock(),
                    ),
                )
            }
        }
    }

    private suspend fun currentCloudAccess(): CloudAccess =
        when (preferences.cloudConsent.first()) {
            null -> CloudAccess.NEEDS_CONSENT
            false -> CloudAccess.DECLINED
            true -> if (quotaPolicy.check(preferences.quotaState()).allowed) {
                CloudAccess.ALLOWED
            } else {
                CloudAccess.QUOTA_EXCEEDED
            }
        }

    private suspend fun notifyFallback(result: RouteResult) {
        val message = when (result.cloudFallbackReason) {
            UnavailableReason.QUOTA_EXCEEDED ->
                "Đã hết ${quotaPolicy.maxPerDay} lượt hỏi Gemini hôm nay, mình trả lời bằng xử lý trên máy."
            UnavailableReason.OFFLINE -> "Không có mạng, mình trả lời bằng xử lý trên máy."
            UnavailableReason.ERROR -> "Gemini đang gặp lỗi, mình trả lời bằng xử lý trên máy."
            UnavailableReason.DISABLED, UnavailableReason.NOT_CONSENTED, null -> null
        }
        if (message != null) _effects.send(AssistantEffect.ShowSnackbar(message))
    }

    private suspend fun buildAnswer(
        intent: AssistantIntent,
        categories: List<Category>,
        now: Long,
    ): AssistantAnswer {
        val transactions = transactionRepository.observeTransactions().first()
        val currency = settingsRepository.observeSettings().first().currency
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
        val pending = pendingConsentText
        pendingConsentText = null
        localState.update { it.copy(showConsentDialog = false, isThinking = pending != null) }
        viewModelScope.launch {
            preferences.setCloudConsent(granted)
            if (pending != null) process(pending)
        }
    }

    private fun report(messageId: String) {
        val messages = localState.value.messages
        val index = messages.indexOfFirst { it.id == messageId }
        if (index < 0) return
        val message = messages[index]
        val question = messages.subList(0, index).lastOrNull { it.role == ChatRole.USER }?.text
        val text = if (question != null) "Hỏi: $question\nĐáp: ${message.text}" else message.text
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
            localState.update { it.copy(draft = editorState(messageId, transaction)) }
            return
        }
        viewModelScope.launch {
            try {
                val stored = transactionRepository.observeTransactions().first()
                    .firstOrNull { it.id == transaction.id && !it.isDeleted }
                if (stored == null) {
                    _effects.send(AssistantEffect.ShowSnackbar("Giao dịch không còn trong sổ."))
                } else {
                    localState.update { state ->
                        if (state.draft == null) state.copy(draft = editorState(messageId, stored)) else state
                    }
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
        val type = TransactionType.EXPENSE
        val categories = latestCategories()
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
        localState.update {
            it.copy(mealBudget = null, draft = editorState(message.id, transaction), messages = it.messages + message)
        }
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
    )

    private fun confirmDraft() {
        val draft = localState.value.draft ?: return
        if (draft.isSaving) return
        val amount = draft.amountText.toLongOrNull()
        if (amount == null || amount <= 0L || amount > AssistantDefaults.MAX_AMOUNT) {
            updateDraft {
                it.copy(error = "Số tiền phải lớn hơn 0 và không quá ${MoneyFormatter.format(AssistantDefaults.MAX_AMOUNT)}.")
            }
            return
        }
        val category = latestCategories().firstOrNull { it.id == draft.categoryId && it.type == draft.type }
        if (category == null) {
            updateDraft { it.copy(error = "Vui lòng chọn danh mục.") }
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
            state.draft?.takeUnless { it.isSaving }?.let { state.copy(draft = transform(it)) } ?: state
        }
    }

    private fun showSaveError(draft: DraftEditorState, message: String) {
        localState.update { it.copy(draft = draft.copy(error = message, isSaving = false)) }
    }

    private fun latestCategories(): List<Category> = categoriesState.value

    private fun resolveCategoryId(
        categories: List<Category>,
        type: TransactionType,
        preferredId: Long?,
        preferredName: String?,
    ): Long? {
        val ofType = categories.filter { it.type == type }
        return ofType.firstOrNull { it.id == preferredId }?.id
            ?: ofType.firstOrNull { preferredName != null && it.name.equals(preferredName, ignoreCase = true) }?.id
            ?: ofType.firstOrNull()?.id
    }

    private fun nextId(): String = "msg-${messageCounter++}"

    private companion object {
        val MEAL_REQUEST = Regex("""^(?:(?:hay|ban|giup minh)\s+)*(?:goi y (?:mon|bua|do an)|(?:hom nay |toi nay |trua nay )?an gi)\b""")
        const val MAX_AMOUNT_DIGITS = 10
        const val MAX_NOTE_LENGTH = 200
    }
}
