package com.example.student_wallet.feature.scanner.debt

import com.example.student_wallet.core.domain.payment.PaymentCodes
import com.example.student_wallet.core.domain.payment.PaymentInboxState
import com.example.student_wallet.core.domain.payment.PaymentNotice
import com.example.student_wallet.core.domain.payment.PaymentQrParser
import com.example.student_wallet.core.domain.payment.PaymentQrResult
import org.junit.Assert.*
import org.junit.Test

class DebtReviewTest {
    private val code = "SW00ABCDEF"
    private val request = RepaymentRequest(
        "id", "An", 120_000L, "Chia tiền ăn tối hôm qua | giữ nguyên",
        ReceivingAccount("970436", "123456789", "AN"), 10L,
        paymentCode = code, recordInWallet = false,
    )
    private val credit = PaymentNotice(code, request.amount, 11, "one")
    private fun review(vararg items: PaymentNotice) =
        request.review(PaymentInboxState(true, items.toList()))

    @Test fun transferContentRoundTripsWithoutLosingOriginalNote() {
        val parsed = PaymentQrParser.parse(requireNotNull(DebtForms.payload(request))) as PaymentQrResult.Success
        assertEquals(request.amount, parsed.payment.amount)
        assertEquals(request.transferContent, parsed.payment.content)
        assertTrue(request.transferContent.startsWith("$code "))
        assertTrue(request.transferContent.length <= 25)
        assertEquals(RequestError.EXTRA_CODE, DebtForms.validate(RequestForm("500", code, listOf(Payer("An")))))
    }

    @Test fun mixedVersionsAndUnreadableRowsSurvive() {
        val legacy = request.copy(paymentCode = null, recordInWallet = true)
        val rows = listOf(legacy, legacy.copy(id = "2", walletTransactionId = 20, paidAtEpochMillis = 21),
            request.copy(id = "3"), request.copy(id = "4", paidAtEpochMillis = 30, notificationId = "hash",
                walletTransactionId = 5))
        val raw = DebtCodec.encodeRequests(rows, listOf("unknown"))
        val data = DebtCodec.decodeRequests(raw)
        assertEquals(rows, data.requests)
        assertEquals(listOf("unknown"), data.unreadable)
        assertTrue(DebtCodec.decodeRequests(raw.replace(code, "bad")).unreadable.size == 3)
    }

    @Test fun completeSingleCodeOnly() {
        assertEquals(code, PaymentCodes.extract("ND: sw00abcdef."))
        assertNull(PaymentCodes.extract("A$code"))
        assertNull(PaymentCodes.extract("${code}0"))
        assertNull(PaymentCodes.extract("$code SW12345678"))
    }

    @Test fun rejectsStaleWrongOrAmbiguousEventsAndExplainsDifference() {
        assertTrue(review(credit.copy(at = 9), credit.copy(code = "SW12345678")).candidates.isEmpty())
        assertEquals(credit, review(credit, credit).exact)
        assertNull(review(credit, credit.copy(fingerprint = "two")).exact)
        assertEquals("Nhận thiếu", review(credit.copy(amount = 119999)).label)
        assertEquals("Nhận dư", review(credit.copy(amount = 120001)).label)
        assertTrue(review(credit.copy(amount = 1)).requiresCheck)
        assertTrue(request.copy(paidAtEpochMillis = 42).review(PaymentInboxState(true, listOf(credit))).candidates.isEmpty())
    }

    @Test fun sepayAndNoticesGiveOneCautiousResult() {
        val account = ReceivingAccount("970436", "0123456789", "MAU")
        val code = "SW12AB34CD"
        val request = RepaymentRequest("r", "An", 120_000L, "", account, 10L, paymentCode = code)
        fun notice(amount: Long, id: String = "n") = PaymentNotice(code, amount, 11, id)
        fun review(server: ServerPayment?, vararg notices: PaymentNotice) =
            request.review(PaymentInboxState(true, notices.toList()), server)
        val matched = ServerPayment(ServerStatus.MATCHED, 2, false, 120_000L)
        val short = ServerPayment(ServerStatus.SHORT, 2, true, 100_000L)
        val several = ServerPayment(ServerStatus.REVIEW, 3, true)

        for (silent in listOf(null, ServerPayment(ServerStatus.PENDING, 1, false), ServerPayment(ServerStatus.EXPIRED, 2, false))) {
            assertEquals("Chờ nhận", review(silent).label)
            assertTrue(!review(silent).hasEvidence)
            assertEquals("Khớp thông báo", review(silent, notice(120_000)).label)
        }
        assertEquals("SePay đã báo nhận", review(matched).label)
        assertTrue(review(matched).matched)
        assertTrue(review(matched, notice(120_000)).matched)
        assertEquals("Nhận thiếu", review(short).label)
        assertTrue(review(short).description().contains("thiếu"))
        assertEquals("Cần kiểm tra", review(several).label)
        assertTrue(!review(several, notice(120_000)).description().contains("không giống nhau"))
        for (conflict in listOf(review(matched, notice(100_000)), review(short, notice(120_000)))) {
            assertEquals("Cần kiểm tra", conflict.label)
            assertTrue(conflict.requiresCheck && !conflict.matched)
            assertTrue(conflict.description().contains("không giống nhau"))
        }
        assertTrue(!request.copy(paidAtEpochMillis = 12).review(PaymentInboxState(), matched).hasEvidence)
    }
}
