package com.example.student_wallet.feature.scanner.qr

import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.payment.PaymentQr
import com.example.student_wallet.feature.scanner.common.ui.maskedAccount

internal fun qrSaveConfirmation(payment: PaymentQr, saved: Transaction): String {
    val amount = MoneyFormatter.format(saved.amount)
    val category = saved.categoryName
    return when (saved.type) {
        TransactionType.INCOME -> "Đã ghi khoản thu $amount vào danh mục $category."
        TransactionType.EXPENSE -> {
            val recipient = payment.recipientName?.takeIf { it.isNotBlank() }
                ?: payment.accountNumber?.takeIf { it.isNotBlank() }?.let {
                    "${PaymentQrDraftMapper.accountLabel(payment).lowercase()} ${maskedAccount(it)}"
                }
            val recipientPhrase = recipient?.let { " cho $it" }.orEmpty()
            "Đã ghi khoản chi $amount$recipientPhrase vào danh mục $category."
        }
    }
}
