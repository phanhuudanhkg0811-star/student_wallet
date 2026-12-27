package com.example.student_wallet.feature.group.domain

import com.example.student_wallet.core.domain.model.CurrencyOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExpenseSplitCalculatorTest {

    @Test
    fun equalSplit_indivisibleAmount_assignsRemainderToPayerFirst() {
        val result = ExpenseSplitCalculator.calculateEqual(
            totalAmount = 100_000L,
            payerMemberId = 2L,
            participantIds = listOf(1L, 2L, 3L),
        )

        assertTrue(result is SplitCalculationResult.Valid)
        val valid = result as SplitCalculationResult.Valid
        assertEquals(100_000L, valid.shares.sumOf { it.shareAmount })
        val byId = valid.shares.associateBy { it.memberId }
        assertEquals(33_333L, byId.getValue(1L).shareAmount)
        assertEquals(0L, byId.getValue(1L).remainderDelta)
        assertEquals(33_334L, byId.getValue(2L).shareAmount)
        assertEquals(1L, byId.getValue(2L).remainderDelta)
        assertEquals(33_333L, byId.getValue(3L).shareAmount)
        assertEquals(0L, byId.getValue(3L).remainderDelta)
    }

    @Test
    fun equalSplit_nonParticipatingPayer_assignsRemainderInListOrder() {
        val result = ExpenseSplitCalculator.calculateEqual(
            totalAmount = 100_002L,
            payerMemberId = 99L,
            participantIds = listOf(10L, 20L, 30L, 40L),
        )

        val valid = result as SplitCalculationResult.Valid
        assertEquals(100_002L, valid.shares.sumOf { it.shareAmount })
        val byId = valid.shares.associateBy { it.memberId }
        assertEquals(25_001L, byId.getValue(10L).shareAmount)
        assertEquals(25_001L, byId.getValue(20L).shareAmount)
        assertEquals(25_000L, byId.getValue(30L).shareAmount)
        assertEquals(25_000L, byId.getValue(40L).shareAmount)
    }

    @Test
    fun percentageSplit_rejectsWhenTotalNot100Percent() {
        val invalid = ExpenseSplitCalculator.calculatePercentage(
            totalAmount = 400_000L,
            payerMemberId = 1L,
            percentageBpsByMember = listOf(1L to 5_000, 2L to 4_500),
        )
        assertTrue(invalid is SplitCalculationResult.Invalid)
        assertEquals(500, (invalid as SplitCalculationResult.Invalid).remainingBps)
    }

    @Test
    fun percentageSplit_reconcilesToZeroDifferenceWithRemainder() {
        val result = ExpenseSplitCalculator.calculatePercentage(
            totalAmount = 100_001L,
            payerMemberId = 2L,
            percentageBpsByMember = listOf(1L to 3_333, 2L to 3_333, 3L to 3_334),
        )
        assertTrue(result is SplitCalculationResult.Valid)
        val valid = result as SplitCalculationResult.Valid
        assertEquals(100_001L, valid.shares.sumOf { it.shareAmount })
    }

    @Test
    fun fixedSplit_blocksMismatchAndAcceptsExactMatch() {
        val mismatch = ExpenseSplitCalculator.calculateFixed(
            totalAmount = 250_000L,
            fixedAmountsByMember = listOf(1L to 100_000L, 2L to 140_000L),
        )
        assertTrue(mismatch is SplitCalculationResult.Invalid)
        assertEquals(10_000L, (mismatch as SplitCalculationResult.Invalid).discrepancyAmount)

        val valid = ExpenseSplitCalculator.calculateFixed(
            totalAmount = 250_000L,
            fixedAmountsByMember = listOf(1L to 100_000L, 2L to 150_000L),
        )
        assertTrue(valid is SplitCalculationResult.Valid)
    }

    @Test
    fun byItemSplit_aggregatesPerMemberAndReconcilesToZeroDifference() {
        val result = ExpenseSplitCalculator.calculateByItem(
            totalAmount = 150_000L,
            payerMemberId = 1L,
            items = listOf(
                LineItemDraftInput(itemName = "Lẩu", itemAmount = 100_000L, assignedMemberIds = listOf(1L, 2L, 3L)),
                LineItemDraftInput(itemName = "Trà đào", itemAmount = 50_000L, assignedMemberIds = listOf(2L, 3L)),
            ),
            participantOrder = listOf(1L, 2L, 3L),
        )
        assertTrue(result is SplitCalculationResult.Valid)
        val valid = result as SplitCalculationResult.Valid
        assertEquals(150_000L, valid.shares.sumOf { it.shareAmount })
        val byId = valid.shares.associateBy { it.memberId }
        // Item 1: payer 1 gets +1 -> 33_334; 2 & 3 get 33_333. Item 2: 2 & 3 get 25_000 each.
        assertEquals(33_334L, byId.getValue(1L).shareAmount)
        assertEquals(58_333L, byId.getValue(2L).shareAmount)
        assertEquals(58_333L, byId.getValue(3L).shareAmount)
    }

    @Test
    fun amountBounds_rejectZeroNegativeAndAbove999Million() {
        assertTrue(ExpenseSplitCalculator.calculateEqual(0L, 1L, listOf(1L, 2L)) is SplitCalculationResult.Invalid)
        assertTrue(ExpenseSplitCalculator.calculateEqual(-500L, 1L, listOf(1L, 2L)) is SplitCalculationResult.Invalid)
        assertTrue(
            ExpenseSplitCalculator.calculateEqual(999_000_001L, 1L, listOf(1L, 2L)) is SplitCalculationResult.Invalid,
        )
        assertTrue(ExpenseSplitCalculator.calculateEqual(999_000_000L, 1L, listOf(1L, 2L)) is SplitCalculationResult.Valid)
    }

    @Test
    fun invalidMessages_formatSelectedCurrencyWithoutHardcodedVndSymbol() {
        val vndUnit = Regex("[\\s\\u00A0]đ(?![\\p{L}])")

        val fixedMismatch = ExpenseSplitCalculator.calculateFixed(
            totalAmount = 250_000L,
            fixedAmountsByMember = listOf(1L to 100_000L, 2L to 140_000L),
            currency = CurrencyOption.USD,
        ) as SplitCalculationResult.Invalid
        assertTrue(fixedMismatch.reason.contains("$"))
        assertFalse(vndUnit.containsMatchIn(fixedMismatch.reason))

        val byItemMismatch = ExpenseSplitCalculator.calculateByItem(
            totalAmount = 150_000L,
            payerMemberId = 1L,
            items = listOf(LineItemDraftInput(itemName = "Lunch", itemAmount = 100_000L, assignedMemberIds = listOf(1L))),
            participantOrder = listOf(1L),
            currency = CurrencyOption.USD,
        ) as SplitCalculationResult.Invalid
        assertTrue(byItemMismatch.reason.contains("$"))
        assertFalse(vndUnit.containsMatchIn(byItemMismatch.reason))

        val outOfRange = ExpenseSplitCalculator.calculateEqual(
            totalAmount = 999_000_001L,
            payerMemberId = 1L,
            participantIds = listOf(1L, 2L),
            currency = CurrencyOption.USD,
        ) as SplitCalculationResult.Invalid
        assertTrue(outOfRange.reason.contains("$"))
        assertFalse(vndUnit.containsMatchIn(outOfRange.reason))

        val eurByItemMismatch = ExpenseSplitCalculator.calculateByItem(
            totalAmount = 50L,
            payerMemberId = 1L,
            items = listOf(LineItemDraftInput(itemName = "Coffee", itemAmount = 35L, assignedMemberIds = listOf(1L))),
            participantOrder = listOf(1L),
            currency = CurrencyOption.EUR,
        ) as SplitCalculationResult.Invalid
        assertTrue(eurByItemMismatch.reason.contains("€"))
        assertFalse(vndUnit.containsMatchIn(eurByItemMismatch.reason))

        val vndByItemMismatch = ExpenseSplitCalculator.calculateByItem(
            totalAmount = 150_000L,
            payerMemberId = 1L,
            items = listOf(LineItemDraftInput(itemName = "Cơm", itemAmount = 100_000L, assignedMemberIds = listOf(1L))),
            participantOrder = listOf(1L),
            currency = CurrencyOption.VND,
        ) as SplitCalculationResult.Invalid
        assertTrue(vndUnit.containsMatchIn(vndByItemMismatch.reason))
    }

    @Test
    fun percentageRejectsOutOfRangeBpsWithoutIntegerOverflow() {
        val overflowAttempt = ExpenseSplitCalculator.calculatePercentage(
            totalAmount = 500_000L,
            payerMemberId = 1L,
            percentageBpsByMember = listOf(
                1L to Int.MAX_VALUE,
                2L to Int.MAX_VALUE,
            ),
        )
        assertTrue(overflowAttempt is SplitCalculationResult.Invalid)
        val invalid = overflowAttempt as SplitCalculationResult.Invalid
        assertEquals(ExpenseSplitCalculator.TOTAL_PERCENTAGE_BPS, invalid.remainingBps)
        assertTrue(invalid.reason.contains("0%") && invalid.reason.contains("100%"))

        val negativeAttempt = ExpenseSplitCalculator.calculatePercentage(
            totalAmount = 500_000L,
            payerMemberId = 1L,
            percentageBpsByMember = listOf(1L to -100, 2L to 10_100),
        )
        assertTrue(negativeAttempt is SplitCalculationResult.Invalid)
    }
}
