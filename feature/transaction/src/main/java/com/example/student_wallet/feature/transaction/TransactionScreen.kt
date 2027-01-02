package com.example.student_wallet.feature.transaction

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.ui.locale.LocalAppLocale
import com.example.student_wallet.core.ui.motion.AnimatedEntrance
import com.example.student_wallet.core.ui.theme.Student_walletTheme
import com.example.student_wallet.feature.transaction.recurring.RecurringSheet
import com.example.student_wallet.feature.transaction.search.DayMarker
import com.example.student_wallet.feature.transaction.search.SwipeActions
import com.example.student_wallet.feature.transaction.search.LedgerRow
import com.example.student_wallet.feature.transaction.search.LedgerSearch
import com.example.student_wallet.feature.transaction.search.SearchBar
import com.example.student_wallet.feature.transaction.search.SearchFilterSheet
import com.example.student_wallet.feature.transaction.search.filterSummary
import com.example.student_wallet.feature.transaction.statement.ImportSheet
import com.example.student_wallet.feature.transaction.trends.MonthlyTrendsScreen
import com.example.student_wallet.feature.transaction.ui.LedgerColors
import com.example.student_wallet.feature.transaction.ui.LocalWallets
import com.example.student_wallet.feature.transaction.ui.LedgerNotice
import com.example.student_wallet.feature.transaction.ui.LedgerSegments
import com.example.student_wallet.feature.transaction.ui.LedgerSnackbar
import com.example.student_wallet.feature.transaction.ui.LedgerTotals
import com.example.student_wallet.feature.transaction.ui.EmptyLedgerNote
import com.example.student_wallet.feature.transaction.ui.LedgerFailure
import com.example.student_wallet.feature.transaction.ui.LoadingRows
import com.example.student_wallet.feature.transaction.ui.TransactionDetails
import com.example.student_wallet.feature.transaction.ui.TransactionEntrySheet
import com.example.student_wallet.feature.transaction.ui.resourceId
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.ceil
import kotlinx.coroutines.delay
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun TransactionScreen(
    modifier: Modifier = Modifier,
    openEntryRequest: Int = 0,
    isAppLocked: Boolean = false,
    pendingTransactionDetailId: Long? = null,
    onConsumeTransactionDetail: () -> Unit = {},
    viewModel: TransactionViewModel = koinViewModel(),
    onWallets: () -> Unit = {},
    assistant: @Composable () -> Unit = {},
) {
    val wallets = org.koin.compose.koinInject<com.example.student_wallet.core.data.repository.WalletRepository>()
    val accounts by wallets.wallets.collectAsStateWithLifecycle(emptyList())
    CompositionLocalProvider(LocalWallets provides accounts) {
        LedgerScreen(modifier, openEntryRequest, isAppLocked, pendingTransactionDetailId, onConsumeTransactionDetail,
            viewModel, onWallets, assistant)
    }
}

