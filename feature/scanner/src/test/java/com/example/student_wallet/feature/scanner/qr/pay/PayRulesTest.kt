package com.example.student_wallet.feature.scanner.qr.pay

import com.example.student_wallet.core.domain.payment.PaymentQr
import com.example.student_wallet.core.domain.payment.PaymentQrParser
import com.example.student_wallet.core.domain.payment.PaymentQrResult
import com.example.student_wallet.core.domain.payment.PaymentQrSource
import com.example.student_wallet.core.domain.payment.VietQrBuilder
import com.example.student_wallet.core.domain.payment.VietQrRequest
import com.example.student_wallet.core.domain.payment.VietnamBanks
import java.net.URI
import java.net.URLDecoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PayRulesTest {
    private val mb = PayBanks.find("mb")!!
    private val open = PayConfig(vietQrEnabled = true, returnUrl = "https://example.com/back")

    @Test
    fun `only account transfers in dong to a known bank can be paid`() {
        assertNull(transferBlock(staticQr))
        assertNull(transferBlock(staticQr.copy(isStatic = false, amount = 1, content = "HD01")))
        val blocked = mapOf(
            staticQr.copy(service = PaymentQr.CARD_TRANSFER) to TransferBlock.CARD,
            staticQr.copy(service = null) to TransferBlock.NOT_AN_ACCOUNT,
            staticQr.copy(source = PaymentQrSource.MOMO) to TransferBlock.NOT_AN_ACCOUNT,
            staticQr.copy(source = PaymentQrSource.EMVCO, accountNumber = null) to TransferBlock.NOT_AN_ACCOUNT,
            staticQr.copy(accountNumber = "12 34") to TransferBlock.NOT_AN_ACCOUNT,
            staticQr.copy(currency = "840") to TransferBlock.CURRENCY,
            staticQr.copy(currency = null) to TransferBlock.CURRENCY,
            staticQr.copy(invalidAmount = true) to TransferBlock.AMOUNT,
            staticQr.copy(amount = 1_000_000_000) to TransferBlock.AMOUNT,
            staticQr.copy(bankBin = "123456") to TransferBlock.BANK,
            staticQr.copy(bankBin = null) to TransferBlock.BANK,
        )
        blocked.forEach { (qr, reason) -> assertEquals(qr.toString(), reason, transferBlock(qr)) }
    }

    @Test
    fun `the code is only offered without content or reference`() {
        assertTrue(canAddCode(staticQr))
        assertTrue(canAddCode(staticQr.copy(isStatic = false, amount = 50_000)))
        for (qr in listOf(
            staticQr.copy(hasReference = true),
            staticQr.copy(content = "DH123", hasReference = true), staticQr.copy(service = PaymentQr.CARD_TRANSFER),
        )) assertFalse(qr.toString(), canAddCode(qr))
    }

    @Test
    fun `real codes from the builder follow the same rules`() {
        fun parse(amount: Long?, content: String) = (PaymentQrParser.parse(
            VietQrBuilder.build(VietQrRequest("970422", "0000123456", amount, content)),
        ) as PaymentQrResult.Success).payment
        assertTrue(canAddCode(parse(null, "")))
        assertFalse(canAddCode(parse(null, "SW12AB34CD")))
        assertTrue(canAddCode(parse(50_000, "")))
        assertNull(transferBlock(parse(50_000, "SW12AB34CD TIEN AN")))
    }

    @Test
    fun `codes are whole tokens and never F22 codes`() {
        assertEquals("SX12AB34CD", ExpenseCodes.extract("mb sx12ab34cd-chuyen tien"))
        for (text in listOf("SW12AB34CD", "SX12AB34C", "SX12AB34CDE", "ASX12AB34CD", "SX12AB34CD SX00000001", ""))
            assertNull(text, ExpenseCodes.extract(text))
        val made = List(200) { ExpenseCodes.create() }
        assertTrue(made.all { ExpenseCodes.extract(it) == it })
        assertEquals(200, made.toSet().size)
    }

    @Test
    fun `the link carries the exact account and content`() {
        val session = waitingSession().copy(content = "DH 12&url=x+y%", code = null)
        val query = URI(VietQrLink.prefilled(session, mb, open.returnUrl)!!).also {
            assertEquals("dl.vietqr.io", it.host)
            assertEquals("/pay", it.path)
        }.rawQuery.split('&').associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
        assertEquals(
            mapOf("app" to "mb", "ba" to "0011001234567@vcb", "am" to "35000", "tn" to "DH 12&url=x+y%", "url" to "https://example.com/back"),
            query,
        )
    }

    @Test
    fun `an incomplete link is never prefilled`() {
        val session = waitingSession()
        assertNull(VietQrLink.prefilled(session.copy(code = null), mb, open.returnUrl))
        assertNull(VietQrLink.prefilled(session, PayBanks.find("vcb")!!, open.returnUrl))
        for (url in listOf(null, "", "http://example.com", "https://example.com/?a=1", "https://u@example.com", "not a url"))
            assertNull(url, VietQrLink.prefilled(session, mb, url))
    }

    @Test
    fun `everything is off until it is configured`() {
        val visited = mutableListOf<String>()
        fun launcher(config: PayConfig) = VietQrLauncher(config, { START }, { visited += it; true })
        assertEquals(LaunchKind.MANUAL, launcher(PayConfig()).open(waitingSession(), mb))
        assertEquals(LaunchKind.MANUAL, launcher(open.copy(disabledBanks = setOf("mb"))).open(waitingSession(), mb))
        assertTrue(visited.isEmpty())
        assertTrue(PayBanks.all.none { PayConfig().canReconcile(it.id) })
        assertFalse(PayConfig(verifiedBanks = setOf("mb"), disabledBanks = setOf("mb")).canReconcile("mb"))

        assertEquals(LaunchKind.APP_ONLY, launcher(open.copy(returnUrl = null)).open(waitingSession(), mb))
        assertEquals("https://dl.vietqr.io/pay?app=mb", visited.single())
    }

    @Test
    fun `only a bank that cannot be filled in gets the account on the clipboard`() {
        val copied = mutableListOf<String>()
        fun open(bank: String, opens: Boolean = true) =
            VietQrLauncher(open, { START }, { opens }, { copied += it }).open(waitingSession(), PayBanks.find(bank)!!)
        assertEquals(LaunchKind.PREFILLED, open("mb"))
        assertEquals(LaunchKind.MANUAL, open("vcb", opens = false))
        assertTrue(copied.isEmpty())
        assertEquals(LaunchKind.APP_ONLY, open("vcb"))
        assertEquals(listOf("0011001234567"), copied)
    }

    @Test
    fun `the return page is accepted and the pretend bank is not a real choice`() {
        val config = PayConfig(vietQrEnabled = true, returnUrl = PayConfig.RETURN_URL)
        val launcher = VietQrLauncher(config, { START }, { true })
        assertEquals(LaunchKind.PREFILLED, launcher.kind(waitingSession(), mb))
        assertFalse(PayBanks.demo in launcher.banks)
        assertEquals(PayBanks.demo, PayBanks.find("demo"))
    }

    @Test
    fun `the sixth link in a minute and a missing browser fall back to manual entry`() {
        var time = START
        val launcher = VietQrLauncher(open, { time }, { true })
        repeat(5) { assertEquals(LaunchKind.PREFILLED, launcher.open(waitingSession(), mb)) }
        assertEquals(LaunchKind.MANUAL, launcher.open(waitingSession(), mb))
        time += 60_001
        assertEquals(LaunchKind.PREFILLED, launcher.open(waitingSession(), mb))
        assertEquals(LaunchKind.MANUAL, VietQrLauncher(open, { time }, { false }).open(waitingSession(), mb))
    }

    @Test
    fun `receiver codes only cover banks the app knows`() {
        val known = VietnamBanks.all.filter { PayBanks.receiverCode(it.bin) != null }
        assertEquals(34, known.size)
        assertNotEquals(null, PayBanks.receiverCode("970415"))
        assertEquals(listOf("mb", "icb", "acb", "bidv", "ocb"), PayBanks.all.filter { it.prefill }.map { it.id })
    }

    @Test
    fun `sessions survive encoding and unknown rows are kept`() {
        val full = waitingSession().copy(
            content = "DH \"1\" ế", transactionId = 7, recordedBy = RecordSource.SEPAY, closedAt = 9, status = PayStatus.RECORDED,
        )
        val bare = waitingSession(null).copy(id = "s2", recipientName = null, bankId = null, launch = null)
        val text = PayCodec.encode(listOf(full, bare))
        assertEquals(listOf(full, bare), PayCodec.decode(text).sessions)

        val newer = PayCodec.decode(text.replaceFirst("RECORDED", "REFUNDED"))
        assertEquals(listOf(bare), newer.sessions)
        val again = PayCodec.decode(PayCodec.encode(newer.sessions, newer.unreadable))
        assertEquals(1, again.unreadable.size)
        assertFalse(full.toString().contains("0011001234567"))
    }
}
