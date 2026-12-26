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

    private fun form(vararg names: String, amount: String = "50000", split: Boolean = false, me: Boolean = true) =
        RequestForm(amount, "Tiền ăn", names.map { Payer(it) }, split = split, includeMe = me)

    @Test
    fun requestNeedsPeopleAndAnAmountInRange() {
        assertEquals(RequestError.MISSING_DEBTOR, DebtForms.validate(form()))
        listOf("", "0", (VietQrBuilder.MAX_AMOUNT + 1).toString()).forEach { amount ->
            assertEquals(RequestError.INVALID_AMOUNT, DebtForms.validate(form("An", amount = amount)))
            assertEquals(RequestError.INVALID_AMOUNT, DebtForms.validate(form("An", amount = amount, split = true)))
        }
        assertNull(DebtForms.validate(form("An", amount = VietQrBuilder.MAX_AMOUNT.toString())))
        assertNull(DebtForms.validate(form("An").copy(content = "")))
        assertEquals(RequestError.EXTRA_CODE, DebtForms.validate(form("An").copy(content = "SW12AB34CD")))
        assertTrue(DebtForms.toRequests(form(), account, 7L) { "x" }.isEmpty())
    }

    @Test
    fun aNameStillBeingTypedIsNeverAskedSilently() {
        val typing = form("An").copy(typing = "Bình")
        assertEquals(RequestError.UNFINISHED_NAME, DebtForms.validate(typing))
        assertTrue(DebtForms.toRequests(typing, account, 7L) { "x" }.isEmpty())
    }

    @Test
    fun oneNameOrSeveralJoinTheListOnce() {
        val first = DebtForms.add(RequestForm(), " Huy , An,huy,, ")
        assertEquals(listOf("Huy", "An"), first.form.people.map { it.name })
        assertEquals(listOf("Huy", "An") to emptyList<String>(), first.added to first.known)
        val second = DebtForms.add(first.form, "an, Chi")
        assertEquals(listOf("Chi") to listOf("an"), second.added to second.known)
        assertEquals(DebtForms.MAX_PEOPLE, DebtForms.add(second.form, List(99) { "P$it" }.joinToString()).form.people.size)
        assertEquals(RequestForm(), DebtForms.add(RequestForm(), " , ").form)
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
            DebtForms.shares(form(*Array(people) { "P$it" }, amount = total, split = true, me = me)).let { it.each to it.mine }
        assertEquals(120_000L to 120_000L, share("480000", 3, me = true))
        assertEquals(166_000L to 2_000L, share("500000", 3, me = false))
        assertEquals(166_000L to 168_000L, share("500000", 2, me = true))
        // Too small to round to a thousand, but still worth asking for.
        assertEquals(333L to 1L, share("1000", 3, me = false))
        assertEquals(RequestError.INVALID_AMOUNT, DebtForms.validate(form("A", "B", "C", amount = "2", split = true, me = false)))
        for (total in listOf(1_000L, 99_999L, 1_234_567L)) for (people in 1..7) for (me in listOf(true, false)) {
            val (each, mine) = share("$total", people, me)
            assertEquals(total, each * people + mine)
            assertTrue(mine >= 0)
        }
    }

    @Test
    fun changingOnePersonMovesNeitherTheBillNorTheOthers() {
        // Hotpot for 500,000 and five people. An already gave 50,000.
        val bill = form("An", "Bình", "Chi", "Huy", amount = "500000", split = true)
        val changed = DebtForms.setAmount(bill, "An", 50_000)
        val shares = DebtForms.shares(changed)
        assertEquals(listOf(50_000L, 100_000L, 100_000L, 100_000L), shares.rows.map { it.amount })
        assertEquals(listOf(500_000L, 100_000L, 350_000L), listOf(shares.bill, shares.mine, shares.byCode))
        assertEquals(-50_000L to 0L, shares.outside to shares.cash)

        val cash = changed.copy(people = changed.people.map { if (it.name == "An") it.copy(inCash = true) else it })
        val withCash = DebtForms.shares(cash)
        assertEquals(0L to 50_000L, withCash.outside to withCash.cash)
        assertEquals(withCash.bill, withCash.mine + withCash.byCode + withCash.cash)
        val made = DebtForms.toRequests(cash, account, 7L) { "id" }
        assertEquals(listOf("An" to 50_000L, "An" to 50_000L, "Bình" to 100_000L), made.take(3).map { it.debtorName to it.amount })
        assertEquals(listOf(false, true, false), made.take(3).map { it.byCash })
        assertEquals(setOf<String?>("id"), made.mapTo(mutableSetOf()) { it.groupId })

        // The common share again means following it again.
        assertNull(DebtForms.setAmount(changed, "An", 100_000).people.first().amount)
        assertEquals(20_000L, DebtForms.shares(DebtForms.setAmount(bill, "An", 120_000)).outside)
    }

    @Test
    fun everyoneCanHaveTheirOwnAmountWithoutACommonOne() {
        var form = form("An", "Bình", amount = "")
        assertEquals(RequestError.INVALID_AMOUNT, DebtForms.validate(form))
        form = DebtForms.setAmount(DebtForms.setAmount(form, "An", 30_000), "Bình", 45_000)
        assertNull(DebtForms.validate(form))
        assertEquals(listOf(30_000L, 45_000L), DebtForms.toRequests(form, account, 7L) { "x" }.map { it.amount })
        assertEquals(RequestError.INVALID_AMOUNT, DebtForms.validate(DebtForms.setAmount(form, "An", 0)))
    }

    @Test
    fun someoneWhoPaidEverythingInCashNeedsNoCode() {
        val form = form("An", "Bình").let { it.copy(people = listOf(Payer("An", 0, inCash = true), Payer("Bình"))) }
        assertNull(DebtForms.validate(form))
        val made = DebtForms.toRequests(form, account, 7L) { "x" }
        assertEquals(listOf(true to 50_000L, false to 50_000L), made.map { it.byCash to it.amount })
    }

    @Test
    fun repeatingKeepsPeopleAndWhatTheyPaidInTotal() {
        val row = RepaymentRequest("1", "An", 50_000, "Tiền điện", account, 1L, paidAtEpochMillis = 2L, paymentCode = "SW12AB34CD", groupId = "g")
        val group = listOf(row, row.copy(id = "2", byCash = true), row.copy(id = "3", debtorName = "Bình", amount = 70_000)).groups().single()
        assertEquals(2 to 2, group.people to group.paidPeople)
        val form = DebtForms.repeat(group)
        assertEquals(listOf(Payer("An", 100_000, before = 100_000), Payer("Bình", 70_000, before = 70_000)), form.people)
        assertEquals("Tiền điện" to "Tiền điện", form.content to form.copiedFrom)
        assertNull(DebtForms.validate(form))
        // Last time stays visible, so the amount is kept even when it equals the common one.
        assertEquals(20_000L, DebtForms.setAmount(form.copy(amountText = "20000"), "An", 20_000).people.first().amount)
    }

    @Test
    fun olderRequestsAreGroupedByTheirReason() {
        val row = RepaymentRequest("1", "An", 1_000, "Vé", account, 1L)
        val groups = listOf(row, row.copy(id = "2", debtorName = "Bình", paidAtEpochMillis = 3L), row.copy(id = "3", groupId = "g", createdAtEpochMillis = 9L)).groups()
        assertEquals(listOf(1, 2), groups.map { it.people })
        assertEquals(listOf(true, true), groups.map { it.isOpen })
        assertFalse(groups.any { it.canRepeat })
    }

    @Test
    fun theAccountIsReadOnlyFromACodeThatPaysIntoIt() {
        val named = requireNotNull(DebtForms.payload(account, MyCode()))
        assertEquals(AccountForm("970436", "0123456789", "Nguyen Van A"), DebtForms.accountFrom(named))
        val nameless = com.example.student_wallet.core.domain.payment.VietQrBuilder.build(
            com.example.student_wallet.core.domain.payment.VietQrRequest("970436", "0123456789"),
        )
        assertEquals(AccountForm("970436", "0123456789", ""), DebtForms.accountFrom(nameless))
        for (code in listOf("", "https://example.com", "2|99|0900000000|MAU", named.dropLast(1) + "?")) assertNull(code, DebtForms.accountFrom(code))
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
