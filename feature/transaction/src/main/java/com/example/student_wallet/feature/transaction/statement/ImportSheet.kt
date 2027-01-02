package com.example.student_wallet.feature.transaction.statement

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.data.local.entity.StatementBatch
import java.time.Instant
import java.time.format.DateTimeFormatter
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.ui.locale.localizedCategoryName
import com.example.student_wallet.feature.transaction.R
import com.example.student_wallet.feature.transaction.ui.*
import org.koin.compose.viewmodel.koinViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ImportSheet(currency: CurrencyOption, onDismiss: () -> Unit, vm: ImportViewModel = koinViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val batches by vm.batches.collectAsStateWithLifecycle()
    val default = LocalWallets.current.firstOrNull { it.isDefault }
    LaunchedEffect(default, state.walletId, state.busy) {
        if (default != null && state.walletId == 0L) vm.selectWallet(default.id)
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::open) }
    val isBusy by rememberUpdatedState(state.busy)
    val close = { if (!state.busy) { vm.reset(); onDismiss() } }
    ModalBottomSheet(
        onDismissRequest = close,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true,
            confirmValueChange = { it != SheetValue.Hidden || !isBusy }),
        containerColor = MaterialTheme.colorScheme.background,
    ) {
        ImportContent(state, currency, close, {
            picker.launch(arrayOf("text/*", "application/csv", "application/vnd.ms-excel",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "application/octet-stream"))
        }, vm::change, vm::save, vm::toggleDuplicate, vm::overrideCategory, vm::selectWallet, batches, vm::undo)
    }
}

