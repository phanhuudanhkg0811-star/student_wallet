package com.example.student_wallet.feature.assistant.ui

import com.example.student_wallet.core.domain.repository.LedgerOperations
import com.example.student_wallet.feature.assistant.domain.ConversationContext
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
    private val ledger: LedgerOperations? = null,
    private val insights: FinancialInsightEngine? = null,
) : ViewModel() {
    private var conversation = ConversationContext()
    private var undoRows: List<Transaction>? = null
    private var lastActivity = 0L
    private var linkedTurns = 0

    private fun resetContext() {
        conversation = ConversationContext()
        undoRows = null
        linkedTurns = 0
    }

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
        if (localState.value.busyMessage != null) return
        if (localState.value.isThinking && (intent is AssistantUiIntent.SaveBatch || intent is AssistantUiIntent.EditRow ||
                intent is AssistantUiIntent.RemoveRow || intent is AssistantUiIntent.OpenDraft)) return
        when (intent) {
            is AssistantUiIntent.EditRow -> editRow(intent.id, intent.index)
            is AssistantUiIntent.RemoveRow -> removeRow(intent.id, intent.index)
            is AssistantUiIntent.SaveBatch -> saveBatch(intent.id)
            is AssistantUiIntent.ApplyPlan -> applyPlan(intent)
            is AssistantUiIntent.ShareTaskLabel -> localState.update { it.copy(shareTaskLabel = intent.allow && it.cloudConsent == true) }
            is AssistantUiIntent.SetConsent -> viewModelScope.launch {
                if (!intent.allow) localState.update { it.copy(shareTaskLabel = false) }
                try {
                    preferences.setCloudConsent(intent.allow)
                    refreshCloudUsage()
                } catch (e: java.io.IOException) {
                    _effects.trySend(AssistantEffect.ShowSnackbar("Chưa cập nhật được lựa chọn Gemini."))
                }
            }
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
        if (clock() - lastActivity > 600_000L || linkedTurns >= 5) resetContext()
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
        lastActivity = clock()
        linkedTurns++
        val userMessage = chatMessage(ChatRole.USER, text)
        val helpReply = LocalAssistantHelp.answer(text)?.takeUnless { conversation.planning }?.let { chatMessage(ChatRole.ASSISTANT, it, IntentSource.ON_DEVICE) }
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
            val turn = ConversationResolver.resolve(text, conversation.copy(now = now, zone = zoneId), categories, pendingRows())
            val batch = (turn as? Turn.Drafts)?.entries?.rows?.takeIf { group ->
                group.size in 2..4 && group.any { it.categoryName == null }
            }
            if (turn != null && batch == null) {
                handleTurn(turn, categories, now)
                return
            }
            val hint = if (!localState.value.shareTaskLabel) null else when {
                conversation.planning -> ContextHint.BUDGET
                conversation.draftMessageId != null -> ContextHint.DRAFT
                conversation.lastQuery is AssistantIntent.SpendingQuery ->
                    if ((conversation.lastQuery as AssistantIntent.SpendingQuery).type == TransactionType.INCOME) ContextHint.INCOME else ContextHint.SPENDING
                else -> null
            }
            val context = ParseContext(
                categoryNames = categories.map { it.name },
                nowEpochMillis = now,
                zoneId = zoneId,
                hint = hint,
                batch = batch != null,
            )
            val result = router.route(text, context) {
                val access = cloudAccess ?: currentCloudAccess()
                if (access == CloudAccess.ALLOWED) localState.update { it.copy(isUsingCloud = true) }
                access
            }
            if (result.needsConsent) {
                pendingConsentText = text
                localState.update { it.copy(isThinking = false, showConsentDialog = true) }
                return
            }
            resetContext()
            linkedTurns = 1
            conversation = contextFor(result.intent)
            notifyFallback(result)
            if (batch != null && (result.intent as? GuidedRequest)?.turn !is Turn.Drafts) {
                handleTurn(requireNotNull(turn), categories, now, result.copy(source = IntentSource.ON_DEVICE))
                return
            }
            val financialTurn = when (val intent = result.intent) {
                is GuidedRequest -> intent.turn
                is AssistantIntent.Report -> Turn.Analysis(intent.kind, intent.period)
                AssistantIntent.PlanBudget -> Turn.Question("Thu nhập dự kiến tháng tới là bao nhiêu?", ConversationContext(planning = true))
                else -> null
            }
            if (financialTurn != null) {
                handleTurn(financialTurn, categories, now, result)
                return
            }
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
            localState.update { it.copy(isUsingCloud = false) }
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
        val tokens = runCatching { preferences.tokensToday() }.getOrNull()
        val consent = runCatching { preferences.cloudConsent.first() }.getOrNull()
        localState.update { it.copy(cloudCallsToday = usedToday, dailyCloudLimit = limit, tokensToday = tokens, cloudConsent = consent) }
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

    private fun pendingRows(): List<Transaction> = when (val current = card(conversation.draftMessageId)) {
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
        undoRows = batch.rows
        localState.update { it.copy(canUndo = true) }
        conversation = ConversationContext(draftMessageId = id)
        updateRows(id, batch.rows.filterIndexed { i, _ -> i != index })
    }

    private fun saveBatch(id: String) {
        val batch = card(id) as? AnswerCard.Batch ?: return
        val rows = batch.rows
        if (rows.any { it.id > 0 } || rows.size < 2) return
        runWrite(id) {
            val categories = transactionRepository.observeCategories().first()
            require(rows.all { row ->
                row.amount in 1..AssistantDefaults.MAX_AMOUNT && categories.any { it.id == row.categoryId && it.type == row.type }
            }) { "Bạn kiểm tra số tiền và danh mục của từng dòng nhé." }
            val ids = requireNotNull(ledger).addTransactions(rows)
            val saved = rows.zip(ids) { row, key -> row.copy(id = key) }
            replaceCard(id, AnswerCard.TransactionList("Đã ghi vào sổ", saved), "Đã lưu ${saved.size} khoản.")
            if (conversation.draftMessageId == id) {
                resetContext()
                localState.update { it.copy(canUndo = false) }
            }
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

    private fun contextFor(intent: AssistantIntent): ConversationContext = when (intent) {
        is AssistantIntent.ComparePeriods -> ConversationContext(
            lastQuery = AssistantIntent.SpendingQuery(intent.current, categoryName = intent.categoryName), comparing = true)
        else -> ConversationContext(lastQuery = intent)
    }

    private suspend fun handleTurn(
        turn: Turn, categories: List<Category>, now: Long,
        route: RouteResult = RouteResult(AssistantIntent.Help, IntentSource.ON_DEVICE),
    ) {
        val currency = settingsRepository.observeSettings().first().currency
        val money = { amount: Long -> MoneyFormatter.format(amount, currency) }
        val answer = when (turn) {
            is Turn.Query -> {
                undoRows = null
                conversation = contextFor(turn.intent)
                buildAnswer(turn.intent, categories, now)
            }
            is Turn.Question -> {
                conversation = turn.context
                if (turn.context.draftMessageId == null) undoRows = null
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
                AssistantAnswer(question, if (options.isEmpty()) emptyList() else listOf(AnswerCard.Choices(options)))
            }
            is Turn.Drafts -> {
                undoRows = null
                linkedTurns = 1
                val rows = turn.entries.rows.map { entry ->
                    val day = java.time.Instant.ofEpochMilli(now).atZone(zoneId).plusDays(entry.dayOffset.toLong())
                    val cat = categories.find { it.type == entry.type && it.name == entry.categoryName }
                    Transaction(
                        amount = entry.amount, type = entry.type, note = entry.note,
                        categoryId = cat?.id ?: 0L, categoryName = cat?.name.orEmpty(), categoryEmoji = cat?.emoji.orEmpty(),
                        paymentMethod = entry.paymentMethod, timestampEpochMillis = day.toInstant().toEpochMilli(),
                    )
                }
                val result = if (rows.size == 1) AnswerCard.DraftTransaction(rows.single()) else AnswerCard.Batch(rows)
                val prompt = if (rows.size == 1) "Bạn kiểm tra khoản này nhé." else "Mình tìm thấy ${rows.size} khoản. Chạm từng dòng để chỉnh."
                AssistantAnswer(turn.entries.explanation ?: prompt, listOf(result))
            }
            is Turn.Edit, is Turn.Revised, Turn.Undo -> {
                val id = conversation.draftMessageId
                val before = pendingRows()
                val rows = when (turn) {
                    is Turn.Edit -> before.toMutableList().also { it[turn.index] = turn.row }
                    is Turn.Revised -> turn.rows
                    else -> undoRows
                }
                if (rows == null || id == null) {
                    AssistantAnswer("Không còn thao tác sửa nháp để hoàn tác.")
                } else {
                    undoRows = if (turn == Turn.Undo) null else before
                    localState.update { state -> state.copy(messages = state.messages.map {
                        if (it.id == id) it.copy(cards = emptyList(), text = "Đã cập nhật ở dưới.") else it
                    }) }
                    val revised = when (rows.size) {
                        0 -> null
                        1 -> AnswerCard.DraftTransaction(rows.single())
                        else -> AnswerCard.Batch(rows)
                    }
                    val prompt = when {
                        turn == Turn.Undo -> "Đã hoàn tác chỉnh sửa."
                        rows.isEmpty() -> "Đã bỏ các dòng nháp. Sổ vẫn giữ nguyên."
                        else -> "Đã cập nhật ${rows.size} khoản nháp. Bạn kiểm tra trước khi lưu nhé."
                    }
                    AssistantAnswer(prompt, listOfNotNull(revised))
                }
            }
            is Turn.Analysis, is Turn.Plan, Turn.Recurring, is Turn.Goal, is Turn.Scenario -> {
                conversation = when (turn) {
                    is Turn.Goal -> ConversationContext(goal = turn)
                    is Turn.Analysis -> if (turn.kind == com.example.student_wallet.feature.assistant.domain.AnalysisKind.INSIGHTS)
                        ConversationContext(AssistantIntent.SpendingQuery(turn.period, categoryName = turn.category), comparing = true)
                        else ConversationContext()
                    is Turn.Scenario -> ConversationContext(AssistantIntent.SpendingQuery(turn.period,
                        categoryName = turn.slices.singleOrNull()?.category), comparing = turn.compare, scenario = turn)
                    else -> ConversationContext()
                }
                undoRows = null
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    requireNotNull(insights).answer(turn, categories, now, zoneId, money)
                }
            }
        }
        appendAssistant(answer, route)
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

    private fun appendAssistant(answer: AssistantAnswer, result: RouteResult) {
        val messageId = nextId()
        val draft = answer.cards.firstOrNull()
        if (draft is AnswerCard.Batch || draft is AnswerCard.DraftTransaction) {
            conversation = ConversationContext(draftMessageId = messageId)
        } else if (undoRows != null && answer.cards.isEmpty() && pendingRows().isEmpty()) {
            conversation = ConversationContext(draftMessageId = messageId)
        }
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
            draft is AnswerCard.Batch || draft is AnswerCard.DraftTransaction -> listOf("Cách viết tiền", "Chi tiêu tháng này")
            conversation.planning -> listOf("Hủy", "Cách viết tiền")
            conversation.scenario != null -> listOf("Còn tháng trước?", "Còn tháng này?", "Chi tiêu tháng này")
            conversation.goal != null -> listOf("Bắt đầu lại", "Lập kế hoạch tháng tới")
            draft is AnswerCard.Plan -> listOf("Dự báo cuối tháng", "Khoản chi định kỳ")
            conversation.lastQuery is AssistantIntent.SpendingQuery &&
                (conversation.lastQuery as AssistantIntent.SpendingQuery).type == TransactionType.EXPENSE ->
                listOf("Còn tháng trước?", "Vì sao tăng?", "Nếu giảm 20%?")
            else -> AssistantDefaults.SUGGESTIONS
        }
        localState.update {
            it.copy(
                isThinking = false,
                canUndo = undoRows != null,
                suggestions = suggestions,
                messages = it.messages + ChatMessage(
                    id = messageId,
                    role = ChatRole.ASSISTANT,
                    text = if (priceHint.isEmpty()) answer.text else "${answer.text}\n$priceHint",
                    cards = answer.cards,
                    source = result.source,
                    routingDetail = when {
                        result.source == IntentSource.CLOUD && result.intent is AssistantIntent.Unknown -> "Gemini đã phản hồi nhưng dữ kiện chưa đủ để thực hiện. Hãy ghi rõ kỳ, số tiền hoặc danh mục."
                        result.source == IntentSource.CLOUD -> "Gemini phân loại câu của bạn. App kiểm tra lại rồi tự tính trên máy. Không tự gửi lịch sử giao dịch."
                        result.cloudUsed -> "Kết quả Gemini chưa đủ căn cứ. Mình giữ những phần đọc được trên máy."
                        result.cloudFallbackReason == UnavailableReason.OFFLINE -> "Máy đang ngoại tuyến. Chưa gọi Gemini."
                        result.cloudFallbackReason == UnavailableReason.ERROR -> "Không nhận được kết quả hợp lệ từ Gemini. Có thể đã giữ lượt."
                        result.cloudFallbackReason == UnavailableReason.RATE_LIMITED -> "Gemini đang tạm giới hạn lượt. Chờ khoảng một phút rồi thử lại."
                        result.cloudFallbackReason == UnavailableReason.QUOTA_EXCEEDED -> "Đã hết lượt Gemini trong ngày. Vẫn có thể dùng các lệnh trên máy."
                        result.cloudFallbackReason == UnavailableReason.NOT_CONSENTED -> "Bạn đang tắt quyền dùng Gemini."
                        result.cloudFallbackReason == UnavailableReason.DISABLED -> "Bản này đang tắt kết nối Gemini."
                        else -> "Câu này được xử lý trên máy. Không dùng lượt Gemini."
                    },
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
        resetContext()
        conversation = ConversationContext(draftMessageId = message.id)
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
                if (draft.batchIndex != null) {
                    val batch = requireNotNull(card(draft.messageId) as? AnswerCard.Batch)
                    undoRows = batch.rows
                    localState.update { it.copy(canUndo = true) }
                    conversation = ConversationContext(draftMessageId = draft.messageId)
                    val revised = batch.rows.toMutableList()
                    revised[draft.batchIndex] = transaction
                    updateRows(draft.messageId, revised)
                    localState.update { it.copy(draft = null) }
                    return@launch
                }
                val editing = draft.transactionId != null
                if (editing && !transactionEditor.update(transaction)) {
                    showSaveError(draft, "Giao dịch không còn trong sổ.")
                    return@launch
                }
                val saved = if (editing) transaction else transaction.copy(id = transactionRepository.addTransaction(transaction))
                if (draft.messageId == conversation.draftMessageId) {
                    resetContext()
                    localState.update { it.copy(canUndo = false) }
                }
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
