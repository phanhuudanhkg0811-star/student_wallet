package com.example.student_wallet.feature.group.sync

import com.example.student_wallet.core.account.BankProfile
import com.example.student_wallet.core.domain.model.AmountPolicy

data class LinkedSettlementPairKey(
    val groupId: Long,
    val fromUserId: Long,
    val toUserId: Long,
)

data class PushNoticeResult(
    val status: String,
    val targetedUsers: Int,
    val deliveredTokens: Int,
    val detail: String,
)

enum class LinkedHistoryCollection(val wireName: String) {
    EXPENSES("expenses"),
    SETTLEMENTS("settlements"),
    PENDING_FOR_ME("pendingForMe"),
}

data class LinkedHistoryPaging(
    val revision: String,
    val pageSize: Int,
    val expensesNextCursor: String?,
    val settlementsNextCursor: String?,
    val pendingForMeNextCursor: String?,
) {
    fun nextCursorFor(collection: LinkedHistoryCollection): String? = when (collection) {
        LinkedHistoryCollection.EXPENSES -> expensesNextCursor
        LinkedHistoryCollection.SETTLEMENTS -> settlementsNextCursor
        LinkedHistoryCollection.PENDING_FOR_ME -> pendingForMeNextCursor
    }

    fun withNextCursor(collection: LinkedHistoryCollection, cursor: String?): LinkedHistoryPaging = when (collection) {
        LinkedHistoryCollection.EXPENSES -> copy(expensesNextCursor = cursor)
        LinkedHistoryCollection.SETTLEMENTS -> copy(settlementsNextCursor = cursor)
        LinkedHistoryCollection.PENDING_FOR_ME -> copy(pendingForMeNextCursor = cursor)
    }
}

data class LinkedGroupSummary(
    val id: Long,
    val name: String,
    val groupType: String,
    val description: String,
    val inviteCode: String,
    val inviteQrPayload: String,
    val totalSpend: Long,
    val currentUserNetBalance: Long,
    val memberCount: Int,
    val expenseCount: Int,
    val pendingConfirmationsForMe: Int,
    val suggestedTransferCount: Int,
    val confirmedSettlementTotal: Long? = null,
)

data class LinkedGroupMember(
    val userId: Long,
    val email: String,
    val displayName: String,
    val role: String,
    val isCurrentUser: Boolean,
    val netBalance: Long,
    val bankProfile: BankProfile,
    val isGuest: Boolean = false,
    val contactEmail: String = "",
)

data class LinkedExpenseSplit(
    val userId: Long,
    val displayName: String,
    val shareAmount: Long,
)

data class LinkedExpense(
    val id: Long,
    val title: String,
    val payerUserId: Long,
    val payerName: String,
    val totalAmount: Long,
    val splitMode: String,
    val note: String,
    val createdAt: Long,
    val splits: List<LinkedExpenseSplit>,
)

data class LinkedTransferSuggestion(
    val fromUserId: Long,
    val fromDisplayName: String,
    val toUserId: Long,
    val toDisplayName: String,
    val amount: Long,
    val suggestedMemo: String,
    val recipientBankProfile: BankProfile,
    val isCurrentUserDebtor: Boolean,
    val isCurrentUserCreditor: Boolean,
    val fromIsGuest: Boolean = false,
    val toIsGuest: Boolean = false,
    val guestContactEmail: String = "",
    val hasPendingSettlement: Boolean = false,
) {
    val involvesOfflineMember: Boolean get() = fromIsGuest || toIsGuest

    val nextPaymentAmount: Long
        get() = if (amount > 0L) minOf(amount, AmountPolicy.MAX_AMOUNT) else 0L

    val isCappedInstallment: Boolean
        get() = amount > AmountPolicy.MAX_AMOUNT

    val remainingAfterNextPayment: Long
        get() = (amount - nextPaymentAmount).coerceAtLeast(0L)

    fun pairKey(groupId: Long): LinkedSettlementPairKey = LinkedSettlementPairKey(
        groupId = groupId,
        fromUserId = fromUserId,
        toUserId = toUserId,
    )
}

enum class LinkedSettlementStatus {
    PENDING_CONFIRMATION,
    CONFIRMED,
    REJECTED,
    ;

