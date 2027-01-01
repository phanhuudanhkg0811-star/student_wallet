package com.example.student_wallet.core.data.repository

import androidx.room.withTransaction
import com.example.student_wallet.core.data.local.AppDatabase
import com.example.student_wallet.core.data.local.dao.GroupDao
import com.example.student_wallet.core.data.local.entity.CategoryEntity
import com.example.student_wallet.core.data.local.entity.TransactionEntity
import com.example.student_wallet.core.data.local.entity.toDomain
import com.example.student_wallet.core.domain.group.GroupSettlementLedgerMapper
import com.example.student_wallet.core.domain.group.SettlementLedgerProjection
import kotlinx.coroutines.flow.first
import com.example.student_wallet.core.data.local.entity.GroupActivityEventEntity
import com.example.student_wallet.core.data.local.entity.GroupEntity
import com.example.student_wallet.core.data.local.entity.GroupExpenseEntity
import com.example.student_wallet.core.data.local.entity.GroupExpenseItemEntity
import com.example.student_wallet.core.data.local.entity.GroupExpenseSplitEntity
import com.example.student_wallet.core.data.local.entity.GroupExpenseWithDetails
import com.example.student_wallet.core.data.local.entity.GroupMemberCrossRef
import com.example.student_wallet.core.data.local.entity.GroupSettlementEntity
import com.example.student_wallet.core.data.local.entity.MemberEntity
import com.example.student_wallet.core.data.local.entity.formatIdCsv
import com.example.student_wallet.core.data.local.entity.toDomain
import com.example.student_wallet.core.domain.model.DebtSettlementDraft
import com.example.student_wallet.core.domain.model.ExpenseGroup
import com.example.student_wallet.core.domain.model.GroupActivityType
import com.example.student_wallet.core.domain.model.GroupDeleteResult
import com.example.student_wallet.core.domain.model.GroupDetailSnapshot
import com.example.student_wallet.core.domain.model.GroupExpenseDraft
import com.example.student_wallet.core.domain.model.GroupMember
import com.example.student_wallet.core.domain.model.GroupMemberRole
import com.example.student_wallet.core.domain.model.GroupMemberStatus
import com.example.student_wallet.core.domain.model.GroupMembership
import com.example.student_wallet.core.domain.model.GroupType
import com.example.student_wallet.core.domain.model.MemberDraft
import com.example.student_wallet.core.domain.model.MemberRemovalResult
import com.example.student_wallet.core.domain.model.SafeRevertResult
import com.example.student_wallet.core.domain.model.SplitMode
import com.example.student_wallet.core.domain.repository.GroupRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

