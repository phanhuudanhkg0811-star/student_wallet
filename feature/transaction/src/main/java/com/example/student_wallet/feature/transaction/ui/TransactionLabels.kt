package com.example.student_wallet.feature.transaction.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.feature.transaction.R
import com.example.student_wallet.feature.transaction.TransactionMessage
import com.example.student_wallet.feature.transaction.entry.AmountError

@Composable
internal fun TransactionType.label(): String = stringResource(
    if (this == TransactionType.INCOME) R.string.transaction_income else R.string.transaction_expense,
)

internal fun PaymentMethod.emoji(): String = when (this) {
    PaymentMethod.CASH -> "💵"
    PaymentMethod.BANK_TRANSFER -> "🏦"
    PaymentMethod.MOMO -> "📱"
    PaymentMethod.OTHER -> "💳"
}

@Composable
internal fun PaymentMethod.label(): String = stringResource(when (this) {
    PaymentMethod.CASH -> R.string.transaction_cash
    PaymentMethod.BANK_TRANSFER -> R.string.transaction_bank_transfer
    PaymentMethod.MOMO -> R.string.transaction_momo
    PaymentMethod.OTHER -> R.string.transaction_other
})

@Composable
internal fun TransactionMessage.text(): String = stringResource(resourceId())

internal fun TransactionMessage.resourceId(): Int = when (this) {
    TransactionMessage.CategoryRequired -> R.string.transaction_category_required
    TransactionMessage.Created -> R.string.transaction_created
    TransactionMessage.Updated -> R.string.transaction_updated
    TransactionMessage.StorageFailure -> R.string.transaction_storage_failure
    TransactionMessage.RowMissing -> R.string.transaction_row_missing
    is TransactionMessage.Amount -> when (reason) {
        AmountError.EMPTY -> R.string.transaction_amount_empty
        AmountError.INCOMPLETE -> R.string.transaction_amount_incomplete
        AmountError.DIVISION_BY_ZERO -> R.string.transaction_division_by_zero
        AmountError.FRACTIONAL -> R.string.transaction_amount_fractional
        AmountError.ABOVE_LIMIT -> R.string.transaction_amount_above_limit
        AmountError.OUT_OF_RANGE -> R.string.transaction_amount_out_of_range
    }
}
