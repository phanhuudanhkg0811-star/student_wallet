package com.example.student_wallet.feature.group.sync

import com.example.student_wallet.core.account.LinkedAccountSession

internal data class LinkedExpenseDraftOwner(
    val serverUrl: String,
    val userId: Long,
    val groupId: Long,
) {
    companion object {
        fun from(session: LinkedAccountSession, groupId: Long?): LinkedExpenseDraftOwner? {
            val userId = session.user?.id ?: return null
            if (!session.isLoggedIn || groupId == null) return null
            return LinkedExpenseDraftOwner(session.serverUrl, userId, groupId)
        }
    }
}

internal class LinkedExpenseDraft(val owner: LinkedExpenseDraftOwner) {
    fun forOwner(currentOwner: LinkedExpenseDraftOwner?): LinkedExpenseDraft? =
        takeIf { owner == currentOwner }
}

internal data class LinkedExpenseSelection(
    val payerUserId: Long?,
    val participantIds: Set<Long>,
) {
    val canSubmit: Boolean get() = payerUserId != null && participantIds.isNotEmpty()

    fun reconcile(members: List<LinkedGroupMember>): LinkedExpenseSelection {
        val memberIds = members.mapTo(mutableSetOf()) { it.userId }
        return copy(
            payerUserId = payerUserId?.takeIf { it in memberIds },
            participantIds = participantIds.intersect(memberIds),
        )
    }

    fun withParticipant(userId: Long, included: Boolean): LinkedExpenseSelection = when {
        included -> copy(participantIds = participantIds + userId)
        participantIds.size > 1 -> copy(participantIds = participantIds - userId)
        else -> this
    }

    companion object {
        fun initial(members: List<LinkedGroupMember>): LinkedExpenseSelection = LinkedExpenseSelection(
            payerUserId = members.firstOrNull { it.isCurrentUser }?.userId ?: members.firstOrNull()?.userId,
            participantIds = members.map { it.userId }.toSet(),
        )
    }
}
