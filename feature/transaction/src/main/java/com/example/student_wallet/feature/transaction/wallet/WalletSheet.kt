package com.example.student_wallet.feature.transaction.wallet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.*
import com.example.student_wallet.core.ui.components.ThousandsGroupingVisualTransformation
import com.example.student_wallet.feature.transaction.R
import com.example.student_wallet.feature.transaction.ui.*

@Composable
internal fun WalletError(error: WalletProblem?) {
    if (error == null) return
    Text(stringResource(when (error) {
        WalletProblem.INSUFFICIENT -> R.string.transaction_wallet_insufficient
        WalletProblem.DUPLICATE -> R.string.transaction_wallet_duplicate
        WalletProblem.IN_USE -> R.string.transaction_wallet_in_use
        WalletProblem.INVALID -> R.string.transaction_amount_out_of_range
        WalletProblem.CHANGED -> R.string.transaction_wallet_changed
    }), color = MaterialTheme.colorScheme.error, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
}

@Composable
private fun AmountField(label: Int, currency: CurrencyOption, text: String, enabled: Boolean, set: (String) -> Unit) {
    OutlinedTextField(
        value = text, onValueChange = { if (it.length <= 12 && it.all { c -> c in '0'..'9' }) set(it) },
        label = { Text(stringResource(label)) }, suffix = { Text(currency.symbol) },
        modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = enabled,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        visualTransformation = ThousandsGroupingVisualTransformation(currency),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WalletSheet(
    page: WalletForm, selected: Long, state: WalletState, currency: CurrencyOption, model: WalletViewModel,
    busy: Boolean, error: WalletProblem?, close: () -> Unit,
) {
    val choices = state.rows.filterNot { it.wallet.archived }.map { it.wallet }
    val initial = choices.find { it.id == selected } ?: Wallet()
    var source by rememberSaveable { mutableLongStateOf(selected) }
    var target by rememberSaveable { mutableLongStateOf(choices.firstOrNull { it.id != selected }?.id ?: 0) }
    var name by rememberSaveable { mutableStateOf(initial.name) }
    var kind by rememberSaveable { mutableStateOf(initial.kind) }
    var color by rememberSaveable { mutableIntStateOf(if (page == WalletForm.ADD) state.rows.size % 6 else initial.color) }
    var digits by rememberSaveable { mutableStateOf("") }
    var feeText by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    val amount = digits.toLongOrNull() ?: 0
    val fee = feeText.toLongOrNull() ?: 0
    val from = state.rows.find { it.wallet.id == source }
    val to = state.rows.find { it.wallet.id == target }
    val event = state.history.find { it.id == selected }
    val previous = from?.balance ?: 0
    val receiver = event?.let { e -> state.rows.find { it.wallet.id == e.target } }
    val sender = event?.let { e -> state.rows.find { it.wallet.id == e.source } }
    val canReverse = receiver != null && sender != null && !receiver.wallet.archived && !sender.wallet.archived &&
        event != null && event.reversedAt == null && receiver.balance >= event.amount
    val validTransfer = from != null && to != null && source != target && amount in 1..AmountPolicy.MAX_AMOUNT &&
        fee <= AmountPolicy.MAX_AMOUNT && previous >= amount + fee
    val ready = when (page) {
        WalletForm.ADD -> name.isNotBlank()
        WalletForm.EDIT -> initial.id != 0L && name.isNotBlank()
        WalletForm.ADJUST -> from != null && note.isNotBlank() && digits.isNotEmpty() && amount != previous
        WalletForm.TRANSFER -> validTransfer
        WalletForm.UNDO -> canReverse
    }
    fun money(value: Long) = MoneyFormatter.format(value, currency)
    val title = when (page) {
        WalletForm.ADD -> R.string.transaction_wallet_add
        WalletForm.EDIT -> R.string.transaction_edit_wallet
        WalletForm.TRANSFER -> R.string.transaction_wallet_transfer
        WalletForm.ADJUST -> R.string.transaction_wallet_adjust
        WalletForm.UNDO -> R.string.transaction_undo
    }
    val saving by rememberUpdatedState(busy)
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true, confirmValueChange = { !saving || it != SheetValue.Hidden },
    )) {
        Column(Modifier.padding(horizontal = 20.dp).imePadding().verticalScroll(rememberScrollState()).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SheetHeading(stringResource(title), !busy, close)
            when (page) {
                WalletForm.ADD, WalletForm.EDIT -> {
                    OutlinedTextField(value = name, onValueChange = { name = it.take(40) }, enabled = !busy,
                        label = { Text(stringResource(R.string.transaction_wallet_name)) },
                        placeholder = { Text(stringResource(R.string.transaction_wallet_primary)) },
                        modifier = Modifier.fillMaxWidth(), singleLine = true)
                    LedgerPicker(stringResource(R.string.transaction_wallet_kind), kind.label(), WalletKind.entries,
                        { it.label() }, kind, enabled = !busy, optionIcon = { Icon(it.icon(), null) }) { kind = it }
                    if (page == WalletForm.ADD) {
                        AmountField(R.string.transaction_wallet_opening, currency, digits, !busy) { digits = it }
                    }
                    val colorTitle = stringResource(R.string.transaction_wallet_color)
                    FlowRow {
                        walletPalette().forEachIndexed { index, tint ->
                            IconToggleButton(checked = color == index, onCheckedChange = { color = index },
                                enabled = !busy, modifier = Modifier.semantics { contentDescription = "$colorTitle ${index + 1}" }) {
                                Box(Modifier.size(32.dp).background(tint, CircleShape)) {
                                    if (color == index) Icon(Icons.Filled.Check, null, modifier = Modifier.padding(4.dp),
                                        tint = if (tint.luminance() > .18f) Color.Black else Color.White)
                                }
                            }
                        }
                    }
                }
                WalletForm.ADJUST, WalletForm.TRANSFER -> {
                    val transfer = page == WalletForm.TRANSFER
                    WalletPicker(source, !busy, stringResource(if (transfer) R.string.transaction_wallet_from
                        else R.string.transaction_wallet), choices) {
                        if (it == target) target = source
                        source = it
                    }
                    Text(stringResource(R.string.transaction_wallet_balance) + "  " + money(previous))
                    if (transfer) {
                        WalletPicker(target, !busy, stringResource(R.string.transaction_wallet_to),
                            choices.filterNot { it.id == source }) { target = it }
                    }
                    AmountField(if (transfer) R.string.transaction_amount else R.string.transaction_wallet_actual,
                        currency, digits, !busy) { digits = it }
                    if (transfer) AmountField(R.string.transaction_wallet_fee, currency, feeText, !busy) { feeText = it }
                    OutlinedTextField(value = note, onValueChange = { note = it.take(200) }, enabled = !busy,
                        label = { Text(stringResource(if (transfer) R.string.transaction_note else R.string.transaction_wallet_reason)) },
                        modifier = Modifier.fillMaxWidth(), maxLines = 3)
                    if (transfer) {
                        Text(stringResource(R.string.transaction_wallet_local), style = MaterialTheme.typography.bodySmall)
                        if (amount > AmountPolicy.MAX_AMOUNT || fee > AmountPolicy.MAX_AMOUNT) WalletError(WalletProblem.INVALID)
                        else if (amount > 0 && previous < amount + fee) WalletError(WalletProblem.INSUFFICIENT)
                        if (validTransfer) LedgerPanel {
                            Text(stringResource(R.string.transaction_wallet_after))
                            AmountLine(from.wallet.label(), money(previous - amount - fee))
                            AmountLine(to.wallet.label(), money(to.balance + amount))
                        }
                    } else if (digits.isNotEmpty()) {
                        Text(stringResource(R.string.transaction_wallet_delta) + "  " + money(amount - previous))
                    }
                }
                WalletForm.UNDO -> event?.let { item ->
                    val byId = state.rows.associateBy { it.wallet.id }
                    Text(byId[item.target]?.wallet?.label().orEmpty() + " → " + byId[item.source]?.wallet?.label().orEmpty())
                    MoneyText(money(item.amount), style = MaterialTheme.typography.headlineSmall)
                    if (canReverse) LedgerPanel {
                        Text(stringResource(R.string.transaction_wallet_after))
                        AmountLine(receiver.wallet.label(), money(receiver.balance - item.amount))
                        AmountLine(sender.wallet.label(), money(sender.balance + item.amount + item.fee))
                    } else WalletError(if (receiver != null && receiver.balance < item.amount) WalletProblem.INSUFFICIENT else WalletProblem.CHANGED)
                    if (item.fee > 0) Text(stringResource(R.string.transaction_wallet_fee) + "  +" + money(item.fee))
                    Text(stringResource(R.string.transaction_wallet_local))
                }
            }
            WalletError(error)
            Button(enabled = !busy && ready, modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp), onClick = {
                when (page) {
                    WalletForm.ADD, WalletForm.EDIT -> model.saveWallet(initial.copy(name = name, kind = kind, color = color,
                        opening = if (page == WalletForm.ADD) amount else initial.opening))
                    WalletForm.TRANSFER -> model.send(source, target, amount, fee, note)
                    WalletForm.ADJUST -> model.reconcile(source, previous, amount, note)
                    WalletForm.UNDO -> model.reverse(selected)
                }
            }) {
                if (busy) CircularProgressIndicator(Modifier.size(22.dp))
                else Text(stringResource(R.string.transaction_wallet_confirm))
            }
        }
    }
}
