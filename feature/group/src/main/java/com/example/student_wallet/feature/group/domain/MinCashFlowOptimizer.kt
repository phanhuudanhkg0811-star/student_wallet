package com.example.student_wallet.feature.group.domain

import com.example.student_wallet.core.domain.model.DebtSettlement
import com.example.student_wallet.core.domain.model.GroupExpense
import com.example.student_wallet.core.domain.model.GroupMember
import com.example.student_wallet.core.domain.model.MemberBalanceSummary
import com.example.student_wallet.core.domain.model.SettlementTransfer
import kotlin.math.min

/**
 * Computes exact per-member net balances across active (non-reverted) expenses and settlements,
 * then produces an optimal settlement plan using Greedy Min-Cash Flow (`<= N - 1` transfers).
 */
object MinCashFlowOptimizer {

    fun computeBalances(
        members: List<GroupMember>,
        expenses: List<GroupExpense>,
        settlements: List<DebtSettlement>,
    ): List<MemberBalanceSummary> {
        val paidMap = linkedMapOf<Long, Long>()
        val owedMap = linkedMapOf<Long, Long>()
        val settledOutMap = linkedMapOf<Long, Long>()
        val settledInMap = linkedMapOf<Long, Long>()

        members.forEach { member ->
            paidMap[member.id] = 0L
            owedMap[member.id] = 0L
            settledOutMap[member.id] = 0L
            settledInMap[member.id] = 0L
        }

        expenses.asSequence()
            .filter { !it.isReverted }
            .forEach { expense ->
                paidMap[expense.payerMemberId] = (paidMap[expense.payerMemberId] ?: 0L) + expense.totalAmount
                expense.shares.forEach { share ->
                    owedMap[share.memberId] = (owedMap[share.memberId] ?: 0L) + share.shareAmount
                }
            }

        settlements.asSequence()
            .filter { !it.isReverted }
            .forEach { settlement ->
                settledOutMap[settlement.fromMemberId] =
                    (settledOutMap[settlement.fromMemberId] ?: 0L) + settlement.amount
                settledInMap[settlement.toMemberId] =
                    (settledInMap[settlement.toMemberId] ?: 0L) + settlement.amount
            }

        return members.map { member ->
            val paid = paidMap[member.id] ?: 0L
            val owed = owedMap[member.id] ?: 0L
            val sOut = settledOutMap[member.id] ?: 0L
            val sIn = settledInMap[member.id] ?: 0L
            MemberBalanceSummary(
                member = member,
                totalPaid = paid,
                totalOwed = owed,
                settlementsPaid = sOut,
                settlementsReceived = sIn,
                netBalance = paid - owed + sOut - sIn,
            )
        }
    }

    fun optimizeTransfers(balances: List<MemberBalanceSummary>): List<SettlementTransfer> {
        val totalSum = balances.sumOf { it.netBalance }
        require(totalSum == 0L) {
            "Tổng số dư ròng phải bằng 0 nhưng đang lệch $totalSum"
        }

        val working = balances
            .filter { it.netBalance != 0L }
            .associate { it.member.id to it.netBalance }
            .toMutableMap()
        val memberById = balances.associate { it.member.id to it.member }
        val transfers = mutableListOf<SettlementTransfer>()

        while (true) {
            val maxCreditor = working.entries
                .filter { it.value > 0L }
                .maxWithOrNull(
                    compareBy<Map.Entry<Long, Long>> { it.value }
                        .thenByDescending { it.key },
                ) ?: break

            val maxDebtor = working.entries
                .filter { it.value < 0L }
                .minWithOrNull(
                    compareBy<Map.Entry<Long, Long>> { it.value }
                        .thenBy { it.key },
                ) ?: break

            val settleAmount = min(maxCreditor.value, -maxDebtor.value)
            if (settleAmount <= 0L) break

            val fromMember = memberById.getValue(maxDebtor.key)
            val toMember = memberById.getValue(maxCreditor.key)
            transfers += SettlementTransfer(
                fromMember = fromMember,
                toMember = toMember,
                amount = settleAmount,
            )

            val nextDebtorBalance = maxDebtor.value + settleAmount
            val nextCreditorBalance = maxCreditor.value - settleAmount
            if (nextDebtorBalance == 0L) working.remove(maxDebtor.key) else working[maxDebtor.key] = nextDebtorBalance
            if (nextCreditorBalance == 0L) working.remove(maxCreditor.key) else working[maxCreditor.key] = nextCreditorBalance
        }

        return transfers
    }

    /**
     * Counts distinct directed `(debtor -> payer)` pairs across non-reverted expenses before
     * cross-expense netting, excluding self-shares and non-positive share amounts.
     */
    fun countUniqueRawDebtPairs(expenses: List<GroupExpense>): Int {
        val pairs = HashSet<Pair<Long, Long>>()
        expenses.asSequence()
            .filter { !it.isReverted }
            .forEach { expense ->
                expense.shares.forEach { share ->
                    if (share.memberId != expense.payerMemberId && share.shareAmount > 0L) {
                        pairs.add(share.memberId to expense.payerMemberId)
                    }
                }
            }
        return pairs.size
    }
}
