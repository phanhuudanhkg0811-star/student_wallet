package com.example.student_wallet.core.domain.repository

import com.example.student_wallet.core.domain.model.DebtSettlementDraft
import com.example.student_wallet.core.domain.model.ExpenseGroup
import com.example.student_wallet.core.domain.model.GroupDeleteResult
import com.example.student_wallet.core.domain.model.GroupDetailSnapshot
import com.example.student_wallet.core.domain.model.GroupExpenseDraft
import com.example.student_wallet.core.domain.model.GroupMember
import com.example.student_wallet.core.domain.model.GroupType
import com.example.student_wallet.core.domain.model.MemberDraft
import com.example.student_wallet.core.domain.model.MemberRemovalResult
import com.example.student_wallet.core.domain.model.SafeRevertResult
import com.example.student_wallet.core.domain.model.SplitMode
import kotlinx.coroutines.flow.Flow

interface GroupRepository {
    fun observeGroups(): Flow<List<ExpenseGroup>>

    fun observeGroupDetail(groupId: Long): Flow<GroupDetailSnapshot?>

    /**
     * Observes lightweight snapshots for every group (members, active expenses with splits,
     * and active settlements; `activityEvents` and `items` may be empty) in O(1) underlying queries
     * for rendering Hub balance summaries without per-group N+1 subscriptions.
     */
    fun observeGroupHubSnapshots(): Flow<List<GroupDetailSnapshot>>

    fun observeAllMembers(): Flow<List<GroupMember>>

    suspend fun createGroup(
        name: String,
        groupType: GroupType,
        description: String,
        defaultSplitMode: SplitMode,
        members: List<MemberDraft>,
    ): Result<Long>

    suspend fun updateGroup(
        groupId: Long,
        name: String,
        groupType: GroupType,
        description: String,
        defaultSplitMode: SplitMode,
    ): Result<Unit>

    suspend fun addMemberToGroup(
        groupId: Long,
        member: MemberDraft,
    ): Result<Long>

    suspend fun removeMemberFromGroup(
        groupId: Long,
        memberId: Long,
    ): MemberRemovalResult

    suspend fun setGroupArchived(
        groupId: Long,
        archived: Boolean,
    ): Result<Unit>

    suspend fun deleteGroupIfSettled(groupId: Long): GroupDeleteResult

    suspend fun recordExpense(draft: GroupExpenseDraft): Result<Long>

    suspend fun recordSettlement(draft: DebtSettlementDraft): Result<Long>

    suspend fun safeRevertExpense(expenseId: Long): SafeRevertResult

    suspend fun safeRevertSettlement(settlementId: Long): SafeRevertResult
}
