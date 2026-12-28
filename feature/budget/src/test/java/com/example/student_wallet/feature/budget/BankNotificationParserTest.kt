package com.example.student_wallet.feature.budget

import com.example.student_wallet.feature.budget.banklistener.*
import org.junit.Assert.*
import org.junit.Test

class BankNotificationParserTest {
    private val allowed = setOf("demo.bank")
    private fun parse(text: String, key: String = "id-1") = BankNotificationParser.parse("demo.bank", text, allowed, key)

    @Test fun qrCreditRetainsOnlyReferenceAndRequiresAllowedSource() {
        val credit = parse("TK +50.000 VND. So du 2,000,000 VND. Ref: sw1234abcd. TK 1234")!!
        assertEquals("SW1234ABCD", credit.note)
        assertEquals(50_000L, credit.amount)
        assertEquals(BankDirection.INCOME, credit.direction)
        assertEquals("", parse("+50000 VND SW1234ABCD ND: SW00001111")!!.note)
        assertEquals(BankDirection.EXPENSE, parse("-50000 VND ND: SW1234ABCD")!!.direction)
        assertNull(parse("OTP +50000 VND ND: SW1234ABCD"))
        assertNull(BankNotificationParser.parse("unknown", "+50000 VND SW1234ABCD", allowed, "id"))
    }

    @Test fun `debit message extracts amount and note`() {
        val result = parse("TK 1234 giảm 50.000 VND. Nội dung: Ăn trưa")!!
        assertEquals(50_000L, result.amount)
        assertEquals(BankDirection.EXPENSE, result.direction)
        assertEquals("Ăn trưa", result.note)
    }
    @Test fun `signed transfer ignores account balance`() {
        val result = parse("TK +1,250,000 VND. So du 2,000,000 VND")!!
        assertEquals(1_250_000L, result.amount)
        assertEquals(BankDirection.INCOME, result.direction)
    }
    @Test fun `unknown packages otp marketing ambiguous amounts and decimals rejected`() {
        assertNull(BankNotificationParser.parse("unknown", "TK giam 50000 VND", allowed, "id"))
        listOf("OTP xac thuc thanh toan 50000 VND", "Uu dai thanh toan 50000 VND", "So du 50000 VND", "TK giam 50.50 VND", "TK giam 0 VND", "TK giam 1000000000 VND", "TK giam 50000 VND, so du 100000 VND").forEach { assertNull(it, parse(it)) }
    }
    @Test fun `same notification updates deduplicate but separate notification ids remain distinct`() {
        val text = "TK giam 50000 VND"
        assertEquals(parse(text)!!.fingerprint, parse(text)!!.fingerprint)
        assertNotEquals(parse(text)!!.fingerprint, parse(text, "id-2")!!.fingerprint)
    }
    @Test fun `conflicting direction requires manual review`() {
        assertNull(parse("TK tang -50000 VND"))
        assertNull(parse("TK giam +50000 VND"))
    }

    @Test fun qrDebitKeepsItsNoteAndReference() {
        assertEquals("SX12AB34CD COM TRUA", parse("-35.000 VND ND: SX12AB34CD COM TRUA")!!.note)
        assertEquals("SX12AB34CD", parse("TK -35.000 VND. So du 2,000,000 VND. Ref sx12ab34cd")!!.note)
        assertEquals("SX12AB34CD com trua", parse("-35.000 VND Ref SX12AB34CD ND: com trua")!!.note)
        assertEquals("com trua", parse("-35.000 VND Ref SX12AB34CD SX00000000 ND: com trua")!!.note)
        assertEquals("", parse("+35.000 VND Ref SX12AB34CD")!!.note)
    }

    // Texts as the bank apps show them. Accounts, names and balances are changed.
    @Test fun vietcombankTransfersAreRead() {
        val income = parse("Số dư TK VCB 1000000000 +25,000 VND lúc 26-12-2026 10:11:55. Số dư 1,091,194 VND. " +
            "Ref PARTNER.DIRECT_DEBITS_VCB.MSE.200000000002.20260101.200000000002-0900000000_SW12AB34CD Xien ban")!!
        assertEquals(Triple(BankDirection.INCOME, 25_000L, "SW12AB34CD"), Triple(income.direction, income.amount, income.note))
        val expense = parse("Số dư TK VCB 1000000000 -2,000 VND lúc 26-12-2026 10:20:46. Số dư 1,087,194 VND. " +
            "Ref MBVCB.10000000001.000001.SX56EF78AB Com trua.VQRDEMO00102 tai MB")!!
        assertEquals(Triple(BankDirection.EXPENSE, 2_000L, "SX56EF78AB"), Triple(expense.direction, expense.amount, expense.note))
    }

