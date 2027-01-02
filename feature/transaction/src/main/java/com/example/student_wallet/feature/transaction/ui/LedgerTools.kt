package com.example.student_wallet.feature.transaction.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import com.example.student_wallet.core.data.local.AppDatabase
import com.example.student_wallet.core.data.local.entity.LedgerPreset
import com.example.student_wallet.core.data.local.entity.toDomain
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.*
import com.example.student_wallet.core.domain.repository.TransactionEditor
import com.example.student_wallet.core.ui.locale.localizedCategoryName
import com.example.student_wallet.feature.transaction.R
import com.example.student_wallet.feature.transaction.TransactionFilter
import com.example.student_wallet.feature.transaction.TransactionUiState
import com.example.student_wallet.feature.transaction.search.LedgerSearch
import com.example.student_wallet.feature.transaction.search.filterSummary
import java.time.LocalDate
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.json.JSONObject
import org.koin.compose.viewmodel.koinViewModel

internal fun LedgerSearch.preset() = LedgerPreset(kind = "FILTER", payload = JSONObject()
    .put("text", text).put("type", type.name).put("from", from?.toString()).put("through", through?.toString())
    .put("min", minimum).put("max", maximum).put("payments", payments.map { it.name }.sorted().joinToString(","))
    .put("category", categoryId).put("wallet", walletId).toString())

internal fun LedgerPreset.filter() = with(JSONObject(payload)) {
    LedgerSearch(getString("text"), TransactionFilter.valueOf(getString("type")),
        optString("from").takeIf { it.isNotEmpty() }?.let(LocalDate::parse),
        optString("through").takeIf { it.isNotEmpty() }?.let(LocalDate::parse),
        opt("min")?.toString()?.toLong(), opt("max")?.toString()?.toLong(),
        getString("payments").split(',').filter { it.isNotEmpty() }.map { PaymentMethod.valueOf(it) }.toSet(),
        opt("category")?.toString()?.toLong(), opt("wallet")?.toString()?.toLong())
}

internal fun Transaction.template() = LedgerPreset(kind = "ENTRY", payload = JSONObject()
    .put("amount", amount).put("type", type.name).put("category", categoryId)
    .put("note", note).put("payment", paymentMethod.name).put("wallet", walletId).toString())

internal fun LedgerPreset.entry() = with(JSONObject(payload)) {
    Transaction(amount = getLong("amount"), type = TransactionType.valueOf(getString("type")),
        categoryId = getLong("category"), categoryName = "", categoryEmoji = "", note = getString("note"),
        paymentMethod = PaymentMethod.valueOf(getString("payment")), walletId = getLong("wallet"), timestampEpochMillis = 0)
}

internal class LedgerToolsViewModel(private val db: AppDatabase, private val editor: TransactionEditor) : ViewModel() {
    val presets = db.presetDao().observe().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    var busy by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    var updated by mutableIntStateOf(0)
        private set

    private fun write(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        failed = false
        viewModelScope.launch {
            try { action() }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { failed = true }
            finally { busy = false }
        }
    }

    fun save(preset: LedgerPreset) = write { db.presetDao().save(preset) }
    fun delete(preset: LedgerPreset) = write { db.presetDao().delete(preset) }

