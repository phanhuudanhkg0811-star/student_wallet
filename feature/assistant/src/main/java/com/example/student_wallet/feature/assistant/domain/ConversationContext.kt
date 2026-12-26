package com.example.student_wallet.feature.assistant.domain

import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.feature.assistant.domain.AssistantIntent.*
import java.time.ZoneId

/** What the conversation is about right now. Read from the memory itself, so it cannot disagree with it. */
internal enum class Topic { NONE, LEDGER, SCENARIO, GOAL, PLANNING, ENTRY, DRAFT }

/** What a short answer such as "ba triệu" or "cái thứ hai" would fill in. */
internal enum class Slot { PRICE, SAVED, MONTHS, CATEGORY, ROW, SAME_NAME }

/** An instruction about a draft that could not be carried out. The draft is not what the user believes, so it may not be saved yet. */
internal enum class Hold { CHANGE, REMOVE, CANCEL }

/**
 * Everything the assistant remembers of a conversation, in memory only. It holds what was understood, never the chat.
 * [after] is the only place that decides what a finished turn leaves behind; the ViewModel adds what is on screen.
 */
internal data class ConversationContext(
    /** The figure being talked about: its period, category and direction. */
    val lastQuery: AssistantIntent? = null,
    /** The newest draft that can still be saved, whatever the topic is. */
    val draftMessageId: String? = null,
    /** An entry or a row that only lacks its price. */
    val missingAmount: String? = null,
    val planning: Boolean = false,
    val income: Long? = null,
    val saving: Long? = null,
    val fixed: Map<Long, Long> = emptyMap(),
    val scenario: Turn.Scenario? = null,
    val goal: Turn.Goal? = null,
    /** The same goal before one of its terms changed, for "hai mức đó chênh nhau bao nhiêu". */
    val goalBefore: Turn.Goal? = null,
    val comparing: Boolean = false,
    /** What "Ghi là khoản chi" would record after the assistant asked what an amount was for. */
    val pendingEntry: AddTransaction? = null,
    /** Net or allowance, which are not spending queries but can still be asked again for another period or category. */
    val analysis: Turn.Analysis? = null,
    /** The category the last answer named ("Ăn uống đứng đầu"), for "nhóm đó". Unset when several share the place. */
    val referent: String? = null,
    val awaiting: Slot? = null,
    /** The slot filled last, which "à nhầm, 4 triệu" corrects. */
    val lastSlot: Slot? = null,
    /** The sentence waiting for the category or row in [awaiting]. */
    val unfinished: String? = null,
    /** The price in [missingAmount] goes into the open draft instead of a new one. */
    val appending: Boolean = false,
    /** The last thing said was about the draft, so "nó" and "hôm qua cơ" mean one of its rows. */
    val draftFocus: Boolean = false,
    /** Earlier versions of the draft, oldest first. */
    val undo: List<List<Transaction>> = emptyList(),
    val lastRow: Int? = null,
    /** The instruction that made the last change, to repeat it on another row. */
    val lastEdit: String? = null,
    /** Rows of a draft the user cancelled. They come back only when the user asks for exactly that. */
    val cancelled: List<Transaction> = emptyList(),
    val savedIds: List<Long> = emptyList(),
    /** Drafts whose Save is closed until the user confirms them, by message. */
    val holds: Map<String, Hold> = emptyMap(),
    /** Topics that can be resumed, oldest first. */
    val earlier: List<ConversationContext> = emptyList(),
    /** The conversation expired while a draft was still on screen. */
    val stale: Boolean = false,
    /** The advice given last, for "cách khác" and "cái đó mình không làm được". Outlives a look at a figure, not a restart. */
    val advice: AdviceMemory? = null,
    val now: Long = 0L,
    val zone: ZoneId = ZoneId.of("Asia/Ho_Chi_Minh"),
) {
    val canUndo get() = undo.isNotEmpty()

    val topic: Topic get() = when {
        planning -> Topic.PLANNING
        missingAmount != null || pendingEntry != null -> Topic.ENTRY
        goal != null -> Topic.GOAL
        draftFocus && draftMessageId != null -> Topic.DRAFT
        scenario != null -> Topic.SCENARIO
        lastQuery != null || analysis != null -> Topic.LEDGER
        else -> Topic.NONE
    }

    private val aboutLedger get() = topic == Topic.LEDGER || topic == Topic.SCENARIO

    /** The figure a follow-up continues: the current one, or the last one before an entry interrupted it. */
    val subject: ConversationContext? get() = when (topic) {
        Topic.LEDGER, Topic.SCENARIO -> this
        Topic.NONE, Topic.DRAFT, Topic.ENTRY -> earlier.lastOrNull()?.takeIf { it.aboutLedger }
        Topic.GOAL, Topic.PLANNING -> null
    }

    val period: Period? get() = when (val last = lastQuery) {
        is SpendingQuery -> last.period
        is TopCategories -> last.period
        is TopTransactions -> last.period
        is CountTransactions -> last.period
        ForecastTop -> Period.ThisMonth
        else -> analysis?.period
    }

    val category: String? get() = when (val last = lastQuery) {
        is SpendingQuery -> last.categoryName
        is TopTransactions -> last.categoryName
        is CountTransactions -> last.categoryName
        else -> analysis?.category
    }

    /** Only what is on screen or in the ledger; everything that was being talked about is gone. */
    fun screen() = ConversationContext(draftMessageId = draftMessageId, undo = undo, cancelled = cancelled, savedIds = savedIds, holds = holds, advice = advice, now = now, zone = zone)

    /** Stops the topic without keeping it, so it cannot be resumed by accident. */
    fun dropped() = screen().copy(earlier = earlier)

    /** Leaves the topic for another one, able to come back. */
    fun left() = screen().copy(earlier = if (aboutLedger || topic == Topic.GOAL || topic == Topic.PLANNING) (earlier + copy(earlier = emptyList(), undo = emptyList(), cancelled = emptyList(), holds = emptyMap())).takeLast(KEPT) else earlier)

    /** Closes Save on the draft being talked about. */
    fun held(kind: Hold) = draftMessageId?.let { copy(holds = holds + (it to kind)) } ?: this

    fun after(turn: Turn): ConversationContext = when (turn) {
        is Turn.Query -> after(turn.intent)
        is Turn.Analysis -> when (turn.kind) {
            AnalysisKind.INSIGHTS -> left().copy(lastQuery = SpendingQuery(turn.period, categoryName = turn.category), comparing = true)
            AnalysisKind.CASH_FLOW, AnalysisKind.ALLOWANCE -> left().copy(analysis = turn.copy(assumedPeriod = false))
            else -> left()
        }
        is Turn.Scenario -> left().copy(lastQuery = SpendingQuery(turn.period, categoryName = turn.slices.singleOrNull()?.category), comparing = turn.compare, scenario = turn)
        // The same goal with one more answer is not a new topic.
        is Turn.Goal -> (if (goal == null) left() else dropped()).copy(goal = turn, goalBefore = goal?.takeIf { it.missing == null && turn.missing == null && it != turn } ?: goalBefore.takeIf { goal != null }, awaiting = turn.missing, lastSlot = when {
            goal == null -> Slot.PRICE
            turn.months != goal.months -> Slot.MONTHS
            turn.saved != goal.saved -> Slot.SAVED
            turn.target != goal.target -> Slot.PRICE
            else -> lastSlot
        })
        is Turn.Question -> turn.context.let { asked ->
            when {
                // Asking about something new ends the topic; asking within the topic keeps it.
                asked.pendingEntry != null && asked.pendingEntry != pendingEntry -> left().copy(pendingEntry = asked.pendingEntry)
                asked.missingAmount != null && asked.missingAmount != missingAmount -> left().copy(missingAmount = asked.missingAmount, appending = asked.appending, draftFocus = asked.appending)
                asked.planning -> (if (planning) dropped() else left()).copy(planning = true, income = asked.income, saving = asked.saving, fixed = asked.fixed)
                asked.topic == Topic.NONE && asked.unfinished == null -> left()
                else -> asked.copy(draftMessageId = draftMessageId, undo = undo, cancelled = cancelled, savedIds = savedIds, holds = holds + asked.holds, advice = advice)
            }
        }
        is Turn.Reasoned -> when (val question = turn.question) {
            is Reasoning.Options -> left().copy(lastQuery = SpendingQuery(question.period, categoryName = question.category))
            is Reasoning.Verify -> left().copy(lastQuery = SpendingQuery(Period.ThisMonth, categoryName = question.category), comparing = true)
            is Reasoning.Attribution -> left().copy(lastQuery = SpendingQuery(Period.ThisMonth), comparing = true)
            is Reasoning.Groups -> left().copy(lastQuery = SpendingQuery(question.period))
            is Reasoning.OverIncome, is Reasoning.Recorded -> left().copy(analysis = Turn.Analysis(AnalysisKind.CASH_FLOW, question.within))
            // Asks about the answer just given, so that is still what the conversation is about.
            else -> this
        }
        is Turn.Plan, Turn.Recurring, is Turn.Reply -> left()
        else -> this
    }

    fun after(intent: AssistantIntent): ConversationContext = when (intent) {
        // Nothing was answered, so the user is still talking about the same thing.
        is Unknown, Help -> this
        is ComparePeriods -> left().copy(lastQuery = SpendingQuery(intent.current, intent.type, intent.categoryName), comparing = true)
        is TopChange -> left().copy(lastQuery = SpendingQuery(intent.current), comparing = true)
        // The reply named the period it used, so what follows is about that period and does not say so again.
        is SpendingQuery -> left().copy(lastQuery = intent.copy(assumedPeriod = false))
        is CountTransactions -> left().copy(lastQuery = intent.copy(assumedPeriod = false))
        else -> left().copy(lastQuery = intent)
    }

    companion object {
        /** Longer than this without a word and only what is on screen is still meant. */
        const val EXPIRES_AFTER = 10 * 60_000L
        private const val KEPT = 3
    }
}
