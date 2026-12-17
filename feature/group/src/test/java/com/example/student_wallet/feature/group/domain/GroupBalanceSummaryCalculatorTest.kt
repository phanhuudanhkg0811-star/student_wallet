package com.example.student_wallet.feature.group.domain

import com.example.student_wallet.core.domain.model.DebtSettlement
import com.example.student_wallet.core.domain.model.ExpenseGroup
import com.example.student_wallet.core.domain.model.ExpenseSplitShare
import com.example.student_wallet.core.domain.model.GroupActivityEvent
import com.example.student_wallet.core.domain.model.GroupDetailSnapshot
import com.example.student_wallet.core.domain.model.GroupExpense
import com.example.student_wallet.core.domain.model.GroupMember
import com.example.student_wallet.core.domain.model.GroupMemberRole
import com.example.student_wallet.core.domain.model.GroupMemberStatus
import com.example.student_wallet.core.domain.model.GroupMembership
import com.example.student_wallet.core.domain.model.GroupType
import com.example.student_wallet.core.domain.model.SplitMode
import org.junit.Assert.assertEquals
import org.junit.Test

class GroupBalanceSummaryCalculatorTest {
    private val payer = GroupMember(1L, "Thái", 0L, isCurrentUser = true)
    private val participant = GroupMember(2L, "Minh", 0L)

    @Test
    fun activeAndArchivedGroupsUseSameSummaryAndExcludeRevertedLedgerRows() {
        val active = calculate(archived = false)
        val archived = calculate(archived = true)

        assertEquals(active, archived)
        assertEquals(1, active.activeExpenseCount)
        assertEquals(100L, active.activeSpend)
        assertEquals(30L, active.totalSettledAmount)
        assertEquals(20L, active.remainingUnsettledDebt)
        assertEquals(0.6f, active.completionRatio)
        assertEquals(20L, active.currentUserNetBalance)
    }

    @Test
    fun zeroDebtAndFullySettledGroupsHaveFullCompletion() {
        val empty = GroupBalanceSummaryCalculator.calculate(snapshot(expenses = emptyList()))
        assertEquals(0L, empty.remainingUnsettledDebt)
        assertEquals(1f, empty.completionRatio)

        val settled = GroupBalanceSummaryCalculator.calculate(
            snapshot(
                expenses = listOf(expense(reverted = false)),
                settlements = listOf(settlement(amount = 50L, reverted = false)),
            ),
        )
        assertEquals(0L, settled.remainingUnsettledDebt)
        assertEquals(1f, settled.completionRatio)
    }

    private fun calculate(archived: Boolean) = GroupBalanceSummaryCalculator.calculate(
        snapshot(
            archived = archived,
            expenses = listOf(expense(reverted = false), expense(id = 2L, reverted = true)),
            settlements = listOf(settlement(amount = 30L, reverted = false), settlement(id = 2L, amount = 90L, reverted = true)),
        ),
    )

    private fun snapshot(
        archived: Boolean = false,
        expenses: List<GroupExpense> = emptyList(),
        settlements: List<DebtSettlement> = emptyList(),
    ): GroupDetailSnapshot {
        val group = ExpenseGroup(
            id = 1L,
            name = "Nhóm",
            groupType = GroupType.ROOMMATE,
            isArchived = archived,
            members = listOf(payer, participant).mapIndexed { index, member ->
                GroupMembership(1L, member, if (index == 0) GroupMemberRole.ADMIN else GroupMemberRole.MEMBER, GroupMemberStatus.ACTIVE, 0L)
            },
        )
        return GroupDetailSnapshot(group, expenses, settlements, emptyList<GroupActivityEvent>())
    }

    private fun expense(id: Long = 1L, reverted: Boolean) = GroupExpense(
        id = id,
        groupId = 1L,
        title = "Bữa ăn",
        payerMemberId = payer.id,
        totalAmount = 100L,
        splitMode = SplitMode.EQUAL,
        expenseAtMillis = id,
        createdAtMillis = id,
        isReverted = reverted,
        shares = listOf(ExpenseSplitShare(payer.id, 50L), ExpenseSplitShare(participant.id, 50L)),
    )

    private fun settlement(id: Long = 1L, amount: Long, reverted: Boolean) = DebtSettlement(
        id = id,
        groupId = 1L,
        fromMemberId = participant.id,
        toMemberId = payer.id,
        amount = amount,
        settledAtMillis = id,
        isReverted = reverted,
    )
}
