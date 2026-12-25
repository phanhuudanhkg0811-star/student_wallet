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
    fun aBillIsRoundedDownAndNothingIsLost() {
        fun share(total: String, people: Int, me: Boolean) =
            DebtForms.shares(RequestForm(amountText = total, names = List(people) { "P$it" }, split = true, includeMe = me))
        assertEquals(Shares(120_000, 120_000), share("480000", 3, me = true))
        assertEquals(Shares(166_000, 2_000), share("500000", 3, me = false))
        assertEquals(Shares(166_000, 168_000), share("500000", 2, me = true))
        // Too small to round to a thousand, but still worth asking for.
        assertEquals(Shares(333, 1), share("1000", 3, me = false))
        assertNull(share("2", 3, me = false))
        for (total in listOf(1_000L, 99_999L, 1_234_567L)) for (people in 1..7) for (me in listOf(true, false)) {
            val shares = requireNotNull(share("$total", people, me))
            assertEquals(total, shares.each * people + shares.mine)
            assertTrue(shares.mine >= 0)
        }
        assertEquals(Shares(500_000, 0), DebtForms.shares(RequestForm("An", "500000")))
    }

    @Test
    fun namesAreReadFromChipsAndTypedText() {
        assertEquals(listOf("An", "Bình", "Chi"), DebtForms.people(RequestForm(names = listOf("An"), debtorName = " Bình ,an;Chi, ")))
        assertEquals(DebtForms.MAX_PEOPLE, DebtForms.people(RequestForm(names = List(99) { "P$it" })).size)
        assertEquals(RequestError.MISSING_DEBTOR, DebtForms.validate(RequestForm(debtorName = " , ", amountText = "1000")))
        val made = DebtForms.toRequests(RequestForm(names = listOf("An", "Bình"), amountText = "50000", content = "Vé"), account, 7L) { "x" }
        assertEquals(listOf("An", "Bình"), made.map { it.debtorName })
        assertEquals(listOf(50_000L, 50_000L), made.map { it.amount })
    }

    @Test
    fun fastTypingNeverCutsANameInTwo() {
        // The keyboard repeats the text it had before the field was cleared.
        var form = RequestForm()
        for (text in listOf("A", "An", "An,", "An,B", "An,Bì", "An,Bình", "An,Bình,")) form = DebtForms.typeName(form, text)
        assertEquals(RequestForm(names = listOf("An", "Bình")), form)
        form = DebtForms.typeName(form, "Chi, Du")
        assertEquals(listOf("An", "Bình", "Chi") to "Du", form.names to form.debtorName)
        assertEquals(listOf("An", "Bình", "Chi", "Duy"), DebtForms.pickName(form, "Duy").names)
        assertEquals(listOf("An", "Bình", "Chi", "Du", "Hà"), DebtForms.pickName(form, "Hà").names)
        assertEquals("", DebtForms.pickName(form, "Hà").debtorName)
    }

    @Test
    fun myCodeWorksWithAndWithoutAnAmount() {
        val open = requireNotNull(DebtForms.payload(account, MyCode()))
        val fixed = requireNotNull(DebtForms.payload(account, MyCode("50000")))
        assertTrue(open.contains("0123456789") && !open.contains("540550000"))
        assertTrue(fixed.contains("540550000"))
    }

    @Test
    fun theReasonReadsWellInAMessage() {
        assertEquals("lẩu tối thứ Sáu", askReason("Lẩu tối thứ Sáu", "vi"))
        assertEquals("ăn trưa", askReason(" Tiền ăn trưa ", "vi"))
        assertEquals("BHYT", askReason("BHYT", "vi"))
        assertEquals("Friday dinner", askReason("Friday dinner", "en"))
        assertEquals("", askReason("  ", "vi"))
    }

    @Test
    fun waitingIsCountedInCalendarDays() {
        val zone = java.time.ZoneId.of("Asia/Ho_Chi_Minh")
        val late = java.time.LocalDateTime.of(2026, 12, 24, 23, 50).atZone(zone).toInstant().toEpochMilli()
        val request = RepaymentRequest("id", "An", 1L, "", account, late)
        assertEquals(0L, request.daysWaiting(java.time.LocalDate.of(2026, 12, 24), zone))
        assertEquals(1L, request.daysWaiting(java.time.LocalDate.of(2026, 12, 25), zone))
        assertEquals(0L, request.daysWaiting(java.time.LocalDate.of(2026, 12, 20), zone))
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