@Composable
private fun LedgerScreen(
    modifier: Modifier,
    openEntryRequest: Int,
    isAppLocked: Boolean,
    pendingTransactionDetailId: Long?,
    onConsumeTransactionDetail: () -> Unit,
    viewModel: TransactionViewModel,
    onWallets: () -> Unit,
    assistant: @Composable () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val query by viewModel.search.collectAsStateWithLifecycle()
    val history by viewModel.recentQueries.collectAsStateWithLifecycle()
    var deletion by remember { mutableStateOf<Transaction?>(null) }
    LaunchedEffect(isAppLocked) {
        if (isAppLocked) {
            viewModel.forgetQueries()
            deletion = null
        }
    }
    if (!isAppLocked) deletion?.let { row ->
        AlertDialog(onDismissRequest = { deletion = null },
            title = { Text(stringResource(R.string.transaction_delete_question)) },
            text = { Text(row.note.ifBlank { row.categoryName } + " · " + MoneyFormatter.format(row.amount, state.currency)) },
            confirmButton = {
                TextButton(enabled = !state.isMutating && row in state.transactions, onClick = {
                    deletion = null
                    viewModel.delete(row)
                }) { Text(stringResource(R.string.transaction_delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deletion = null }) { Text(stringResource(R.string.transaction_cancel)) } })
    }
    var recurring by rememberSaveable { mutableStateOf(false) }
    var importing by rememberSaveable { mutableStateOf(false) }
    var tools by rememberSaveable { mutableStateOf(false) }
    var filtering by rememberSaveable { mutableStateOf(false) }
    var showTrends by rememberSaveable { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val resources = LocalResources.current
    LaunchedEffect(openEntryRequest, pendingTransactionDetailId) {
        viewModel.handleEntryRequest(openEntryRequest, detailRequested = pendingTransactionDetailId != null)
    }
    LaunchedEffect(pendingTransactionDetailId, state.isLoading, state.draft != null, isAppLocked) {
        val targetId = pendingTransactionDetailId ?: return@LaunchedEffect
        if (state.isLoading || state.draft != null || isAppLocked) return@LaunchedEffect
        if (showTrends) showTrends = false
        if (state.transactions.any { it.id == targetId }) {
            viewModel.showDetails(targetId)
        }
        onConsumeTransactionDetail()
    }
    LaunchedEffect(viewModel, resources) {
        viewModel.messages.collect { message ->
            snackbar.showSnackbar(LedgerNotice(resources.getString(message.resourceId()),
                message == TransactionMessage.Created || message == TransactionMessage.Updated))
        }
    }
    val haptic = LocalHapticFeedback.current
    val ledgerList = rememberLazyListState()
    BackHandler(enabled = showTrends && !isAppLocked && state.draft == null) { showTrends = false }
    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (!isAppLocked) TransactionActionBar(
                assistant = assistant,
                enabled = !state.isMutating,
                onCreate = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    viewModel.create()
                },
            )
        },
        snackbarHost = {
            Column(Modifier.padding(bottom = 8.dp)) {
                state.pendingDeletions.lastOrNull()?.let { pending ->
                    UndoSnackbar(pending, state.currency, state.isMutating) { viewModel.undo(pending.transaction.id) }
                }
                SnackbarHost(snackbar) { LedgerSnackbar(it) }
            }
        },
    ) { padding ->
        AnimatedContent(
            targetState = showTrends, modifier = Modifier.padding(padding).fillMaxSize(),
            transitionSpec = {
                val direction = if (targetState) 1 else -1
                (fadeIn(tween(240)) + scaleIn(tween(300), initialScale = .97f) +
                    slideInHorizontally(tween(320)) { direction * it / 6 })
                    .togetherWith(fadeOut(tween(150)) + slideOutHorizontally(tween(180)) { -direction * it / 8 })
            }, label = "ledgerPage",
        ) { trends ->
            if (trends) {
                MonthlyTrendsScreen(onBack = { showTrends = false })
            } else {
                TransactionContent(
                    state = state, onCreate = viewModel::create,
                    onSelect = { viewModel.rememberQuery(query.text); viewModel.showDetails(it) },
                    history = history, submitQuery = viewModel::rememberQuery, clearHistory = viewModel::forgetQueries,
                    onEdit = viewModel::edit, requestDelete = { deletion = it },
                    query = query, onSearch = viewModel::search, onFilters = { filtering = true }, onRetry = viewModel::retry,
                    onWallets = onWallets, onTrends = { showTrends = true }, listState = ledgerList, onRecurring = { recurring = true },
                    onTools = { tools = true }, onImport = { importing = true }, onSearchFocus = viewModel::prepareSearch,
                )
            }
        }
    }
    // Sheets/dialogs own separate windows; dismiss their windows while the app lock is visible.
    // The draft stays in the ViewModel and can be resumed after unlocking.
    if (importing && !showTrends && !isAppLocked && state.draft == null && state.selected == null) {
        ImportSheet(state.currency, onDismiss = { importing = false })
    }
    if (recurring && !showTrends && !isAppLocked && state.draft == null && state.selected == null) {
        RecurringSheet(state.categories, state.currency, onDismiss = { recurring = false }, entries = state.transactions)
    }
    if (tools && !showTrends && !isAppLocked && state.draft == null && state.selected == null) {
        com.example.student_wallet.feature.transaction.ui.LedgerTools(state, query, { tools = false },
            { viewModel.search(it); tools = false }, { viewModel.createSimilar(it); tools = false })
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
        val originY = remember(transaction.id) {
            val info = ledgerList.layoutInfo
            val row = info.visibleItemsInfo.firstOrNull { it.key == transaction.id }
            if (row == null || info.viewportSize.height == 0) .5f
            else ((row.offset - info.viewportStartOffset + row.size / 2f) / info.viewportSize.height).coerceIn(0f, 1f)
        }
        TransactionDetails(
            transaction, state.currency, state.isMutating,
            categoryColorHex = state.categories.firstOrNull { it.id == transaction.categoryId }?.colorHex,
            onEdit = { viewModel.edit(transaction) }, onDelete = { viewModel.delete(transaction) },
            onCreateSimilar = { viewModel.createSimilar(transaction) },
            onDismiss = viewModel::closeDetails, originY = originY,
        )
    }
}

