package com.example.student_wallet.feature.scanner.common.form

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.TransactionType

/** Transaction fields shared by the receipt review and the payment QR screens. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TransactionFormFields(
    draft: TransactionDraft,
    categories: List<Category>,
    onDraftChange: (TransactionDraft) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val amount = TransactionDrafts.parseAmount(draft.amountText)
        OutlinedTextField(
            value = draft.amountText,
            onValueChange = {
                onDraftChange(draft.copy(amountText = TransactionDrafts.sanitizeAmountText(it)))
            },
            label = { Text("Số tiền (đ)") },
            supportingText = {
                Text(
                    when {
                        amount != null -> MoneyFormatter.format(amount)
                        draft.amountText.isEmpty() -> "Chưa có số tiền"
                        else -> DraftError.INVALID_AMOUNT.message
                    },
                )
            },
            isError = amount == null && draft.amountText.isNotEmpty(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TransactionType.entries.forEach { type ->
                FilterChip(
                    selected = draft.type == type,
                    onClick = {
                        if (draft.type != type) {
                            onDraftChange(draft.copy(type = type, categoryId = null))
                        }
                    },
                    label = { Text(type.label()) },
                )
            }
        }

        FieldLabel("Danh mục")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            categories.filter { it.type == draft.type }.forEach { category ->
                FilterChip(
                    selected = draft.categoryId == category.id,
                    onClick = { onDraftChange(draft.copy(categoryId = category.id)) },
                    label = { Text("${category.emoji} ${category.name}") },
                )
            }
        }

        DateField(
            timestampEpochMillis = draft.timestampEpochMillis,
            onDateChange = { onDraftChange(draft.copy(timestampEpochMillis = it)) },
        )

        OutlinedTextField(
            value = draft.note,
            onValueChange = { onDraftChange(draft.copy(note = it)) },
            label = { Text("Ghi chú / cửa hàng") },
            modifier = Modifier.fillMaxWidth(),
        )

        FieldLabel("Phương thức thanh toán")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PaymentMethod.entries.forEach { method ->
                FilterChip(
                    selected = draft.paymentMethod == method,
                    onClick = { onDraftChange(draft.copy(paymentMethod = method)) },
                    label = { Text(method.label()) },
                )
            }
        }
    }
}

@Composable
private fun FieldLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateField(
    timestampEpochMillis: Long,
    onDateChange: (Long) -> Unit,
) {
    var showPicker by rememberSaveable { mutableStateOf(false) }

    OutlinedButton(onClick = { showPicker = true }, modifier = Modifier.fillMaxWidth()) {
        Icon(imageVector = Icons.Filled.CalendarMonth, contentDescription = null)
        Text("  Ngày: ${DraftDates.format(timestampEpochMillis)}")
    }

    if (showPicker) {
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = DraftDates.toPickerMillis(timestampEpochMillis),
        )
        DatePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        pickerState.selectedDateMillis?.let {
                            onDateChange(DraftDates.withPickedDate(timestampEpochMillis, it))
                        }
                        showPicker = false
                    },
                ) { Text("Chọn") }
            },
            dismissButton = {
                TextButton(onClick = { showPicker = false }) { Text("Hủy") }
            },
        ) {
            DatePicker(state = pickerState)
        }
    }
}

private fun TransactionType.label(): String = when (this) {
    TransactionType.EXPENSE -> "Khoản chi"
    TransactionType.INCOME -> "Khoản thu"
}

private fun PaymentMethod.label(): String = when (this) {
    PaymentMethod.CASH -> "Tiền mặt"
    PaymentMethod.BANK_TRANSFER -> "Chuyển khoản"
    PaymentMethod.MOMO -> "MoMo"
    PaymentMethod.OTHER -> "Khác"
}
