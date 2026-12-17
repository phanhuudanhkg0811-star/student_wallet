package com.example.student_wallet.feature.scanner.qr

import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.payment.PaymentQr
import com.example.student_wallet.core.domain.payment.PaymentQrSource
import com.example.student_wallet.feature.scanner.common.form.TransactionDrafts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PaymentQrDraftMapperTest {

    private val payment = PaymentQr(
        source = PaymentQrSource.VIETQR,
        bankBin = "970436",
        accountNumber = "0011001234567",
        amount = 150_000L,
        content = "Tien an trua",
        recipientName = "NGUYEN VAN A",
    )

    @Test
    fun `prefills an expense from the code`() {
        val draft = PaymentQrDraftMapper.toDraft(payment, nowEpochMillis = 1_234L)

        assertEquals("150000", draft.amountText)
        assertEquals(TransactionType.EXPENSE, draft.type)
        assertNull(draft.categoryId)
        assertEquals("Tien an trua", draft.note)
        assertEquals(PaymentMethod.BANK_TRANSFER, draft.paymentMethod)
        assertEquals(1_234L, draft.timestampEpochMillis)
    }

    @Test
    fun `payment method follows the source`() {
        fun methodOf(source: PaymentQrSource) =
            PaymentQrDraftMapper.toDraft(payment.copy(source = source), 0L).paymentMethod

        assertEquals(PaymentMethod.MOMO, methodOf(PaymentQrSource.MOMO))
        assertEquals(PaymentMethod.BANK_TRANSFER, methodOf(PaymentQrSource.VIETQR))
        assertEquals(PaymentMethod.BANK_TRANSFER, methodOf(PaymentQrSource.EMVCO))
    }

    @Test
    fun `note falls back to the recipient and then stays empty`() {
        val noContent = payment.copy(content = null)

        assertEquals("NGUYEN VAN A", PaymentQrDraftMapper.toDraft(noContent, 0L).note)
        assertEquals(
            "",
            PaymentQrDraftMapper.toDraft(noContent.copy(recipientName = null), 0L).note,
        )
    }

    @Test
    fun `missing amount asks for the amount actually paid`() {
        val noAmount = payment.copy(amount = null)

        assertEquals("", PaymentQrDraftMapper.toDraft(noAmount, 0L).amountText)
        assertEquals("Mã này chưa có số tiền. Nhập số thực trả.", PaymentQrDraftMapper.amountNotice(noAmount))
    }

    @Test
    fun `amount at the form limit is kept`() {
        val atLimit = payment.copy(amount = TransactionDrafts.MAX_AMOUNT)

        assertEquals("999000000", PaymentQrDraftMapper.toDraft(atLimit, 0L).amountText)
        assertNull(PaymentQrDraftMapper.amountNotice(atLimit))
    }

    @Test
    fun `amount above the form limit is not altered but explained`() {
        val tooLarge = payment.copy(amount = TransactionDrafts.MAX_AMOUNT + 1)

        assertEquals("", PaymentQrDraftMapper.toDraft(tooLarge, 0L).amountText)
        assertNotNull(PaymentQrDraftMapper.amountNotice(tooLarge))
    }

    @Test
    fun `names known and unknown banks`() {
        assertEquals("Vietcombank", PaymentQrDraftMapper.bankLabel(payment))
        assertEquals(
            "Ngân hàng khác (BIN 123456)",
            PaymentQrDraftMapper.bankLabel(payment.copy(bankBin = "123456")),
        )
        assertNull(PaymentQrDraftMapper.bankLabel(payment.copy(bankBin = null)))
    }

    @Test
    fun `personal MoMo code shows a phone number`() {
        val momo = payment.copy(source = PaymentQrSource.MOMO, bankBin = null)

        assertEquals("Số điện thoại MoMo", PaymentQrDraftMapper.accountLabel(momo))
        assertEquals("Số tài khoản", PaymentQrDraftMapper.accountLabel(payment))
    }
}
