package com.example.student_wallet.feature.assistant.ui

import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.feature.assistant.domain.ConversationContext
import com.example.student_wallet.feature.assistant.domain.Hold
import com.example.student_wallet.feature.assistant.domain.Slot
import com.example.student_wallet.feature.assistant.domain.Turn
import com.example.student_wallet.feature.assistant.domain.answer.AssistantAnswer

internal const val MAX_UNDO = 20

internal data class DraftRevisionOutcome(
    val nextConversation: ConversationContext,
    val carriedHold: Hold?,
    val answer: AssistantAnswer,
)

/** The memory after a draft changed: how to undo it and which row was touched. */
internal fun recordDraftChange(
    conversation: ConversationContext,
    id: String?,
    before: List<Transaction>,
    row: Int?,
    edit: String? = null,
    maxUndo: Int,
): ConversationContext {
    val undo = if (id != null && id != conversation.draftMessageId && conversation.draftMessageId != null) emptyList() else conversation.undo
    return conversation.dropped().copy(draftMessageId = id, draftFocus = id != null, undo = (undo + listOf(before)).takeLast(maxUndo), lastRow = row, lastEdit = edit)
}

/** Doing what was unclear settles it: a removal opens a draft held for a removal, a change one held for a change. */
internal fun settleDraftHolds(
    holds: Map<String, Hold>,
    id: String?,
    before: List<Transaction>,
    after: List<Transaction>,
): Map<String, Hold> {
    val hold = holds[id] ?: return holds
    return if (after.size < before.size && hold != Hold.CHANGE || after.size == before.size && after != before && hold == Hold.CHANGE) holds - id!! else holds
}

internal fun computeDraftRevision(
    conversation: ConversationContext,
    turn: Turn,
    rows: List<Transaction>,
    before: List<Transaction>,
    said: String,
    maxUndo: Int,
): DraftRevisionOutcome {
    val id = conversation.draftMessageId
    val availableUndoSteps = conversation.undo.size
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
        else -> recordDraftChange(conversation, id, before, row, conversation.unfinished?.takeIf { conversation.awaiting == Slot.ROW } ?: said, maxUndo)
    }
    // The hold follows the draft to its new card, unless this change was the one that had been unclear.
    val holds = if (turn == Turn.Undo || turn is Turn.UndoSteps) next.holds else settleDraftHolds(next.holds, id, before, rows)
    val prompt = when {
        turn == Turn.Undo -> "Đã hoàn tác chỉnh sửa."
        turn is Turn.UndoSteps -> availableUndoSteps.let { done ->
            "Đã hoàn tác ${minOf(turn.count, done)} lần chỉnh sửa." +
                if (done < turn.count) " Nháp chỉ có bấy nhiêu lần sửa." else ""
        }
        rows.isEmpty() -> "Đã bỏ các dòng nháp. Sổ vẫn giữ nguyên."
        rows.size == before.size - 1 -> before.first { it !in rows || before.count(it::equals) > rows.count(it::equals) }.let { gone ->
            "Đã cập nhật nháp, bỏ ${gone.note.ifBlank { gone.categoryName }} ${MoneyFormatter.format(gone.amount)}, còn ${rows.size} khoản."
        }
        row != null -> "Đã cập nhật ${rows.size} khoản nháp, khoản ${row + 1} là ${rows[row].note.ifBlank { rows[row].categoryName }} ${MoneyFormatter.format(rows[row].amount)}. Bạn kiểm tra trước khi lưu nhé."
        else -> "Đã cập nhật ${rows.size} khoản nháp. Bạn kiểm tra trước khi lưu nhé."
    }
    return DraftRevisionOutcome(
        nextConversation = next.copy(draftMessageId = null, draftFocus = false, holds = if (id == null) holds else holds - id),
        carriedHold = holds[id],
        answer = AssistantAnswer(prompt, listOfNotNull(draftCardFor(rows))),
    )
}

internal fun buildDraftEditorState(
    messageId: String,
    transaction: Transaction,
    categories: List<Category>,
    now: Long,
): DraftEditorState = DraftEditorState(
    messageId = messageId,
    amountText = transaction.amount.takeIf { it > 0 }?.toString().orEmpty(),
    type = transaction.type,
    categoryId = resolveAssistantCategoryId(categories, transaction.type, transaction.categoryId, transaction.categoryName),
    note = transaction.note,
    paymentMethod = transaction.paymentMethod,
    timestampEpochMillis = if (transaction.id > 0 || transaction.timestampEpochMillis > 0) {
        transaction.timestampEpochMillis
    } else now,
    transactionId = transaction.id.takeIf { it > 0 },
)
