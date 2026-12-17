package com.example.student_wallet.feature.transaction.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.ui.motion.WalletMotion
import com.example.student_wallet.core.ui.motion.shakeOnTrigger
import com.example.student_wallet.feature.transaction.R
import com.example.student_wallet.feature.transaction.TransactionUiState
import com.example.student_wallet.feature.transaction.entry.CategorySuggester
import com.example.student_wallet.feature.transaction.entry.EntryDates
import com.example.student_wallet.feature.transaction.entry.FinancialCalculator
import com.example.student_wallet.feature.transaction.entry.TransactionDraft
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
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
    var showDiscardDialog by remember { mutableStateOf(false) }
    val editable = !state.isMutating
    val hasUnsaved by rememberUpdatedState(draft.hasUnsavedChanges)
    val isMutating by rememberUpdatedState(state.isMutating)
    val attemptDismiss = {
        if (draft.hasUnsavedChanges && !state.isMutating) {
            showDiscardDialog = true
        } else {
            onDismiss()
        }
    }
    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            title = { Text("Bỏ thay đổi chưa lưu?") },
            text = { Text("Các thông tin bạn đã nhập sẽ bị mất nếu đóng biểu mẫu này.") },
            dismissButton = {
                TextButton(
                    onClick = { showDiscardDialog = false },
                    modifier = Modifier.height(48.dp),
                ) {
                    Text("Tiếp tục sửa")
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDiscardDialog = false
                        onDismiss()
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.height(48.dp),
                ) {
                    Text("Bỏ thay đổi")
                }
            },
        )
    }
    val categories = state.categories.filter { it.type == draft.type }
    val suggestion = CategorySuggester.suggest(draft.note, draft.type, categories)
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { target ->
            if (target == SheetValue.Hidden && hasUnsaved && !isMutating) {
                showDiscardDialog = true
                false
            } else {
                true
            }
        },
    )
    ModalBottomSheet(
        onDismissRequest = attemptDismiss, containerColor = MaterialTheme.colorScheme.background,
        dragHandle = null,
        sheetState = sheetState,
    ) {
        val focus = LocalFocusManager.current
        val pressKey: (String) -> Unit = { key ->
            focus.clearFocus()
            onKey(key)
        }
        BoxWithConstraints(Modifier.fillMaxWidth().imePadding()) {
            val density = LocalDensity.current
            val keyboardOpen = WindowInsets.ime.getBottom(density) > 0
            val compact = maxHeight < 740.dp || density.fontScale > 1.2f
            // On very short windows keep everything scrollable, including the keypad.
            val dock = !keyboardOpen && maxHeight >= (455 + 88 * density.fontScale).dp
            val gap = if (compact) 4.dp else 10.dp
            val typeSelector: @Composable () -> Unit = {
                LedgerSegments(TransactionType.entries.map { it.label() }, draft.type.ordinal, editable) { index ->
                    val type = TransactionType.entries[index]
                    if (type != draft.type) onChange { it.copy(type = type, categoryId = null) }
                }
            }
            Column(
                Modifier.fillMaxWidth().padding(horizontal = if (compact) 12.dp else 18.dp).padding(bottom = 6.dp),
                verticalArrangement = Arrangement.spacedBy(gap),
            ) {
                SheetHeading(stringResource(if (draft.original == null) R.string.transaction_add else R.string.transaction_edit),
                    editable, attemptDismiss)
                if (dock) {
                    typeSelector()
                    AmountDisplay(draft.expression, state.currency, draft.type, compact)
                }
                Column(
                    Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(gap),
                ) {
                    if (!dock) typeSelector()
                    if (!dock && !keyboardOpen) AmountDisplay(draft.expression, state.currency, draft.type, compact)
                    OutlinedTextField(
                        value = draft.note, onValueChange = { note -> onChange { it.copy(note = note.take(500)) } },
                        enabled = editable, label = { Text(stringResource(R.string.transaction_note)) },
                        placeholder = { Text(stringResource(R.string.transaction_note_hint)) },
                        modifier = Modifier.fillMaxWidth(), maxLines = 3, shape = MaterialTheme.shapes.extraSmall,
                        colors = OutlinedTextFieldDefaults.colors(
                            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                            focusedContainerColor = MaterialTheme.colorScheme.surface,
                        ),
                    )
                    if (suggestion != null && suggestion.id != draft.categoryId) {
                        AssistChip(enabled = editable, onClick = { onChange { it.copy(categoryId = suggestion.id) } },
                            label = { Text(stringResource(R.string.transaction_suggestion, suggestion.emoji, suggestion.name)) })
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val selected = categories.find { it.id == draft.categoryId }
                        LedgerPicker(
                            label = stringResource(R.string.transaction_category),
                            value = selected?.name ?: stringResource(R.string.transaction_confirm),
                            options = categories, optionText = { "${it.emoji} ${it.name}" },
                            modifier = Modifier.weight(1f), enabled = editable,
                            selectedColorHex = selected?.colorHex, optionColorHex = { it.colorHex },
                        ) { category -> onChange { it.copy(categoryId = category.id) } }
                        LedgerPicker(
                            label = stringResource(R.string.transaction_payment),
                            value = draft.paymentMethod.label(), options = PaymentMethod.entries, optionText = { it.label() },
                            modifier = Modifier.weight(1f), enabled = editable,
                        ) { method -> onChange { it.copy(paymentMethod = method) } }
                    }
                    if (categories.isEmpty()) Text(stringResource(R.string.transaction_no_categories))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(
                            onClick = { showDatePicker = true }, enabled = editable,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp), shape = MaterialTheme.shapes.extraSmall,
                            contentPadding = PaddingValues(4.dp),
                        ) {
                            val date = Instant.ofEpochMilli(draft.timestamp).atZone(ZoneId.systemDefault())
                                .format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))
                            Icon(Icons.Outlined.CalendarToday, stringResource(R.string.transaction_pick_date), Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(date, style = MaterialTheme.typography.labelLarge)
                        }
                        listOf("C", "00", ".").forEach { CalculatorKey(it, editable, Modifier.width(48.dp), pressKey) }
                    }
                    if (draft.timestamp > System.currentTimeMillis()) {
                        Text(stringResource(R.string.transaction_future), style = MaterialTheme.typography.bodySmall)
                    }
                    draft.original?.receiptImagePath?.let { path ->
                        val exists by produceState<Boolean?>(null, path) {
                            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { java.io.File(path).isFile }
                        }
                        if (exists != null) Text(stringResource(if (exists == true) R.string.transaction_receipt_attached
                            else R.string.transaction_missing_receipt), style = MaterialTheme.typography.bodySmall)
                    }
                    if (!dock && !keyboardOpen) FinancialKeypad(editable, pressKey)
                }
                if (dock) FinancialKeypad(editable, pressKey)
                state.formError?.let {
                    Text(it.text(), Modifier.shakeOnTrigger(1), color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium)
                }
                Button(onClick = onSave, enabled = editable && !state.isLoading && !state.loadFailed,
                    shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)) {
                    if (state.isMutating) CircularProgressIndicator(Modifier.size(18.dp))
                    else Icon(Icons.Outlined.Check, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(when {
                        state.isMutating -> R.string.transaction_saving
                        draft.original != null -> R.string.transaction_save_changes
                        else -> R.string.transaction_save
                    }))
                }
            }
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

