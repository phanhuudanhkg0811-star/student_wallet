package com.example.student_wallet.feature.assistant.ui

import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.repository.LedgerOperations
import com.example.student_wallet.core.domain.repository.SettingsRepository
import com.example.student_wallet.core.domain.repository.TransactionRepository
import com.example.student_wallet.feature.assistant.domain.AssistantIntent
import com.example.student_wallet.feature.assistant.domain.ConversationContext
import com.example.student_wallet.feature.assistant.domain.DialogueControl
import com.example.student_wallet.feature.assistant.domain.FinancialInsightEngine
import com.example.student_wallet.feature.assistant.domain.Hold
import com.example.student_wallet.feature.assistant.domain.IntentSource
import com.example.student_wallet.feature.assistant.domain.RouteResult
import com.example.student_wallet.feature.assistant.domain.RowReference
import com.example.student_wallet.feature.assistant.domain.Topic
import com.example.student_wallet.feature.assistant.domain.answer.AnswerCard
import com.example.student_wallet.feature.assistant.domain.answer.AssistantAnswer
import com.example.student_wallet.feature.assistant.domain.answer.ReplyStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The buttons on a draft or plan card, and the only places where the assistant writes to the ledger after the user confirmed. */
internal class DraftActions(
    private val session: ChatSession,
    private val transactionRepository: TransactionRepository,
    private val settingsRepository: SettingsRepository,
    private val ledger: LedgerOperations?,
    private val insights: FinancialInsightEngine?,
) {
    private fun replaceCard(id: String, replacement: AnswerCard, text: String? = null) {
        session.state.update { state ->
            state.copy(messages = state.messages.map {
                if (it.id == id) it.copy(cards = listOf(replacement), text = text ?: it.text) else it
            })
        }
    }

    fun updateRows(id: String, rows: List<Transaction>) {
        val replacement = if (rows.size == 1) AnswerCard.DraftTransaction(rows.single()) else AnswerCard.Batch(rows)
        replaceCard(id, replacement, if (rows.size == 1) "Bạn kiểm tra lại khoản này nhé." else "Bạn kiểm tra ${rows.size} khoản trước khi lưu nhé.")
    }

    fun removeRow(id: String, index: Int) {
        val batch = session.card(id) as? AnswerCard.Batch ?: return
        if (batch.rows.any { it.id > 0 } || index !in batch.rows.indices) return
        val left = batch.rows.filterIndexed { i, _ -> i != index }
        updateRows(id, left)
        session.remember(changed(id, batch.rows, null).let { it.copy(holds = settled(it.holds, id, batch.rows, left)) })
    }

    /** The memory after a draft changed: how to undo it and which row was touched. */
    fun changed(id: String?, before: List<Transaction>, row: Int?, edit: String? = null): ConversationContext {
        val undo = if (id != null && id != session.conversation.draftMessageId && session.conversation.draftMessageId != null) emptyList() else session.conversation.undo
        return session.conversation.dropped().copy(draftMessageId = id, draftFocus = id != null, undo = (undo + listOf(before)).takeLast(MAX_UNDO), lastRow = row, lastEdit = edit)
    }

    /** Doing what was unclear settles it: a removal opens a draft held for a removal, a change one held for a change. */
    fun settled(holds: Map<String, Hold>, id: String?, before: List<Transaction>, after: List<Transaction>): Map<String, Hold> {
        val hold = holds[id] ?: return holds
        return if (after.size < before.size && hold != Hold.CHANGE || after.size == before.size && after != before && hold == Hold.CHANGE) holds - id!! else holds
    }

    /** The Cancel button of a draft card does what "hủy nháp" does, for exactly that card. */
    fun cancel(id: String) {
        if (id !in session.openDrafts() || session.state.value.isThinking || session.state.value.draft?.isSaving == true) return
        session.scope.launch {
            val currency = settingsRepository.observeSettings().first().currency
            if (id !in session.openDrafts() || session.state.value.busyMessage != null) return@launch
            session.reasoning = "tap -> Cancel"
            session.append(dropDrafts(listOf(id)) { MoneyFormatter.format(it, currency) }, RouteResult(AssistantIntent.Help, IntentSource.ON_DEVICE))
        }
    }

    /** Asks for the confirmation that opens Save again, naming what would be written. Returns whether Save is closed. */
    fun heldBack(id: String): Boolean {
        val hold = session.conversation.holds[id] ?: return false
        val text = holdText(hold, session.draftRows(id)) + " Mình chưa lưu gì."
        session.reasoning = "tap -> held"
        if (session.state.value.messages.last().text != text) session.append(AssistantAnswer(text, status = ReplyStatus.ASKED), RouteResult(AssistantIntent.Help, IntentSource.ON_DEVICE))
        return true
    }

    fun holdText(hold: Hold, rows: List<Transaction>): String {
        val left = "Nháp đang có ${rows.size} khoản: ${RowReference.list(rows) { MoneyFormatter.format(it, session.currency) }}."
        return when (hold) {
            Hold.CANCEL -> "Bạn muốn hủy cả nháp hay chỉ bỏ vài món? $left Nút Lưu tạm khóa cho tới khi bạn chọn."
            Hold.REMOVE -> "Mình chưa bỏ dòng nào vì chưa rõ bạn muốn bỏ dòng nào. $left Bạn ghi số thứ tự, ví dụ “bỏ dòng 2”, hoặc chọn “${DialogueControl.KEEP_CHIP}” để lưu được."
            Hold.CHANGE -> "Mình chưa đổi dòng nào vì chưa rõ dòng cần sửa. $left Bạn ghi số thứ tự và giá mới, ví dụ “Sửa dòng 2 thành 80k”, hoặc chọn “${DialogueControl.KEEP_CHIP}” để lưu được."
        }
    }

    fun saveBatch(id: String, seen: List<Transaction>?) {
        val batch = session.card(id) as? AnswerCard.Batch ?: return
        val rows = batch.rows
        if (rows.any { it.id > 0 } || rows.size < 2 || session.state.value.busyMessage != null || session.state.value.isThinking) return
        if (seen != null && seen != rows) {
            session.effects.trySend(AssistantEffect.ShowSnackbar("Nháp vừa thay đổi. Bạn xem lại rồi lưu nhé."))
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
            replaceCard(id, AnswerCard.TransactionList("Đã ghi vào sổ", saved), "Đã ghi ${saved.size} khoản, tổng ${saved.groupBy { it.type }.entries.joinToString(" và ") { (type, group) -> (if (type == TransactionType.INCOME) "thu " else "chi ") + MoneyFormatter.format(group.sumOf { it.amount }, session.currency) }}.")
            session.state.update { state -> state.copy(messages = state.messages.map { if (it.id == id) it.copy(saved = true) else it }) }
            saved(id, ids)
            session.effects.trySend(AssistantEffect.ShowSnackbar("Đã lưu giao dịch"))
        }
    }

    fun applyPlan(intent: AssistantUiIntent.ApplyPlan) {
        val preview = (session.card(intent.id) as? AnswerCard.Plan)?.preview ?: return
        if (preview.applied || preview.existing || intent.amounts.size != preview.limits.size) return
        val adjusted = preview.copy(limits = preview.limits.zip(intent.amounts) { limit, value -> limit.copy(amount = value) })
        runWrite(intent.id) {
            requireNotNull(insights).apply(adjusted)
            replaceCard(intent.id, AnswerCard.Plan(adjusted.copy(applied = true)), "Đã tạo ngân sách tháng tới.")
            session.effects.trySend(AssistantEffect.ShowSnackbar("Đã tạo ngân sách"))
        }
    }

    private fun runWrite(id: String, write: suspend () -> Unit) {
        if (session.state.value.busyMessage != null || session.state.value.isThinking || session.state.value.draft != null) return
        session.state.update { it.copy(busyMessage = id) }
        session.scope.launch {
            try {
                write()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = (e as? IllegalArgumentException)?.message ?: "Chưa lưu được. Bạn thử lại nhé."
                session.effects.trySend(AssistantEffect.ShowSnackbar(message))
            } finally {
                session.state.update { it.copy(busyMessage = null) }
            }
        }
    }

    /** The draft [id] became ledger rows: nothing of it can be edited, undone or drafted again. */
    fun saved(id: String, ids: List<Long>) {
        val next = if (session.conversation.draftMessageId == id) session.conversation.dropped().copy(draftMessageId = null, undo = emptyList()) else session.conversation
        session.remember(next.copy(savedIds = ids, cancelled = emptyList(), holds = next.holds - id))
        // Nothing is left to cancel or change, so the chips for a draft go with it.
        if (session.openDrafts().isEmpty()) session.state.update { it.copy(suggestions = AFTER_SAVING) }
    }

    /** Removes the cards, so neither a tap on an old button nor an open editor can still save them. */
    private fun withdraw(ids: List<String>) {
        session.state.update { state ->
            state.copy(draft = state.draft?.takeUnless { it.messageId in ids && it.transactionId == null },
                messages = state.messages.map { if (it.id in ids) it.copy(cards = emptyList(), text = "Nháp này đã hủy.") else it })
        }
    }

    fun dropDrafts(ids: List<String>, money: (Long) -> String): AssistantAnswer {
        val before = session.conversation
        val rows = ids.flatMap(session::draftRows)
        withdraw(ids)
        // A question the draft was waiting on goes with it; another topic stays.
        val left = if (before.topic == Topic.DRAFT || before.unfinished != null || before.appending) before.dropped() else before
        session.remember(left.copy(draftMessageId = null, undo = emptyList(), cancelled = rows, holds = before.holds - ids.toSet()))
        val names = rows.take(3).joinToString { "${it.note.ifBlank { it.categoryName }} ${money(it.amount)}" } + if (rows.size > 3) "…" else ""
        return AssistantAnswer("Đã hủy nháp ${rows.size} khoản ($names). Sổ không thay đổi." + session.pendingRows().size.let { if (it > 0) " Còn một nháp $it khoản đang mở." else "" })
    }

    private companion object {
        val AFTER_SAVING = listOf("Hôm nay tiêu bao nhiêu?", "Chi tiêu tháng này")
        const val MAX_UNDO = 20
    }
}
