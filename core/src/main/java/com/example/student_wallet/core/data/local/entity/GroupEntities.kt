package com.example.student_wallet.core.data.local.entity

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import com.example.student_wallet.core.domain.model.DebtSettlement
import com.example.student_wallet.core.domain.model.ExpenseGroup
import com.example.student_wallet.core.domain.model.ExpenseLineItem
import com.example.student_wallet.core.domain.model.ExpenseSplitShare
import com.example.student_wallet.core.domain.model.GroupActivityEvent
import com.example.student_wallet.core.domain.model.GroupActivityType
import com.example.student_wallet.core.domain.model.GroupExpense
import com.example.student_wallet.core.domain.model.GroupMember
import com.example.student_wallet.core.domain.model.GroupMemberRole
import com.example.student_wallet.core.domain.model.GroupMemberStatus
import com.example.student_wallet.core.domain.model.GroupMembership
import com.example.student_wallet.core.domain.model.GroupType
import com.example.student_wallet.core.domain.model.SplitMode

@Entity(tableName = "groups")
data class GroupEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val name: String,
    val groupType: String,
    val description: String = "",
    val defaultSplitMode: String,
    val adminMemberId: Long? = null,
    val createdAtMillis: Long,
    val isArchived: Boolean = false,
)

@Entity(tableName = "members")
data class MemberEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val displayName: String,
    val avatarColorHex: Long,
    val isCurrentUser: Boolean = false,
    val createdAtMillis: Long,
)

