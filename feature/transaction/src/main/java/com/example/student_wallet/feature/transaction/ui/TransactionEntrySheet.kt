package com.example.student_wallet.feature.transaction.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.feature.transaction.R
import com.example.student_wallet.feature.transaction.TransactionUiState
import com.example.student_wallet.feature.transaction.entry.CategorySuggester
import com.example.student_wallet.feature.transaction.entry.EntryDates
import com.example.student_wallet.feature.transaction.entry.FinancialCalculator
import com.example.student_wallet.feature.transaction.entry.TransactionDraft
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun TransactionEntrySheet(
    state: TransactionUiState,
    onChange: ((TransactionDraft) -> TransactionDraft) -> Unit,
    onKey: (String) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    val draft = state.draft ?: return
    var showDatePicker by rememberSaveable { mutableStateOf(false) }
    val editable = !state.isMutating
    val categories = state.categories.filter { it.type == draft.type }
    val suggestion = CategorySuggester.suggest(draft.note, draft.type, categories)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(if (draft.original == null) R.string.transaction_add else R.string.transaction_edit), style = MaterialTheme.typography.headlineSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TransactionType.entries.forEach { type ->
                    FilterChip(selected = draft.type == type, enabled = editable,
                        onClick = { if (type != draft.type) onChange { it.copy(type = type, categoryId = null) } },
                        label = { Text(type.label()) })
                }
            }
            Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.large) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.transaction_amount), style = MaterialTheme.typography.labelLarge)
                    Text(FinancialCalculator.display(draft.expression).ifEmpty { "0" }, modifier = Modifier.horizontalScroll(rememberScrollState()),
                        style = MaterialTheme.typography.headlineMedium, maxLines = 1)
                    val amount = runCatching { FinancialCalculator.amount(draft.expression) }.getOrNull()
                    Text(amount?.let { MoneyFormatter.format(it, state.currency) } ?: stringResource(R.string.transaction_amount_hint),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            FinancialKeypad(enabled = editable, onKey = onKey)
            Text(stringResource(R.string.transaction_category), style = MaterialTheme.typography.titleSmall)
            if (categories.isEmpty()) Text(stringResource(R.string.transaction_no_categories))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                categories.forEach { category ->
                    FilterChip(selected = draft.categoryId == category.id, enabled = editable,
                        onClick = { onChange { it.copy(categoryId = category.id) } },
                        label = { Text("${category.emoji} ${category.name}") },
                        leadingIcon = {
                            Box(Modifier.size(8.dp).background(Color(category.colorHex), CircleShape))
                        },
                    )
                }
            }
            OutlinedTextField(
                value = draft.note, onValueChange = { note -> onChange { it.copy(note = note.take(500)) } },
                enabled = editable, label = { Text(stringResource(R.string.transaction_note)) },
                placeholder = { Text(stringResource(R.string.transaction_note_hint)) },
                modifier = Modifier.fillMaxWidth(), maxLines = 3,
            )
            if (suggestion != null && suggestion.id != draft.categoryId) {
                AssistChip(enabled = editable, onClick = { onChange { it.copy(categoryId = suggestion.id) } },
                    label = { Text(stringResource(R.string.transaction_suggestion, suggestion.emoji, suggestion.name)) })
            }
            OutlinedButton(onClick = { showDatePicker = true }, enabled = editable, modifier = Modifier.fillMaxWidth()) {
                val date = Instant.ofEpochMilli(draft.timestamp).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))
                Text(stringResource(R.string.transaction_date, date))
            }
            Text(stringResource(R.string.transaction_payment), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PaymentMethod.entries.forEach { method ->
                    FilterChip(selected = draft.paymentMethod == method, enabled = editable,
                        onClick = { onChange { it.copy(paymentMethod = method) } }, label = { Text(method.label()) })
                }
            }
            if (draft.original?.receiptImagePath != null) {
                Text(stringResource(R.string.transaction_receipt_attached), style = MaterialTheme.typography.bodySmall)
            }
            state.formError?.let { Text(it.text(), color = MaterialTheme.colorScheme.error) }
            Button(onClick = onSave, enabled = editable && !state.isLoading && !state.loadFailed, modifier = Modifier.fillMaxWidth()) {
                if (state.isMutating) CircularProgressIndicator(Modifier.height(18.dp))
                Text(stringResource(when {
                    state.isMutating -> R.string.transaction_saving
                    draft.original != null -> R.string.transaction_save_changes
                    else -> R.string.transaction_save
                }))
            }
            TextButton(onClick = onDismiss, enabled = editable, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.transaction_cancel))
            }
            Spacer(Modifier.height(16.dp))
        }
    }
    if (showDatePicker) {
        val dateState = rememberDatePickerState(initialSelectedDateMillis = EntryDates.pickerMillis(draft.timestamp))
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = { TextButton(onClick = {
                dateState.selectedDateMillis?.let { date -> onChange { it.copy(timestamp = EntryDates.withDate(it.timestamp, date)) } }
                showDatePicker = false
            }) { Text(stringResource(R.string.transaction_confirm)) } },
            dismissButton = { TextButton(onClick = { showDatePicker = false }) { Text(stringResource(R.string.transaction_cancel)) } },
        ) { DatePicker(state = dateState) }
    }
}
