package com.example.student_wallet.core.domain.model

import androidx.compose.runtime.Immutable

enum class GroupType(val displayLabel: String) {
    ROOMMATE("Phòng trọ"),
    TRAVEL("Du lịch"),
    CUSTOM("Khác"),
}

enum class SplitMode(val displayLabel: String) {
    EQUAL("Chia đều"),
    PERCENTAGE("Theo %"),
    FIXED("Cố định"),
    BY_ITEM("Theo món"),
}

enum class GroupMemberRole {
    ADMIN,
    MEMBER,
}

enum class GroupMemberStatus {
    ACTIVE,
    FORMER,
}

enum class GroupActivityType {
    EXPENSE,
    SETTLEMENT,
    REVERT_EXPENSE,
    REVERT_SETTLEMENT,
}

@Immutable
data class GroupMember(
    val id: Long,
    val displayName: String,
    val avatarColorHex: Long,
    val isCurrentUser: Boolean = false,
    val createdAtMillis: Long = 0L,
)

@Immutable
data class GroupMembership(
    val groupId: Long,
    val member: GroupMember,
    val role: GroupMemberRole,
    val status: GroupMemberStatus,
    val joinedAtMillis: Long,
)

@Immutable
data class ExpenseGroup(
    val id: Long,
    val name: String,
    val groupType: GroupType,
    val description: String = "",
    val defaultSplitMode: SplitMode = SplitMode.EQUAL,
    val adminMemberId: Long? = null,
    val createdAtMillis: Long = 0L,
    val isArchived: Boolean = false,
    val members: List<GroupMembership> = emptyList(),
)

@Immutable
data class ExpenseSplitShare(
    val memberId: Long,
    val shareAmount: Long,
    val percentageBps: Int? = null,
    val remainderDelta: Long = 0L,
)

@Immutable
data class ExpenseLineItem(
    val id: Long = 0L,
    val itemName: String,
    val itemAmount: Long,
    val assignedMemberIds: List<Long>,
)

@Immutable
data class GroupExpense(
    val id: Long,
    val groupId: Long,
    val title: String,
    val payerMemberId: Long,
    val totalAmount: Long,
    val splitMode: SplitMode,
    val note: String = "",
    val expenseAtMillis: Long,
    val createdAtMillis: Long,
    val isReverted: Boolean = false,
    val revertedAtMillis: Long? = null,
    val shares: List<ExpenseSplitShare> = emptyList(),
    val items: List<ExpenseLineItem> = emptyList(),
)

@Immutable
data class DebtSettlement(
    val id: Long,
    val groupId: Long,
    val fromMemberId: Long,
    val toMemberId: Long,
    val amount: Long,
    val note: String = "",
    val settledAtMillis: Long,
    val isReverted: Boolean = false,
    val revertedAtMillis: Long? = null,
    val linkedTransactionId: Long? = null,
)

@Immutable
data class GroupActivityEvent(
    val id: Long,
    val groupId: Long,
    val eventType: GroupActivityType,
    val referenceId: Long,
    val actorMemberId: Long? = null,
    val involvedMemberIds: List<Long> = emptyList(),
    val title: String,
    val amount: Long,
    val createdAtMillis: Long,
)

@Immutable
data class MemberBalanceSummary(
    val member: GroupMember,
    val totalPaid: Long,
    val totalOwed: Long,
    val settlementsPaid: Long,
    val settlementsReceived: Long,
    val netBalance: Long,
)

@Immutable
data class SettlementTransfer(
    val fromMember: GroupMember,
    val toMember: GroupMember,
    val amount: Long,
)

@Immutable
data class GroupDetailSnapshot(
    val group: ExpenseGroup,
    val expenses: List<GroupExpense>,
    val settlements: List<DebtSettlement>,
    val activityEvents: List<GroupActivityEvent>,
)

sealed interface MemberDraft {
    data class Existing(val memberId: Long) : MemberDraft

    data class New(
        val displayName: String,
        val avatarColorHex: Long,
        val isCurrentUser: Boolean = false,
    ) : MemberDraft
}

data class GroupExpenseDraft(
    val groupId: Long,
    val title: String,
    val payerMemberId: Long,
    val totalAmount: Long,
    val splitMode: SplitMode,
    val note: String = "",
    val expenseAtMillis: Long = System.currentTimeMillis(),
    val shares: List<ExpenseSplitShare>,
    val items: List<ExpenseLineItem> = emptyList(),
)

data class DebtSettlementDraft(
    val groupId: Long,
    val fromMemberId: Long,
    val toMemberId: Long,
    val amount: Long,
    val note: String = "",
    val settledAtMillis: Long = System.currentTimeMillis(),
    val syncToPersonalLedger: Boolean = false,
    val paymentMethod: PaymentMethod = PaymentMethod.BANK_TRANSFER,
    val preferredCategoryId: Long? = null,
)

sealed interface MemberRemovalResult {
    data object Removed : MemberRemovalResult
    data object MarkedFormer : MemberRemovalResult
    data class BlockedUnsettledBalance(val netBalance: Long) : MemberRemovalResult
    data object BlockedLastAdmin : MemberRemovalResult
    data object GroupArchived : MemberRemovalResult
    data object NotFound : MemberRemovalResult
}

sealed interface GroupDeleteResult {
    data object Deleted : GroupDeleteResult
    data class BlockedUnsettledDebt(val remainingUnsettled: Long) : GroupDeleteResult
    data object NotFound : GroupDeleteResult
}

sealed interface SafeRevertResult {
    data class Reverted(val auditEventId: Long) : SafeRevertResult
    data object AlreadyReverted : SafeRevertResult
    data object GroupArchived : SafeRevertResult
    data object NotFound : SafeRevertResult
}
