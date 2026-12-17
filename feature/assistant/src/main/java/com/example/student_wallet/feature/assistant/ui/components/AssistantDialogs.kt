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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.feature.assistant.ui.DRAFT_CATEGORY_REQUIRED
import com.example.student_wallet.feature.assistant.ui.DraftAmountInput
import com.example.student_wallet.feature.assistant.ui.DraftEditorState

@Composable
fun CloudConsentDialog(onAnswer: (Boolean) -> Unit) {
    AlertDialog(
        onDismissRequest = {},
        icon = { Icon(Icons.Outlined.CloudQueue, contentDescription = null) },
        title = { Text("Dùng Gemini cho câu khó?") },
        text = {
            Text(
                "Khi cần Gemini, ứng dụng chỉ gửi nội dung câu hỏi đang xét. Lịch sử chat, danh sách danh mục " +
                    "và giao dịch của bạn được giữ trên máy. Bộ lọc chỉ nhận biết được một số dạng thông tin " +
                    "nhạy cảm, nên hãy bỏ số tài khoản, số điện thoại và thông tin riêng tư khỏi câu hỏi.",
            )
        },
        confirmButton = { Button(onClick = { onAnswer(true) }) { Text("Đồng ý") } },
        dismissButton = { TextButton(onClick = { onAnswer(false) }) { Text("Chỉ dùng trên máy") } },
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
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = !draft.isSaving),
    ) {
        val categoriesOfType = categories.filter { it.type == draft.type }
        val amountInput = remember(draft.amountText) { DraftAmountInput.parse(draft.amountText) }
        val amountError = amountInput.error?.takeIf { draft.amountText.isNotBlank() || draft.error == it }
        val amountHelp = amountError ?: amountInput.amount?.let { MoneyFormatter.format(it, currency) }
        val categoryError = draft.error?.takeIf { it == DRAFT_CATEGORY_REQUIRED }
        val saveError = draft.error?.takeUnless { it == amountInput.error || it == categoryError }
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
                    if (draft.transactionId == null) "Xác nhận giao dịch" else "Sửa giao dịch",
                    style = MaterialTheme.typography.titleLarge,
                )

                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    val types = listOf(TransactionType.EXPENSE to "Chi", TransactionType.INCOME to "Thu")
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
                    label = { Text("Số tiền") },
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
                    label = { Text("Ghi chú") },
                    singleLine = true,
                    enabled = !draft.isSaving,
                    modifier = Modifier.fillMaxWidth(),
                )

                Text("Phương thức thanh toán", style = MaterialTheme.typography.labelLarge)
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
                    text = "Ngày: ${formatDate(draft.timestampEpochMillis)}",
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
                    Text("Hủy")
                }
                Button(
                    onClick = {
                        onConfirm()
                        validationAttempt++
                    },
                    enabled = !draft.isSaving,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(when {
                        draft.isSaving -> "Đang lưu…"
                        draft.batchIndex != null -> "Cập nhật"
                        draft.transactionId == null -> "Lưu"
                        else -> "Lưu thay đổi"
                    })
                }
            }
        }
    }

    if (showDiscard && !draft.isSaving) {
        AlertDialog(
            onDismissRequest = { showDiscard = false },
            title = { Text("Bỏ thay đổi?") },
            text = { Text("Những thay đổi trong giao dịch này chưa được lưu.") },
            confirmButton = {
                TextButton(onClick = { if (!latestDraft.isSaving) onDismiss() }) { Text("Bỏ thay đổi") }
            },
            dismissButton = {
                TextButton(onClick = { showDiscard = false }) { Text("Tiếp tục chỉnh sửa") }
            },
        )
    }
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
            value = selected?.let { "${it.emoji} ${it.name}" } ?: "",
            onValueChange = {},
            readOnly = true,
            enabled = enabled,
            label = { Text(if (selected == null) "Chọn danh mục" else "Danh mục") },
            isError = error != null,
            supportingText = error?.let { { Text(it, modifier = modifier) } },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, enabled = enabled),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            if (categories.isEmpty()) {
                DropdownMenuItem(text = { Text("Chưa có danh mục") }, onClick = { expanded = false }, enabled = false)
            }
            categories.forEach { category ->
                DropdownMenuItem(
                    text = { Text("${category.emoji} ${category.name}") },
                    onClick = {
                        onSelect(category.id)
                        expanded = false
                    },
                )
            }
        }
    }
}
