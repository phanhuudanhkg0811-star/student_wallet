package com.example.student_wallet.feature.transaction

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.ui.components.WalletOrnaments
import com.example.student_wallet.core.ui.motion.WalletMotion
import com.example.student_wallet.core.ui.theme.Student_walletTheme
import com.example.student_wallet.feature.transaction.recurring.RecurringSheet
import com.example.student_wallet.feature.transaction.search.LedgerRow
import com.example.student_wallet.feature.transaction.search.LedgerSearch
import com.example.student_wallet.feature.transaction.search.SearchBar
import com.example.student_wallet.feature.transaction.search.SearchFilterSheet
import com.example.student_wallet.feature.transaction.search.filterSummary
import com.example.student_wallet.feature.transaction.trends.MonthlyTrendsScreen
import com.example.student_wallet.feature.transaction.ui.LedgerSegments
import com.example.student_wallet.feature.transaction.ui.TransactionDetails
import com.example.student_wallet.feature.transaction.ui.TransactionEntrySheet
import com.example.student_wallet.feature.transaction.ui.resourceId
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.ceil
import kotlinx.coroutines.delay
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun TransactionScreen(
    modifier: Modifier = Modifier,
    openEntryRequest: Int = 0,
    isAppLocked: Boolean = false,
    viewModel: TransactionViewModel = koinViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val query by viewModel.search.collectAsStateWithLifecycle()
    var recurring by rememberSaveable { mutableStateOf(false) }
    var filtering by rememberSaveable { mutableStateOf(false) }
    var showTrends by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val resources = LocalResources.current
    LaunchedEffect(openEntryRequest) { viewModel.handleEntryRequest(openEntryRequest) }
    LaunchedEffect(viewModel, resources) {
        viewModel.messages.collect { snackbar.showSnackbar(resources.getString(it.resourceId())) }
    }
    val ledgerList = rememberLazyListState()
    BackHandler(enabled = showTrends && !isAppLocked && state.draft == null) { showTrends = false }
    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = {
            Column(Modifier.padding(bottom = 80.dp)) {
                state.pendingDeletions.lastOrNull()?.let { pending ->
                    UndoSnackbar(pending, state.currency, state.isMutating) { viewModel.undo(pending.transaction.id) }
                }
                SnackbarHost(snackbar)
            }
        },
    ) { padding ->
        AnimatedContent(
            targetState = showTrends, modifier = Modifier.padding(padding).fillMaxSize(),
            transitionSpec = {
                val direction = if (targetState) 1 else -1
                (fadeIn(tween(300)) + slideInHorizontally(tween(320)) { direction * it / 6 })
                    .togetherWith(fadeOut(tween(150)) + slideOutHorizontally(tween(180)) { -direction * it / 8 })
            }, label = "ledgerPage",
        ) { trends ->
            if (trends) {
                MonthlyTrendsScreen(onBack = { showTrends = false })
            } else {
                TransactionContent(
                    state = state, onCreate = viewModel::create, onSelect = viewModel::showDetails,
                    query = query, onSearch = viewModel::search, onFilters = { filtering = true }, onRetry = viewModel::retry,
                    onTrends = { showTrends = true }, listState = ledgerList, onRecurring = { recurring = true },
                )
            }
        }
    }
    // Sheets/dialogs own separate windows; dismiss their windows while the app lock is visible.
    // The draft stays in the ViewModel and can be resumed after unlocking.
    if (recurring && !showTrends && !isAppLocked && state.draft == null && state.selected == null) {
        RecurringSheet(state.categories, state.currency, onDismiss = { recurring = false })
    }
    if (filtering && !showTrends && !isAppLocked && state.draft == null && state.selected == null) {
        SearchFilterSheet(
            query, state.currency, state.transactions.maxOfOrNull { it.amount } ?: 0L, state.categories,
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
internal fun TransactionContent(
    state: TransactionUiState,
    onCreate: () -> Unit,
    onSelect: (Long) -> Unit,
    query: LedgerSearch,
    onSearch: (LedgerSearch) -> Unit,
    onFilters: () -> Unit,
    onRetry: () -> Unit,
    onTrends: () -> Unit,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    onRecurring: () -> Unit = {},
) {
    val pending = state.appliedSearch != query && !state.isLoading && !state.loadFailed
    val rows = if (pending) emptyList() else state.visibleTransactions
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val groups = remember(rows, zone) {
        rows.groupBy { Instant.ofEpochMilli(it.timestampEpochMillis).atZone(zone).toLocalDate() }
    }
    LazyColumn(
        modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 104.dp),
        state = listState,
    ) {
        item(key = "heading") {
            Row(Modifier.fillMaxWidth().padding(bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.transaction_title), style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(stringResource(R.string.transaction_heading), style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.ExtraBold)
                }
                FilledTonalButton(onClick = onTrends, shape = MaterialTheme.shapes.small) {
                    Icon(Icons.AutoMirrored.Outlined.TrendingUp, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.transaction_trends_tab))
                }
            }
        }
        item(key = "summary") {
            LedgerTotals(rows, state.currency, query.active, pending || state.isLoading || state.searchFailed || state.loadFailed)
        }
        item(key = "search") {
            Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SearchBar(query, onSearch, onFilters)
                LedgerSegments(
                    listOf(stringResource(R.string.transaction_all), stringResource(R.string.transaction_expense),
                        stringResource(R.string.transaction_income)),
                    selected = query.type.ordinal,
                ) { onSearch(query.copy(type = TransactionFilter.entries[it])) }
                if (query.hasFilters) {
                    Text(query.filterSummary(state.currency, state.categories), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary, modifier = Modifier.clickable(onClick = onFilters))
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (!pending && !state.isLoading && !state.searchFailed && !state.loadFailed) {
                        Text(pluralStringResource(R.plurals.transaction_count, rows.size, rows.size),
                            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                    }
                    Spacer(Modifier.weight(1f))
                    if (!query.active) {
                        TextButton(onClick = onRecurring) {
                            Icon(Icons.Rounded.Repeat, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.transaction_recurring_tab))
                        }
                    } else {
                        TextButton(onClick = { onSearch(LedgerSearch()) }) {
                            Text(stringResource(R.string.transaction_reset_search))
                        }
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
                groups.forEach { (date, transactions) ->
                    item(key = "date:$date") {
                        Text(when (date) {
                            today -> stringResource(R.string.transaction_today)
                            today.minusDays(1) -> stringResource(R.string.transaction_yesterday)
                            else -> date.format(DateTimeFormatter.ofPattern("EEEE, dd/MM/yyyy", Locale.forLanguageTag("vi-VN")))
                        }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(top = 14.dp, bottom = 8.dp))
                    }
                    itemsIndexed(transactions, key = { _, row -> row.id }) { index, transaction ->
                        LedgerRow(
                            transaction, state.currency, state.highlights, first = index == 0, last = index == transactions.lastIndex,
                            modifier = Modifier.animateItem(fadeInSpec = tween(260, delayMillis = index.coerceAtMost(4) * 35)),
                        ) { onSelect(transaction.id) }
                    }
                }
            }
        }
    }
}