// Measured by Scaffold so the list, trends and undo never sit underneath the two actions.
@Composable
internal fun TransactionActionBar(
    assistant: @Composable () -> Unit,
    enabled: Boolean,
    onCreate: () -> Unit,
) {
    BoxWithConstraints(
        Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .padding(horizontal = 16.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        val barWidth = maxWidth.coerceAtMost(520.dp)
        Row(
            Modifier.width(barWidth),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The assistant may expand to show a budget notice. Keep room for at least the add icon.
            BoxWithConstraints(Modifier.weight(1f)) {
                val label = stringResource(R.string.transaction_add)
                val labelStyle = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                val textWidth = rememberTextMeasurer().measure(label, labelStyle, softWrap = false).size.width
                val showLabel = maxWidth >= with(LocalDensity.current) { textWidth.toDp() } + 48.dp
                Button(
                    onClick = onCreate, enabled = enabled, shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                    contentPadding = PaddingValues(8.dp),
                ) {
                    Icon(Icons.Filled.Add, if (showLabel) null else label)
                    if (showLabel) {
                        Spacer(Modifier.width(8.dp))
                        Text(label, style = labelStyle)
                    }
                }
            }
            Box(Modifier.widthIn(max = (barWidth - 68.dp).coerceAtLeast(0.dp))) { assistant() }
        }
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
    onImport: () -> Unit = {},
    onSearchFocus: () -> Unit = {},
    onTools: () -> Unit = {},
    onWallets: () -> Unit = {},
    history: List<String> = emptyList(),
    submitQuery: (String) -> Unit = {},
    clearHistory: () -> Unit = {},
    onEdit: (Transaction) -> Unit = {},
    requestDelete: (Transaction) -> Unit = {},
) {
    val pending = state.appliedSearch != query && !state.isLoading && !state.loadFailed
    val rows = if (pending) emptyList() else state.visibleTransactions
    val categoryColors = remember(state.categories) { state.categories.associate { it.id to it.colorHex } }
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val summary = state.summary?.takeIf { !pending && it.zone == zone }
        ?: remember(rows, zone) { LedgerSummary(rows, zone) }
    val groups = summary.groups
    val largeText = LocalDensity.current.fontScale > 1.2f
    val compactHeader = largeText || LocalWindowInfo.current.containerSize.width < with(LocalDensity.current) { 360.dp.roundToPx() }
    val appLocale = LocalAppLocale.current
    val dateHeaderFormatter = remember(appLocale) {
        DateTimeFormatter.ofPattern("EEEE, dd/MM/yyyy", appLocale)
    }
    LazyColumn(
        modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = if (largeText) 8.dp else 18.dp),
        state = listState,
    ) {
        item(key = "heading") {
            Row(Modifier.fillMaxWidth().padding(bottom = if (largeText) 8.dp else 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.transaction_title), style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(stringResource(R.string.transaction_heading), style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.ExtraBold)
                }
                FilledTonalIconButton(onClick = onWallets) {
                    Icon(Icons.Outlined.AccountBalanceWallet, stringResource(R.string.transaction_wallets))
                }
                if (compactHeader) {
                    FilledTonalIconButton(onClick = onTrends) {
                        Icon(Icons.AutoMirrored.Outlined.TrendingUp, stringResource(R.string.transaction_trends_tab))
                    }
                } else FilledTonalButton(onClick = onTrends, shape = MaterialTheme.shapes.small) {
                    Icon(Icons.AutoMirrored.Outlined.TrendingUp, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.transaction_trends_tab))
                }
            }
        }
        item(key = "summary") {
            LedgerTotals(rows, state.currency, query.active, pending || state.isLoading || state.searchFailed || state.loadFailed,
                summary.totals)
        }
        item(key = "search") {
            Column(
                Modifier.padding(top = if (largeText) 8.dp else 12.dp),
                verticalArrangement = Arrangement.spacedBy(if (largeText) 6.dp else 10.dp),
            ) {
                SearchBar(query, onSearch, onFilters, onSearchFocus, history, submitQuery, clearHistory)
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
                    IconButton(onClick = onTools, enabled = !pending && !state.isMutating) {
                        Icon(androidx.compose.material.icons.Icons.Outlined.Bookmarks, stringResource(R.string.plan_tools))
                    }
                    if (query.active) {
                        TextButton(onClick = { onSearch(LedgerSearch()) }) {
                            Text(stringResource(R.string.transaction_reset_search))
                        }
                    }
                }
                if (!query.active) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        FilledTonalButton(
                            onClick = onRecurring, shape = MaterialTheme.shapes.small,
                            modifier = Modifier.weight(.9f).heightIn(min = 48.dp),
                            contentPadding = PaddingValues(4.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            ),
                        ) {
                            Icon(Icons.Rounded.Repeat, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.transaction_recurring_tab))
                        }
                        FilledTonalButton(
                            onClick = onImport, enabled = !state.isMutating && state.pendingDeletions.isEmpty(),
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.weight(1.1f).heightIn(min = 48.dp),
                            contentPadding = PaddingValues(4.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                            ),
                        ) {
                            Icon(Icons.Outlined.UploadFile, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.transaction_import))
                        }
                    }
                    if (state.pendingDeletions.isNotEmpty()) {
                        Text(stringResource(R.string.transaction_wait_undo), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        when {
            state.isLoading || pending -> item(key = "loading") {
                LoadingRows()
            }
            state.loadFailed || state.searchFailed -> item(key = "error") {
                LedgerFailure(onRetry, if (state.searchFailed) R.string.transaction_search_failed else R.string.transaction_load_failed)
            }
            rows.isEmpty() -> item(key = "empty") {
                if (query.active) {
                    EmptyLedgerNote(R.string.transaction_no_results)
                } else AnimatedEntrance { EmptyTransactions(onCreate) }
            }
            else -> {
                groups.forEach { (date, transactions) ->
                    item(key = "date:$date") {
                        DayMarker(when (date) {
                            today -> stringResource(R.string.transaction_today)
                            today.minusDays(1) -> stringResource(R.string.transaction_yesterday)
                            else -> date.format(dateHeaderFormatter)
                        }, transactions, state.currency)
                    }
                    itemsIndexed(transactions, key = { _, row -> row.id }) { index, transaction ->
                        SwipeActions(
                            modifier = Modifier.animateItem(
                                fadeInSpec = tween(260, delayMillis = index.coerceAtMost(4) * 35),
                                placementSpec = tween(300), fadeOutSpec = tween(180),
                            ),
                            enabled = !transaction.isWalletFee && !state.isMutating,
                            edit = { onEdit(transaction) }, requestDelete = { requestDelete(transaction) },
                        ) {
                            LedgerRow(transaction, state.currency, state.highlights,
                                first = index == 0, last = index == transactions.lastIndex,
                                categoryColorHex = categoryColors[transaction.categoryId],
                            ) { onSelect(transaction.id) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyTransactions(onCreate: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(top = 16.dp).background(colors.surface, MaterialTheme.shapes.medium)
        .padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(72.dp).background(colors.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Filled.ReceiptLong, null, Modifier.size(38.dp).rotate(-10f), tint = colors.primary)
            Icon(Icons.Filled.Add, null, Modifier.align(Alignment.BottomEnd).size(26.dp)
                .background(Color(0xFFFFD2A4), CircleShape).padding(4.dp), tint = Color(0xFF643009))
        }
        Text(stringResource(R.string.transaction_empty_title),
            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text(stringResource(R.string.transaction_empty_body), style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
        Button(onClick = onCreate, shape = MaterialTheme.shapes.small) {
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
    val fraction by animateFloatAsState(remaining / 5f, tween(240), label = "undoTime")
    val accent by animateColorAsState(if (remaining <= 2) LedgerColors.Apricot else LedgerColors.Mint, label = "undoUrgency")
    Snackbar(
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
        containerColor = LedgerColors.Ink, contentColor = Color.White,
        action = {
            Button(
                onClick = onUndo, enabled = !busy && remaining > 0,
                contentPadding = PaddingValues(horizontal = 12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = LedgerColors.Ink),
            ) { Text(stringResource(R.string.transaction_undo), fontWeight = FontWeight.Bold) }
        },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CircularProgressIndicator(progress = { fraction }, modifier = Modifier.size(24.dp),
                color = accent, trackColor = Color.White.copy(alpha = .18f), strokeWidth = 3.dp)
            Text(pluralStringResource(R.plurals.transaction_deleted, remaining,
                MoneyFormatter.format(pending.transaction.amount, currency), remaining))
        }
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
