package com.example.student_wallet.core.domain.model

import com.example.student_wallet.core.domain.backup.RecurringScheduleBackupCodec
import com.example.student_wallet.core.domain.backup.RecurringScheduleSnapshot
import com.example.student_wallet.core.domain.budget.walletTotals
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class WalletRulesTest {
    private fun expect(problem: WalletProblem, operation: () -> Unit) {
        assertEquals(problem, (runCatching(operation).exceptionOrNull() as? WalletException)?.problem)
    }

    @Test fun transferRejectsSameAccountNegativeFeeAndInsufficientFunds() {
        expect(WalletProblem.INVALID) { WalletRules.checkTransfer(1, 1, 500, 100, 0) }
        expect(WalletProblem.INVALID) { WalletRules.checkTransfer(1, 2, 500, 100, -1) }
        expect(WalletProblem.INVALID) { WalletRules.checkTransfer(1, 2, 500, 0, 0) }
        expect(WalletProblem.INSUFFICIENT) { WalletRules.checkTransfer(1, 2, 500, 499, 2) }
        WalletRules.checkTransfer(1, 2, 500, 499, 1)
    }

    @Test fun feeIsCountedExactlyOnce() {
        val source = WalletBalance(Wallet(opening = 3_000_000), 0, 2_000, -300_000)
        val destination = WalletBalance(Wallet(opening = 200_000), 0, 0, 300_000)
        assertEquals(2_698_000L, source.balance)
        assertEquals(500_000L, destination.balance)
        assertEquals(3_198_000L, source.balance + destination.balance)
    }

    @Test fun reconciliationUsesSignedDeltaAndRejectsStalePreview() {
        assertEquals(-50L, WalletRules.adjustment(500, 500, 450, "Mismatch"))
        assertEquals(80L, WalletRules.adjustment(-80, -80, 0, "Counted"))
        expect(WalletProblem.CHANGED) { WalletRules.adjustment(400, 500, 450, "Mismatch") }
        expect(WalletProblem.INVALID) { WalletRules.adjustment(500, 500, 0, "  ") }
    }

    @Test fun undoChecksDestinationAndCannotRunTwice() {
        val event = WalletMovement(1, 1, 2, 500, 10, 1, "", 0, 510)
        WalletRules.checkUndo(event, 500)
        expect(WalletProblem.INSUFFICIENT) { WalletRules.checkUndo(event, 499) }
        expect(WalletProblem.CHANGED) { WalletRules.checkUndo(event.copy(reversedAt = 9), 500) }
    }

    @Test fun savingsAndOpeningOffsetDoNotPolluteReports() {
        val result = walletTotals(emptyList(), 25, LocalDate.of(2026, 1, 1), ZoneOffset.UTC, balanceOffset = 125)
        assertEquals(100L, result.available)
        assertEquals(0L, result.monthlyIncome)
        assertEquals(0L, result.monthlyExpense)
    }

    @Test fun recurringBackupKeepsWalletAndDefaultsOldArchivesToPrimary() {
        val schedule = RecurringScheduleSnapshot("id", "Rent", 500, 1, 3, PaymentMethod.CASH, YearMonth.of(2027, 1), 7)
        val encoded = RecurringScheduleBackupCodec.encode(listOf(schedule))
        assertEquals(schedule, RecurringScheduleBackupCodec.decode(encoded).getOrThrow().single())
        val legacy = org.json.JSONObject(encoded)
        legacy.getJSONArray("schedules").getJSONObject(0).remove("walletId")
        assertEquals(1L, RecurringScheduleBackupCodec.decode(legacy.toString()).getOrThrow().single().walletId)
    }
}
