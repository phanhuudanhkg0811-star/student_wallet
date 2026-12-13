package com.example.student_wallet.feature.group.domain

import com.example.student_wallet.core.domain.model.DebtSettlement
import com.example.student_wallet.core.domain.model.ExpenseSplitShare
import com.example.student_wallet.core.domain.model.GroupExpense
import com.example.student_wallet.core.domain.model.GroupMember
import com.example.student_wallet.core.domain.model.SplitMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MinCashFlowOptimizerTest {

    private val members = listOf(
        GroupMember(id = 1L, displayName = "Thái", avatarColorHex = 0xFF0A6847L),
        GroupMember(id = 2L, displayName = "Minh", avatarColorHex = 0xFF285F75L),
        GroupMember(id = 3L, displayName = "Huy", avatarColorHex = 0xFFE08A00L),
        GroupMember(id = 4L, displayName = "Lan", avatarColorHex = 0xFF6D4C41L),
    )

    @Test
    fun cyclicDebts_cancelOutToZeroTransfers() {
        val expenses = listOf(
            expense(id = 1L, payer = 1L, total = 50_000L, shares = listOf(2L to 50_000L)),
            expense(id = 2L, payer = 2L, total = 50_000L, shares = listOf(3L to 50_000L)),
            expense(id = 3L, payer = 3L, total = 50_000L, shares = listOf(1L to 50_000L)),
        )
        val balances = MinCashFlowOptimizer.computeBalances(members, expenses, emptyList())
        assertEquals(0L, balances.sumOf { it.netBalance })
        assertTrue(balances.all { it.netBalance == 0L })

        val transfers = MinCashFlowOptimizer.optimizeTransfers(balances)
        assertTrue(transfers.isEmpty())
    }

    @Test
    fun multiPayerGroup_reducesToAtMostNMinusOneTransfersAndClearsAllBalances() {
        val expenses = listOf(
            // Thái pays 400k split equally among 4 (100k each) -> Thái +300k, Minh -100k, Huy -100k, Lan -100k
            expense(
                id = 1L,
                payer = 1L,
                total = 400_000L,
                shares = listOf(1L to 100_000L, 2L to 100_000L, 3L to 100_000L, 4L to 100_000L),
            ),
            // Minh pays 200k for Minh & Huy (100k each) -> Minh +100k (now 0), Huy -100k (now -200k)
            expense(
                id = 2L,
                payer = 2L,
                total = 200_000L,
                shares = listOf(2L to 100_000L, 3L to 100_000L),
            ),
        )
        val balances = MinCashFlowOptimizer.computeBalances(members, expenses, emptyList())
        assertEquals(0L, balances.sumOf { it.netBalance })

        val nonZeroCount = balances.count { it.netBalance != 0L }
        val transfers = MinCashFlowOptimizer.optimizeTransfers(balances)
        assertTrue(transfers.size <= nonZeroCount - 1)
        assertEquals(2, transfers.size)

        // Applying transfers reduces all balances to 0
        val simulated = balances.associate { it.member.id to it.netBalance }.toMutableMap()
        transfers.forEach { t ->
            simulated[t.fromMember.id] = simulated.getValue(t.fromMember.id) + t.amount
            simulated[t.toMember.id] = simulated.getValue(t.toMember.id) - t.amount
        }
        assertTrue(simulated.values.all { it == 0L })
    }

    @Test
    fun revertedExpensesAndSettlements_areExcludedFromNetBalances() {
        val expenses = listOf(
            expense(id = 1L, payer = 1L, total = 100_000L, shares = listOf(1L to 50_000L, 2L to 50_000L)),
            expense(id = 2L, payer = 2L, total = 300_000L, shares = listOf(1L to 150_000L, 2L to 150_000L), isReverted = true),
        )
        val settlements = listOf(
            DebtSettlement(id = 1L, groupId = 1L, fromMemberId = 2L, toMemberId = 1L, amount = 20_000L, settledAtMillis = 10L),
            DebtSettlement(
                id = 2L,
                groupId = 1L,
                fromMemberId = 2L,
                toMemberId = 1L,
                amount = 30_000L,
                settledAtMillis = 20L,
                isReverted = true,
            ),
        )
        val balances = MinCashFlowOptimizer.computeBalances(members.take(2), expenses, settlements)
        val byId = balances.associateBy { it.member.id }
        assertEquals(30_000L, byId.getValue(1L).netBalance)
        assertEquals(-30_000L, byId.getValue(2L).netBalance)
    }

    @Test
    fun countUniqueRawDebtPairs_deduplicatesPairsAndExcludesSelfAndRevertedExpenses() {
        val expenses = listOf(
            // Thái pays -> unique pairs: (2->1), (3->1); self-share (1->1) and 0đ share (4->1) excluded
            expense(
                id = 1L,
                payer = 1L,
                total = 300_000L,
                shares = listOf(1L to 100_000L, 2L to 100_000L, 3L to 100_000L, 4L to 0L),
            ),
            // Thái pays again for Minh -> still (2->1), deduplicated
            expense(
                id = 2L,
                payer = 1L,
                total = 80_000L,
                shares = listOf(1L to 40_000L, 2L to 40_000L),
            ),
            // Minh pays for Huy -> adds unique pair (3->2)
            expense(
                id = 3L,
                payer = 2L,
                total = 60_000L,
                shares = listOf(2L to 30_000L, 3L to 30_000L),
            ),
            // Reverted expense with Lan -> excluded
            expense(
                id = 4L,
                payer = 1L,
                total = 100_000L,
                shares = listOf(4L to 100_000L),
                isReverted = true,
            ),
        )

        assertEquals(3, MinCashFlowOptimizer.countUniqueRawDebtPairs(expenses))
        assertEquals(0, MinCashFlowOptimizer.countUniqueRawDebtPairs(emptyList()))
        assertEquals(
            0,
            MinCashFlowOptimizer.countUniqueRawDebtPairs(
                listOf(expense(id = 5L, payer = 1L, total = 50_000L, shares = listOf(1L to 50_000L))),
            ),
        )
    }

    private fun expense(
        id: Long,
        payer: Long,
        total: Long,
        shares: List<Pair<Long, Long>>,
        isReverted: Boolean = false,
    ) = GroupExpense(
        id = id,
        groupId = 1L,
        title = "Chi tiêu #$id",
        payerMemberId = payer,
        totalAmount = total,
        splitMode = SplitMode.EQUAL,
        expenseAtMillis = 1_000L * id,
        createdAtMillis = 1_000L * id,
        isReverted = isReverted,
        shares = shares.map { ExpenseSplitShare(memberId = it.first, shareAmount = it.second) },
    )
}