@Composable
internal fun ImportContent(
    state: ImportState, currency: CurrencyOption, close: () -> Unit, pick: () -> Unit,
    change: (Mapping) -> Unit, save: () -> Unit, toggle: (Int) -> Unit = {},
    chooseCategory: (Int, Long) -> Unit = { _, _ -> },
    selectWallet: (Long) -> Unit = {},
    batches: List<StatementBatch> = emptyList(),
    undo: (StatementBatch) -> Unit = {},
) {
    var pending by remember(state.walletId) { mutableStateOf<StatementBatch?>(null) }
    pending?.let { batch ->
        AlertDialog(onDismissRequest = { pending = null },
            title = { Text(stringResource(R.string.plan_batches)) },
            text = { Text(stringResource(R.string.plan_undo_batch, batch.size)) },
            confirmButton = { TextButton(onClick = { pending = null; undo(batch) }) { Text(stringResource(R.string.transaction_undo)) } },
            dismissButton = { TextButton(onClick = { pending = null }) { Text(stringResource(R.string.transaction_cancel)) } })
    }
    val rows = state.rows
    val valid = remember(rows, state.overrides) {
        rows.count { it.issue == null || (it.issue == Issue.DUPLICATE && it.number in state.overrides) }
    }
    val duplicates = remember(rows, state.overrides) {
        rows.count { it.issue == Issue.DUPLICATE && it.number !in state.overrides }
    }
    val map = state.mapping
    val file = state.statement
    val mismatch = file?.reportCurrency?.let { it != currency.name } == true
    val delta = remember(file, rows) { file?.balanceDelta(rows) }
    val unbalanced = delta != null && delta != 0L
    var warning by remember(file, rows, state.walletId) { mutableStateOf(false) }
    if (warning && unbalanced) AlertDialog(
        onDismissRequest = { warning = false },
        icon = { Icon(Icons.Outlined.Warning, null, tint = MaterialTheme.colorScheme.error) },
        title = { Text(stringResource(R.string.transaction_wallet_delta) + " · " + MoneyFormatter.format(delta, currency)) },
        text = { Text(stringResource(R.string.transaction_balance_warning)) },
        confirmButton = { TextButton(enabled = !state.busy, onClick = { warning = false; save() }) {
            Text(stringResource(R.string.transaction_import_anyway))
        } },
        dismissButton = { TextButton(onClick = { warning = false }) {
            Text(stringResource(R.string.transaction_cancel))
        } },
    )
    val list = remember(file) { LazyListState() }
    var settings by remember(file) { mutableStateOf(map?.valid == false) }
    var filter by remember(file, map) { mutableStateOf(PreviewFilter.ALL) }
    var page by remember(rows, filter) { mutableIntStateOf(0) }
    // A duplicate stays in the review list after selection so the user can undo it.
    val filtered = remember(rows, filter) {
        when (filter) {
            PreviewFilter.ALL -> rows
            PreviewFilter.DUPLICATES -> rows.filter { it.issue == Issue.DUPLICATE }
            PreviewFilter.ERRORS -> rows.filter { it.issue != null && it.issue != Issue.DUPLICATE }
        }
    }
    val pages = (filtered.size + PAGE_SIZE - 1) / PAGE_SIZE
    val safePage = if (pages == 0) 0 else page.coerceIn(0, pages - 1)
    val offset = safePage * PAGE_SIZE
    val visibleRows = filtered.subList(offset, minOf(offset + PAGE_SIZE, filtered.size))
    Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = 16.dp)) {
        SheetHeading(stringResource(R.string.transaction_import), !state.busy, close)
        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (state.waitingForUndo) Text(stringResource(R.string.transaction_wait_undo))
        state.failure?.let { failure ->
            Text(
                stringResource(when (failure.failureKind) {
                    StatementImportFailureKind.FILE_ACCESS -> R.string.transaction_import_access_failure
                    StatementImportFailureKind.INVALID_FILE -> R.string.transaction_import_invalid_failure
                    StatementImportFailureKind.SAVE -> R.string.transaction_storage_failure
                    StatementImportFailureKind.UNEXPECTED -> if (file == null && batches.isNotEmpty()) R.string.plan_changed else R.string.transaction_import_unexpected_failure
                }),
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(10.dp),
            state = list, contentPadding = PaddingValues(vertical = 12.dp)) {
            item {
                ImportProgress(when {
                    state.saved != null -> 4
                    file == null && !state.busy -> 1
                    map?.valid != true || mismatch || settings -> 2
                    else -> 3
                })
                WalletPicker(state.walletId, enabled = !state.busy, onPick = selectWallet)
            }
            item {
                if (file != null && map?.valid == true && !mismatch) {
                    ImportTotals(rows, state.overrides, currency, !state.busy, pick)
                } else LedgerHero {
                    Icon(if (state.saved != null) Icons.Outlined.CheckCircle else Icons.Outlined.UploadFile, null, Modifier.size(34.dp))
                    Text(stringResource(R.string.transaction_import_title), style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold)
                    Text(if (state.saved != null) pluralStringResource(R.plurals.transaction_import_done, state.saved, state.saved)
                        else stringResource(when {
                            file == null -> R.string.plan_hint
                            mismatch -> R.string.transaction_import_currency
                            file.reportCurrency != null -> R.string.transaction_import_report
                            else -> R.string.transaction_import_rules
                        }))
                    FilledTonalButton(onClick = pick, enabled = !state.busy) {
                        Text(stringResource(R.string.transaction_import_pick))
                    }
                }
            }
            if (file == null && batches.any { it.walletId == state.walletId }) {
                item { Text(stringResource(R.string.plan_batches), style = MaterialTheme.typography.titleMedium) }
                items(batches.filter { it.walletId == state.walletId }, key = { "batch-${it.id}" }) { batch ->
                    LedgerPanel {
                        val date = Instant.ofEpochMilli(batch.created).atZone(state.zone).format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"))
                        Text(listOfNotNull(batch.bank, date).joinToString(" · "))
                        Text(pluralStringResource(R.plurals.transaction_import_done, batch.size, batch.size))
                        if (batch.undone) Text(stringResource(R.string.plan_undone))
                        else TextButton(enabled = !state.busy, onClick = { pending = batch }) { Text(stringResource(R.string.transaction_undo)) }
                    }
                }
            }
            if (file != null && map != null && !mismatch) {
                item {
                    if (file.reportCurrency != null) {
                        Text(stringResource(R.string.transaction_import_report), style = MaterialTheme.typography.bodySmall)
                    } else {
                        file.bank?.let { Text(it, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
                        if (map.valid && !settings) {
                            val columns = listOf(map.date, map.amount, map.credit, map.note)
                                .mapNotNull { file.headers.getOrNull(it) }.filter { it.isNotBlank() }
                            Text(stringResource(R.string.transaction_recognize) + " · " + columns.joinToString(" / "),
                                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                        }
                        if (file.opening != null || file.closing != null) {
                            LedgerPanel {
                                AmountLine(stringResource(R.string.transaction_opening),
                                    file.opening?.let { MoneyFormatter.format(it, currency) } ?: "—")
                                AmountLine(stringResource(R.string.transaction_closing),
                                    file.closing?.let { MoneyFormatter.format(it, currency) } ?: "—")
                                HorizontalDivider()
                                AmountLine(stringResource(R.string.transaction_wallet_delta),
                                    delta?.let { MoneyFormatter.format(it, currency) } ?: "—",
                                    if (unbalanced) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                                if (unbalanced) Text(stringResource(R.string.transaction_balance_warning),
                                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        FilledTonalButton(onClick = { settings = !settings }, enabled = map.valid && !state.busy,
                            modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.small) {
                            Text(
                                text = stringResource(R.string.transaction_import_settings),
                                modifier = Modifier.weight(1f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Icon(if (settings || !map.valid) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null)
                        }
                        if (settings || !map.valid) ImportMapping(file, map, state, change)
                    }
                }
                if (map.valid && !settings) {
                    item(key = "previewFilters") {
                        LedgerSegments(PreviewFilter.entries.map { stringResource(it.title) }, filter.ordinal) {
                            filter = PreviewFilter.entries[it]
                        }
                    }
                    if (filtered.isEmpty()) item {
                        Text(stringResource(R.string.transaction_import_no_rows), Modifier.padding(vertical = 12.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    items(visibleRows, key = { it.number }) { row ->
                        StatementRow(
                            row, currency, state.zone, row.number in state.overrides, !state.busy,
                            state.categories, toggle, chooseCategory,
                        )
                    }
                }
            }
        }
        if (map?.valid == true && !mismatch && settings && file?.reportCurrency == null) {
            Button(onClick = { settings = false; list.requestScrollToItem(0) }, enabled = !state.busy,
                modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.transaction_check_rows))
            }
        } else if (map?.valid == true && !mismatch) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            if (pages > 1) PreviewPager(page, pages) {
                page = it
                // The preview follows wallet, totals and the collapsed mapping card.
                list.requestScrollToItem(3)
            }
            AnimatedContent(
                targetState = listOf(valid, duplicates, rows.size - valid - duplicates),
                modifier = Modifier.padding(top = if (pages > 1) 0.dp else 8.dp, bottom = 4.dp),
                label = "importCounts",
            ) {
                Text(stringResource(R.string.transaction_import_summary, it[0], it[1], it[2]),
                    style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            }
            Button(onClick = { if (unbalanced) warning = true else save() }, enabled = valid > 0 && !state.busy, modifier = Modifier.fillMaxWidth()) {
                Text(if (state.failure?.recoveryAction == StatementImportRecoveryAction.RETRY_SAVE) {
                    stringResource(R.string.transaction_import_retry_save, valid)
                } else stringResource(R.string.transaction_import_save, valid))
            }
        }
    }
}

@Composable
internal fun ImportProgress(stage: Int) {
    val label = when (stage) {
        1 -> R.string.transaction_import_pick
        2 -> R.string.transaction_recognize
        3 -> R.string.transaction_check_rows
        else -> R.string.transaction_import_complete
    }
    Column(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("$stage / 4   ·   " + stringResource(label), style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary)
        LinearProgressIndicator(progress = { stage / 4f }, modifier = Modifier.fillMaxWidth(), drawStopIndicator = {})
    }
}

@Composable
private fun ImportMapping(file: Statement, map: Mapping, state: ImportState, change: (Mapping) -> Unit) {
    LedgerPanel {
        val columns = file.headers.indices.toList()
        @Composable fun label(i: Int) = if (i !in file.headers.indices) stringResource(R.string.transaction_import_choose)
            else "${i + 1} · ${file.headers[i].take(50)}"
        val detected = remember(file) { file.mapping(emptyList()) }
        val columnIcon: @Composable (Int) -> Unit = { column ->
            OptionEmoji(when (column) {
                -1 -> "⏭️"
                detected.date -> "📅"
                detected.amount -> "💰"
                detected.note -> "📝"
                else -> "📊"
            })
        }
        LedgerPicker(stringResource(R.string.transaction_import_date), label(map.date),
            columns, { label(it) }, selected = map.date,
            optionIcon = columnIcon, enabled = !state.busy) { change(map.copy(date = it)) }
        LedgerPicker(stringResource(if (map.credit >= 0) R.string.plan_debit else R.string.transaction_amount), label(map.amount),
            columns, { label(it) }, selected = map.amount,
            optionIcon = columnIcon, enabled = !state.busy) { change(map.copy(amount = it, direction = file.directionFor(it))) }
        val skip = stringResource(R.string.transaction_import_skip)
        LedgerPicker(stringResource(R.string.plan_credit), if (map.credit < 0) skip else label(map.credit),
            listOf(-1) + columns, { if (it < 0) skip else label(it) }, selected = map.credit,
            enabled = !state.busy) { change(map.copy(credit = it, direction = if (it >= 0) Direction.SIGNED else file.directionFor(map.amount))) }
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(stringResource(R.string.plan_suggest), Modifier.weight(1f))
            Switch(map.suggest, { change(map.copy(suggest = it)) }, enabled = !state.busy)
        }
        LedgerPicker(stringResource(R.string.transaction_note), if (map.note < 0) skip else label(map.note),
            listOf(-1) + columns, { if (it < 0) skip else label(it) }, selected = map.note,
            optionIcon = columnIcon, enabled = !state.busy) {
            change(map.copy(note = it))
        }
        if (map.credit < 0) LedgerSegments(listOf(stringResource(R.string.transaction_import_signed),
            stringResource(R.string.transaction_expense), stringResource(R.string.transaction_income)),
            map.direction.ordinal, !state.busy) { change(map.copy(direction = Direction.entries[it])) }
        if (map.credit < 0 && map.direction == Direction.SIGNED) Text(stringResource(R.string.transaction_import_sign),
            style = MaterialTheme.typography.bodySmall)
        for (type in TransactionType.entries) {
            val expense = type == TransactionType.EXPENSE
            if (map.credit < 0 && map.direction != Direction.SIGNED && expense != (map.direction == Direction.EXPENSE)) continue
            val options = state.categories.filter { it.type == type }
            val id = if (expense) map.expenseId else map.incomeId
            val category = options.find { it.id == id }
            LedgerPicker(type.label(), category?.let { localizedCategoryName(it.name) }
                ?: stringResource(R.string.transaction_confirm), options, { localizedCategoryName(it.name) },
                selected = category, selectedColorHex = category?.colorHex,
                optionIcon = { CategoryOptionIcon(it) },
                enabled = !state.busy) {
                change(if (expense) map.copy(expenseId = it.id) else map.copy(incomeId = it.id))
            }
        }
        if (!map.valid) Text(stringResource(R.string.transaction_import_mapping),
            color = MaterialTheme.colorScheme.error)
    }
}