    @Test fun theReceiverIsKeptButNotTheOwnAccount() {
        val expense = parse("Số dư TK VCB 1000000000 -2,000 VND lúc 26-12-2026 10:20:46. Số dư 1,087,194 VND. " +
            "Ref MBVCB.10000000001.000001.an trua.VQRDEMO00102 tai MB")!!
        assertTrue("VQRDEMO00102" in expense.mentions)
        assertFalse("1000000000" in expense.mentions)
        assertTrue(parse("TK +50.000 VND Ref 123456789")!!.mentions.isEmpty())
    }

    @Test fun mbTransfersAreRead() {
        val income = parse("TK 03xxx115|GD: +2,000VND 26/12/26 10:20 |SD: 4,208VND|TU: NGUYEN VAN A - 1000000000|" +
            "ND: Demo00102 APPMB1 1 MBVCB.10000000001.000001.SW56EF78AB Nghi.VQRDEMO00102 tai MB- Ma GD ACSP/ jv000001")!!
        assertEquals(Triple(BankDirection.INCOME, 2_000L, "SW56EF78AB"), Triple(income.direction, income.amount, income.note))
    }

    @Test fun whatThePayerTypedNeverHidesATransfer() {
        for (typed in listOf("thanh toan tien dien", "giam gia", "uu dai sinh vien", "OTP")) {
            val income = parse("Số dư TK VCB 1000000000 +25,000 VND lúc 26-12-2026 10:11:55. Số dư 1,091,194 VND. Ref MBVCB.1.SW12AB34CD $typed")
            assertEquals(typed, BankDirection.INCOME, income?.direction)
        }
    }

    @Test fun aBalanceIsNeverTakenForAnAmount() {
        for (note in listOf("số tiền 500 JPY", "thanh toán số tiền 20.00 USD")) {
            assertNull(parse("Thẻ VCB Visa 400000...0000 sử dụng tại SHOP $note lúc 01-01-2026 10:00:00. Số dư TK trích nợ tạm tính 1000000000: 1,500,000VND"))
        }
    }

    @Test fun `mixed thousand separators rejected while consistent separators accepted`() {
        assertNull(parse("TK giam 1,000.000 VND"))
        assertNull(parse("TK tang 1.000,000 VND"))
        assertEquals(1_000_000L, parse("TK giam 1,000,000 VND")!!.amount)
        assertEquals(1_000_000L, parse("TK giam 1.000.000 VND")!!.amount)
    }

    @Test fun `combineNotificationText supplies direction from title and avoids duplication`() {
        val combined = BankNotificationParser.combineNotificationText("Biến động giảm", "50.000 VND")!!
        val draft = parse(combined)!!
        assertEquals(50_000L, draft.amount)
        assertEquals(BankDirection.EXPENSE, draft.direction)
        assertEquals("TK giam 50.000 VND", BankNotificationParser.combineNotificationText("TK giam", "TK giam 50.000 VND"))
        assertEquals("50.000 VND", BankNotificationParser.combineNotificationText(null, "  50.000 VND  "))
        assertEquals("Biến động giảm", BankNotificationParser.combineNotificationText("  Biến động giảm ", "   "))
    }

    @Test fun `takeSafeChars does not split trailing emoji surrogate pair`() {
        val emoji = "\uD83D\uDE00"
        val text = "a".repeat(499) + emoji + "b"
        val truncated = text.takeSafeChars(500)
        assertEquals(499, truncated.length)
        assertFalse(Character.isHighSurrogate(truncated.last()))
        assertEquals("a".repeat(498) + emoji, ("a".repeat(498) + emoji + "b").takeSafeChars(500))
    }

    @Test fun `memo amounts never spoof or suppress real transaction amounts`() {
        val spoofed = parse("TK 1234 tang 1,000 VND. ND: +500,000 VND SW12AB34CD")!!
        assertEquals(1_000L, spoofed.amount)
        assertEquals(BankDirection.INCOME, spoofed.direction)
        assertEquals("SW12AB34CD", spoofed.note)

        val duplicateSigned = parse("TK 1234 +50,000 VND. Nội dung: tra no +50,000 VND")!!
        assertEquals(50_000L, duplicateSigned.amount)
        assertEquals(BankDirection.INCOME, duplicateSigned.direction)

        val debitRef = parse("GD -25,000đ. Ref: mua 100,000đ tien an")!!
        assertEquals(25_000L, debitRef.amount)
        assertEquals(BankDirection.EXPENSE, debitRef.direction)

        assertNull(parse("Thong bao giao dich. ND: +200,000 VND"))

        val diacritic = parse("Số dư tài khoản vừa tăng 75.000 đ. Nội dung: chuyển +999.000 đ")!!
        assertEquals(75_000L, diacritic.amount)
        assertEquals(BankDirection.INCOME, diacritic.direction)
    }
}
