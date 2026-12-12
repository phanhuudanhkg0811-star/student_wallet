package com.example.student_wallet.feature.transaction

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.ui.components.MoneyText
import com.example.student_wallet.core.ui.components.TransactionRow
import com.example.student_wallet.core.ui.theme.Student_walletTheme
import com.example.student_wallet.feature.transaction.ui.TransactionEntrySheet
import com.example.student_wallet.feature.transaction.ui.label
import com.example.student_wallet.feature.transaction.ui.resourceId
import com.example.student_wallet.feature.transaction.trends.MonthlyTrendsScreen
import com.example.student_wallet.feature.transaction.search.LedgerSearch
import com.example.student_wallet.feature.transaction.search.SearchBar
import com.example.student_wallet.feature.transaction.search.SearchFilterSheet
import com.example.student_wallet.feature.transaction.search.SearchHit
import com.example.student_wallet.feature.transaction.search.filterSummary
import kotlinx.coroutines.delay
import org.koin.compose.viewmodel.koinViewModel
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.ceil

@Composable
fun TransactionScreen(
    modifier: Modifier = Modifier,
    openEntryRequest: Int = 0,
    isAppLocked: Boolean = false,
    viewModel: TransactionViewModel = koinViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val query by viewModel.search.collectAsStateWithLifecycle()
    var filtering by rememberSaveable { mutableStateOf(false) }
    var showTrends by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val resources = LocalResources.current
    LaunchedEffect(openEntryRequest) { viewModel.handleEntryRequest(openEntryRequest) }
    LaunchedEffect(viewModel, resources) {
        viewModel.messages.collect { snackbar.showSnackbar(resources.getString(it.resourceId())) }
    }
    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = {
            Column {
                state.pendingDeletions.lastOrNull()?.let { pending ->
                    UndoSnackbar(pending, state.currency, state.isMutating) { viewModel.undo(pending.transaction.id) }
                }
                SnackbarHost(snackbar)
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding)) {
            Row(Modifier.padding(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !showTrends, onClick = { showTrends = false },
                    label = { Text(stringResource(R.string.transaction_title)) })
                FilterChip(selected = showTrends, onClick = { showTrends = true },
                    label = { Text(stringResource(R.string.transaction_trends_tab)) })
            }
            if (showTrends) {
                MonthlyTrendsScreen(Modifier.weight(1f))
            } else {
                TransactionContent(
                    state = state, onCreate = viewModel::create, onSelect = viewModel::showDetails,
                    query = query, onSearch = viewModel::search, onFilters = { filtering = true }, onRetry = viewModel::retry,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
    // Sheets/dialogs own separate windows; dismiss their windows while the app lock is visible.
    // The draft stays in the ViewModel and can be resumed after unlocking.
    if (filtering && !showTrends && !isAppLocked && state.draft == null && state.selected == null) {
        SearchFilterSheet(
            query, state.currency, state.transactions.maxOfOrNull { it.amount } ?: 0L,
            onDismiss = { filtering = false },
            onApply = {
                viewModel.search(it)
                filtering = false
            },
        )
    }
    if (!isAppLocked && state.draft != null) {
        TransactionEntrySheet(state, viewModel::changeDraft, viewModel::key, viewModel::save, viewModel::dismissEditor)
    }
    state.selected?.takeUnless { isAppLocked }?.let { transaction ->
        TransactionDetails(
            transaction, state.currency, state.isMutating,
            onEdit = { viewModel.edit(transaction) }, onDelete = { viewModel.delete(transaction) },
            onDismiss = viewModel::closeDetails,
        )
    }
}

@Composable
private fun TransactionContent(
    state: TransactionUiState,
    onCreate: () -> Unit,
    onSelect: (Long) -> Unit,
    query: LedgerSearch,
    onSearch: (LedgerSearch) -> Unit,
    onFilters: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val pending = state.appliedSearch != query && !state.isLoading && !state.loadFailed
    val rows = if (pending) emptyList() else state.visibleTransactions
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val groups = remember(rows, zone) {
        rows.groupBy { Instant.ofEpochMilli(it.timestampEpochMillis).atZone(zone).toLocalDate() }
    }
    val detailsLabel = stringResource(R.string.transaction_details)
    LazyColumn(
        modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "search") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SearchBar(query, onSearch, onFilters)
                if (query.hasFilters) {
                    Text(query.filterSummary(state.currency), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary, modifier = Modifier.clickable(onClick = onFilters))
                }
            }
        }
        if (!pending && !state.searchFailed && !state.loadFailed) item(key = "summary") {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SummaryCard(
                    stringResource(if (query.active) R.string.transaction_matched_income else R.string.transaction_total_income),
                    remember(rows) { rows.sumOf { if (it.type == TransactionType.INCOME) it.amount else 0L } },
                    true, state.currency, Modifier.weight(1f),
                )
                SummaryCard(
                    stringResource(if (query.active) R.string.transaction_matched_expense else R.string.transaction_total_expense),
                    remember(rows) { rows.sumOf { if (it.type == TransactionType.EXPENSE) it.amount else 0L } },
                    false, state.currency, Modifier.weight(1f),
                )
            }
        }
        item(key = "filters") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TransactionFilter.entries.forEach { filter ->
                    FilterChip(selected = query.type == filter, onClick = { onSearch(query.copy(type = filter)) }, label = {
                        Text(stringResource(when (filter) {
                            TransactionFilter.ALL -> R.string.transaction_all
                            TransactionFilter.EXPENSE -> R.string.transaction_expense
                            TransactionFilter.INCOME -> R.string.transaction_income
                        }))
                    })
                }
                if (query.active) {
                    TextButton(onClick = { onSearch(LedgerSearch()) }) {
                        Text(stringResource(R.string.transaction_reset_search))
                    }
                }
            }
        }
        when {
            state.isLoading || pending -> item(key = "loading") {
                Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator()
                    Text(stringResource(R.string.transaction_loading))
                }
            }
            state.loadFailed || state.searchFailed -> item(key = "error") {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(stringResource(if (state.searchFailed) R.string.transaction_search_failed else R.string.transaction_load_failed))
                        OutlinedButton(onClick = onRetry) { Text(stringResource(R.string.transaction_retry)) }
                    }
                }
            }
            rows.isEmpty() -> item(key = "empty") {
                if (query.active) {
                    Text(stringResource(R.string.transaction_no_results), modifier = Modifier.padding(vertical = 20.dp))
                } else EmptyTransactions(onCreate)
            }
            else -> {
                item(key = "count") {
                    Text(pluralStringResource(R.plurals.transaction_count, rows.size, rows.size), style = MaterialTheme.typography.labelLarge)
                }
                groups.forEach { (date, transactions) ->
                    item(key = "date:$date") {
                        Text(when (date) {
                            today -> stringResource(R.string.transaction_today)
                            today.minusDays(1) -> stringResource(R.string.transaction_yesterday)
                            else -> date.format(DateTimeFormatter.ofPattern("EEEE, dd/MM/yyyy", Locale.forLanguageTag("vi-VN")))
                        }, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
                    }
                    items(transactions, key = { it.id }) { transaction ->
                        Surface(shape = MaterialTheme.shapes.large, tonalElevation = 1.dp, modifier = Modifier.fillMaxWidth()) {
                            if (state.highlights.isNotEmpty()) {
                                SearchHit(transaction, state.currency, state.highlights) { onSelect(transaction.id) }
                            } else TransactionRow(
                                emoji = transaction.categoryEmoji,
                                title = transaction.note.ifBlank { transaction.categoryName },
                                subtitle = "${transaction.categoryName} · ${transaction.paymentMethod.label()}",
                                amount = transaction.amount, isIncome = transaction.type == TransactionType.INCOME,
                                currency = state.currency,
                                modifier = Modifier.clickable(onClickLabel = detailsLabel) { onSelect(transaction.id) }
                                    .padding(horizontal = 14.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryCard(title: String, amount: Long, income: Boolean, currency: CurrencyOption, modifier: Modifier) {
    Surface(modifier, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            MoneyText(amount, currency = currency, isIncome = income, style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun EmptyTransactions(onCreate: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 36.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(Icons.AutoMirrored.Filled.ReceiptLong, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
        Text(stringResource(R.string.transaction_empty_title),
            style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.transaction_empty_body), style = MaterialTheme.typography.bodyMedium)
        Button(onClick = onCreate) {
            Icon(Icons.Filled.Add, null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.transaction_add))
        }
    }
}

@Composable
private fun UndoSnackbar(pending: PendingDeletion, currency: CurrencyOption, busy: Boolean, onUndo: () -> Unit) {
    var remaining by remember(pending) { mutableIntStateOf(5) }
    LaunchedEffect(pending) {
        while (true) {
            remaining = ceil((pending.expiresAt - System.nanoTime() / 1_000_000).coerceAtLeast(0) / 1000.0).toInt()
            if (remaining == 0) break
            delay(100)
        }
    }
    Snackbar(
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
        action = { TextButton(onClick = onUndo, enabled = !busy && remaining > 0) { Text(stringResource(R.string.transaction_undo)) } },
    ) {
        Text(pluralStringResource(R.plurals.transaction_deleted, remaining, MoneyFormatter.format(pending.transaction.amount, currency), remaining))
    }
}

@Composable
private fun TransactionDetails(
    transaction: Transaction,
    currency: CurrencyOption,
    busy: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.transaction_details)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                MoneyText(transaction.amount, currency = currency, isIncome = transaction.type == TransactionType.INCOME,
                    style = MaterialTheme.typography.headlineSmall)
                Text("${transaction.categoryEmoji} ${transaction.categoryName}")
                Text(transaction.paymentMethod.label())
                Text(Instant.ofEpochMilli(transaction.timestampEpochMillis).atZone(ZoneId.systemDefault())
                    .format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")))
                val noNote = stringResource(R.string.transaction_no_note)
                Text(transaction.note.ifBlank { noNote })
                if (transaction.receiptImagePath != null) Text(stringResource(R.string.transaction_receipt_attached))
            }
        },
        confirmButton = { TextButton(onClick = onEdit, enabled = !busy) { Text(stringResource(R.string.transaction_edit)) } },
        dismissButton = {
            Row {
                TextButton(onClick = onDelete, enabled = !busy) { Text(stringResource(R.string.transaction_delete), color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.transaction_close)) }
            }
        },
    )
}

@Preview(showBackground = true)
@Composable
private fun TransactionScreenPreview() {
    Student_walletTheme {
        TransactionContent(TransactionUiState(isLoading = false), {}, {}, LedgerSearch(), {}, {}, {})
    }
}
