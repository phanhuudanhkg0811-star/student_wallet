package com.example.student_wallet.core.domain.payment

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class VietQrTest {

    private val request = VietQrRequest(
        bankBin = "970436",
        accountNumber = "0011001234567",
        amount = 150_000L,
        content = "Trả tiền ăn trưa",
        accountName = "Nguyễn Văn Đức",
    )

    private fun signed(body: String): String {
        val unsigned = "${body}6304"
        return unsigned + Crc16.ccittFalseHex(unsigned)
    }

    private fun parsedPayment(raw: String): PaymentQr {
        val result = PaymentQrParser.parse(raw)
        assertTrue("Unexpected result: $result", result is PaymentQrResult.Success)
        return (result as PaymentQrResult.Success).payment
    }

    @Test
    fun `builds the NAPAS field layout`() {
        val payload = VietQrBuilder.build(VietQrRequest("970436", "0011001234567"))

        val body = "000201" + "010211" +
            "38570010A000000727" + "012700069704360113001100123456702" + "08QRIBFTTA" +
            "5303704" + "5802VN"
        assertEquals(signed(body), payload)
    }

    @Test
    fun `built payload parses back to the same transfer`() {
        val payment = parsedPayment(VietQrBuilder.build(request))

        assertEquals(PaymentQrSource.VIETQR, payment.source)
        assertEquals("970436", payment.bankBin)
        assertEquals("0011001234567", payment.accountNumber)
        assertEquals(150_000L, payment.amount)
        assertEquals("Tra tien an trua", payment.content)
        assertEquals("Nguyen Van Duc", payment.recipientName)
    }

    private fun vietQrWithAmount(raw: String, currency: String = "704"): String {
        val template = VietQrBuilder.build(request.copy(amount = null))
        val fields = requireNotNull(EmvcoTlv.decode(template)).dropLast(1).flatMap {
            if (it.tag == "53") listOf(TlvField("53", currency), TlvField("54", raw)) else listOf(it)
        }
        return signed(EmvcoTlv.encode(fields))
    }

    @Test
    fun `reads comma grouped whole dong in a VietQR after checking the original checksum`() {
        val payload = vietQrWithAmount("30,000")
        val payment = parsedPayment(payload)

        assertEquals(30_000L, payment.amount)
        assertEquals(false, payment.invalidAmount)
        assertEquals(1_234_567L, parsedPayment(vietQrWithAmount("1,234,567")).amount)
        assertEquals(VietQrBuilder.MAX_AMOUNT, parsedPayment(vietQrWithAmount("999,999,999,999")).amount)
        assertEquals(PaymentQrResult.ChecksumMismatch, PaymentQrParser.parse(payload.replace("30,000", "90,000")))
    }

    @Test
    fun `does not strip malformed groups or fractional separators`() {
        val invalid = listOf(
            "30,50", "0,500", ",000", "30,,000", "1234,567", "1,23,456",
            "30.000", "30,000.25", "-30,000", "1,000,000,000,000",
        )
        for (raw in invalid) {
            val payment = parsedPayment(vietQrWithAmount(raw))

            assertEquals(raw, null, payment.amount)
            assertEquals(raw, true, payment.invalidAmount)
        }
    }

    @Test
    fun `comma grouping is limited to VND bank transfers`() {
        assertEquals(null, parsedPayment(vietQrWithAmount("30,000", "840")).amount)
        assertEquals(null, parsedPayment(signed("0002015303704540630,000")).amount)
        assertEquals(null, parsedPayment("2|99|0900000000|MAU||0|0|30,000").amount)
    }

    @Test
    fun `long content is cut to the bank limit`() {
        val payload = VietQrBuilder.build(request.copy(content = "a".repeat(60)))

        assertEquals(VietQrBuilder.MAX_CONTENT_LENGTH, parsedPayment(payload).content?.length)
    }

    @Test
    fun `rejects invalid input`() {
        assertThrows(IllegalArgumentException::class.java) {
            VietQrBuilder.build(request.copy(bankBin = "123"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            VietQrBuilder.build(request.copy(accountNumber = "12 34"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            VietQrBuilder.build(request.copy(amount = 0L))
        }
    }

    @Test
    fun `tampered payload fails the checksum`() {
        val tampered = VietQrBuilder.build(request).replace("150000", "950000")

        assertEquals(PaymentQrResult.ChecksumMismatch, PaymentQrParser.parse(tampered))
    }

    @Test
    fun `lower case checksum is accepted`() {
        val payload = VietQrBuilder.build(request)

        parsedPayment(payload.dropLast(4) + payload.takeLast(4).lowercase())
    }

    @Test
    fun `payload without a checksum is not trusted`() {
        assertEquals(PaymentQrResult.ChecksumMismatch, PaymentQrParser.parse("0002015802VN"))
    }

    @Test
    fun `other merchant QR keeps name and amount only`() {
        val payment = parsedPayment(signed("0002015303704540550000" + "5908MY STORE"))

        assertEquals(PaymentQrSource.EMVCO, payment.source)
        assertEquals(50_000L, payment.amount)
        assertEquals("MY STORE", payment.recipientName)
        assertEquals(null, payment.accountNumber)
    }

    @Test
    fun `VietQR of a MoMo wallet is reported as MoMo`() {
        val payload = VietQrBuilder.build(VietQrRequest("970454", "99MM24011M12345678"))

        assertEquals(PaymentQrSource.MOMO, parsedPayment(payload).source)
    }

    @Test
    fun `reads the personal MoMo format`() {
        val payment = parsedPayment("2|99|0901234567|TRAN THI B|b@example.com|0|0|35000|tien tra sua")

        assertEquals(PaymentQrSource.MOMO, payment.source)
        assertEquals("0901234567", payment.accountNumber)
        assertEquals("TRAN THI B", payment.recipientName)
        assertEquals(35_000L, payment.amount)
        assertEquals("tien tra sua", payment.content)
    }

    @Test
    fun `zero amount in MoMo code means no amount`() {
        assertEquals(null, parsedPayment("2|99|0901234567|B||0|0|0").amount)
    }

    @Test
    fun onlyWholeDongCanPrefillTheAmount() {
        for (tag in listOf("", "5303840", "5303978")) {
            assertEquals(null, parsedPayment(signed("000201" + tag + "540550000")).amount)
        }
        assertEquals(50000L, parsedPayment(signed("0002015303704540850000.00")).amount)
        assertEquals(null, parsedPayment(signed("0002015303704540850000.25")).amount)
        for (invalid in listOf("50000.15", "-23", "1e3", "9999999999999")) {
            val payment = parsedPayment("2|99|0900000000|MAU||0|0|$invalid")
            assertEquals(null, payment.amount)
            assertEquals(true, payment.invalidAmount)
        }
    }

    @Test
    fun `plain text is unsupported`() {
        assertEquals(PaymentQrResult.Unsupported, PaymentQrParser.parse("https://example.com"))
        assertEquals(PaymentQrResult.Unsupported, PaymentQrParser.parse(""))
    }

    @Test
    fun `reads the service, initiation method and references`() {
        val static = parsedPayment(VietQrBuilder.build(VietQrRequest("970436", "0011001234567")))
        assertEquals(PaymentQr.ACCOUNT_TRANSFER, static.service)
        assertEquals(true, static.isStatic)
        assertEquals(false, static.hasReference)

        val dynamic = parsedPayment(VietQrBuilder.build(request))
        assertEquals(false, dynamic.isStatic)
        assertEquals(true, dynamic.hasReference)
    }

    @Test
    fun `card codes, missing initiation and every reference field are visible`() {
        val beneficiary = "0006970436" + "0116" + "9704360000000018"
        val card = "38" + "56" + "0010A000000727" + "01" + "30" + beneficiary + "0208QRIBFTTC"
        val base = "000201" + card.replaceRange(2, 4, (card.length - 4).toString()) + "5303704"
        val payment = parsedPayment(signed(base))
        assertEquals(PaymentQr.CARD_TRANSFER, payment.service)
        assertEquals(null, payment.isStatic)
        assertEquals(false, payment.hasReference)

        for (extra in listOf("62080104HD01", "62080504REF1", "62080704POS1", "6203abc", "62050801 ", "80040000")) {
            assertEquals(extra, true, parsedPayment(signed(base + extra)).hasReference)
        }
    }
}
