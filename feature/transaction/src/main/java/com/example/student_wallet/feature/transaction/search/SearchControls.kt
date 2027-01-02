package com.example.student_wallet.feature.transaction.search

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.ui.locale.localizedCategoryName
import com.example.student_wallet.feature.transaction.R
import com.example.student_wallet.feature.transaction.ui.CategoryOptionIcon
import com.example.student_wallet.feature.transaction.ui.LedgerPicker
import com.example.student_wallet.feature.transaction.ui.LocalWallets
import com.example.student_wallet.feature.transaction.ui.WalletFilter
import com.example.student_wallet.feature.transaction.ui.OptionEmoji
import com.example.student_wallet.feature.transaction.ui.SheetHeading
import com.example.student_wallet.feature.transaction.ui.emoji
import com.example.student_wallet.feature.transaction.ui.label
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.roundToLong

@Composable
internal fun SearchBar(
    query: LedgerSearch,
    onChange: (LedgerSearch) -> Unit,
    onFilters: () -> Unit,
    onFocus: () -> Unit = {},
    history: List<String> = emptyList(),
    submit: (String) -> Unit = {},
    clear: () -> Unit = {},
) {
    var focused by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedTextField(
            value = query.text,
            onValueChange = { onChange(query.copy(text = it.take(120))) },
            modifier = Modifier.weight(1f).onFocusChanged { focused = it.isFocused; if (focused) onFocus() },
            singleLine = true,
            placeholder = { Text(stringResource(R.string.transaction_search), maxLines = 1) },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            trailingIcon = if (query.text.isEmpty()) null else ({
                IconButton(onClick = { onChange(query.copy(text = "")) }) {
                    Icon(Icons.Default.Clear, stringResource(R.string.transaction_clear_search))
                }
            }),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { submit(query.text); focus.clearFocus() }),
            shape = MaterialTheme.shapes.small,
            colors = OutlinedTextFieldDefaults.colors(
                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                focusedContainerColor = MaterialTheme.colorScheme.surface,
            ),
        )
        OutlinedIconButton(
            modifier = Modifier.size(54.dp), shape = MaterialTheme.shapes.small,
            colors = IconButtonDefaults.outlinedIconButtonColors(
                containerColor = if (query.hasFilters) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                contentColor = if (query.hasFilters) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
            ),
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            onClick = {
                focus.clearFocus()
                onFilters()
            },
        ) {
            Icon(Icons.Default.Tune, stringResource(R.string.transaction_filters))
        }
    }
    if (focused && query.text.isBlank() && history.isNotEmpty()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.transaction_recent_queries), Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge)
            TextButton(onClick = clear) { Text(stringResource(R.string.transaction_clear_queries)) }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            history.forEach { term ->
                AssistChip(onClick = {
                    onChange(query.copy(text = term))
                    submit(term)
                    focus.clearFocus()
                }, label = { Text(term, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
                    modifier = Modifier.widthIn(max = 200.dp))
            }
        }
    }
}

private fun isQuickDate(from: LocalDate?, through: LocalDate?, today: LocalDate) =
    from == through && (from == null || from == today || from == today.minusDays(1))

private val dateFormat = DateTimeFormatter.ofPattern("dd/MM/yyyy")

