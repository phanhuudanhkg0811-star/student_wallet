package com.example.student_wallet.feature.scanner.debt

import com.example.student_wallet.core.account.BankProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReceivingAccountResolverTest {

    private val bankA = ReceivingAccount("970436", "00010042", "Nguyễn Văn A")
    private val bankB = ReceivingAccount("970407", "00020789", "Tran Thi B")

    @Test
    fun evaluatesBlankAsAbsentAndNormalizesValidAccountsPreservingLeadingZeroes() {
        assertEquals(SavedAccountStatus.Absent, ReceivingAccountResolver.evaluate(null as ReceivingAccount?))
        assertEquals(SavedAccountStatus.Absent, ReceivingAccountResolver.evaluate(ReceivingAccount("", "  ", "")))
        assertEquals(SavedAccountStatus.Absent, ReceivingAccountResolver.evaluate(BankProfile()))

        val formattedProfile = BankProfile(
            bankBin = " 970436 ",
            bankName = "Different Label",
            accountNumber = " 0001-0042 ",
            accountName = "  NGUYEN VAN A  ",
        )
        val evaluated = ReceivingAccountResolver.evaluate(formattedProfile)
        assertEquals(
            SavedAccountStatus.Valid(ReceivingAccount("970436", "00010042", "NGUYEN VAN A")),
            evaluated,
        )
    }

    @Test
    fun rejectsMalformedBinAccountNumberAndHolderName() {
        assertEquals(
            SavedAccountStatus.Invalid(AccountError.MISSING_BANK),
            ReceivingAccountResolver.evaluate(ReceivingAccount("111111", "00010042", "Nguyen A")),
        )
        assertEquals(
            SavedAccountStatus.Invalid(AccountError.INVALID_ACCOUNT_NUMBER),
            ReceivingAccountResolver.evaluate(ReceivingAccount("970436", "123", "Nguyen A")),
        )
        assertEquals(
            SavedAccountStatus.Invalid(AccountError.INVALID_ACCOUNT_NUMBER),
            ReceivingAccountResolver.evaluate(ReceivingAccount("970436", "0001@0042", "Nguyen A")),
        )
        assertEquals(
            SavedAccountStatus.Invalid(AccountError.MISSING_HOLDER_NAME),
            ReceivingAccountResolver.evaluate(BankProfile("970436", "Vietcombank", "00010042", "   ")),
        )
        assertEquals(
            SavedAccountStatus.Invalid(AccountError.MISSING_HOLDER_NAME),
            ReceivingAccountResolver.evaluate(BankProfile("970436", "Vietcombank", "00010042", "🎉🎉🎉")),
        )
    }

    @Test
    fun destinationEqualityIgnoresHolderNameAndPreservesLeadingZeroes() {
        val sameWithDifferentName = ReceivingAccount("970436", "0001-0042", "NGUYEN VAN KHAC")
        val withoutLeadingZeroes = ReceivingAccount("970436", "10042", "Nguyễn Văn A")
        val differentBin = ReceivingAccount("970407", "00010042", "Nguyễn Văn A")

        assertTrue(ReceivingAccountResolver.destinationsEqual(bankA, sameWithDifferentName))
        assertFalse(ReceivingAccountResolver.destinationsEqual(bankA, withoutLeadingZeroes))
        assertFalse(ReceivingAccountResolver.destinationsEqual(bankA, differentBin))
    }

    @Test
    fun resolvesDecisionMatrixQr01ThroughQr05AndLookupStates() {
        val validA = ReceivingAccountResolver.evaluate(bankA)
        val validASameDestDifferentHolder = ReceivingAccountResolver.evaluate(
            bankA.copy(holderName = "NGUYEN VAN KHAC"),
        )
        val validB = ReceivingAccountResolver.evaluate(bankB)
        val invalidHolder = ReceivingAccountResolver.evaluate(bankB.copy(holderName = ""))

        // QR-01: neither usable
        assertEquals(
            AccountResolution.SetupRequired(),
            ReceivingAccountResolver.resolve(SavedAccountStatus.Absent, ProfileAccountLookup.Ready(SavedAccountStatus.Absent)),
        )
        assertEquals(
            AccountResolution.SetupRequired(settingsInvalid = AccountError.MISSING_HOLDER_NAME),
            ReceivingAccountResolver.resolve(SavedAccountStatus.Absent, ProfileAccountLookup.Ready(invalidHolder)),
        )

        // QR-02: only Settings usable
        assertEquals(
            AccountResolution.UseAccount(ReceivingAccountSource.SETTINGS, bankB),
            ReceivingAccountResolver.resolve(SavedAccountStatus.Absent, ProfileAccountLookup.Ready(validB)),
        )

        // QR-03: only scanner usable
        assertEquals(
            AccountResolution.UseAccount(ReceivingAccountSource.SCANNER, bankA),
            ReceivingAccountResolver.resolve(validA, ProfileAccountLookup.Ready(SavedAccountStatus.Absent)),
        )
        assertEquals(
            AccountResolution.UseAccount(ReceivingAccountSource.SCANNER, bankA),
            ReceivingAccountResolver.resolve(validA, ProfileAccountLookup.Ready(invalidHolder)),
        )

        // QR-04: same destination -> use scanner including its holder name
        assertEquals(
            AccountResolution.UseAccount(ReceivingAccountSource.SCANNER, bankA),
            ReceivingAccountResolver.resolve(validA, ProfileAccountLookup.Ready(validASameDestDifferentHolder)),
        )

        // QR-05: different valid destinations -> require confirmation
        assertEquals(
            AccountResolution.NeedsConfirmation(bankA, bankB),
            ReceivingAccountResolver.resolve(validA, ProfileAccountLookup.Ready(validB)),
        )

        // Pending & failed lookup stay distinct from absent
        assertEquals(
            AccountResolution.Pending,
            ReceivingAccountResolver.resolve(validA, ProfileAccountLookup.Pending),
        )
        assertEquals(
            AccountResolution.LookupFailed,
            ReceivingAccountResolver.resolve(validA, ProfileAccountLookup.Failed),
        )
    }

    @Test
    fun maskedFinalDigitsNeverExposeFullAccountNumberAndPreserveLeadingZeroesAloud() {
        assertEquals("0042", ReceivingAccountResolver.finalDigits("00010042"))
        assertEquals("0 0 4 2", ReceivingAccountResolver.spokenFinalDigits("00010042"))
        // 4-character valid account must not reveal all 4 characters
        assertEquals("42", ReceivingAccountResolver.finalDigits("0042"))
        assertEquals("4 2", ReceivingAccountResolver.spokenFinalDigits("0042"))
    }
}
