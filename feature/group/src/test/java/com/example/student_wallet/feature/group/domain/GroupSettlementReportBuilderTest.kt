package com.example.student_wallet.feature.group.domain

import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.ExpenseGroup
import com.example.student_wallet.core.domain.model.ExpenseSplitShare
import com.example.student_wallet.core.domain.model.GroupDetailSnapshot
import com.example.student_wallet.core.domain.model.GroupExpense
import com.example.student_wallet.core.domain.model.GroupMember
import com.example.student_wallet.core.domain.model.GroupMemberRole
import com.example.student_wallet.core.domain.model.GroupMemberStatus
import com.example.student_wallet.core.domain.model.GroupMembership
import com.example.student_wallet.core.domain.model.GroupType
import com.example.student_wallet.core.domain.model.SplitMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GroupSettlementReportBuilderTest {

    @Test
    fun buildDocument_preservesVietnameseDiacriticsAndIncludesTransfers() {
        val thai = GroupMember(1L, "Nguyễn Anh Thái", 0xFF0A6847L, isCurrentUser = true)
        val minh = GroupMember(2L, "Trần Văn Minh", 0xFF285F75L)
        val group = ExpenseGroup(
            id = 1L,
            name = "Phòng Trọ Nguyễn Văn Cừ",
            groupType = GroupType.ROOMMATE,
            members = listOf(
                GroupMembership(1L, thai, GroupMemberRole.ADMIN, GroupMemberStatus.ACTIVE, 1L),
                GroupMembership(1L, minh, GroupMemberRole.MEMBER, GroupMemberStatus.ACTIVE, 1L),
            ),
        )
        val expense = GroupExpense(
            id = 10L,
            groupId = 1L,
            title = "Tiền điện tháng 12",
            payerMemberId = 1L,
            totalAmount = 300_000L,
            splitMode = SplitMode.EQUAL,
            expenseAtMillis = 100L,
            createdAtMillis = 100L,
            shares = listOf(
                ExpenseSplitShare(1L, 150_000L),
                ExpenseSplitShare(2L, 150_000L),
            ),
        )
        val snapshot = GroupDetailSnapshot(group, listOf(expense), emptyList(), emptyList())
        val balances = MinCashFlowOptimizer.computeBalances(listOf(thai, minh), snapshot.expenses, emptyList())
        val transfers = MinCashFlowOptimizer.optimizeTransfers(balances)

        val doc = GroupSettlementReportBuilder.buildDocument(
            snapshot = snapshot,
            balances = balances,
            transfers = transfers,
            currency = CurrencyOption.VND,
            generatedAtMillis = 1_700_000_000_000L,
        )

        assertTrue(doc.title.contains("Phòng Trọ Nguyễn Văn Cừ"))
        assertTrue(doc.rows.any { row -> row.any { it.contains("Nguyễn Anh Thái") } })
        assertTrue(doc.rows.any { row -> row.any { it.contains("Trần Văn Minh → Nguyễn Anh Thái") } })
        assertEquals(5, doc.summaryRows.size)
        assertEquals("TatToan_Phong_Tro_Nguyen_Van_Cu", GroupSettlementReportBuilder.suggestedFileNamePrefix(group.name))
    }

    @Test
    fun buildDocument_emptyGroup_producesValidReportWithoutCrashing() {
        val thai = GroupMember(1L, "Thái", 0xFF0A6847L)
        val group = ExpenseGroup(
            id = 2L,
            name = "Đà Lạt",
            groupType = GroupType.TRAVEL,
            members = listOf(GroupMembership(2L, thai, GroupMemberRole.ADMIN, GroupMemberStatus.ACTIVE, 1L)),
        )
        val snapshot = GroupDetailSnapshot(group, emptyList(), emptyList(), emptyList())
        val balances = MinCashFlowOptimizer.computeBalances(listOf(thai), emptyList(), emptyList())
        val doc = GroupSettlementReportBuilder.buildDocument(snapshot, balances, emptyList(), CurrencyOption.VND)

        assertTrue(doc.rows.any { row -> row.any { it.contains("Chưa có khoản chi nào") } })
        assertEquals("0", doc.summaryRows.first().value)
    }
}
