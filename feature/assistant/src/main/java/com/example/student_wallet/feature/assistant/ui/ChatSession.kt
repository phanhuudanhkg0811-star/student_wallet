package com.example.student_wallet.feature.assistant.ui

import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.repository.SettingsRepository
import com.example.student_wallet.core.domain.repository.TransactionRepository
import com.example.student_wallet.feature.assistant.AppDestination
import com.example.student_wallet.feature.assistant.AppPlace
import com.example.student_wallet.feature.assistant.DailySafe
import com.example.student_wallet.feature.assistant.data.rules.FoldedText
import com.example.student_wallet.feature.assistant.data.rules.VietnameseAmountParser
import com.example.student_wallet.feature.assistant.domain.AssistantIntent
import com.example.student_wallet.feature.assistant.domain.CloudNeed
import com.example.student_wallet.feature.assistant.domain.ConversationContext
import com.example.student_wallet.feature.assistant.domain.DialogueControl
import com.example.student_wallet.feature.assistant.domain.Hold
import com.example.student_wallet.feature.assistant.domain.IntentSource
import com.example.student_wallet.feature.assistant.domain.RouteResult
import com.example.student_wallet.feature.assistant.domain.Slot
import com.example.student_wallet.feature.assistant.domain.Topic
import com.example.student_wallet.feature.assistant.domain.answer.AnswerCard
import com.example.student_wallet.feature.assistant.domain.answer.AssistantAnswer
import com.example.student_wallet.feature.assistant.domain.answer.NextSteps
import com.example.student_wallet.feature.assistant.domain.answer.ReplyStatus
import com.example.student_wallet.feature.assistant.domain.label
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

/**
 * What one chat holds: the messages on screen, the memory of the conversation and the reply being worked out. The parts that
 * answer, draft and save all work on the same session, so there is one place where a message is added and the memory is written.
 */
