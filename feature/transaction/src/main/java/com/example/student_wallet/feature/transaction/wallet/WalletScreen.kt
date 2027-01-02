package com.example.student_wallet.feature.transaction.wallet

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.student_wallet.core.data.repository.WalletRepository
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.*
import com.example.student_wallet.feature.transaction.R
import com.example.student_wallet.feature.transaction.ui.*
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

@Composable
fun HomeWallets(currency: CurrencyOption, hidden: Boolean, onOpen: () -> Unit) {
    val repository: WalletRepository = koinInject()
    val rows by repository.balances.collectAsStateWithLifecycle(emptyList())
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        item {
            FilledTonalButton(onClick = onOpen, modifier = Modifier.heightIn(min = 48.dp)) {
                Icon(Icons.Outlined.AccountBalanceWallet, null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.transaction_wallets))
            }
        }
        items(rows.filterNot { it.wallet.archived }, key = { it.wallet.id }) { row ->
            OutlinedButton(onClick = onOpen, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(row.wallet.label() + " · " + if (hidden) "••••" else MoneyFormatter.format(row.balance, currency))
            }
        }
    }
}

internal enum class WalletForm { ADD, EDIT, TRANSFER, ADJUST, UNDO }

@Composable
fun WalletScreen(currency: CurrencyOption, locked: Boolean, onBack: () -> Unit) {
    val model: WalletViewModel = koinViewModel()
    val state by model.state.collectAsStateWithLifecycle()
    val busy by model.busy.collectAsStateWithLifecycle()
    val error by model.error.collectAsStateWithLifecycle()
    val completed by model.completed.collectAsStateWithLifecycle()
    var lastCompleted by rememberSaveable { mutableIntStateOf(completed) }
    var form by rememberSaveable { mutableStateOf<WalletForm?>(null) }
    var selected by rememberSaveable { mutableLongStateOf(0L) }
    var hidden by rememberSaveable { mutableStateOf(false) }
    var archiveId by rememberSaveable { mutableStateOf<Long?>(null) }
    var expanded by rememberSaveable { mutableStateOf<Long?>(null) }
    val active = state.rows.filterNot { it.wallet.archived }
    val archived = state.rows.filter { it.wallet.archived }
    val wallets = state.rows.associate { it.wallet.id to it.wallet }
    val positive = state.rows.sumOf { it.balance.coerceAtLeast(0) }
    val defaultId = active.find { it.wallet.isDefault }?.wallet?.id ?: 1L
    val money: (Long) -> String = { if (hidden) "••••••" else MoneyFormatter.format(it, currency) }
    val open: (WalletForm?, Long) -> Unit = { page, id ->
        if (!busy) {
            model.error.value = null
            selected = id
            form = page
        }
    }
    LaunchedEffect(completed) {
        if (completed != lastCompleted) {
            lastCompleted = completed
            form = null
        }
    }
    if (locked) return
    wallets[archiveId]?.takeUnless { it.archived || it.isDefault }?.let { wallet ->
        AlertDialog(onDismissRequest = { archiveId = null },
            title = { Text(wallet.label()) },
            text = { Text(stringResource(R.string.transaction_wallet_warning)) },
            confirmButton = { TextButton(enabled = !busy, onClick = { archiveId = null; model.setArchived(wallet) }) {
                Text(stringResource(R.string.transaction_wallet_archive))
            } },
            dismissButton = { TextButton(onClick = { archiveId = null }) { Text(stringResource(R.string.transaction_cancel)) } })
    }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { SheetHeading(stringResource(R.string.transaction_wallets), !busy, onBack) }
            FilledTonalIconButton(onClick = { open(WalletForm.ADD, 0) }, enabled = state.loaded && !busy) {
                Icon(Icons.Filled.Add, stringResource(R.string.transaction_wallet_add))
            }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (form == null) WalletError(error)
        if (state.failed) {
            LedgerFailure(model::retry)
        } else if (!state.loaded) {
            LedgerLoading()
        } else LazyColumn(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = 32.dp),
        ) {
            item {
                LedgerHero {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.transaction_wallet_total), Modifier.weight(1f))
                        IconButton(onClick = { hidden = !hidden }) {
                            Icon(if (hidden) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                stringResource(if (hidden) com.example.student_wallet.core.R.string.core_balance_show
                                    else com.example.student_wallet.core.R.string.core_balance_hide))
                        }
                    }
                    MoneyText(money(state.rows.sumOf { it.balance }), style = MaterialTheme.typography.headlineMedium)
                    Text(stringResource(R.string.transaction_wallet_total_hint), style = MaterialTheme.typography.bodySmall)
                    if (!hidden && state.trend.isNotEmpty()) {
                        AssetTrend(state.trend, money)
                    }
                }
            }
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (active.size > 1) {
                        Button(onClick = { open(WalletForm.TRANSFER, defaultId) }, enabled = !busy) {
                            Icon(Icons.Outlined.SwapHoriz, null)
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.transaction_wallet_transfer))
                        }
                    } else Button(onClick = { open(WalletForm.ADD, 0) }, enabled = !busy) {
                        Text(stringResource(R.string.transaction_wallet_add))
                    }
                    FilledTonalButton(onClick = { open(WalletForm.ADJUST, defaultId) }, enabled = !busy) {
                        Text(stringResource(R.string.transaction_wallet_adjust))
                    }
                }
                if (active.size < 2) Text(stringResource(R.string.transaction_wallet_second),
                    style = MaterialTheme.typography.bodySmall)
            }
            if (positive > 0 && !hidden) item {
                Text(stringResource(R.string.transaction_wallet_share), style = MaterialTheme.typography.labelLarge)
                Row(Modifier.padding(top = 8.dp).fillMaxWidth().height(10.dp).clip(CircleShape)) {
                    state.rows.filter { it.balance > 0 }.forEach { row ->
                        Box(Modifier.weight(row.balance.toFloat()).fillMaxHeight()
                            .background(walletPalette()[row.wallet.color.coerceIn(0, 5)]))
                    }
                }
            }
            items(active + archived, key = { "wallet-" + it.wallet.id }) { row ->
                val wallet = row.wallet
                val index = active.indexOf(row)
                if (wallet == archived.firstOrNull()?.wallet) {
                    Text(stringResource(R.string.transaction_wallet_archived), Modifier.padding(bottom = 8.dp))
                }
                LedgerPanel {
                    val accent = walletPalette()[wallet.color.coerceIn(0, 5)]
                    val isExpanded = expanded == wallet.id
                    Surface(onClick = { expanded = if (isExpanded) null else wallet.id }, color = Color.Transparent) {
                        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(wallet.kind.icon(), null, tint = accent, modifier = Modifier.size(44.dp)
                                .background(accent.copy(alpha = .12f), CircleShape).padding(10.dp))
                            Column(Modifier.weight(1f)) {
                                val percent = if (!hidden && positive > 0 && row.balance > 0)
                                    " · " + (100.0 * row.balance / positive).roundToInt() + "%" else ""
                                Text(wallet.label() + percent, style = MaterialTheme.typography.titleMedium)
                                MoneyText(money(row.balance))
                                if (wallet.isDefault) Text(stringResource(R.string.transaction_wallet_default),
                                    color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                            }
                            Icon(if (isExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null)
                        }
                    }
                    if (isExpanded) {
                        HorizontalDivider()
                        Text(wallet.kind.label() + " · " + stringResource(R.string.transaction_wallet_opening) + " " + money(wallet.opening))
                        AmountLine(stringResource(R.string.transaction_income), money(row.income))
                        AmountLine(stringResource(R.string.transaction_expense), money(row.expense))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (!wallet.archived) {
                                TextButton({ open(WalletForm.EDIT, wallet.id) }) { Text(stringResource(R.string.transaction_edit_wallet)) }
                                TextButton({ open(WalletForm.ADJUST, wallet.id) }) { Text(stringResource(R.string.transaction_wallet_adjust)) }
                                if (!wallet.isDefault) TextButton({ model.setDefault(wallet.id) }, enabled = !busy) {
                                    Text(stringResource(R.string.transaction_wallet_set_default))
                                }
                                if (index > 0) IconButton({ model.reorder(wallet.id, -1) }, enabled = !busy) {
                                    Icon(Icons.Filled.ArrowUpward, stringResource(R.string.transaction_wallet_up))
                                }
                                if (index < active.lastIndex) IconButton({ model.reorder(wallet.id, 1) }, enabled = !busy) {
                                    Icon(Icons.Filled.ArrowDownward, stringResource(R.string.transaction_wallet_down))
                                }
                            }
                            if (!wallet.isDefault) TextButton({
                                if (wallet.archived) model.setArchived(wallet) else archiveId = wallet.id
                            }, enabled = !busy) {
                                Text(stringResource(if (wallet.archived) R.string.transaction_wallet_restore else R.string.transaction_wallet_archive))
                            }
                        }
                    }
                }
            }
            item {
                Text(stringResource(R.string.transaction_wallet_history), style = MaterialTheme.typography.titleMedium)
                if (state.history.isEmpty()) EmptyLedgerNote(R.string.transaction_wallet_empty)
            }
            items(state.history, key = { "event-" + it.id }) { event ->
                LedgerPanel {
                    val from = wallets[event.source]?.label().orEmpty()
                    val to = wallets[event.target]?.label()
                    Text(if (to == null) from + " · " + stringResource(R.string.transaction_wallet_adjust)
                        else "$from → $to", fontWeight = FontWeight.Bold)
                    Text(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(event.timestamp)),
                        style = MaterialTheme.typography.bodySmall)
                    Text(money(event.amount), style = MaterialTheme.typography.titleMedium)
                    if (event.fee > 0) Text(stringResource(R.string.transaction_wallet_fee) + "  " + money(event.fee))
                    if (event.target == null) Text(money(event.previous) + " → " + money(event.previous + event.amount))
                    if (event.note.isNotBlank()) Text(event.note)
                    if (event.reversedAt != null) Text(stringResource(R.string.transaction_wallet_undone))
                    else if (event.target != null && (wallets[event.source]?.archived == true || wallets[event.target]?.archived == true)) {
                        Text(stringResource(R.string.transaction_undo_archived), style = MaterialTheme.typography.bodySmall)
                    } else if (event.target != null) TextButton({ open(WalletForm.UNDO, event.id) }, enabled = !busy) {
                        Icon(Icons.Outlined.History, null)
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.transaction_undo))
                    }
                }
            }
        }
    }
    if (state.loaded) form?.let { page ->
        WalletSheet(page, selected, state, currency, model, busy, error) { open(null, 0) }
    }
}

@Composable
private fun AssetTrend(values: List<Long>, money: (Long) -> String) {
    val low = values.min()
    val range = values.max() - low
    Canvas(Modifier.fillMaxWidth().height(48.dp).padding(vertical = 5.dp, horizontal = 4.dp)) {
        fun point(index: Int) = Offset(size.width * index / values.lastIndex,
            if (range == 0L) size.height / 2 else size.height * (1f - (values[index] - low).toFloat() / range))
        for (i in values.indices) {
            if (i > 0) drawLine(LedgerColors.Mint, point(i - 1), point(i), 2.dp.toPx())
            drawCircle(Color.White, 3.dp.toPx(), point(i))
        }
    }
    Text(stringResource(R.string.transaction_wallet_trend) + "  " + money(values.first()) + " → " + money(values.last()),
        style = MaterialTheme.typography.bodySmall)
}
