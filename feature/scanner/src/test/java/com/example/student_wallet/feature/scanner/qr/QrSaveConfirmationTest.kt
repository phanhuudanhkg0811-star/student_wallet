package com.example.student_wallet.feature.scanner.qr

import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.payment.PaymentQr
import com.example.student_wallet.core.domain.payment.PaymentQrSource
import org.junit.Assert.assertEquals
import org.junit.Test

class QrSaveConfirmationTest {
    private val payment = PaymentQr(
        source = PaymentQrSource.VIETQR,
        accountNumber = "0011001234567",
        amount = 120_000L,
        recipientName = "NGUYEN VAN A",
    )
    private val expense = Transaction(
        amount = 150_000L,
        type = TransactionType.EXPENSE,
        categoryId = 1L,
        categoryName = "Ăn uống",
        categoryEmoji = "",
        note = "",
        paymentMethod = PaymentMethod.BANK_TRANSFER,
        timestampEpochMillis = 0L,
    )

    @Test
    fun `expense names the recipient and uses the saved amount`() {
        assertEquals(
            "Đã ghi khoản chi 150.000 đ cho NGUYEN VAN A vào danh mục Ăn uống.",
            qrSaveConfirmation(payment, expense),
        )
    }

    @Test
    fun `income omits the QR recipient and account`() {
        val income = expense.copy(type = TransactionType.INCOME, categoryName = "Thu nhập khác")

        assertEquals(
            "Đã ghi khoản thu 150.000 đ vào danh mục Thu nhập khác.",
            qrSaveConfirmation(payment, income),
        )
    }

    @Test
    fun `expense masks the account when the recipient name is missing`() {
        assertEquals(
            "Đã ghi khoản chi 150.000 đ cho số tài khoản •••• 4567 vào danh mục Ăn uống.",
            qrSaveConfirmation(payment.copy(recipientName = " "), expense),
        )
    }

    @Test
    fun `expense omits recipient wording when the code has no recipient details`() {
        val anonymousPayment = PaymentQr(source = PaymentQrSource.EMVCO)

        assertEquals(
            "Đã ghi khoản chi 150.000 đ vào danh mục Ăn uống.",
            qrSaveConfirmation(anonymousPayment, expense),
        )
    }
}