@Entity(
    tableName = "group_members",
    primaryKeys = ["groupId", "memberId"],
    foreignKeys = [
        ForeignKey(
            entity = GroupEntity::class,
            parentColumns = ["id"],
            childColumns = ["groupId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = MemberEntity::class,
            parentColumns = ["id"],
            childColumns = ["memberId"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [
        Index(value = ["memberId"], name = "index_group_members_memberId"),
    ],
)
data class GroupMemberCrossRef(
    val groupId: Long,
    val memberId: Long,
    val role: String = GroupMemberRole.MEMBER.name,
    val status: String = GroupMemberStatus.ACTIVE.name,
    val joinedAtMillis: Long,
)

@Entity(
    tableName = "group_expenses",
    foreignKeys = [
        ForeignKey(
            entity = GroupEntity::class,
            parentColumns = ["id"],
            childColumns = ["groupId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = MemberEntity::class,
            parentColumns = ["id"],
            childColumns = ["payerMemberId"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [
        Index(value = ["groupId", "expenseAtMillis"], name = "index_group_expenses_groupId_expenseAtMillis"),
        Index(value = ["payerMemberId"], name = "index_group_expenses_payerMemberId"),
    ],
)
data class GroupExpenseEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val groupId: Long,
    val title: String,
    val payerMemberId: Long,
    val totalAmount: Long,
    val splitMode: String,
    val note: String = "",
    val expenseAtMillis: Long,
    val createdAtMillis: Long,
    val isReverted: Boolean = false,
    val revertedAtMillis: Long? = null,
)

@Entity(
    tableName = "group_expense_splits",
    foreignKeys = [
        ForeignKey(
            entity = GroupExpenseEntity::class,
            parentColumns = ["id"],
            childColumns = ["expenseId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = MemberEntity::class,
            parentColumns = ["id"],
            childColumns = ["memberId"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [
        Index(value = ["expenseId"], name = "index_group_expense_splits_expenseId"),
        Index(value = ["memberId"], name = "index_group_expense_splits_memberId"),
    ],
)
data class GroupExpenseSplitEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val expenseId: Long,
    val memberId: Long,
    val shareAmount: Long,
    val percentageBps: Int? = null,
    val remainderDelta: Long = 0L,
)

@Entity(
    tableName = "group_expense_items",
    foreignKeys = [
        ForeignKey(
            entity = GroupExpenseEntity::class,
            parentColumns = ["id"],
            childColumns = ["expenseId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["expenseId"], name = "index_group_expense_items_expenseId"),
    ],
)
data class GroupExpenseItemEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val expenseId: Long,
    val itemName: String,
    val itemAmount: Long,
    val assignedMemberIdsCsv: String,
)

@Entity(
    tableName = "group_settlements",
    foreignKeys = [
        ForeignKey(
            entity = GroupEntity::class,
            parentColumns = ["id"],
            childColumns = ["groupId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = MemberEntity::class,
            parentColumns = ["id"],
            childColumns = ["fromMemberId"],
            onDelete = ForeignKey.RESTRICT,
        ),
        ForeignKey(
            entity = MemberEntity::class,
            parentColumns = ["id"],
            childColumns = ["toMemberId"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [
        Index(value = ["groupId"], name = "index_group_settlements_groupId"),
        Index(value = ["fromMemberId"], name = "index_group_settlements_fromMemberId"),
        Index(value = ["toMemberId"], name = "index_group_settlements_toMemberId"),
        Index(value = ["groupId", "settledAtMillis"], name = "index_group_settlements_groupId_settledAtMillis"),
        Index(value = ["linkedTransactionId"], name = "index_group_settlements_linkedTransactionId"),
    ],
)
data class GroupSettlementEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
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

@Entity(
    tableName = "group_activity_events",
    foreignKeys = [
        ForeignKey(
            entity = GroupEntity::class,
            parentColumns = ["id"],
            childColumns = ["groupId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["groupId", "createdAtMillis"], name = "index_group_activity_events_groupId_createdAtMillis"),
    ],
)
data class GroupActivityEventEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val groupId: Long,
    val eventType: String,
    val referenceId: Long,
    val actorMemberId: Long? = null,
    val involvedMemberIdsCsv: String,
    val title: String,
    val amount: Long,
    val createdAtMillis: Long,
)

fun MemberEntity.toDomain(): GroupMember = GroupMember(
    id = id,
    displayName = displayName,
    avatarColorHex = avatarColorHex,
    isCurrentUser = isCurrentUser,
    createdAtMillis = createdAtMillis,
)

fun GroupEntity.toDomain(members: List<GroupMembership>): ExpenseGroup = ExpenseGroup(
    id = id,
    name = name,
    groupType = runCatching { GroupType.valueOf(groupType) }.getOrDefault(GroupType.CUSTOM),
    description = description,
    defaultSplitMode = runCatching { SplitMode.valueOf(defaultSplitMode) }.getOrDefault(SplitMode.EQUAL),
    adminMemberId = adminMemberId,
    createdAtMillis = createdAtMillis,
    isArchived = isArchived,
    members = members,
)

fun GroupExpenseSplitEntity.toDomain(): ExpenseSplitShare = ExpenseSplitShare(
    memberId = memberId,
    shareAmount = shareAmount,
    percentageBps = percentageBps,
    remainderDelta = remainderDelta,
)

fun GroupExpenseItemEntity.toDomain(): ExpenseLineItem = ExpenseLineItem(
    id = id,
    itemName = itemName,
    itemAmount = itemAmount,
    assignedMemberIds = parseIdCsv(assignedMemberIdsCsv),
)

fun GroupExpenseEntity.toDomain(
    shares: List<ExpenseSplitShare>,
    items: List<ExpenseLineItem>,
): GroupExpense = GroupExpense(
    id = id,
    groupId = groupId,
    title = title,
    payerMemberId = payerMemberId,
    totalAmount = totalAmount,
    splitMode = runCatching { SplitMode.valueOf(splitMode) }.getOrDefault(SplitMode.EQUAL),
    note = note,
    expenseAtMillis = expenseAtMillis,
    createdAtMillis = createdAtMillis,
    isReverted = isReverted,
    revertedAtMillis = revertedAtMillis,
    shares = shares,
    items = items,
)

fun GroupSettlementEntity.toDomain(): DebtSettlement = DebtSettlement(
    id = id,
    groupId = groupId,
    fromMemberId = fromMemberId,
    toMemberId = toMemberId,
    amount = amount,
    note = note,
    settledAtMillis = settledAtMillis,
    isReverted = isReverted,
    revertedAtMillis = revertedAtMillis,
    linkedTransactionId = linkedTransactionId,
)

fun GroupActivityEventEntity.toDomain(): GroupActivityEvent = GroupActivityEvent(
    id = id,
    groupId = groupId,
    eventType = runCatching { GroupActivityType.valueOf(eventType) }.getOrDefault(GroupActivityType.EXPENSE),
    referenceId = referenceId,
    actorMemberId = actorMemberId,
    involvedMemberIds = parseIdCsv(involvedMemberIdsCsv),
    title = title,
    amount = amount,
    createdAtMillis = createdAtMillis,
)

internal fun formatIdCsv(ids: Collection<Long>): String =
    ids.distinct().joinToString(separator = ",")

internal fun parseIdCsv(csv: String): List<Long> =
    csv.split(',')
        .mapNotNull { token -> token.trim().takeIf(String::isNotEmpty)?.toLongOrNull() }

data class GroupExpenseWithDetails(
    @Embedded val expense: GroupExpenseEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "expenseId",
    )
    val splits: List<GroupExpenseSplitEntity>,
    @Relation(
        parentColumn = "id",
        entityColumn = "expenseId",
    )
    val items: List<GroupExpenseItemEntity>,
)
