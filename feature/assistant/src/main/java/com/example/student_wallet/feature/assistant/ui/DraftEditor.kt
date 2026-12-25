package com.example.student_wallet.feature.assistant.ui

import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.repository.TransactionEditor
import com.example.student_wallet.core.domain.repository.TransactionRepository
import com.example.student_wallet.feature.assistant.domain.answer.AnswerCard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The sheet in which one entry is typed, corrected and saved. */
internal class DraftEditor(
    private val session: ChatSession,
    private val drafts: DraftActions,
    private val transactionRepository: TransactionRepository,
    private val transactionEditor: TransactionEditor,
) {
    private var draftBaseline: DraftEditorState? = null

    fun editRow(id: String, index: Int) {
        val row = (session.card(id) as? AnswerCard.Batch)?.rows?.getOrNull(index) ?: return
        if (row.id != 0L || session.state.value.draft != null) return
        val editor = editorState(id, row).copy(batchIndex = index)
        draftBaseline = editor
        session.state.update { it.copy(draft = editor) }
    }

    fun open(messageId: String, preview: Transaction) {
        if (session.state.value.draft != null || messageId in session.cleared) return
        val message = session.state.value.messages.firstOrNull { it.id == messageId }
        val transaction = message?.cards?.filterIsInstance<AnswerCard.DraftTransaction>()?.firstOrNull()?.draft
            ?: preview.takeIf { message == null || it.id != 0L } ?: return
        if (transaction.id == 0L) {
            val draft = editorState(messageId, transaction)
            session.state.update { it.copy(draft = draft) }
            return
        }
        session.scope.launch {
            try {
                val stored = transactionRepository.observeTransactions().first()
                    .firstOrNull { it.id == transaction.id && !it.isDeleted }
                if (stored == null) {
                    session.effects.send(AssistantEffect.ShowSnackbar("Giao dịch không còn trong sổ."))
                } else if (session.state.value.draft == null) {
                    val draft = editorState(messageId, stored)
                    session.state.update { it.copy(draft = draft) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                session.effects.send(AssistantEffect.ShowSnackbar("Chưa mở được giao dịch. Bạn thử lại nhé."))
            }
        }
    }

    fun startExpense(categoryName: String?, note: String) {
        if (session.state.value.draft != null) return
        val categories = session.categoriesState.value
        if (categories == null) {
            session.scope.launch {
                session.categoriesState.filterNotNull().first()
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
            timestampEpochMillis = session.clock(),
        )
        val message = ChatMessage(
            id = session.nextId(),
            role = ChatRole.ASSISTANT,
            text = "Bạn nhập số tiền thực trả rồi kiểm tra trước khi lưu nhé.",
            cards = listOf(AnswerCard.DraftTransaction(transaction)),
            timestampEpochMillis = session.clock(),
        )
        val draft = editorState(message.id, transaction)
        session.state.update { it.copy(mealBudget = null, draft = draft, messages = it.messages + message) }
        session.remember(session.conversation.left().copy(draftMessageId = message.id, draftFocus = true, undo = emptyList()))
    }

    fun editorState(messageId: String, transaction: Transaction) = DraftEditorState(
        messageId = messageId,
        amountText = transaction.amount.takeIf { it > 0 }?.toString().orEmpty(),
        type = transaction.type,
        categoryId = resolveCategoryId(session.latestCategories(), transaction.type, transaction.categoryId, transaction.categoryName),
        note = transaction.note,
        paymentMethod = transaction.paymentMethod,
        timestampEpochMillis = if (transaction.id > 0 || transaction.timestampEpochMillis > 0) {
            transaction.timestampEpochMillis
        } else session.clock(),
        transactionId = transaction.id.takeIf { it > 0 },
    ).also { draftBaseline = it }

    fun confirm() {
        val draft = session.state.value.draft ?: return
        // A chat message may be changing or cancelling this very draft.
        if (draft.isSaving || session.state.value.isThinking) return
        if (draft.transactionId == null && session.state.value.messages.any { it.id == draft.messageId } && draft.messageId !in session.openDrafts()) {
            session.state.update { it.copy(draft = null) }
            session.effects.trySend(AssistantEffect.ShowSnackbar("Nháp này đã hủy hoặc đã lưu."))
            return
        }
        if (draft.transactionId == null && draft.batchIndex == null && drafts.heldBack(draft.messageId)) {
            update { it.copy(error = "Nháp này đang chờ bạn xác nhận trong khung chat.") }
            return
        }
        val amountInput = DraftAmountInput.parse(draft.amountText)
        val amount = amountInput.amount
        if (amount == null) {
            update { it.copy(error = amountInput.error) }
            return
        }
        val category = session.latestCategories().firstOrNull { it.id == draft.categoryId && it.type == draft.type }
        if (category == null) {
            update { it.copy(error = DRAFT_CATEGORY_REQUIRED) }
            return
        }
        update { it.copy(isSaving = true, error = null) }
        session.scope.launch {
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
                    val batch = requireNotNull(session.card(draft.messageId) as? AnswerCard.Batch)
                    val revised = batch.rows.toMutableList()
                    revised[draft.batchIndex] = transaction
                    drafts.updateRows(draft.messageId, revised)
                    session.remember(drafts.changed(draft.messageId, batch.rows, draft.batchIndex).let { it.copy(holds = drafts.settled(it.holds, draft.messageId, batch.rows, revised)) })
                    session.state.update { it.copy(draft = null) }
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
                    id = session.nextId(),
                    role = ChatRole.ASSISTANT,
                    text = "$action $kind ${MoneyFormatter.format(amount, session.currency)} " +
                        "vào ${category.emoji} ${category.name}.",
                    timestampEpochMillis = session.clock(),
                    saved = true,
                )
                session.state.update { state ->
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
                if (!editing) drafts.saved(draft.messageId, listOf(saved.id))
                session.effects.send(AssistantEffect.ShowSnackbar("$action giao dịch"))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showSaveError(draft, "Không lưu được giao dịch, vui lòng thử lại.")
            }
        }
    }

    fun update(transform: (DraftEditorState) -> DraftEditorState) {
        session.state.update { state ->
            val current = state.draft?.takeUnless { it.isSaving } ?: return@update state
            val updated = transform(current)
            val fields = updated.copy(error = null, isSaving = false, hasUnsavedChanges = false)
            state.copy(draft = updated.copy(hasUnsavedChanges = fields != draftBaseline))
        }
    }

    private fun showSaveError(draft: DraftEditorState, message: String) {
        session.state.update { it.copy(draft = draft.copy(error = message, isSaving = false)) }
    }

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

    private companion object {
        const val MAX_NOTE_LENGTH = 200
    }
}