internal class ChatSession(
    private val settingsRepository: SettingsRepository,
    transactionRepository: TransactionRepository,
    val scope: CoroutineScope,
    val clock: () -> Long,
    val zoneId: ZoneId,
    /** Without it no question can go on about the ledger. */
    private val hasInsights: Boolean,
) {
    var places: Set<AppPlace> = emptySet()

    /** Messages of chats the user threw away. Their drafts cannot be opened any more, not even by a tap that was already on its way. */
    val cleared = mutableSetOf<String>()
    var dailySafe: (suspend () -> DailySafe?)? = null

    /** The whole memory of the conversation. It lives and dies with this screen. [remember] keeps it in step with the draft cards. */
    var conversation = ConversationContext()
    private var lastActivity = 0L
    var reasoning = ""

    /** A hold on its way from an old draft card to the one that replaces it. */
    var carriedHold: Hold? = null

    /**
     * Stores [next], with the draft taken from the cards that can still be saved. The cards are the only record of a
     * draft, so the memory can never hold one that is gone or miss one that is still there.
     */
    fun remember(next: ConversationContext) {
        val open = newestDraft(next.draftMessageId)
        val same = open != null && open == next.draftMessageId
        conversation = if (same || open == null && next.undo.isNotEmpty() && next.draftMessageId == null) next
            else next.copy(draftMessageId = open, draftFocus = false, undo = emptyList(), lastRow = null, lastEdit = null)
        state.update { it.copy(canUndo = conversation.canUndo) }
    }

    fun openDrafts() = state.value.messages.filter { message -> message.cards.firstOrNull().let { it is AnswerCard.Batch && it.rows.any { row -> row.id == 0L } || it is AnswerCard.DraftTransaction && it.draft.id == 0L } }.map { it.id }

    private fun newestDraft(preferred: String?) = openDrafts().let { open -> preferred?.takeIf { it in open } ?: open.lastOrNull() }

    fun expireIfIdle() {
        if (clock() - lastActivity > ConversationContext.EXPIRES_AFTER) forget()
        lastActivity = clock()
    }

    /** Only the drafts on screen stay. After a pause the first instruction about them is confirmed instead of applied. */
    fun forget() {
        // Time passing does not make an unclear order clear.
        remember(ConversationContext(holds = conversation.holds))
        if (conversation.draftMessageId != null) conversation = conversation.copy(stale = true)
    }

    private var messageCounter = 0L

    /** What the user just asked, for the reply that is being worked out. */
    var question: String? = null

    /** The sentence that waits for the user to allow Gemini. */
    var pendingConsentText: String? = null
    var wantsOpinion = false

    val state = MutableStateFlow(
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

    val effects = Channel<AssistantEffect>(Channel.BUFFERED)
    val categoriesState: StateFlow<List<Category>?> = transactionRepository.observeCategories()
        .stateIn(scope, SharingStarted.Eagerly, null)

    val uiState: StateFlow<AssistantUiState> = combine(
        state,
        categoriesState,
        settingsRepository.observeSettings(),
    ) { local, categories, settings ->
        local.copy(categories = categories.orEmpty(), currency = settings.currency)
    }.stateIn(
        scope = scope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = state.value,
    )

    val currency get() = uiState.value.currency

    /** The tab a reply sends the user to. Without a button they would have to find it on their own. */
    fun mentioned(text: String): AppPlace? = when {
        "tab Giao dịch" in text -> AppPlace.TRANSACTIONS
        "tab Nhóm" in text -> AppPlace.GROUP
        else -> null
    }

    fun card(id: String?) = state.value.messages.firstOrNull { it.id == id }?.cards?.firstOrNull()

    fun pendingRows() = draftRows(conversation.draftMessageId)

    fun draftRows(id: String?): List<Transaction> = when (val current = card(id)) {
        is AnswerCard.Batch -> current.rows.filter { it.id == 0L }
        is AnswerCard.DraftTransaction -> listOf(current.draft).filter { it.id == 0L }
        else -> emptyList()
    }

    fun append(answer: AssistantAnswer, result: RouteResult, detail: String? = null) {
        val messageId = nextId()
        val draft = answer.cards.firstOrNull()
        val priceHint = if (draft is AnswerCard.DraftTransaction || draft is AnswerCard.Batch) {
            val raw = state.value.messages.lastOrNull { it.role == ChatRole.USER }?.text.orEmpty()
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
        state.update {
            it.copy(
                isThinking = false,
                suggestions = suggestions,
                messages = it.messages + ChatMessage(
                    id = messageId,
                    role = ChatRole.ASSISTANT,
                    text = if (priceHint.isEmpty()) answer.text else "${answer.text}\n$priceHint",
                    cards = answer.cards + listOfNotNull(mentioned(answer.text)?.takeIf { place -> place in places && answer.cards.none { it is AnswerCard.OpenPlace } }?.let { AnswerCard.OpenPlace(AppDestination(it)) }),
                    status = answer.status,
                    trace = "${reasoning} / ${if (result.cloudUsed) CloudNeed.CLOUD_CANDIDATE else CloudNeed.of(answer.status, wantsOpinion)}",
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
    private fun mayAskAgain(answer: AssistantAnswer): Boolean = hasInsights && answer.status in setOf(ReplyStatus.ANSWERED, ReplyStatus.ASKED, ReplyStatus.NO_DATA, ReplyStatus.NOT_UNDERSTOOD) && conversation.topic in setOf(Topic.NONE, Topic.LEDGER, Topic.SCENARIO) &&
        answer.cards.none { it is AnswerCard.DraftTransaction || it is AnswerCard.Batch || it is AnswerCard.Plan }

    /** The one category an answer points out, which "nhóm đó" can mean next. A tie points out none. */
    private fun named(answer: AssistantAnswer): String? = when (conversation.lastQuery) {
        is AssistantIntent.TopCategories, AssistantIntent.ForecastTop -> answer.cards.filterIsInstance<AnswerCard.CategoryBreakdown>().firstOrNull()?.items
            ?.takeIf { items -> items.isNotEmpty() && items.count { it.amount == items[0].amount } == 1 }?.first()?.name
        is AssistantIntent.TopTransactions -> answer.cards.filterIsInstance<AnswerCard.TransactionList>().firstOrNull()?.items?.singleOrNull()?.categoryName
        is AssistantIntent.SpendingQuery -> answer.cards.filterIsInstance<AnswerCard.Analysis>().firstOrNull()?.takeIf { conversation.comparing && conversation.category == null && answer.facts.any { it.id == "top_change" } }?.rows?.firstOrNull()?.label
        else -> null
    }

    fun latestCategories(): List<Category> = categoriesState.value.orEmpty()

    fun nextId(): String = "msg-${messageCounter++}"

    fun chatMessage(role: ChatRole, text: String, source: IntentSource? = null) = ChatMessage(
        id = nextId(),
        role = role,
        text = text,
        source = source,
        timestampEpochMillis = clock(),
    )
}
