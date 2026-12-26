package com.example.student_wallet.core.domain.group

import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.GroupMember
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType

sealed interface SettlementLedgerProjection {
    data class Ready(val transaction: Transaction) : SettlementLedgerProjection
    data object NotApplicable : SettlementLedgerProjection
    data object MissingCategory : SettlementLedgerProjection
}

object GroupSettlementLedgerMapper {
    const val MAX_NOTE_LENGTH = 200

    fun project(
        groupName: String,
        fromMember: GroupMember,
        toMember: GroupMember,
        amount: Long,
        note: String,
        settledAtMillis: Long,
        paymentMethod: PaymentMethod,
        categories: List<Category>,
        preferredCategoryId: Long? = null,
    ): SettlementLedgerProjection {
        if (amount <= 0L) return SettlementLedgerProjection.NotApplicable
        if (fromMember.id == toMember.id) return SettlementLedgerProjection.NotApplicable
        if (fromMember.isCurrentUser == toMember.isCurrentUser) {
            return SettlementLedgerProjection.NotApplicable
        }

        val type = if (fromMember.isCurrentUser) {
            TransactionType.EXPENSE
        } else {
            TransactionType.INCOME
        }

        val category = preferredCategoryId
            ?.let { id -> categories.firstOrNull { it.id == id && it.type == type } }
            ?: categories.firstOrNull { it.type == type && it.id > 0L }
            ?: return SettlementLedgerProjection.MissingCategory

        val formattedNote = formatNote(
            groupName = groupName,
            fromName = fromMember.displayName,
            toName = toMember.displayName,
            note = note,
        )

        return SettlementLedgerProjection.Ready(
            Transaction(
                id = 0L,
                amount = amount,
                type = type,
                categoryId = category.id,
                categoryName = category.name,
                categoryEmoji = category.emoji,
                note = formattedNote,
                paymentMethod = paymentMethod,
                timestampEpochMillis = settledAtMillis,
            ),
        )
    }

    private fun formatNote(
        groupName: String,
        fromName: String,
        toName: String,
        note: String,
    ): String {
        val header = "[${groupName.trim()}] ${fromName.trim()} → ${toName.trim()}"
        val trimmedNote = note.trim()
        val raw = if (trimmedNote.isNotEmpty()) "$header: $trimmedNote" else header
        return truncateSafely(raw, MAX_NOTE_LENGTH)
    }

    private fun truncateSafely(text: String, maxLength: Int): String {
        if (text.length <= maxLength) return text
        if (maxLength <= 0) return ""
        val cutIndex = if (Character.isHighSurrogate(text[maxLength - 1])) {
            maxLength - 1
        } else {
            maxLength
        }
        return text.substring(0, cutIndex).trimEnd()
    }
}
