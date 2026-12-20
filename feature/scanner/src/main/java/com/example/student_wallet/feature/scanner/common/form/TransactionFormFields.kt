package com.example.student_wallet.feature.scanner.common.form

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.Icons
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.feature.scanner.R
import com.example.student_wallet.feature.scanner.common.ui.ScannerCard
import com.example.student_wallet.feature.scanner.common.ui.localizedScannerCategoryName

@Composable
internal fun TransactionFormFields(
    draft: TransactionDraft,
    categories: List<Category>,
    onDraftChange: (TransactionDraft) -> Unit,
    validationAttempt: Int,
    noteLabel: String,
    detectedTotal: Long? = null,
    inspectLabel: String = stringResource(R.string.scanner_action_view_original_image),
    onInspectTotal: (() -> Unit)? = null,
    readingAmount: Boolean = false,
    categoryRequired: Boolean = false,
) {
    var choosingCategory by rememberSaveable { mutableStateOf(false) }
    var choosingPayment by rememberSaveable { mutableStateOf(false) }
    val category = TransactionDrafts.selectedCategory(draft, categories)
    val amountError = TransactionDrafts.parseAmount(draft.amountText) == null &&
        (validationAttempt > 0 || draft.amountText.isNotEmpty())
    val categoryError = validationAttempt > 0 && category == null
    val amountTarget = remember { BringIntoViewRequester() }
    val categoryTarget = remember { BringIntoViewRequester() }
    val focus = LocalFocusManager.current
    LaunchedEffect(validationAttempt) {
        if (validationAttempt > 0) {
            focus.clearFocus()
            when {
                amountError -> amountTarget.bringIntoView()
                categoryError -> categoryTarget.bringIntoView()
            }
        }
    }
    ScannerCard {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Column(Modifier.bringIntoViewRequester(amountTarget)) {
                var editing by rememberSaveable { mutableStateOf(false) }
                val amount = TransactionDrafts.parseAmount(draft.amountText)
                if (onInspectTotal != null && detectedTotal != null && amount != null && !editing) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(
                            Modifier.weight(1f).clickable(onClick = onInspectTotal).padding(vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(stringResource(R.string.scanner_form_amount_label), style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(MoneyFormatter.format(amount), style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold)
                            Row(verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Filled.Search, null, Modifier.size(17.dp), tint = MaterialTheme.colorScheme.primary)
                                Text(
                                    if (amount == detectedTotal) inspectLabel
                                    else stringResource(
                                        R.string.scanner_form_inspect_with_amount,
                                        inspectLabel,
                                        MoneyFormatter.format(detectedTotal),
                                    ),
                                    color = MaterialTheme.colorScheme.primary,
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            }
                        }
                        TextButton(onClick = { editing = true }) {
                            Icon(
                                Icons.Filled.Edit,
                                stringResource(R.string.scanner_form_cd_edit_amount),
                                Modifier.size(18.dp),
                            )
                            Text(" " + stringResource(R.string.scanner_action_edit))
                        }
                    }
                } else {
                    val requester = remember { FocusRequester() }
                    if (editing) LaunchedEffect(Unit) { requester.requestFocus() }
                    TextField(
                        value = draft.amountText,
                        onValueChange = {
                            onDraftChange(draft.copy(amountText = it))
                        },
                        label = { Text(stringResource(R.string.scanner_form_amount_label)) },
                        placeholder = { Text(stringResource(R.string.scanner_form_amount_placeholder)) },
                        visualTransformation = AmountTransformation,
                        textStyle = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                        trailingIcon = { Icon(Icons.Filled.Edit, null, tint = MaterialTheme.colorScheme.primary) },
                        isError = amountError,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = {
                            focus.clearFocus()
                            editing = false
                        }),
                        singleLine = true,
                        colors = scannerFieldColors(),
                        modifier = Modifier.fillMaxWidth().focusRequester(requester),
                    )
                    if (onInspectTotal != null && detectedTotal != null) {
                        TextButton(onClick = onInspectTotal) {
                            Text(stringResource(R.string.scanner_form_original_image_amount, MoneyFormatter.format(detectedTotal)))
                        }
                    }
                }
                if (readingAmount) {
                    Text(
                        stringResource(R.string.scanner_form_reading_amount),
                        modifier = Modifier.padding(vertical = 6.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (amountError) InputError(stringResource(R.string.scanner_error_invalid_amount))
            }
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                TransactionType.entries.forEachIndexed { index, type ->
                    SegmentedButton(
                        selected = draft.type == type,
                        onClick = {
                            if (draft.type != type) onDraftChange(draft.copy(type = type, categoryId = null))
                        },
                        shape = SegmentedButtonDefaults.itemShape(index, TransactionType.entries.size),
                    ) {
                        Text(
                            stringResource(
                                if (type == TransactionType.EXPENSE) {
                                    R.string.scanner_form_type_expense
                                } else {
                                    R.string.scanner_form_type_income
                                },
                            ),
                        )
                    }
                }
            }
            Column(Modifier.bringIntoViewRequester(categoryTarget)) {
                FormRow(
                    stringResource(
                        if (categoryRequired && category == null) {
                            R.string.scanner_form_category_required
                        } else {
                            R.string.scanner_form_category
                        },
                    ),
                    category?.let { "${it.emoji} ${localizedScannerCategoryName(it.name)}" }
                        ?: stringResource(R.string.scanner_form_category_placeholder),
                ) { choosingCategory = true }
                if (categoryError) InputError(stringResource(R.string.scanner_error_missing_category))
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            TextField(
                value = draft.note,
                onValueChange = { onDraftChange(draft.copy(note = it)) },
                label = { Text(noteLabel) },
                trailingIcon = { Icon(Icons.Filled.Edit, null, modifier = Modifier.size(18.dp)) },
                colors = scannerFieldColors(),
                modifier = Modifier.fillMaxWidth(),
            )
            DateField(draft.timestampEpochMillis) {
                onDraftChange(draft.copy(timestampEpochMillis = it))
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            FormRow(stringResource(R.string.scanner_form_payment), draft.paymentMethod.label()) { choosingPayment = true }
        }
    }
    if (choosingCategory) {
        val options = categories.filter { it.type == draft.type }
        ChooseValue(stringResource(R.string.scanner_form_category), { choosingCategory = false }) {
            if (options.isEmpty()) Text(stringResource(R.string.scanner_form_no_categories))
            options.forEach { option ->
                Choice("${option.emoji} ${localizedScannerCategoryName(option.name)}", option.id == draft.categoryId) {
                    onDraftChange(draft.copy(categoryId = option.id))
                    choosingCategory = false
                }
            }
        }
    }
    if (choosingPayment) {
        ChooseValue(stringResource(R.string.scanner_form_payment_method_title), { choosingPayment = false }) {
            PaymentMethod.entries.forEach { method ->
                Choice(method.label(), method == draft.paymentMethod) {
                    onDraftChange(draft.copy(paymentMethod = method))
                    choosingPayment = false
                }
            }
        }
    }
}

@Composable
private fun scannerFieldColors() = TextFieldDefaults.colors(
    focusedContainerColor = MaterialTheme.colorScheme.surface,
    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
    errorContainerColor = MaterialTheme.colorScheme.surface,
    unfocusedIndicatorColor = MaterialTheme.colorScheme.outlineVariant,
)

@Composable
private fun InputError(message: String) {
    Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.padding(vertical = 4.dp))
}

@Composable
private fun FormRow(
    label: String,
    value: String,
    icon: ImageVector = Icons.Filled.ExpandMore,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 52.dp).padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(0.4f), color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium)
        Text(value, Modifier.weight(0.6f), textAlign = TextAlign.End, style = MaterialTheme.typography.titleSmall)
        Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ChooseValue(title: String, onClose: () -> Unit, choices: @Composable ColumnScope.() -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(title) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), content = choices) },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.scanner_action_close)) } },
    )
}

@Composable
private fun Choice(value: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(value, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        if (selected) {
            Icon(
                Icons.Filled.Check,
                stringResource(R.string.scanner_cd_selected),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateField(timestampEpochMillis: Long, onDateChange: (Long) -> Unit) {
    var showPicker by rememberSaveable { mutableStateOf(false) }
    FormRow(stringResource(R.string.scanner_form_date), DraftDates.format(timestampEpochMillis), Icons.Filled.CalendarMonth) {
        showPicker = true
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
                ) { Text(stringResource(R.string.scanner_action_select)) }
            },
            dismissButton = {
                TextButton(onClick = { showPicker = false }) { Text(stringResource(R.string.scanner_action_cancel)) }
            },
        ) {
            DatePicker(state = pickerState)
        }
    }
}

@Composable
internal fun PaymentMethod.label(): String = when (this) {
    PaymentMethod.CASH -> stringResource(R.string.scanner_payment_cash)
    PaymentMethod.BANK_TRANSFER -> stringResource(R.string.scanner_payment_bank_transfer)
    PaymentMethod.MOMO -> stringResource(R.string.scanner_payment_momo)
    PaymentMethod.OTHER -> stringResource(R.string.scanner_payment_other)
}