@Composable
private fun AmountDisplay(expression: String, currency: CurrencyOption, type: TransactionType, compact: Boolean) {
    val colors = MaterialTheme.colorScheme
    val tint by animateColorAsState(
        if (type == TransactionType.INCOME) colors.primaryContainer else colors.tertiaryContainer, label = "amountTint",
    )
    val scroll = rememberScrollState()
    val pulse = remember { Animatable(1f) }
    LaunchedEffect(scroll) { snapshotFlow { scroll.maxValue }.collect { scroll.scrollTo(it) } }
    LaunchedEffect(expression) {
        if (expression.isNotEmpty()) {
            pulse.snapTo(.96f)
            pulse.animateTo(1f, WalletMotion.SnappySpring)
        }
    }
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.small, color = colors.surface,
        border = androidx.compose.foundation.BorderStroke(1.dp, colors.outlineVariant)) {
        Column(
            Modifier.background(Brush.linearGradient(listOf(tint.copy(alpha = .72f), colors.surface, tint.copy(alpha = .45f))))
                .padding(horizontal = 10.dp, vertical = if (compact) 4.dp else 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(stringResource(R.string.transaction_amount_currency, currency.name),
                color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
            Text(FinancialCalculator.display(expression).ifEmpty { "0" },
                modifier = Modifier.horizontalScroll(scroll).graphicsLayer { scaleX = pulse.value; scaleY = pulse.value },
                style = if (compact) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.ExtraBold, maxLines = 1)
            val result = remember(expression) {
                if (expression.any { it in "+-×÷" }) runCatching { FinancialCalculator.amount(expression) }.getOrNull() else null
            }
            if (result != null) {
                Text("= " + MoneyFormatter.format(result, currency), color = colors.primary,
                    style = MaterialTheme.typography.titleSmall)
            } else if (expression.isEmpty() && !compact) {
                Text(stringResource(R.string.transaction_amount_hint), style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center, color = colors.onSurfaceVariant)
            }
        }
    }
}
