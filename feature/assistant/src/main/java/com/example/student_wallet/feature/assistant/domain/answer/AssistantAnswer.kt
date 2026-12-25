package com.example.student_wallet.feature.assistant.domain.answer

import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.feature.assistant.domain.AssistantIntent
import com.example.student_wallet.feature.assistant.domain.Fact
import com.example.student_wallet.feature.assistant.domain.Metric
import com.example.student_wallet.feature.assistant.domain.PlanPreview
import java.time.ZoneId

/** Reply rendered in the chat: a short Vietnamese sentence plus optional rich cards. */
data class AssistantAnswer(
    val text: String,
    val cards: List<AnswerCard> = emptyList(),
    val status: ReplyStatus = ReplyStatus.ANSWERED,
    /** The figures the sentence and the cards were written from. */
    val facts: List<Fact> = emptyList(),
    /** The sentences of [text] by kind, when it mixes them. */
    val parts: List<AnswerPart> = emptyList(),
    /** Follow-up questions that fit this reply better than the usual ones. */
    val next: List<String> = emptyList(),
)

/** How far a sentence can be relied on. Advice is never shown as if it were a figure from the ledger. */
enum class PartKind { FACT, CALCULATION, FORECAST, SCENARIO, ADVICE, CLARIFICATION }

data class AnswerPart(val kind: PartKind, val text: String)

/** Why the user got this reply. Each failure needs a different fix, so they are never merged. */
enum class ReplyStatus {
    ANSWERED,

    /** One detail is missing and the reply asks for it. */
    ASKED,

    /** Understood, but the ledger has nothing to answer with. */
    NO_DATA,

    /** Understood, but the assistant cannot do it. The reply points to the right screen. */
    NOT_SUPPORTED,

    /** Neither the device rules nor Gemini could tell what was meant. */
    NOT_UNDERSTOOD,

    /** Private or unusable input, stopped before anything was read or sent. */
    BLOCKED,

    /** Gemini was needed but could not be used. */
    CLOUD_UNAVAILABLE,

    /** Something broke on the device. Nothing was written. */
    FAILED,
}

sealed interface AnswerCard {
    /** A button to a screen of the app. Only made for screens that can really be opened. */
    data class OpenPlace(val destination: com.example.student_wallet.feature.assistant.AppDestination) : AnswerCard
    data class Evidence(val rows: List<Transaction>, val total: Int) : AnswerCard
    data class Batch(val rows: List<Transaction>) : AnswerCard
    data class Analysis(val title: String, val rows: List<Metric>) : AnswerCard
    data class Plan(val preview: PlanPreview) : AnswerCard
    data class Choices(val options: List<String>) : AnswerCard

    data class Summary(
        val amount: Long,
        val category: String,
        val period: String,
        val transactionCount: Int,
    ) : AnswerCard

    data class RecordFirstExpense(val categoryName: String?) : AnswerCard

    data class CategoryBreakdown(
        val title: String,
        val items: List<CategoryShare>,
    ) : AnswerCard

    data class TransactionList(
        val title: String,
        val items: List<Transaction>,
    ) : AnswerCard

    data class Comparison(
        val currentLabel: String,
        val currentAmount: Long,
        val previousLabel: String,
        val previousAmount: Long,
        /** null when the previous amount is 0. */
        val deltaPercent: Double?,
    ) : AnswerCard

    /** Pre-filled transaction waiting for the user to confirm or edit. */
    data class DraftTransaction(
        val draft: Transaction,
    ) : AnswerCard
}

data class CategoryShare(
    val name: String,
    val emoji: String,
    val amount: Long,
    /** 0.0..1.0 of the period total. */
    val ratio: Float,
)

/** Pure, deterministic: every number shown to the user is computed here, never by an LLM. */
interface AnswerEngine {
    fun answer(
        intent: AssistantIntent,
        transactions: List<Transaction>,
        categories: List<Category>,
        nowEpochMillis: Long,
        zoneId: ZoneId,
        formatMoney: (Long) -> String,
    ): AssistantAnswer
}
