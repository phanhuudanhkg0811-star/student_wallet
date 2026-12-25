package com.example.student_wallet.core.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.example.student_wallet.core.data.local.entity.GroupActivityEventEntity
import com.example.student_wallet.core.data.local.entity.GroupEntity
import com.example.student_wallet.core.data.local.entity.GroupExpenseEntity
import com.example.student_wallet.core.data.local.entity.GroupExpenseItemEntity
import com.example.student_wallet.core.data.local.entity.GroupExpenseSplitEntity
import com.example.student_wallet.core.data.local.entity.GroupExpenseWithDetails
import com.example.student_wallet.core.data.local.entity.GroupMemberCrossRef
import com.example.student_wallet.core.data.local.entity.GroupSettlementEntity
import com.example.student_wallet.core.data.local.entity.MemberEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface GroupDao {
    @Query("SELECT * FROM groups ORDER BY isArchived ASC, createdAtMillis DESC")
    fun observeGroups(): Flow<List<GroupEntity>>

    @Query("SELECT * FROM members ORDER BY isCurrentUser DESC, displayName COLLATE NOCASE ASC")
    fun observeAllMembers(): Flow<List<MemberEntity>>

    @Query("SELECT * FROM group_members ORDER BY joinedAtMillis ASC")
    fun observeAllMemberships(): Flow<List<GroupMemberCrossRef>>

    @Query("SELECT * FROM groups WHERE id = :groupId LIMIT 1")
    fun observeGroup(groupId: Long): Flow<GroupEntity?>

    @Query("SELECT * FROM group_members WHERE groupId = :groupId ORDER BY joinedAtMillis ASC")
    fun observeGroupMemberships(groupId: Long): Flow<List<GroupMemberCrossRef>>

    @Query("SELECT * FROM group_expenses WHERE groupId = :groupId ORDER BY expenseAtMillis DESC, id DESC")
    fun observeGroupExpenses(groupId: Long): Flow<List<GroupExpenseEntity>>

    @Transaction
    @Query("SELECT * FROM group_expenses WHERE groupId = :groupId ORDER BY expenseAtMillis DESC, id DESC")
    fun observeGroupExpensesWithDetails(groupId: Long): Flow<List<GroupExpenseWithDetails>>

    @Query(
        """
        SELECT s.* FROM group_expense_splits s
        INNER JOIN group_expenses e ON e.id = s.expenseId
        WHERE e.groupId = :groupId
        ORDER BY s.id ASC
        """,
    )
    fun observeGroupSplits(groupId: Long): Flow<List<GroupExpenseSplitEntity>>

    @Query(
        """
        SELECT i.* FROM group_expense_items i
        INNER JOIN group_expenses e ON e.id = i.expenseId
        WHERE e.groupId = :groupId
        ORDER BY i.id ASC
        """,
    )
    fun observeGroupItems(groupId: Long): Flow<List<GroupExpenseItemEntity>>

    @Query("SELECT * FROM group_settlements WHERE groupId = :groupId ORDER BY settledAtMillis DESC, id DESC")
    fun observeGroupSettlements(groupId: Long): Flow<List<GroupSettlementEntity>>

    @Query("SELECT * FROM group_activity_events WHERE groupId = :groupId ORDER BY createdAtMillis DESC, id DESC")
    fun observeGroupActivityEvents(groupId: Long): Flow<List<GroupActivityEventEntity>>

    @Query("SELECT * FROM group_expenses WHERE isReverted = 0 ORDER BY expenseAtMillis DESC, id DESC")
    fun observeAllActiveExpenses(): Flow<List<GroupExpenseEntity>>

    @Query(
        """
        SELECT s.* FROM group_expense_splits s
        INNER JOIN group_expenses e ON e.id = s.expenseId
        WHERE e.isReverted = 0
        ORDER BY s.id ASC
        """,
    )
    fun observeAllActiveSplits(): Flow<List<GroupExpenseSplitEntity>>

    @Query("SELECT * FROM group_settlements WHERE isReverted = 0 ORDER BY settledAtMillis DESC, id DESC")
    fun observeAllActiveSettlements(): Flow<List<GroupSettlementEntity>>

    @Query("SELECT * FROM groups WHERE id = :groupId LIMIT 1")
    suspend fun getGroupById(groupId: Long): GroupEntity?

    @Query("SELECT * FROM members WHERE id = :memberId LIMIT 1")
    suspend fun getMemberById(memberId: Long): MemberEntity?

    @Query("SELECT * FROM group_members WHERE groupId = :groupId ORDER BY joinedAtMillis ASC")
    suspend fun getGroupMemberships(groupId: Long): List<GroupMemberCrossRef>

    @Query("SELECT * FROM group_members WHERE groupId = :groupId AND memberId = :memberId LIMIT 1")
    suspend fun getMembership(groupId: Long, memberId: Long): GroupMemberCrossRef?

    @Query("SELECT * FROM group_members WHERE groupId = :groupId AND memberId IN (:memberIds)")
    suspend fun getMemberships(groupId: Long, memberIds: List<Long>): List<GroupMemberCrossRef>

    @Query("SELECT * FROM group_expenses WHERE groupId = :groupId")
    suspend fun getGroupExpenses(groupId: Long): List<GroupExpenseEntity>

    @Query(
        """
        SELECT s.* FROM group_expense_splits s
        INNER JOIN group_expenses e ON e.id = s.expenseId
        WHERE e.groupId = :groupId
        """,
    )
    suspend fun getGroupSplits(groupId: Long): List<GroupExpenseSplitEntity>

    @Query("SELECT * FROM group_settlements WHERE groupId = :groupId")
    suspend fun getGroupSettlements(groupId: Long): List<GroupSettlementEntity>

    @Query("SELECT * FROM group_expenses WHERE id = :expenseId LIMIT 1")
    suspend fun getExpenseById(expenseId: Long): GroupExpenseEntity?

    @Query("SELECT * FROM group_settlements WHERE id = :settlementId LIMIT 1")
    suspend fun getSettlementById(settlementId: Long): GroupSettlementEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertGroup(group: GroupEntity): Long

    @Query(
        """
        UPDATE groups
        SET name = :name, groupType = :groupType, description = :description, defaultSplitMode = :defaultSplitMode
        WHERE id = :groupId
        """,
    )
    suspend fun updateGroup(
        groupId: Long,
        name: String,
        groupType: String,
        description: String,
        defaultSplitMode: String,
    ): Int

    @Query("UPDATE groups SET adminMemberId = :adminMemberId WHERE id = :groupId")
    suspend fun updateGroupAdmin(groupId: Long, adminMemberId: Long?): Int

    @Query("UPDATE groups SET isArchived = :archived WHERE id = :groupId")
    suspend fun setGroupArchived(groupId: Long, archived: Boolean): Int

    @Query("DELETE FROM groups WHERE id = :groupId")
    suspend fun deleteGroupById(groupId: Long): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertMember(member: MemberEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMembership(crossRef: GroupMemberCrossRef)

    @Query("UPDATE group_members SET status = :status, role = :role WHERE groupId = :groupId AND memberId = :memberId")
    suspend fun updateMembership(groupId: Long, memberId: Long, status: String, role: String): Int

    @Query("DELETE FROM group_members WHERE groupId = :groupId AND memberId = :memberId")
    suspend fun deleteMembership(groupId: Long, memberId: Long): Int

    @Query(
        """
        SELECT (
            (SELECT COUNT(*) FROM group_expenses WHERE groupId = :groupId AND payerMemberId = :memberId) +
            (SELECT COUNT(*) FROM group_expense_splits s INNER JOIN group_expenses e ON e.id = s.expenseId WHERE e.groupId = :groupId AND s.memberId = :memberId) +
            (SELECT COUNT(*) FROM group_settlements WHERE groupId = :groupId AND (fromMemberId = :memberId OR toMemberId = :memberId))
        )
        """,
    )
    suspend fun countMemberHistoryInGroup(groupId: Long, memberId: Long): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertExpense(expense: GroupExpenseEntity): Long

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSplits(splits: List<GroupExpenseSplitEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertItems(items: List<GroupExpenseItemEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSettlement(settlement: GroupSettlementEntity): Long

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertActivityEvent(event: GroupActivityEventEntity): Long

    @Query(
        """
        UPDATE group_expenses
        SET isReverted = 1, revertedAtMillis = :revertedAtMillis
        WHERE id = :expenseId AND isReverted = 0
        """,
    )
    suspend fun markExpenseReverted(expenseId: Long, revertedAtMillis: Long): Int

    @Query(
        """
        UPDATE group_settlements
        SET isReverted = 1, revertedAtMillis = :revertedAtMillis
        WHERE id = :settlementId AND isReverted = 0
        """,
    )
    suspend fun markSettlementReverted(settlementId: Long, revertedAtMillis: Long): Int
}
