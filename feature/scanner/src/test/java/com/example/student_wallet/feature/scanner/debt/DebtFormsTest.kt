package com.example.student_wallet.feature.scanner.debt

import com.example.student_wallet.core.domain.payment.VietQrBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DebtFormsTest {

    private val accountForm = AccountForm("970436", "0123456789", "Nguyễn Văn A")
    private val account = ReceivingAccount("970436", "0123456789", "Nguyễn Văn A")
    private val requestForm = RequestForm("  Bình ", "50000", "  Tiền ăn ")

    @Test
    fun accountNeedsAKnownBank() {
        assertEquals(AccountError.MISSING_BANK, DebtForms.validate(accountForm.copy(bankBin = null)))
        assertEquals(
            AccountError.MISSING_BANK,
            DebtForms.validate(accountForm.copy(bankBin = "111111")),
        )
    }

    @Test
    fun accountNumberMustMatchTheBankLimits() {
        listOf("", "123", "1".repeat(20), "12 34 56").forEach { number ->
            assertEquals(
                AccountError.INVALID_ACCOUNT_NUMBER,
                DebtForms.validate(accountForm.copy(accountNumber = number)),
            )
        }
        assertNull(DebtForms.validate(accountForm.copy(accountNumber = "1234")))
    }

    @Test
    fun holderNameMustLeaveTextInTheCode() {
        assertEquals(
            AccountError.MISSING_HOLDER_NAME,
            DebtForms.validate(accountForm.copy(holderName = "   ")),
        )
        assertNull(DebtForms.toAccount(accountForm.copy(holderName = "")))
        assertEquals(account, DebtForms.toAccount(accountForm.copy(holderName = " Nguyễn Văn A ")))
    }

    @Test
    fun inputIsSanitized() {
        assertEquals("00ab12đ", DebtForms.sanitizeAccountNumber("00 ab-12đ"))
        assertEquals(30, DebtForms.sanitizeAccountNumber("9".repeat(30)).length)
        assertEquals("15000", DebtForms.sanitizeAmountText("0015.000 đ"))
        assertNull(DebtForms.toAccount(accountForm.copy(accountNumber = DebtForms.sanitizeAccountNumber("9".repeat(20)))))
        for (input in listOf("9".repeat(20), "120.50", "-65000", "1e5", "32k")) {
            assertNull(DebtForms.parseAmount(DebtForms.sanitizeAmountText(input)))
        }
    }

    @Test
    fun requestNeedsADebtorAndAnAmountInRange() {
        assertEquals(
            RequestError.MISSING_DEBTOR,
            DebtForms.validate(requestForm.copy(debtorName = " ")),
        )
        listOf("", "0", (VietQrBuilder.MAX_AMOUNT + 1).toString()).forEach { amount ->
            assertEquals(
                RequestError.INVALID_AMOUNT,
                DebtForms.validate(requestForm.copy(amountText = amount)),
            )
        }
        assertNull(
            DebtForms.validate(requestForm.copy(amountText = VietQrBuilder.MAX_AMOUNT.toString())),
        )
        assertNull(DebtForms.validate(requestForm.copy(content = "")))
    }

    @Test
    fun requestIsTrimmedAndKeepsTheAccount() {
        val request = DebtForms.toRequest(requestForm, account, "id", 7L)

        assertEquals(
            RepaymentRequest("id", "Bình", 50_000L, "Tiền ăn", account, 7L),
            request,
        )
        assertNull(DebtForms.toRequest(requestForm.copy(amountText = ""), account, "id", 7L))
    }

    @Test
    fun contentForTheCodeIsAccentFreeAndShortened() {
        val content = "Đóng tiền điện nước tháng mười một"

        val qrContent = DebtForms.qrContent(content)

        assertEquals("Dong tien dien nuoc thang", qrContent)
        assertTrue(DebtForms.isContentShortened(content))
        assertFalse(DebtForms.isContentShortened("Tiền ăn"))
    }

    @Test
    fun payloadCarriesTheShownDetails() {
        val request = RepaymentRequest("id", "Bình", 50_000L, "Tiền ăn", account, 7L)

        val payload = DebtForms.payload(request)

        assertNotNull(payload)
        assertTrue(payload!!.contains("0123456789"))
        assertTrue(payload.contains("50000"))
        assertTrue(payload.contains("Tien an"))
        assertTrue(payload.contains("Nguyen Van A"))
    }

    @Test
    fun payloadIsMissingForUnusableDetails() {
        val broken = RepaymentRequest("id", "Bình", 0L, "", account, 7L)

        assertNull(DebtForms.payload(broken))
    }

    @Test
    fun prefillKeepsOnlyWhatTheFormAccepts() {
        assertEquals(RequestForm(amountText = "150000", content = "Tiền ăn tối"), DebtForms.prefill("150000", " Tiền ăn tối "))
        for (amount in listOf("0", "-150000", "1.5", "abc", "1000000000000", "99999999999999999999", "")) {
            assertNull(amount, DebtForms.prefill(amount, null))
            assertEquals(amount, RequestForm(content = "Tiền ăn"), DebtForms.prefill(amount, "Tiền ăn"))
        }
        assertNull(DebtForms.prefill(null, "  "))
        assertEquals(DebtForms.MAX_CONTENT_INPUT_LENGTH, DebtForms.prefill(null, "a".repeat(500))?.content?.length)
        assertEquals("Tiền ăn", DebtForms.prefill(null, "Tiền\n ăn\t")?.content)
    }
}