@Composable
private fun LedgerTotals(rows: List<Transaction>, currency: CurrencyOption, filtered: Boolean, unavailable: Boolean) {
    val colors = MaterialTheme.colorScheme
    val totals = remember(rows) {
        rows.sumOf { if (it.type == TransactionType.INCOME) it.amount else 0L } to
            rows.sumOf { if (it.type == TransactionType.EXPENSE) it.amount else 0L }
    }
    Box(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
            .background(Brush.horizontalGradient(listOf(colors.primaryContainer, colors.secondaryContainer))),
    ) {
        WalletOrnaments(colors.primary.copy(alpha = .09f), Modifier.matchParentSize(),
            colors.primary.copy(alpha = .26f), animate = true)
        VerticalDivider(Modifier.matchParentSize().padding(vertical = 14.dp).wrapContentWidth(),
            color = colors.primary.copy(alpha = .18f))
        Row(Modifier.fillMaxWidth().padding(vertical = 14.dp)) {
            for (income in listOf(true, false)) {
                Column(Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(stringResource(when {
                        income && filtered -> R.string.transaction_matched_income
                        income -> R.string.transaction_total_income
                        filtered -> R.string.transaction_matched_expense
                        else -> R.string.transaction_total_expense
                    }), style = MaterialTheme.typography.labelMedium, color = colors.onSecondaryContainer)
                    val amount = if (income) totals.first else totals.second
                    val value = if (unavailable) "—" else MoneyFormatter.formatSigned(amount, income, currency)
                    AnimatedContent(value, transitionSpec = { WalletMotion.rollingNumberTransition() }, label = "total") {
                        Text(it, style = if (it.length > 12) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
                            color = if (income) colors.primary else colors.onSurface, fontWeight = FontWeight.ExtraBold)
                    }
                }
            }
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

@Preview(showBackground = true, widthDp = 360)
@Preview(showBackground = true, widthDp = 390, uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun TransactionScreenPreview() {
    val now = System.currentTimeMillis()
    val lunch = Transaction(1, 35_000, TransactionType.EXPENSE, 1, "Ăn uống", "🍜", "Cơm trưa", PaymentMethod.CASH, now)
    val rows = listOf(
        lunch,
        lunch.copy(id = 2, categoryName = "Di chuyển", categoryEmoji = "🚌", note = "Xe buýt", amount = 7_000),
        lunch.copy(id = 3, categoryName = "Trợ cấp / Lương", categoryEmoji = "💸", note = "Lương làm thêm",
            amount = 2_500_000, type = TransactionType.INCOME, timestampEpochMillis = now - 86_400_000),
    )
    Student_walletTheme {
        TransactionContent(TransactionUiState(isLoading = false, transactions = rows), {}, {}, LedgerSearch(), {}, {}, {}, {})
    }
}
