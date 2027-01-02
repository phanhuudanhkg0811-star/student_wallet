package com.example.student_wallet.feature.transaction.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.ui.locale.localizedCategoryName
import com.example.student_wallet.core.ui.motion.WalletMotion
import com.example.student_wallet.core.ui.motion.shakeOnTrigger
import com.example.student_wallet.core.ui.theme.financeColors
import com.example.student_wallet.feature.transaction.R
import com.example.student_wallet.feature.transaction.TransactionMessage
import com.example.student_wallet.feature.transaction.TransactionUiState
import com.example.student_wallet.feature.transaction.entry.AmountError
import com.example.student_wallet.feature.transaction.entry.AmountException
import com.example.student_wallet.feature.transaction.entry.CategorySuggester
import com.example.student_wallet.feature.transaction.entry.EntryDates
import com.example.student_wallet.feature.transaction.entry.FinancialCalculator
import com.example.student_wallet.feature.transaction.entry.TransactionDraft
import com.example.student_wallet.feature.transaction.entry.frequentCategories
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
    val preview = remember(draft.expression) {
        if (draft.expression.isBlank()) null else runCatching { FinancialCalculator.amount(draft.expression) }
    }
    val aboveLimit = (preview?.exceptionOrNull() as? AmountException)?.reason == AmountError.ABOVE_LIMIT
    val result = preview?.getOrNull()?.takeIf { draft.expression.any { it in "+-×÷" } }
    val error = if (aboveLimit) TransactionMessage.Amount(AmountError.ABOVE_LIMIT) else state.formError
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
            title = { Text(stringResource(R.string.transaction_discard_title)) },
            text = { Text(stringResource(R.string.transaction_discard_message)) },
            dismissButton = {
                TextButton(
                    onClick = { showDiscardDialog = false },
                    modifier = Modifier.height(48.dp),
                ) {
                    Text(stringResource(R.string.transaction_continue_editing))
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
                    Text(stringResource(R.string.transaction_discard_changes))
                }
            },
        )
    }
    val categories = state.categories.filter { it.type == draft.type }
    val wallet = draft.walletId.takeIf { it > 0 } ?: LocalWallets.current.find { it.isDefault }?.id ?: 1L
    val frequent = remember(state.transactions, state.categories, draft.type, wallet) {
        frequentCategories(state.transactions, state.categories, draft.type, wallet, System.currentTimeMillis())
    }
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
            // Keep the extra row of keys together with the keypad on short, large-type screens.
            val extraKeyRow = if (density.fontScale > 1.2f) 56.dp else 0.dp
            val dock = !keyboardOpen && maxHeight >= (455 + 88 * density.fontScale).dp + extraKeyRow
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
                    AmountDisplay(draft.expression, result, state.currency, draft.type, compact)
                }
                Column(
                    Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(gap),
                ) {
                    if (!dock) typeSelector()
                    if (!dock && !keyboardOpen) AmountDisplay(draft.expression, result, state.currency, draft.type, compact)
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
                    WalletPicker(draft.walletId, enabled = editable) { id -> onChange { it.copy(walletId = id) } }
                    if (draft.original == null && frequent.isNotEmpty()) {
                        Row(Modifier.horizontalScroll(rememberScrollState()),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(stringResource(R.string.transaction_frequent_categories),
                                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            frequent.forEach { category ->
                                FilterChip(selected = category.id == draft.categoryId, enabled = editable,
                                    onClick = { onChange { it.copy(categoryId = category.id) } },
                                    label = { Text(localizedCategoryName(category.name)) },
                                    modifier = Modifier.heightIn(min = 48.dp))
                            }
                        }
                    }
                    if (suggestion != null && suggestion.id != draft.categoryId) {
                        AssistChip(enabled = editable, onClick = { onChange { it.copy(categoryId = suggestion.id) } },
                            label = { Text(stringResource(R.string.transaction_suggestion, suggestion.emoji, localizedCategoryName(suggestion.name))) })
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val selected = categories.find { it.id == draft.categoryId }
                        LedgerPicker(
                            label = stringResource(R.string.transaction_category),
                            value = selected?.let { localizedCategoryName(it.name) } ?: stringResource(R.string.transaction_confirm),
                            options = categories, selected = selected, optionText = { localizedCategoryName(it.name) },
                            modifier = Modifier.weight(1f), enabled = editable,
                            selectedColorHex = selected?.colorHex, optionIcon = { CategoryOptionIcon(it) },
                        ) { category -> onChange { it.copy(categoryId = category.id) } }
                        LedgerPicker(
                            label = stringResource(R.string.transaction_payment),
                            value = draft.paymentMethod.label(), options = PaymentMethod.entries,
                            selected = draft.paymentMethod, optionText = { it.label() },
                            optionIcon = { OptionEmoji(it.emoji()) },
                            modifier = Modifier.weight(1f), enabled = editable,
                        ) { method -> onChange { it.copy(paymentMethod = method) } }
                    }
                    if (categories.isEmpty()) Text(stringResource(R.string.transaction_no_categories))
                    TransactionDateKeys(
                        date = Instant.ofEpochMilli(draft.timestamp).atZone(ZoneId.systemDefault())
                            .format(DateTimeFormatter.ofPattern("dd/MM/yyyy")),
                        enabled = editable, onDate = { showDatePicker = true }, onKey = pressKey,
                    )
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
                error?.let {
                    Text(it.text(), Modifier.shakeOnTrigger(1), color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium)
                }
                Button(onClick = onSave, enabled = editable && !aboveLimit && !state.isLoading && !state.loadFailed,
                    shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)) {
                    if (state.isMutating) CircularProgressIndicator(Modifier.size(18.dp), color = LocalContentColor.current, strokeWidth = 2.dp)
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
internal fun TransactionDateKeys(date: String, enabled: Boolean, onDate: () -> Unit, onKey: (String) -> Unit) {
    val style = MaterialTheme.typography.labelLarge
    val dateWidth = rememberTextMeasurer().measure(date, style, softWrap = false).size.width
    val dateButton: @Composable (Modifier) -> Unit = { modifier ->
        OutlinedButton(
            onClick = onDate, enabled = enabled, modifier = modifier.heightIn(min = 48.dp),
            shape = MaterialTheme.shapes.extraSmall, contentPadding = PaddingValues(4.dp),
        ) {
            Icon(Icons.Outlined.CalendarToday, stringResource(R.string.transaction_pick_date), Modifier.size(17.dp))
            Spacer(Modifier.width(6.dp))
            Text(date, style = style)
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val gap = 8.dp
        val keyWidth = 48.dp
        val dateMinWidth = with(LocalDensity.current) { dateWidth.toDp() } + 17.dp + 6.dp + 8.dp
        val stacked = maxWidth < dateMinWidth + (keyWidth + gap) * 3
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            if (stacked) dateButton(Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap),
                verticalAlignment = Alignment.CenterVertically) {
                if (!stacked) dateButton(Modifier.weight(1f))
                listOf("C", "00", ".").forEach { key ->
                    CalculatorKey(key, enabled, if (stacked) Modifier.weight(1f) else Modifier.width(keyWidth), onKey)
                }
            }
        }
    }
}

@Composable
private fun AmountDisplay(expression: String, result: Long?, currency: CurrencyOption, type: TransactionType, compact: Boolean) {
    val finance = MaterialTheme.financeColors
    val tint by animateColorAsState(
        if (type == TransactionType.INCOME) LedgerColors.Mint else LedgerColors.Apricot, label = "amountTint",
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
    Surface(
        Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
        color = finance.balanceGradientStart, contentColor = Color.White,
    ) {
        Column(
            Modifier.ledgerBackdrop(finance.balanceGradientStart, finance.heroGlow)
                .padding(horizontal = 10.dp, vertical = if (compact) 4.dp else 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(stringResource(R.string.transaction_amount_currency, currency.name),
                color = tint, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            Text(FinancialCalculator.display(expression).ifEmpty { "0" },
                modifier = Modifier.horizontalScroll(scroll).graphicsLayer { scaleX = pulse.value; scaleY = pulse.value },
                style = if (compact) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.ExtraBold, maxLines = 1)
            if (result != null) {
                Text("= " + MoneyFormatter.format(result, currency), color = tint,
                    style = MaterialTheme.typography.titleSmall)
            }
        }
    }
}
