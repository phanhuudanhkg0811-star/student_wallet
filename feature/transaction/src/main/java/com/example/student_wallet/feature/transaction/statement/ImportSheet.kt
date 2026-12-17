package com.example.student_wallet.feature.transaction.statement

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.feature.transaction.R
import com.example.student_wallet.feature.transaction.ui.*
import java.time.Instant
import java.time.format.DateTimeFormatter
import org.koin.compose.viewmodel.koinViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ImportSheet(currency: CurrencyOption, onDismiss: () -> Unit, vm: ImportViewModel = koinViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::open) }
    val close = { if (!state.busy) { vm.reset(); onDismiss() } }
    ModalBottomSheet(
        onDismissRequest = close,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true,
            confirmValueChange = { it != SheetValue.Hidden || !state.busy }),
        containerColor = MaterialTheme.colorScheme.background,
    ) {
        ImportContent(state, currency, close, {
            picker.launch(arrayOf("text/*", "application/csv", "application/vnd.ms-excel",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "application/octet-stream"))
        }, vm::change, vm::save, vm::toggleDuplicate)
    }
}

@Composable
internal fun ImportContent(
    state: ImportState, currency: CurrencyOption, close: () -> Unit, pick: () -> Unit,
    change: (Mapping) -> Unit, save: () -> Unit, toggle: (Int) -> Unit = {},
) {
    val rows = state.rows
    val valid = remember(rows) { rows.count { it.issue == null } } + state.overrides.size
    val duplicates = remember(rows) { rows.count { it.issue == Issue.DUPLICATE } } - state.overrides.size
    val map = state.mapping
    val file = state.statement
    val mismatch = file?.reportCurrency?.let { it != currency.name } == true
    val dateFormat = remember { DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss") }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        SheetHeading(stringResource(R.string.transaction_import), !state.busy, close)
        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (state.waitingForUndo) Text(stringResource(R.string.transaction_wait_undo))
        if (state.failed) Text(
            stringResource(if (file == null) R.string.transaction_import_error else R.string.transaction_storage_failure),
            color = MaterialTheme.colorScheme.error,
        )
        LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(vertical = 12.dp)) {
            item {
                LedgerHero {
                    Icon(Icons.Outlined.UploadFile, null, Modifier.size(34.dp))
                    Text(stringResource(R.string.transaction_import_title), style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold)
                    Text(if (state.saved != null) pluralStringResource(R.plurals.transaction_import_done, state.saved, state.saved)
                        else stringResource(when {
                            file == null -> R.string.transaction_import_hint
                            mismatch -> R.string.transaction_import_currency
                            file.reportCurrency != null -> R.string.transaction_import_report
                            else -> R.string.transaction_import_rules
                        }))
                    FilledTonalButton(onClick = pick, enabled = !state.busy) {
                        Text(stringResource(R.string.transaction_import_pick))
                    }
                }
            }
            if (file != null && map != null && !mismatch) {
                if (file.reportCurrency == null) item {
                    LedgerPanel {
                        val columns = file.headers.indices.toList()
                        @Composable fun label(i: Int) = if (i < 0) stringResource(R.string.transaction_import_choose)
                            else "${i + 1} · ${file.headers[i].take(50)}"
                        val detected = remember(file) { file.mapping(emptyList()) }
                        val columnIcon: @Composable (Int) -> Unit = { column ->
                            LedgerBadge(when (column) {
                                -1 -> Icons.Outlined.Block
                                detected.date -> Icons.Outlined.CalendarToday
                                detected.amount -> Icons.Outlined.Payments
                                detected.note -> Icons.Outlined.Description
                                else -> Icons.Outlined.ViewColumn
                            })
                        }
                        LedgerPicker(stringResource(R.string.transaction_import_date), label(map.date),
                            columns, { label(it) }, selected = map.date,
                            optionIcon = columnIcon, enabled = !state.busy) { change(map.copy(date = it)) }
                        LedgerPicker(stringResource(R.string.transaction_amount), label(map.amount),
                            columns, { label(it) }, selected = map.amount,
                            optionIcon = columnIcon, enabled = !state.busy) { change(map.copy(amount = it, direction = file.directionFor(it))) }
                        val skip = stringResource(R.string.transaction_import_skip)
                        LedgerPicker(stringResource(R.string.transaction_note), if (map.note < 0) skip else label(map.note),
                            listOf(-1) + columns, { if (it < 0) skip else label(it) }, selected = map.note,
                            optionIcon = columnIcon, enabled = !state.busy) {
                            change(map.copy(note = it))
                        }
                        LedgerSegments(listOf(stringResource(R.string.transaction_import_signed),
                            stringResource(R.string.transaction_expense), stringResource(R.string.transaction_income)),
                            map.direction.ordinal, !state.busy) { change(map.copy(direction = Direction.entries[it])) }
                        if (map.direction == Direction.SIGNED) Text(stringResource(R.string.transaction_import_sign),
                            style = MaterialTheme.typography.bodySmall)
                        for (type in TransactionType.entries) {
                            val expense = type == TransactionType.EXPENSE
                            if (map.direction != Direction.SIGNED && expense != (map.direction == Direction.EXPENSE)) continue
                            val options = state.categories.filter { it.type == type }
                            val id = if (expense) map.expenseId else map.incomeId
                            val category = options.find { it.id == id }
                            LedgerPicker(type.label(), category?.name
                                ?: stringResource(R.string.transaction_confirm), options, { it.name },
                                selected = category, selectedColorHex = category?.colorHex,
                                optionIcon = { CategoryBadge(it.emoji, colorHex = it.colorHex) },
                                enabled = !state.busy) {
                                change(if (expense) map.copy(expenseId = it.id) else map.copy(incomeId = it.id))
                            }
                        }
                        if (!map.valid) Text(stringResource(R.string.transaction_import_mapping),
                            color = MaterialTheme.colorScheme.error)
                    }
                }
                items(rows, key = { it.number }) { row ->
                    LedgerPanel {
                        Text(stringResource(R.string.transaction_import_row, row.number),
                            style = MaterialTheme.typography.labelSmall)
                        row.transaction?.let { tx ->
                            val date = Instant.ofEpochMilli(tx.timestampEpochMillis).atZone(state.zone)
                            Text(tx.note.ifBlank { tx.categoryName }, maxLines = 3, fontWeight = FontWeight.Bold)
                            Text(date.format(dateFormat) + " · " + tx.categoryName + " · " + tx.paymentMethod.label())
                            if (tx.timestampEpochMillis > System.currentTimeMillis()) {
                                Text(stringResource(R.string.transaction_future), color = MaterialTheme.colorScheme.tertiary)
                            }
                            Text(MoneyFormatter.formatSigned(tx.amount, tx.type == TransactionType.INCOME, currency),
                                color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                        }
                        row.issue?.let {
                            Text(stringResource(when (it) {
                                Issue.NOTE -> R.string.transaction_import_long_note
                                Issue.DATE -> R.string.transaction_import_bad_date
                                Issue.AMOUNT -> R.string.transaction_amount_out_of_range
                                Issue.CATEGORY -> R.string.transaction_category_required
                                Issue.DUPLICATE -> R.string.transaction_import_duplicate
                            }), color = MaterialTheme.colorScheme.error)
                            if (it == Issue.DUPLICATE) {
                                FilterChip(selected = row.number in state.overrides, enabled = !state.busy,
                                    onClick = { toggle(row.number) },
                                    label = { Text(stringResource(R.string.transaction_import_keep)) })
                            }
                        }
                    }
                }
            }
        }
        if (map != null && !mismatch) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            AnimatedContent(
                targetState = listOf(valid, duplicates, rows.size - valid - duplicates),
                modifier = Modifier.padding(top = 10.dp, bottom = 4.dp),
                label = "importCounts",
            ) {
                Text(stringResource(R.string.transaction_import_summary, it[0], it[1], it[2]),
                    style = MaterialTheme.typography.labelLarge)
            }
            Button(onClick = save, enabled = valid > 0 && !state.busy, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.transaction_import_save, valid))
            }
        }
    }
}