    companion object {
        fun parse(raw: String): LinkedSettlementStatus =
            runCatching { valueOf(raw.trim().uppercase()) }.getOrDefault(PENDING_CONFIRMATION)
    }
}

data class LinkedSettlement(
    val id: Long,
    val fromUserId: Long,
    val fromDisplayName: String,
    val toUserId: Long,
    val toDisplayName: String,
    val amount: Long,
    val transferMemo: String,
    val transactionRef: String,
    val note: String,
    val hasProofImage: Boolean,
    val status: LinkedSettlementStatus,
    val submittedAt: Long,
    val confirmedAt: Long?,
    val rejectedAt: Long?,
    val rejectReason: String,
    val verificationHash: String,
    val notifyEmail: String,
    val canConfirm: Boolean,
)

data class LinkedSettlementProof(
    val id: Long,
    val amount: Long,
    val transferMemo: String,
    val transactionRef: String,
    val note: String,
    val proofImageBase64: String,
    val status: LinkedSettlementStatus,
    val submittedAt: Long,
    val confirmedAt: Long?,
    val rejectedAt: Long?,
    val rejectReason: String,
    val verificationHash: String,
)

data class LinkedAuditItem(
    val id: Long,
    val eventType: String,
    val actorName: String,
    val summary: String,
    val verificationHash: String,
    val createdAt: Long,
)

data class LinkedGroupDetail(
    val group: LinkedGroupSummary,
    val members: List<LinkedGroupMember>,
    val expenses: List<LinkedExpense>,
    val suggestedTransfers: List<LinkedTransferSuggestion>,
    val settlements: List<LinkedSettlement>,
    val auditLogs: List<LinkedAuditItem>,
    val pendingSettlementsForMe: List<LinkedSettlement> = emptyList(),
    val historyPaging: LinkedHistoryPaging? = null,
) {
    /** Pending settlements requiring current user action (works for paged and legacy payloads). */
    val effectivePendingSettlementsForMe: List<LinkedSettlement>
        get() = if (historyPaging != null) {
            pendingSettlementsForMe.filter {
                it.canConfirm && it.status == LinkedSettlementStatus.PENDING_CONFIRMATION
            }
        } else {
            val combined = LinkedHashMap<Long, LinkedSettlement>()
            settlements.forEach {
                if (it.canConfirm && it.status == LinkedSettlementStatus.PENDING_CONFIRMATION) {
                    combined[it.id] = it
                }
            }
            pendingSettlementsForMe.forEach {
                if (it.canConfirm && it.status == LinkedSettlementStatus.PENDING_CONFIRMATION) {
                    combined[it.id] = it
                }
            }
            combined.values.toList()
        }

    val effectiveConfirmedSettlementTotal: Long
        get() = group.confirmedSettlementTotal
            ?: settlements.filter { it.status == LinkedSettlementStatus.CONFIRMED }.sumOf { it.amount }

    val effectiveExpenseCount: Int
        get() = if (historyPaging != null) group.expenseCount else expenses.size

    val effectivePendingCountForMe: Int
        get() = if (historyPaging != null) {
            group.pendingConfirmationsForMe
        } else {
            effectivePendingSettlementsForMe.size
        }

    /** Resolves a settlement across both loaded collections, preferring terminal rows over stale pending copies. */
    fun findSettlementById(settlementId: Long): LinkedSettlement? {
        val fromMain = settlements.firstOrNull { it.id == settlementId }
        val fromPending = pendingSettlementsForMe.firstOrNull { it.id == settlementId }
        return when {
            fromMain != null && fromMain.status != LinkedSettlementStatus.PENDING_CONFIRMATION -> fromMain
            fromPending != null -> fromPending
            else -> fromMain
        }
    }
}

data class EmailNoticeResult(
    val status: String,
    val recipient: String,
    val detail: String,
    val verificationHash: String = "",
)

data class SettlementSubmitResponse(
    val settlementId: Long,
    val verificationHash: String,
    val pushNotice: PushNoticeResult?,
    val detail: LinkedGroupDetail,
)

data class OfflineConfirmSettlementResponse(
    val settlementId: Long,
    val verificationHash: String,
    val emailNotice: EmailNoticeResult?,
    val pushNotice: PushNoticeResult?,
    val detail: LinkedGroupDetail,
)
