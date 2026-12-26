package com.example.student_wallet.core.domain.group

import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.GroupMember
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GroupSettlementLedgerMapperTest {

    private val me = GroupMember(
        id = 1L,
        displayName = "Minh",
        avatarColorHex = 0xFF3366FF,
        isCurrentUser = true,
    )
    private val alice = GroupMember(
        id = 2L,
        displayName = "Lan",
        avatarColorHex = 0xFF33AA66,
        isCurrentUser = false,
    )
    private val bob = GroupMember(
        id = 3L,
        displayName = "Huy",
        avatarColorHex = 0xFFCC6633,
        isCurrentUser = false,
    )

    private val categories = listOf(
        Category(id = 10L, name = "Food", emoji = "🍜", type = TransactionType.EXPENSE, colorHex = 0xFFFFAA00),
        Category(id = 11L, name = "Debt Paid", emoji = "💸", type = TransactionType.EXPENSE, colorHex = 0xFFEE4444),
        Category(id = 20L, name = "Salary", emoji = "💰", type = TransactionType.INCOME, colorHex = 0xFF22AA44),
        Category(id = 21L, name = "Reimbursement", emoji = "🤝", type = TransactionType.INCOME, colorHex = 0xFF1188CC),
    )

    @Test
    fun `current user pays another member projects expense with preferred category`() {
        val result = GroupSettlementLedgerMapper.project(
            groupName = "Room 302",
            fromMember = me,
            toMember = alice,
            amount = 150_000L,
            note = "April electricity",
            settledAtMillis = 1_700_000_000_000L,
            paymentMethod = PaymentMethod.BANK_TRANSFER,
            categories = categories,
            preferredCategoryId = 11L,
        )

        assertTrue(result is SettlementLedgerProjection.Ready)
        val tx = (result as SettlementLedgerProjection.Ready).transaction
        assertEquals(0L, tx.id)
        assertEquals(150_000L, tx.amount)
        assertEquals(TransactionType.EXPENSE, tx.type)
        assertEquals(11L, tx.categoryId)
        assertEquals("Debt Paid", tx.categoryName)
        assertEquals("💸", tx.categoryEmoji)
        assertEquals("[Room 302] Minh → Lan: April electricity", tx.note)
        assertEquals(PaymentMethod.BANK_TRANSFER, tx.paymentMethod)
        assertEquals(1_700_000_000_000L, tx.timestampEpochMillis)
    }

    @Test
    fun `another member pays current user projects income`() {
        val result = GroupSettlementLedgerMapper.project(
            groupName = "Da Lat Trip",
            fromMember = alice,
            toMember = me,
            amount = 250_000L,
            note = "",
            settledAtMillis = 1_700_000_123_000L,
            paymentMethod = PaymentMethod.MOMO,
            categories = categories,
            preferredCategoryId = 21L,
        )

        assertTrue(result is SettlementLedgerProjection.Ready)
        val tx = (result as SettlementLedgerProjection.Ready).transaction
        assertEquals(TransactionType.INCOME, tx.type)
        assertEquals(250_000L, tx.amount)
        assertEquals(21L, tx.categoryId)
        assertEquals("[Da Lat Trip] Lan → Minh", tx.note)
        assertEquals(PaymentMethod.MOMO, tx.paymentMethod)
    }

    @Test
    fun `third party settlement returns not applicable`() {
        val result = GroupSettlementLedgerMapper.project(
            groupName = "Room 302",
            fromMember = alice,
            toMember = bob,
            amount = 50_000L,
            note = "Lunch",
            settledAtMillis = 1_700_000_000_000L,
            paymentMethod = PaymentMethod.CASH,
            categories = categories,
        )

        assertEquals(SettlementLedgerProjection.NotApplicable, result)
    }

    @Test
    fun `self transfer or non positive amount returns not applicable`() {
        val selfResult = GroupSettlementLedgerMapper.project(
            groupName = "Room 302",
            fromMember = me,
            toMember = me,
            amount = 50_000L,
            note = "Self",
            settledAtMillis = 1_700_000_000_000L,
            paymentMethod = PaymentMethod.CASH,
            categories = categories,
        )
        val zeroResult = GroupSettlementLedgerMapper.project(
            groupName = "Room 302",
            fromMember = me,
            toMember = alice,
            amount = 0L,
            note = "Zero",
            settledAtMillis = 1_700_000_000_000L,
            paymentMethod = PaymentMethod.CASH,
            categories = categories,
        )
        val negativeResult = GroupSettlementLedgerMapper.project(
            groupName = "Room 302",
            fromMember = me,
            toMember = alice,
            amount = -10_000L,
            note = "Negative",
            settledAtMillis = 1_700_000_000_000L,
            paymentMethod = PaymentMethod.CASH,
            categories = categories,
        )
        val bothCurrentUser = GroupSettlementLedgerMapper.project(
            groupName = "Room 302",
            fromMember = me,
            toMember = alice.copy(isCurrentUser = true),
            amount = 10_000L,
            note = "Duplicate flag",
            settledAtMillis = 1_700_000_000_000L,
            paymentMethod = PaymentMethod.CASH,
            categories = categories,
        )

        assertEquals(SettlementLedgerProjection.NotApplicable, selfResult)
        assertEquals(SettlementLedgerProjection.NotApplicable, zeroResult)
        assertEquals(SettlementLedgerProjection.NotApplicable, negativeResult)
        assertEquals(SettlementLedgerProjection.NotApplicable, bothCurrentUser)
    }

    @Test
    fun `preferred category of wrong type falls back to first matching category`() {
        val result = GroupSettlementLedgerMapper.project(
            groupName = "Room 302",
            fromMember = me,
            toMember = alice,
            amount = 80_000L,
            note = "Internet",
            settledAtMillis = 1_700_000_000_000L,
            paymentMethod = PaymentMethod.CASH,
            categories = categories,
            preferredCategoryId = 20L, // INCOME category for an EXPENSE settlement
        )

        assertTrue(result is SettlementLedgerProjection.Ready)
        val tx = (result as SettlementLedgerProjection.Ready).transaction
        assertEquals(TransactionType.EXPENSE, tx.type)
        assertEquals(10L, tx.categoryId)
        assertEquals("Food", tx.categoryName)
    }

    @Test
    fun `empty or non matching categories returns missing category`() {
        val emptyResult = GroupSettlementLedgerMapper.project(
            groupName = "Room 302",
            fromMember = me,
            toMember = alice,
            amount = 80_000L,
            note = "Internet",
            settledAtMillis = 1_700_000_000_000L,
            paymentMethod = PaymentMethod.CASH,
            categories = emptyList(),
        )
        val incomeOnlyResult = GroupSettlementLedgerMapper.project(
            groupName = "Room 302",
            fromMember = me,
            toMember = alice,
            amount = 80_000L,
            note = "Internet",
            settledAtMillis = 1_700_000_000_000L,
            paymentMethod = PaymentMethod.CASH,
            categories = categories.filter { it.type == TransactionType.INCOME },
        )

        assertEquals(SettlementLedgerProjection.MissingCategory, emptyResult)
        assertEquals(SettlementLedgerProjection.MissingCategory, incomeOnlyResult)
    }

    @Test
    fun `long note with emoji at boundary truncates cleanly without orphaned surrogate`() {
        // Header: "[Room 302] Minh → Lan: " = 23 UTF-16 code units.
        // Place "🎉" (2 UTF-16 code units) so its high surrogate lands at index 199 (length 200).
        val header = "[Room 302] Minh → Lan: "
        val fillerLength = GroupSettlementLedgerMapper.MAX_NOTE_LENGTH - 1 - header.length
        val longNote = "a".repeat(fillerLength) + "🎉" + " trailing text"

        val result = GroupSettlementLedgerMapper.project(
            groupName = "Room 302",
            fromMember = me,
            toMember = alice,
            amount = 100_000L,
            note = longNote,
            settledAtMillis = 1_700_000_000_000L,
            paymentMethod = PaymentMethod.CASH,
            categories = categories,
        )

        assertTrue(result is SettlementLedgerProjection.Ready)
        val truncated = (result as SettlementLedgerProjection.Ready).transaction.note
        assertTrue(truncated.length <= GroupSettlementLedgerMapper.MAX_NOTE_LENGTH)
        assertEquals(GroupSettlementLedgerMapper.MAX_NOTE_LENGTH - 1, truncated.length)
        assertFalse(Character.isHighSurrogate(truncated.last()))
        assertEquals(header + "a".repeat(fillerLength), truncated)
    }
}
