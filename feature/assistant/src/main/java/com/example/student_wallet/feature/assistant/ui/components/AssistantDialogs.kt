package com.example.student_wallet.feature.assistant.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.ui.locale.localizedCategoryName
import com.example.student_wallet.feature.assistant.R
import com.example.student_wallet.feature.assistant.ui.AssistantDefaults
import com.example.student_wallet.feature.assistant.ui.DRAFT_CATEGORY_REQUIRED
import com.example.student_wallet.feature.assistant.ui.DraftAmountError
import com.example.student_wallet.feature.assistant.ui.DraftAmountInput
import com.example.student_wallet.feature.assistant.ui.DraftEditorState

@Composable
fun CloudConsentDialog(onAnswer: (Boolean) -> Unit) {
    var showMore by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { onAnswer(false) },
        containerColor = MaterialTheme.colorScheme.surface,
        icon = { Icon(Icons.Outlined.CloudQueue, contentDescription = null) },
        title = { Text(stringResource(R.string.assistant_consent_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.assistant_consent_message))
                if (showMore) {
                    Text(stringResource(R.string.assistant_consent_details), modifier = Modifier.padding(top = 12.dp))
                } else {
                    TextButton(onClick = { showMore = true }) { Text(stringResource(R.string.assistant_consent_more)) }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onAnswer(true) }) {
                Text(stringResource(R.string.assistant_consent_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = { onAnswer(false) }) {
                Text(stringResource(R.string.assistant_consent_decline))
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DraftTransactionSheet(
    draft: DraftEditorState,
    categories: List<Category>,
    currency: CurrencyOption,
    onAmountChange: (String) -> Unit,
    onTypeChange: (TransactionType) -> Unit,
    onCategoryChange: (Long) -> Unit,
    onNoteChange: (String) -> Unit,
    onPaymentMethodChange: (PaymentMethod) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    var showDiscard by rememberSaveable(draft.messageId) { mutableStateOf(false) }
    val latestDraft by rememberUpdatedState(draft)
    val confirmSheetValueChange: (SheetValue) -> Boolean = remember {
        { target ->
            when {
                target != SheetValue.Hidden -> true
                latestDraft.isSaving -> false
                latestDraft.hasUnsavedChanges -> {
                    showDiscard = true
                    false
                }
                else -> true
            }
        }
    }
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = confirmSheetValueChange,
    )
    LaunchedEffect(showDiscard) {
        if (showDiscard && !sheetState.isVisible) sheetState.show()
    }
    val requestDismiss: () -> Unit = {
        if (!latestDraft.isSaving) {
            if (latestDraft.hasUnsavedChanges) showDiscard = true else onDismiss()
        }
    }

    ModalBottomSheet(
        // Back can invoke this even when confirmValueChange vetoed the hide.
        onDismissRequest = { if (!sheetState.isVisible) requestDismiss() },
        sheetState = sheetState,
        sheetGesturesEnabled = !draft.isSaving,
        containerColor = MaterialTheme.colorScheme.background,
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = !draft.isSaving),
    ) {
        val categoriesOfType = categories.filter { it.type == draft.type }
        val amountInput = remember(draft.amountText) { DraftAmountInput.parse(draft.amountText) }
        val showAmountError = amountInput.errorKind != null && (draft.amountText.isNotBlank() || draft.error == amountInput.error)
        val amountError = if (showAmountError) localizedAmountError(amountInput.errorKind!!) else null
        val amountHelp = amountError ?: amountInput.amount?.let { MoneyFormatter.format(it, currency) }
        val isCategoryError = draft.error == DRAFT_CATEGORY_REQUIRED
        val categoryError = if (isCategoryError) stringResource(R.string.assistant_draft_category_required) else null
        val saveError = draft.error?.takeUnless { it == amountInput.error || isCategoryError }?.let {
            localizedSaveError(it)
        }
        val amountErrorLocation = remember { BringIntoViewRequester() }
        val categoryErrorLocation = remember { BringIntoViewRequester() }
        val saveErrorLocation = remember { BringIntoViewRequester() }
        var validationAttempt by remember { mutableIntStateOf(0) }
        val errorLocation = when (draft.error) {
            null -> null
            amountInput.error -> amountErrorLocation
            DRAFT_CATEGORY_REQUIRED -> categoryErrorLocation
            else -> saveErrorLocation
        }
        LaunchedEffect(errorLocation, validationAttempt) {
            if (errorLocation != null) {
                withFrameNanos { }
                errorLocation.bringIntoView()
            }
        }

        val amountFocus = remember { FocusRequester() }
        val keyboard = LocalSoftwareKeyboardController.current
        var focusBlankAmount by rememberSaveable(draft.messageId) { mutableStateOf(draft.amountText.isBlank()) }
        val sheetValue = sheetState.currentValue
        LaunchedEffect(sheetValue, showDiscard) {
            if (sheetValue == SheetValue.Expanded && focusBlankAmount && !showDiscard) {
                focusBlankAmount = false
                amountFocus.requestFocus()
                keyboard?.show()
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp),
        ) {
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    if (draft.transactionId == null) {
                        stringResource(R.string.assistant_draft_title_confirm)
                    } else {
                        stringResource(R.string.assistant_draft_title_edit)
                    },
                    style = MaterialTheme.typography.titleLarge,
                )

                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    val types = listOf(
                        TransactionType.EXPENSE to stringResource(R.string.assistant_type_expense),
                        TransactionType.INCOME to stringResource(R.string.assistant_type_income),
                    )
                    types.forEachIndexed { index, (type, label) ->
                        SegmentedButton(
                            selected = draft.type == type,
                            onClick = { onTypeChange(type) },
                            enabled = !draft.isSaving,
                            shape = SegmentedButtonDefaults.itemShape(index = index, count = types.size),
                        ) { Text(label) }
                    }
                }

                OutlinedTextField(
                    value = draft.amountText,
                    onValueChange = onAmountChange,
                    label = { Text(stringResource(R.string.assistant_draft_amount_label)) },
                    singleLine = true,
                    enabled = !draft.isSaving,
                    isError = amountError != null,
                    supportingText = amountHelp?.let { message ->
                        { Text(message, modifier = Modifier.bringIntoViewRequester(amountErrorLocation)) }
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth().focusRequester(amountFocus),
                )

                CategoryDropdown(
                    categories = categoriesOfType,
                    selectedId = draft.categoryId,
                    enabled = !draft.isSaving,
                    error = categoryError,
                    modifier = Modifier.bringIntoViewRequester(categoryErrorLocation),
                    onSelect = onCategoryChange,
                )

                OutlinedTextField(
                    value = draft.note,
                    onValueChange = onNoteChange,
                    label = { Text(stringResource(R.string.assistant_draft_note_label)) },
                    singleLine = true,
                    enabled = !draft.isSaving,
                    modifier = Modifier.fillMaxWidth(),
                )

                Text(
                    stringResource(R.string.assistant_draft_payment_method_label),
                    style = MaterialTheme.typography.labelLarge,
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PaymentMethod.entries.forEach { method ->
                        FilterChip(
                            selected = draft.paymentMethod == method,
                            onClick = { onPaymentMethodChange(method) },
                            enabled = !draft.isSaving,
                            label = { Text(paymentLabel(method)) },
                        )
                    }
                }

                Text(
                    text = stringResource(R.string.assistant_draft_date_label, formatDate(draft.timestampEpochMillis)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                saveError?.let {
                    Text(
                        text = it,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.bringIntoViewRequester(saveErrorLocation),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(onClick = requestDismiss, enabled = !draft.isSaving, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.assistant_action_cancel))
                }
                Button(
                    onClick = {
                        onConfirm()
                        validationAttempt++
                    },
                    enabled = !draft.isSaving,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        when {
                            draft.isSaving -> stringResource(R.string.assistant_action_saving)
                            draft.batchIndex != null -> stringResource(R.string.assistant_action_update)
                            draft.transactionId == null -> stringResource(R.string.assistant_action_save)
                            else -> stringResource(R.string.assistant_action_save_changes)
                        },
                    )
                }
            }
        }
    }

    if (showDiscard && !draft.isSaving) {
        AlertDialog(
            onDismissRequest = { showDiscard = false },
            title = { Text(stringResource(R.string.assistant_discard_title)) },
            text = { Text(stringResource(R.string.assistant_discard_message)) },
            confirmButton = {
                TextButton(onClick = { if (!latestDraft.isSaving) onDismiss() }) {
                    Text(stringResource(R.string.assistant_discard_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscard = false }) {
                    Text(stringResource(R.string.assistant_discard_keep_editing))
                }
            },
        )
    }
}

@Composable
private fun localizedAmountError(error: DraftAmountError): String = when (error) {
    DraftAmountError.EMPTY -> stringResource(R.string.assistant_draft_amount_error_empty)
    DraftAmountError.INVALID_FORMAT -> stringResource(R.string.assistant_draft_amount_error_format)
    DraftAmountError.TOO_MANY_DIGITS -> stringResource(
        R.string.assistant_draft_amount_error_max_digits,
        DraftAmountInput.maxDigits,
    )
    DraftAmountError.OUT_OF_RANGE -> stringResource(
        R.string.assistant_draft_amount_error_range,
        MoneyFormatter.format(AssistantDefaults.MAX_AMOUNT),
    )
}

@Composable
private fun localizedSaveError(error: String): String = when (error) {
    "Giao dịch không còn trong sổ." -> stringResource(R.string.assistant_draft_error_not_found)
    "Không lưu được giao dịch, vui lòng thử lại." -> stringResource(R.string.assistant_draft_error_save_failed)
    else -> error
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CategoryDropdown(
    categories: List<Category>,
    selectedId: Long?,
    enabled: Boolean,
    error: String?,
    modifier: Modifier,
    onSelect: (Long) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val selected = categories.firstOrNull { it.id == selectedId }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = selected?.let { "${it.emoji} ${localizedCategoryName(it.name)}" } ?: "",
            onValueChange = {},
            readOnly = true,
            enabled = enabled,
            label = {
                Text(
                    if (selected == null) {
                        stringResource(R.string.assistant_draft_select_category)
                    } else {
                        stringResource(R.string.assistant_draft_category_label)
                    },
                )
            },
            isError = error != null,
            supportingText = error?.let { { Text(it, modifier = modifier) } },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, enabled = enabled),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            if (categories.isEmpty()) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.assistant_draft_no_categories)) },
                    onClick = { expanded = false },
                    enabled = false,
                )
            }
            categories.forEach { category ->
                DropdownMenuItem(
                    text = { Text("${category.emoji} ${localizedCategoryName(category.name)}") },
                    onClick = {
                        onSelect(category.id)
                        expanded = false
                    },
                )
            }
        }
    }
}
