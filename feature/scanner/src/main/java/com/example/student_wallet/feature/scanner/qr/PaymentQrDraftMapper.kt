package com.example.student_wallet.feature.scanner.qr

import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.payment.PaymentQr
import com.example.student_wallet.core.domain.payment.PaymentQrSource
import com.example.student_wallet.core.domain.payment.VietnamBanks
import com.example.student_wallet.feature.scanner.common.form.TransactionDraft
import com.example.student_wallet.feature.scanner.common.form.TransactionDrafts

/** Turns the information read from a payment QR into values for the transaction form. */
object PaymentQrDraftMapper {

    fun toDraft(payment: PaymentQr, nowEpochMillis: Long): TransactionDraft = TransactionDraft(
        amountText = payment.amount
            ?.takeIf { it in 1..TransactionDrafts.MAX_AMOUNT }
            ?.toString()
            .orEmpty(),
        type = TransactionType.EXPENSE,
        categoryId = null,
        note = payment.content?.takeIf { it.isNotBlank() }
            ?: payment.recipientName?.takeIf { it.isNotBlank() }
            ?: "",
        paymentMethod = when (payment.source) {
            PaymentQrSource.MOMO -> PaymentMethod.MOMO
            PaymentQrSource.VIETQR, PaymentQrSource.EMVCO -> PaymentMethod.BANK_TRANSFER
        },
        timestampEpochMillis = nowEpochMillis,
    )

    /** Explains why the amount of the code was not filled in; null when nothing was left out. */
    fun amountNotice(payment: PaymentQr): String? {
        if (payment.currency == null) return "Mã không ghi đơn vị tiền. Hãy nhập số tiền thực tế bằng đồng."
        if (payment.currency != "704") return "Mã dùng ngoại tệ. Hãy nhập số tiền thực tế bằng đồng."
        if (payment.invalidAmount) return "Số tiền trong mã không hợp lệ. Hãy kiểm tra và nhập số tiền bằng đồng."
        val amount = payment.amount ?: return "Mã này chưa có số tiền. Nhập số thực trả."
        if (amount <= TransactionDrafts.MAX_AMOUNT) return null
        return "Số tiền trong mã (${MoneyFormatter.format(amount)}) vượt giới hạn " +
            "${MoneyFormatter.format(TransactionDrafts.MAX_AMOUNT)} của một giao dịch " +
            "nên không được điền sẵn."
    }

    fun sourceLabel(source: PaymentQrSource): String = when (source) {
        PaymentQrSource.VIETQR -> "VietQR"
        PaymentQrSource.MOMO -> "MoMo"
        PaymentQrSource.EMVCO -> "QR thanh toán khác (EMVCo)"
    }

    fun bankLabel(payment: PaymentQr): String? {
        val bin = payment.bankBin ?: return null
        return VietnamBanks.findByBin(bin)?.shortName ?: "Ngân hàng khác (BIN $bin)"
    }

    /** A personal MoMo code carries a phone number instead of a bank account. */
    fun accountLabel(payment: PaymentQr): String =
        if (payment.source == PaymentQrSource.MOMO && payment.bankBin == null) {
            "Số điện thoại MoMo"
        } else {
            "Số tài khoản"
        }
}
