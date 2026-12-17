package com.example.student_wallet.feature.group.domain

import com.example.student_wallet.core.domain.model.GroupDetailSnapshot
import com.example.student_wallet.core.domain.model.MemberBalanceSummary

data class GroupBalanceSummary(
    val memberBalances: List<MemberBalanceSummary>,
    val activeExpenseCount: Int,
    val activeSpend: Long,
    val totalSettledAmount: Long,
    val remainingUnsettledDebt: Long,
    val completionRatio: Float,
    val currentUserNetBalance: Long,
    val rawDebtPairCount: Int,
)

object GroupBalanceSummaryCalculator {
    fun calculate(snapshot: GroupDetailSnapshot): GroupBalanceSummary {
        val activeExpenses = snapshot.expenses.filterNot { it.isReverted }
        val balances = MinCashFlowOptimizer.computeBalances(
            members = snapshot.group.members.map { it.member },
            expenses = snapshot.expenses,
            settlements = snapshot.settlements,
        )
        val remaining = balances.sumOf { it.netBalance.coerceAtLeast(0L) }
        val outstandingOwedVolume = balances.sumOf { (it.totalOwed - it.totalPaid).coerceAtLeast(0L) }
        val ratio = if (outstandingOwedVolume == 0L) {
            1f
        } else {
            (1f - remaining.toFloat() / outstandingOwedVolume.toFloat()).coerceIn(0f, 1f)
        }
        return GroupBalanceSummary(
            memberBalances = balances,
            activeExpenseCount = activeExpenses.size,
            activeSpend = activeExpenses.sumOf { it.totalAmount },
            totalSettledAmount = snapshot.settlements.filterNot { it.isReverted }.sumOf { it.amount },
            remainingUnsettledDebt = remaining,
            completionRatio = ratio,
            currentUserNetBalance = balances.firstOrNull { it.member.isCurrentUser }?.netBalance ?: 0L,
            rawDebtPairCount = MinCashFlowOptimizer.countUniqueRawDebtPairs(activeExpenses),
        )
    }
}