    fun recategorize(rows: List<Transaction>, category: Category) = write {
        db.withTransaction {
            require(rows.isNotEmpty() && rows.all { !it.isWalletFee && it.type == category.type })
            val latest = db.categoryDao().observeAll().first().single { it.id == category.id }.toDomain()
            check(latest.type == category.type)
            val current = rows.map { it.id }.chunked(500)
                .flatMap { db.transactionDao().findActiveByIds(it) }.associateBy { it.id }
            for (row in rows) {
                check(current[row.id]?.toDomain() == row)
                check(editor.update(row.copy(categoryId = latest.id, categoryName = latest.name, categoryEmoji = latest.emoji)))
            }
        }
        updated++
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LedgerTools(state: TransactionUiState, query: LedgerSearch, close: () -> Unit,
    search: (LedgerSearch) -> Unit, create: (Transaction) -> Unit, vm: LedgerToolsViewModel = koinViewModel()) {
    val presets by vm.presets.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf(emptyMap<Long, Transaction>()) }
    var category by remember { mutableStateOf<Category?>(null) }
    var confirm by remember { mutableStateOf(false) }
    val startingCount = remember { vm.updated }
    LaunchedEffect(vm.updated) { if (vm.updated != startingCount) close() }
    val rows = remember(state.visibleTransactions) { state.visibleTransactions.filterNot { it.isWalletFee } }
    val type = selected.values.firstOrNull()?.type
    val currency = state.currency
    val wallets = LocalWallets.current
    val saved = remember(presets) { presets.map { it.payload }.toSet() }
    val dismiss = { if (!vm.busy) close() }
    ModalBottomSheet(onDismissRequest = dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            SheetHeading(stringResource(R.string.plan_tools), !vm.busy, dismiss)
            LedgerSegments(listOf(R.string.plan_templates, R.string.plan_filters, R.string.plan_bulk)
                .map { stringResource(it) }, tab, !vm.busy) { tab = it }
            if (vm.failed) Text(stringResource(R.string.transaction_storage_failure), color = MaterialTheme.colorScheme.error)
            if (vm.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (tab == 2 && type != null) {
                val options = state.categories.filter { it.type == type }
                LedgerPicker(stringResource(R.string.transaction_category),
                    category?.let { localizedCategoryName(it.name) } ?: stringResource(R.string.transaction_confirm),
                    options, { localizedCategoryName(it.name) }, selected = category, enabled = !vm.busy) { category = it }
                Button(enabled = !vm.busy && category != null, onClick = { confirm = true }) {
                    Text(stringResource(R.string.transaction_save_changes) + " (" + selected.size + ")")
                }
            }
            LazyColumn(Modifier.weight(1f, fill = false), contentPadding = PaddingValues(vertical = 12.dp)) {
                if (tab == 2 || (tab == 1 && !query.active)) item {
                    Text(stringResource(if (tab == 2) R.string.transaction_bulk_hint else R.string.transaction_save_filter_hint),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (tab != 1 && rows.isEmpty()) item {
                    Text(stringResource(R.string.transaction_empty_body), Modifier.padding(vertical = 16.dp))
                }
                if (tab == 1) {
                    item {
                        Button(enabled = !vm.busy && query.active && query.preset().payload !in saved,
                            onClick = { vm.save(query.preset()) }) { Text(stringResource(R.string.plan_save_filter)) }
                    }
                }
                if (tab != 2) items(presets.filter { it.kind == if (tab == 0) "ENTRY" else "FILTER" }, key = { -it.id }) { preset ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (tab == 0) {
                            val tx = remember(preset) { runCatching { preset.entry() }.getOrNull() }
                            if (tx != null) {
                                val account = wallets.find { it.id == tx.walletId }
                                val name = state.categories.find { it.id == tx.categoryId }?.let { localizedCategoryName(it.name) }
                                TextButton(onClick = { create(tx) }, modifier = Modifier.weight(1f),
                                    enabled = !vm.busy && name != null && account?.archived == false) {
                                    Text(listOfNotNull(tx.note.take(36), name, account?.label(),
                                        MoneyFormatter.formatSigned(tx.amount, tx.type == TransactionType.INCOME, currency))
                                        .filter { it.isNotEmpty() }.joinToString(" · "))
                                }
                            }
                        } else {
                            val value = remember(preset) { runCatching { preset.filter() }.getOrNull() }
                            if (value != null) TextButton(onClick = { search(value) }, modifier = Modifier.weight(1f), enabled = !vm.busy) {
                                val label = when (value.type) {
                                    TransactionFilter.ALL -> R.string.transaction_all
                                    TransactionFilter.INCOME -> R.string.transaction_income
                                    TransactionFilter.EXPENSE -> R.string.transaction_expense
                                }
                                Text(listOf(stringResource(label), value.text, value.filterSummary(currency, state.categories))
                                    .filter { it.isNotBlank() }.joinToString(" · "))
                            }
                        }
                        TextButton(onClick = { vm.delete(preset) }, enabled = !vm.busy) { Text(stringResource(R.string.plan_remove)) }
                    }
                }
                if (tab != 1) {
                    item { HorizontalDivider() }
                    items(rows, key = { it.id }) { row ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            CategoryBadge(row.categoryEmoji)
                            Column(Modifier.weight(1f).padding(8.dp)) {
                                Text(row.note.ifBlank { localizedCategoryName(row.categoryName) }, maxLines = 2)
                                Text(Instant.ofEpochMilli(row.timestampEpochMillis).atZone(ZoneId.systemDefault()).toLocalDate().toString(),
                                    style = MaterialTheme.typography.bodySmall)
                                MoneyText(MoneyFormatter.formatSigned(row.amount, row.type == TransactionType.INCOME, currency),
                                    style = MaterialTheme.typography.labelLarge)
                            }
                            if (tab == 0) TextButton(onClick = { vm.save(row.template()) },
                                enabled = !vm.busy && row.template().payload !in saved) {
                                Text(stringResource(R.string.plan_pin))
                            } else {
                                val label = row.note.ifBlank { localizedCategoryName(row.categoryName) } + " · " +
                                    MoneyFormatter.formatSigned(row.amount, row.type == TransactionType.INCOME, currency)
                                Checkbox(checked = row.id in selected, enabled = !vm.busy && (type == null || type == row.type),
                                    modifier = Modifier.semantics { contentDescription = label },
                                    onCheckedChange = {
                                        selected = if (it) selected + (row.id to row) else selected - row.id
                                        if (selected.isEmpty()) category = null
                                    })
                            }
                        }
                    }
                }
            }
        }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false },
        title = { Text(stringResource(R.string.transaction_save_changes)) },
        text = { Column {
            Text(localizedCategoryName(requireNotNull(category).name), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.transaction_trends_record_count, selected.size))
            MoneyText(MoneyFormatter.format(selected.values.sumOf { it.amount }, currency))
        } },
        confirmButton = { TextButton(onClick = {
            confirm = false
            vm.recategorize(selected.values.toList(), requireNotNull(category))
        }) { Text(stringResource(R.string.transaction_confirm)) } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.transaction_cancel)) } })
}