@Composable
internal fun LedgerSearch.filterSummary(currency: CurrencyOption, categories: List<Category> = emptyList()): String {
    val parts = mutableListOf<String>()
    LocalWallets.current.find { it.id == walletId }?.let { parts += it.label() }
    categories.find { it.id == categoryId }?.let { parts += localizedCategoryName(it.name) }
    if (from != null && from == through) {
        parts += from.format(dateFormat)
    } else {
        from?.let { parts += stringResource(R.string.transaction_minimum, it.format(dateFormat)) }
        through?.let { parts += stringResource(R.string.transaction_maximum, it.format(dateFormat)) }
    }
    minimum?.let { parts += stringResource(R.string.transaction_minimum, MoneyFormatter.format(it, currency)) }
    maximum?.let { parts += stringResource(R.string.transaction_maximum, MoneyFormatter.format(it, currency)) }
    for (method in payments) parts += method.label()
    return parts.joinToString(" · ")
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun SearchFilterSheet(
    query: LedgerSearch,
    currency: CurrencyOption,
    largest: Long,
    categories: List<Category>,
    onDismiss: () -> Unit,
    onApply: (LedgerSearch) -> Unit,
) {
    var walletId by rememberSaveable { mutableStateOf(query.walletId) }
    var categoryId by rememberSaveable { mutableStateOf(query.categoryId) }
    var from by rememberSaveable { mutableStateOf(query.from) }
    var through by rememberSaveable { mutableStateOf(query.through) }
    var pickingStart by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var lower by rememberSaveable { mutableStateOf(query.minimum?.toString().orEmpty()) }
    var upper by rememberSaveable { mutableStateOf(query.maximum?.toString().orEmpty()) }
    var payments by rememberSaveable { mutableStateOf(query.payments.toList()) }
    val min = lower.toLongOrNull()
    val max = upper.toLongOrNull()
    val invalidDates = from?.let { startDate -> through?.isBefore(startDate) } == true
    val invalidAmounts = (lower.isNotEmpty() && min == null) || (upper.isNotEmpty() && max == null) ||
        (min != null && max != null && min > max)
    val ceiling = maxOf(1L, largest, query.maximum ?: 0L, query.minimum ?: 0L)
    val start = (min ?: 0L).coerceAtMost(ceiling)
    val end = (max ?: ceiling).coerceIn(start, ceiling)
    ModalBottomSheet(
        onDismissRequest = onDismiss, dragHandle = null, containerColor = MaterialTheme.colorScheme.background,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        var expanded by rememberSaveable {
            mutableStateOf(query.payments.isNotEmpty() || !isQuickDate(query.from, query.through, LocalDate.now()))
        }
        Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = 18.dp).padding(bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SheetHeading(stringResource(R.string.transaction_filters), onBack = onDismiss)
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                WalletFilter(walletId) { walletId = it }
                val all = stringResource(R.string.transaction_all)
                LedgerPicker(
                    label = stringResource(R.string.transaction_category),
                    value = categories.find { it.id == categoryId }?.let { localizedCategoryName(it.name) } ?: all,
                    options = listOf(null) + categories,
                    selected = categories.find { it.id == categoryId },
                    optionText = { it?.let { cat -> localizedCategoryName(cat.name) } ?: all },
                    selectedColorHex = categories.find { it.id == categoryId }?.colorHex,
                    optionIcon = { CategoryOptionIcon(it) },
                ) { categoryId = it?.id }
                Text(stringResource(R.string.transaction_period), style = MaterialTheme.typography.titleSmall)
                val today = LocalDate.now()
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(null, today, today.minusDays(1)).forEach { date ->
                        FilterChip(
                            selected = from == date && through == date,
                            onClick = {
                                from = date
                                through = date
                            },
                            label = { Text(stringResource(when (date) {
                                null -> R.string.transaction_all_dates
                                today -> R.string.transaction_today
                                else -> R.string.transaction_yesterday
                            })) },
                        )
                    }
                }
                Text(stringResource(R.string.transaction_amount), style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AmountLimit(lower, R.string.transaction_min_label, Modifier.weight(1f)) { lower = it }
                    AmountLimit(upper, R.string.transaction_max_label, Modifier.weight(1f)) { upper = it }
                }
                if (invalidAmounts) {
                    Text(stringResource(R.string.transaction_invalid_amounts), color = MaterialTheme.colorScheme.error)
                } else {
                    Text(
                        LedgerSearch(minimum = min, maximum = max)
                            .filterSummary(currency).ifEmpty { stringResource(R.string.transaction_all_amounts) },
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (invalidDates) Text(stringResource(R.string.transaction_invalid_dates), color = MaterialTheme.colorScheme.error)
                FilledTonalButton(
                    onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    shape = MaterialTheme.shapes.small,
                ) {
                    Icon(Icons.Default.Tune, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.transaction_advanced), modifier = Modifier.weight(1f))
                    val angle by animateFloatAsState(if (expanded) 180f else 0f, label = "advancedFilters")
                    Icon(Icons.Default.ExpandMore, null, Modifier.graphicsLayer { rotationZ = angle })
                }
                androidx.compose.animation.AnimatedVisibility(visible = expanded) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { pickingStart = true }, contentPadding = PaddingValues(4.dp), modifier = Modifier.weight(1f)) {
                                Text(from?.format(dateFormat) ?: stringResource(R.string.transaction_start_date))
                            }
                            OutlinedButton(onClick = { pickingStart = false }, contentPadding = PaddingValues(4.dp), modifier = Modifier.weight(1f)) {
                                Text(through?.format(dateFormat) ?: stringResource(R.string.transaction_end_date))
                            }
                        }
                        RangeSlider(
                            value = start.toFloat()..end.toFloat(),
                            valueRange = 0f..ceiling.toFloat(),
                            onValueChange = { range ->
                                if (range.start != start.toFloat()) {
                                    lower = range.start.roundToLong().takeIf { it > 0 }?.toString().orEmpty()
                                }
                                if (range.endInclusive != end.toFloat()) {
                                    upper = if (range.endInclusive >= ceiling.toFloat()) "" else range.endInclusive.roundToLong().toString()
                                }
                            },
                        )
                        Text(stringResource(R.string.transaction_payment), style = MaterialTheme.typography.titleSmall)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PaymentMethod.entries.forEach { method ->
                                FilterChip(
                                    selected = method in payments,
                                    onClick = { payments = if (method in payments) payments - method else payments + method },
                                    leadingIcon = { OptionEmoji(method.emoji()) },
                                    label = { Text(method.label()) },
                                )
                            }
                        }
                    }
                }
                if (!expanded && (payments.isNotEmpty() || !isQuickDate(from, through, today))) {
                    Text(LedgerSearch(from = from, through = through, payments = payments.toSet()).filterSummary(currency),
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
            }
            Button(
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp), enabled = !invalidDates && !invalidAmounts,
                onClick = {
                    onApply(query.copy(walletId = walletId, categoryId = categoryId, from = from, through = through,
                        minimum = min, maximum = max, payments = payments.toSet()))
                },
            ) { Text(stringResource(R.string.transaction_apply)) }
            TextButton(
                modifier = Modifier.fillMaxWidth(),
                onClick = { onApply(LedgerSearch(text = query.text, type = query.type)) },
            ) { Text(stringResource(R.string.transaction_clear_filters)) }
        }
    }
    pickingStart?.let { isStart ->
        val selected = if (isStart) from else through
        val picker = rememberDatePickerState(
            initialSelectedDateMillis = selected?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { pickingStart = null },
            confirmButton = {
                TextButton(onClick = {
                    val day = picker.selectedDateMillis?.let { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
                    if (isStart) from = day else through = day
                    pickingStart = null
                }) { Text(stringResource(R.string.transaction_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    if (isStart) from = null else through = null
                    pickingStart = null
                }) { Text(stringResource(R.string.transaction_clear_date)) }
            },
        ) { DatePicker(state = picker) }
    }
}

@Composable
private fun AmountLimit(value: String, label: Int, modifier: Modifier, onValue: (String) -> Unit) {
    OutlinedTextField(
        value = value, onValueChange = { if (it.length <= 19 && it.all { c -> c in '0'..'9' }) onValue(it) },
        singleLine = true, label = { Text(stringResource(label)) }, modifier = modifier,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
    )
}
