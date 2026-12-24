package com.example.student_wallet.feature.scanner.qr

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.payment.PaymentQr
import com.example.student_wallet.core.domain.payment.PaymentQrSource
import com.example.student_wallet.core.ui.locale.LocalAppLocale
import com.example.student_wallet.feature.scanner.R
import com.example.student_wallet.feature.scanner.common.ui.localizedScannerCategoryName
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

@Composable
internal fun PaymentQr.localizedAccountLabel(): String =
    if (source == PaymentQrSource.MOMO && bankBin == null) {
        stringResource(R.string.scanner_qr_momo_phone)
    } else {
        stringResource(R.string.scanner_field_account_number)
    }

@Composable
internal fun localizedQrSaveConfirmation(payment: PaymentQr, saved: Transaction): String {
    val amount = MoneyFormatter.format(saved.amount)
    val category = localizedScannerCategoryName(saved.categoryName)
    val locale = LocalAppLocale.current
    return when (saved.type) {
        TransactionType.INCOME -> stringResource(R.string.scanner_qr_saved_income, amount, category)
        TransactionType.EXPENSE -> {
            val recipient = payment.recipientName?.takeIf { it.isNotBlank() }
                ?: payment.accountNumber?.takeIf { it.isNotBlank() }?.let {
                    stringResource(
                        R.string.scanner_qr_saved_account_recipient,
                        payment.localizedAccountLabel().lowercase(locale),
                        maskedAccount(it),
                    )
                }
            if (recipient != null) {
                stringResource(R.string.scanner_qr_saved_expense_with_recipient, amount, recipient, category)
            } else {
                stringResource(R.string.scanner_qr_saved_expense, amount, category)
            }
        }
    }
}
