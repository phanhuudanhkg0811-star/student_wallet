package com.example.student_wallet.feature.assistant.domain.answer

import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.feature.assistant.domain.AssistantIntent
import com.example.student_wallet.feature.assistant.domain.Metric
import com.example.student_wallet.feature.assistant.domain.PlanPreview
import java.time.ZoneId

/** Reply rendered in the chat: a short Vietnamese sentence plus optional rich cards. */
data class AssistantAnswer(
    val text: String,
    val cards: List<AnswerCard> = emptyList(),
)

sealed interface AnswerCard {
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