class OfflineGroupRepository(
    private val database: AppDatabase,
    private val groupDao: GroupDao,
) : GroupRepository {

    override fun observeGroups(): Flow<List<ExpenseGroup>> =
        combine(
            groupDao.observeGroups(),
            groupDao.observeAllMembers(),
            groupDao.observeAllMemberships(),
        ) { groups, members, memberships ->
            val memberById = members.associateBy { it.id }
            val membershipsByGroup = memberships.groupBy { it.groupId }
            groups.map { group ->
                val resolvedMembers = membershipsByGroup[group.id]
                    .orEmpty()
                    .mapNotNull { crossRef ->
                        val member = memberById[crossRef.memberId]?.toDomain() ?: return@mapNotNull null
                        GroupMembership(
                            groupId = crossRef.groupId,
                            member = member,
                            role = runCatching { GroupMemberRole.valueOf(crossRef.role) }
                                .getOrDefault(GroupMemberRole.MEMBER),
                            status = runCatching { GroupMemberStatus.valueOf(crossRef.status) }
                                .getOrDefault(GroupMemberStatus.ACTIVE),
                            joinedAtMillis = crossRef.joinedAtMillis,
                        )
                    }
                group.toDomain(resolvedMembers)
            }
        }

    @Suppress("UNCHECKED_CAST")
    override fun observeGroupDetail(groupId: Long): Flow<GroupDetailSnapshot?> =
        combine(
            listOf(
                groupDao.observeGroup(groupId),
                groupDao.observeGroupMemberships(groupId),
                groupDao.observeAllMembers(),
                groupDao.observeGroupExpensesWithDetails(groupId),
                groupDao.observeGroupSettlements(groupId),
                groupDao.observeGroupActivityEvents(groupId),
            ),
        ) { values ->
            val groupEntity = values[0] as? com.example.student_wallet.core.data.local.entity.GroupEntity
                ?: return@combine null
            val membershipEntities = values[1] as List<GroupMemberCrossRef>
            val memberEntities = values[2] as List<MemberEntity>
            val expensesWithDetails = values[3] as List<GroupExpenseWithDetails>
            val settlementEntities = values[4] as List<GroupSettlementEntity>
            val eventEntities = values[5] as List<GroupActivityEventEntity>

            val memberById = memberEntities.associateBy { it.id }
            val resolvedMembers = membershipEntities.mapNotNull { crossRef ->
                val member = memberById[crossRef.memberId]?.toDomain() ?: return@mapNotNull null
                GroupMembership(
                    groupId = crossRef.groupId,
                    member = member,
                    role = runCatching { GroupMemberRole.valueOf(crossRef.role) }
                        .getOrDefault(GroupMemberRole.MEMBER),
                    status = runCatching { GroupMemberStatus.valueOf(crossRef.status) }
                        .getOrDefault(GroupMemberStatus.ACTIVE),
                    joinedAtMillis = crossRef.joinedAtMillis,
                )
            }

            GroupDetailSnapshot(
                group = groupEntity.toDomain(resolvedMembers),
                expenses = expensesWithDetails.map { row ->
                    row.expense.toDomain(
                        shares = row.splits.sortedBy { it.id }.map { it.toDomain() },
                        items = row.items.sortedBy { it.id }.map { it.toDomain() },
                    )
                },
                settlements = settlementEntities.map { it.toDomain() },
                activityEvents = eventEntities.map { it.toDomain() },
            )
        }

    override fun observeGroupHubSnapshots(): Flow<List<GroupDetailSnapshot>> =
        combine(
            observeGroups(),
            groupDao.observeAllActiveExpenses(),
            groupDao.observeAllActiveSplits(),
            groupDao.observeAllActiveSettlements(),
        ) { groups, activeExpenses, activeSplits, activeSettlements ->
            val splitsByExpense = activeSplits.groupBy { it.expenseId }
            val expensesByGroup = activeExpenses.groupBy { it.groupId }
            val settlementsByGroup = activeSettlements.groupBy { it.groupId }
            groups.map { group ->
                val groupExpenses = expensesByGroup[group.id].orEmpty().map { exp ->
                    exp.toDomain(
                        shares = splitsByExpense[exp.id].orEmpty().map { it.toDomain() },
                        items = emptyList(),
                    )
                }
                val groupSettlements = settlementsByGroup[group.id].orEmpty().map { it.toDomain() }
                GroupDetailSnapshot(
                    group = group,
                    expenses = groupExpenses,
                    settlements = groupSettlements,
                    activityEvents = emptyList(),
                )
            }
        }

    override fun observeAllMembers(): Flow<List<GroupMember>> =
        combine(groupDao.observeAllMembers()) { array ->
            array.first().map { it.toDomain() }
        }

    override suspend fun createGroup(
        name: String,
        groupType: GroupType,
        description: String,
        defaultSplitMode: SplitMode,
        members: List<MemberDraft>,
    ): Result<Long> = runCatching {
        val trimmedName = name.trim()
        require(trimmedName.isNotEmpty() && trimmedName.length <= MAX_GROUP_NAME_LEN) {
            "Tên nhóm không hợp lệ"
        }
        require(members.isNotEmpty()) { "Nhóm cần ít nhất 1 thành viên" }

        val now = System.currentTimeMillis()
        database.withTransaction {
            val groupId = groupDao.insertGroup(
                GroupEntity(
                    name = trimmedName,
                    groupType = groupType.name,
                    description = description.trim(),
                    defaultSplitMode = defaultSplitMode.name,
                    adminMemberId = null,
                    createdAtMillis = now,
                    isArchived = false,
                ),
            )

            val resolvedIds = mutableListOf<Pair<Long, Boolean>>()
            members.forEach { draft ->
                val resolved = resolveOrInsertMember(draft, now)
                if (resolvedIds.none { it.first == resolved.first }) {
                    resolvedIds += resolved
                }
            }

            val adminId = resolvedIds.firstOrNull { it.second }?.first ?: resolvedIds.first().first
            resolvedIds.forEach { (memberId, _) ->
                val role = if (memberId == adminId) GroupMemberRole.ADMIN else GroupMemberRole.MEMBER
                groupDao.upsertMembership(
                    GroupMemberCrossRef(
                        groupId = groupId,
                        memberId = memberId,
                        role = role.name,
                        status = GroupMemberStatus.ACTIVE.name,
                        joinedAtMillis = now,
                    ),
                )
            }
            groupDao.updateGroupAdmin(groupId, adminId)
            groupId
        }
    }

    override suspend fun updateGroup(
        groupId: Long,
        name: String,
        groupType: GroupType,
        description: String,
        defaultSplitMode: SplitMode,
    ): Result<Unit> = runCatching {
        val trimmedName = name.trim()
        require(trimmedName.isNotEmpty() && trimmedName.length <= MAX_GROUP_NAME_LEN) {
            "Tên nhóm không hợp lệ"
        }
        val group = groupDao.getGroupById(groupId) ?: error("Nhóm không tồn tại")
        check(!group.isArchived) { "Nhóm đang lưu trữ ở chế độ chỉ đọc" }
        groupDao.updateGroup(
            groupId = groupId,
            name = trimmedName,
            groupType = groupType.name,
            description = description.trim(),
            defaultSplitMode = defaultSplitMode.name,
        )
    }

    override suspend fun addMemberToGroup(
        groupId: Long,
        member: MemberDraft,
    ): Result<Long> = runCatching {
        val now = System.currentTimeMillis()
        database.withTransaction {
            val group = groupDao.getGroupById(groupId) ?: error("Nhóm không tồn tại")
            check(!group.isArchived) { "Nhóm đang lưu trữ ở chế độ chỉ đọc" }
            val (memberId, _) = resolveOrInsertMember(member, now)
            val existing = groupDao.getMembership(groupId, memberId)
            if (existing == null) {
                groupDao.upsertMembership(
                    GroupMemberCrossRef(
                        groupId = groupId,
                        memberId = memberId,
                        role = GroupMemberRole.MEMBER.name,
                        status = GroupMemberStatus.ACTIVE.name,
                        joinedAtMillis = now,
                    ),
                )
            } else if (existing.status != GroupMemberStatus.ACTIVE.name) {
                groupDao.updateMembership(
                    groupId = groupId,
                    memberId = memberId,
                    status = GroupMemberStatus.ACTIVE.name,
                    role = existing.role,
                )
            }
            memberId
        }
    }

    override suspend fun removeMemberFromGroup(
        groupId: Long,
        memberId: Long,
    ): MemberRemovalResult = database.withTransaction {
        val group = groupDao.getGroupById(groupId) ?: return@withTransaction MemberRemovalResult.NotFound
        if (group.isArchived) return@withTransaction MemberRemovalResult.GroupArchived
        val memberships = groupDao.getGroupMemberships(groupId)
        val target = memberships.firstOrNull { it.memberId == memberId }
            ?: return@withTransaction MemberRemovalResult.NotFound
        val activeMembers = memberships.filter { it.status == GroupMemberStatus.ACTIVE.name }
        if (activeMembers.size <= 1 && target.status == GroupMemberStatus.ACTIVE.name) {
            return@withTransaction MemberRemovalResult.BlockedLastAdmin
        }

        val netBalances = computeNetBalancesForGroup(groupId)
        val balance = netBalances[memberId] ?: 0L
        if (balance != 0L) {
            return@withTransaction MemberRemovalResult.BlockedUnsettledBalance(balance)
        }

        // Promote another active member if removing the current admin with 0 balance.
        if (group.adminMemberId == memberId) {
            val nextAdmin = activeMembers.firstOrNull { it.memberId != memberId }?.memberId
            if (nextAdmin != null) {
                val nextMembership = memberships.first { it.memberId == nextAdmin }
                groupDao.updateMembership(
                    groupId = groupId,
                    memberId = nextAdmin,
                    status = nextMembership.status,
                    role = GroupMemberRole.ADMIN.name,
                )
                groupDao.updateGroupAdmin(groupId, nextAdmin)
            }
        }

        val historyCount = groupDao.countMemberHistoryInGroup(groupId, memberId)
        if (historyCount > 0) {
            groupDao.updateMembership(
                groupId = groupId,
                memberId = memberId,
                status = GroupMemberStatus.FORMER.name,
                role = GroupMemberRole.MEMBER.name,
            )
            MemberRemovalResult.MarkedFormer
        } else {
            groupDao.deleteMembership(groupId, memberId)
            MemberRemovalResult.Removed
        }
    }

    override suspend fun setGroupArchived(
        groupId: Long,
        archived: Boolean,
    ): Result<Unit> = runCatching {
        val group = groupDao.getGroupById(groupId) ?: error("Nhóm không tồn tại")
        if (group.isArchived != archived) {
            groupDao.setGroupArchived(groupId, archived)
        }
    }

    override suspend fun deleteGroupIfSettled(groupId: Long): GroupDeleteResult =
        database.withTransaction {
            groupDao.getGroupById(groupId) ?: return@withTransaction GroupDeleteResult.NotFound
            val balances = computeNetBalancesForGroup(groupId)
            val remainingPositiveDebt = balances.values.filter { it > 0L }.sum()
            if (remainingPositiveDebt > 0L) {
                return@withTransaction GroupDeleteResult.BlockedUnsettledDebt(remainingPositiveDebt)
            }
            groupDao.deleteGroupById(groupId)
            GroupDeleteResult.Deleted
        }

    override suspend fun recordExpense(draft: GroupExpenseDraft): Result<Long> = runCatching {
        val trimmedTitle = draft.title.trim()
        require(trimmedTitle.isNotEmpty() && trimmedTitle.length <= MAX_EXPENSE_TITLE_LEN) {
            "Tên khoản chi không hợp lệ"
        }
        require(draft.totalAmount in MIN_AMOUNT..MAX_AMOUNT) {
            "Số tiền phải từ 1 đến 999.000.000 đ"
        }
        require(draft.shares.isNotEmpty()) { "Cần ít nhất 1 thành viên tham gia chia" }
        require(draft.shares.all { it.shareAmount >= 0L }) { "Phần chia không được âm" }
        require(draft.shares.sumOf { it.shareAmount } == draft.totalAmount) {
            "Tổng tiền chia phải khớp 0 đ chênh lệch"
        }

        val now = System.currentTimeMillis()
        database.withTransaction {
            val group = groupDao.getGroupById(draft.groupId) ?: error("Nhóm không tồn tại")
            check(!group.isArchived) { "Nhóm đang lưu trữ ở chế độ chỉ đọc" }

            val expenseMemberIds = buildSet {
                add(draft.payerMemberId)
                draft.shares.forEach { add(it.memberId) }
                draft.items.forEach { item -> addAll(item.assignedMemberIds) }
            }
            val activeMemberIds = groupDao.getMemberships(draft.groupId, expenseMemberIds.toList())
                .filter { it.status == GroupMemberStatus.ACTIVE.name }
                .mapTo(mutableSetOf()) { it.memberId }
            check(activeMemberIds.containsAll(expenseMemberIds)) { "Tất cả thành viên liên quan phải đang hoạt động trong nhóm" }

            val expenseId = groupDao.insertExpense(
                GroupExpenseEntity(
                    groupId = draft.groupId,
                    title = trimmedTitle,
                    payerMemberId = draft.payerMemberId,
                    totalAmount = draft.totalAmount,
                    splitMode = draft.splitMode.name,
                    note = draft.note.trim(),
                    expenseAtMillis = draft.expenseAtMillis,
                    createdAtMillis = now,
                    isReverted = false,
                    revertedAtMillis = null,
                ),
            )

            groupDao.insertSplits(
                draft.shares.map { share ->
                    GroupExpenseSplitEntity(
                        expenseId = expenseId,
                        memberId = share.memberId,
                        shareAmount = share.shareAmount,
                        percentageBps = share.percentageBps,
                        remainderDelta = share.remainderDelta,
                    )
                },
            )

            if (draft.items.isNotEmpty()) {
                groupDao.insertItems(
                    draft.items.map { item ->
                        GroupExpenseItemEntity(
                            expenseId = expenseId,
                            itemName = item.itemName.trim(),
                            itemAmount = item.itemAmount,
                            assignedMemberIdsCsv = formatIdCsv(item.assignedMemberIds),
                        )
                    },
                )
            }

            val involved = buildSet {
                add(draft.payerMemberId)
                draft.shares.filter { it.shareAmount > 0L }.forEach { add(it.memberId) }
            }
            groupDao.insertActivityEvent(
                GroupActivityEventEntity(
                    groupId = draft.groupId,
                    eventType = GroupActivityType.EXPENSE.name,
                    referenceId = expenseId,
                    actorMemberId = draft.payerMemberId,
                    involvedMemberIdsCsv = formatIdCsv(involved),
                    title = trimmedTitle,
                    amount = draft.totalAmount,
                    createdAtMillis = draft.expenseAtMillis,
                ),
            )
            expenseId
        }
    }

    override suspend fun recordSettlement(draft: DebtSettlementDraft): Result<Long> = runCatching {
        require(draft.fromMemberId != draft.toMemberId) { "Người trả và người nhận phải khác nhau" }
        require(draft.amount in MIN_AMOUNT..MAX_AMOUNT) {
            "Số tiền tất toán phải từ 1 đến 999.000.000 đ"
        }

        database.withTransaction {
            val group = groupDao.getGroupById(draft.groupId) ?: error("Nhóm không tồn tại")
            check(!group.isArchived) { "Nhóm đang lưu trữ ở chế độ chỉ đọc" }
            val memberships = groupDao.getMemberships(draft.groupId, listOf(draft.fromMemberId, draft.toMemberId))
                .mapTo(mutableSetOf()) { it.memberId }
            check(memberships.containsAll(listOf(draft.fromMemberId, draft.toMemberId))) {
                "Người trả và người nhận phải là thành viên của nhóm"
            }
            val fromMember = groupDao.getMemberById(draft.fromMemberId)
                ?: error("Thành viên trả không tồn tại")
            val toMember = groupDao.getMemberById(draft.toMemberId)
                ?: error("Thành viên nhận không tồn tại")

            val linkedTransactionId = if (draft.syncToPersonalLedger) {
                val categories = database.categoryDao().observeAll().first().map { it.toDomain() }
                when (
                    val projection = GroupSettlementLedgerMapper.project(
                        groupName = group.name,
                        fromMember = fromMember.toDomain(),
                        toMember = toMember.toDomain(),
                        amount = draft.amount,
                        note = draft.note,
                        settledAtMillis = draft.settledAtMillis,
                        paymentMethod = draft.paymentMethod,
                        categories = categories,
                        preferredCategoryId = draft.preferredCategoryId,
                    )
                ) {
                    is SettlementLedgerProjection.Ready -> {
                        val tx = projection.transaction
                        database.transactionDao().insert(
                            TransactionEntity(
                                amount = tx.amount,
                                walletId = database.walletDao().defaultId() ?: 1L,
                                type = tx.type.name,
                                categoryId = tx.categoryId,
                                categoryName = tx.categoryName,
                                categoryEmoji = tx.categoryEmoji,
                                note = tx.note,
                                paymentMethod = tx.paymentMethod.name,
                                timestampEpochMillis = tx.timestampEpochMillis,
                                isDeleted = false,
                            ),
                        )
                    }
                    SettlementLedgerProjection.NotApplicable,
                    SettlementLedgerProjection.MissingCategory,
                    -> null
                }
            } else {
                null
            }

            val settlementId = groupDao.insertSettlement(
                GroupSettlementEntity(
                    groupId = draft.groupId,
                    fromMemberId = draft.fromMemberId,
                    toMemberId = draft.toMemberId,
                    amount = draft.amount,
                    note = draft.note.trim(),
                    settledAtMillis = draft.settledAtMillis,
                    isReverted = false,
                    revertedAtMillis = null,
                    linkedTransactionId = linkedTransactionId,
                ),
            )
            groupDao.insertActivityEvent(
                GroupActivityEventEntity(
                    groupId = draft.groupId,
                    eventType = GroupActivityType.SETTLEMENT.name,
                    referenceId = settlementId,
                    actorMemberId = draft.fromMemberId,
                    involvedMemberIdsCsv = formatIdCsv(listOf(draft.fromMemberId, draft.toMemberId)),
                    title = "${fromMember.displayName} → ${toMember.displayName}",
                    amount = draft.amount,
                    createdAtMillis = draft.settledAtMillis,
                ),
            )
            settlementId
        }
    }

    override suspend fun safeRevertExpense(expenseId: Long): SafeRevertResult =
        database.withTransaction {
            val expense = groupDao.getExpenseById(expenseId) ?: return@withTransaction SafeRevertResult.NotFound
            val group = groupDao.getGroupById(expense.groupId) ?: return@withTransaction SafeRevertResult.NotFound
            if (group.isArchived) return@withTransaction SafeRevertResult.GroupArchived
            if (expense.isReverted) return@withTransaction SafeRevertResult.AlreadyReverted

            val now = System.currentTimeMillis()
            val updated = groupDao.markExpenseReverted(expenseId, now)
            if (updated == 0) return@withTransaction SafeRevertResult.AlreadyReverted

            val splits = groupDao.getGroupSplits(expense.groupId).filter { it.expenseId == expenseId }
            val involved = buildSet {
                add(expense.payerMemberId)
                splits.forEach { add(it.memberId) }
            }
            val auditId = groupDao.insertActivityEvent(
                GroupActivityEventEntity(
                    groupId = expense.groupId,
                    eventType = GroupActivityType.REVERT_EXPENSE.name,
                    referenceId = expense.id,
                    actorMemberId = expense.payerMemberId,
                    involvedMemberIdsCsv = formatIdCsv(involved),
                    title = "Hoàn tác: ${expense.title}",
                    amount = expense.totalAmount,
                    createdAtMillis = now,
                ),
            )
            SafeRevertResult.Reverted(auditId)
        }

    override suspend fun safeRevertSettlement(settlementId: Long): SafeRevertResult =
        database.withTransaction {
            val settlement = groupDao.getSettlementById(settlementId)
                ?: return@withTransaction SafeRevertResult.NotFound
            val group = groupDao.getGroupById(settlement.groupId)
                ?: return@withTransaction SafeRevertResult.NotFound
            if (group.isArchived) return@withTransaction SafeRevertResult.GroupArchived
            if (settlement.isReverted) return@withTransaction SafeRevertResult.AlreadyReverted

            val now = System.currentTimeMillis()
            val updated = groupDao.markSettlementReverted(settlementId, now)
            if (updated == 0) return@withTransaction SafeRevertResult.AlreadyReverted

            settlement.linkedTransactionId?.let { txId ->
                database.transactionDao().softDelete(txId)
            }

            val fromName = groupDao.getMemberById(settlement.fromMemberId)?.displayName.orEmpty()
            val toName = groupDao.getMemberById(settlement.toMemberId)?.displayName.orEmpty()
            val auditId = groupDao.insertActivityEvent(
                GroupActivityEventEntity(
                    groupId = settlement.groupId,
                    eventType = GroupActivityType.REVERT_SETTLEMENT.name,
                    referenceId = settlement.id,
                    actorMemberId = settlement.fromMemberId,
                    involvedMemberIdsCsv = formatIdCsv(listOf(settlement.fromMemberId, settlement.toMemberId)),
                    title = "Hoàn tác tất toán: $fromName → $toName",
                    amount = settlement.amount,
                    createdAtMillis = now,
                ),
            )
            SafeRevertResult.Reverted(auditId)
        }

    private suspend fun resolveOrInsertMember(
        draft: MemberDraft,
        now: Long,
    ): Pair<Long, Boolean> = when (draft) {
        is MemberDraft.Existing -> {
            val existing = groupDao.getMemberById(draft.memberId)
                ?: error("Thành viên #${draft.memberId} không tồn tại")
            existing.id to existing.isCurrentUser
        }
        is MemberDraft.New -> {
            val trimmed = draft.displayName.trim()
            require(trimmed.isNotEmpty() && trimmed.length <= MAX_MEMBER_NAME_LEN) {
                "Tên thành viên không hợp lệ"
            }
            val memberId = groupDao.insertMember(
                MemberEntity(
                    displayName = trimmed,
                    avatarColorHex = draft.avatarColorHex,
                    isCurrentUser = draft.isCurrentUser,
                    createdAtMillis = now,
                ),
            )
            memberId to draft.isCurrentUser
        }
    }

    private suspend fun computeNetBalancesForGroup(groupId: Long): Map<Long, Long> {
        val net = mutableMapOf<Long, Long>()
        val expenses = groupDao.getGroupExpenses(groupId).filter { !it.isReverted }
        val splitsByExpense = groupDao.getGroupSplits(groupId).groupBy { it.expenseId }
        expenses.forEach { expense ->
            net[expense.payerMemberId] = (net[expense.payerMemberId] ?: 0L) + expense.totalAmount
            splitsByExpense[expense.id].orEmpty().forEach { split ->
                net[split.memberId] = (net[split.memberId] ?: 0L) - split.shareAmount
            }
        }
        val settlements = groupDao.getGroupSettlements(groupId).filter { !it.isReverted }
        settlements.forEach { settlement ->
            net[settlement.fromMemberId] = (net[settlement.fromMemberId] ?: 0L) + settlement.amount
            net[settlement.toMemberId] = (net[settlement.toMemberId] ?: 0L) - settlement.amount
        }
        return net
    }

    companion object {
        const val MIN_AMOUNT = 1L
        const val MAX_AMOUNT = 999_000_000L
        const val MAX_GROUP_NAME_LEN = 60
        const val MAX_MEMBER_NAME_LEN = 40
        const val MAX_EXPENSE_TITLE_LEN = 80
    }
}
