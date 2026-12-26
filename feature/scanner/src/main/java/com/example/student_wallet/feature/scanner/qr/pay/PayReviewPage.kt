package com.example.student_wallet.feature.scanner.qr.pay

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.payment.VietnamBanks
import com.example.student_wallet.feature.scanner.R
import com.example.student_wallet.feature.scanner.common.ui.PrivateAccount
import com.example.student_wallet.feature.scanner.common.ui.ScannerAction
import com.example.student_wallet.feature.scanner.common.ui.ScannerCard
import com.example.student_wallet.feature.scanner.common.ui.localizedScannerCategoryName
import com.example.student_wallet.feature.scanner.common.ui.sheetScroll

@Composable
internal fun PayReviewPage(state: PayUiState, session: PaySession, onIntent: (PayIntent) -> Unit, modifier: Modifier) {
    val bank = state.bank
    var choosing by rememberSaveable { mutableStateOf(false) }
    val kind = bank?.let { state.kinds[it.id] } ?: LaunchKind.MANUAL
    PayPage(
        modifier,
        actions = {
            if (state.failed) PayError()
            ScannerAction(
                when {
                    bank == null -> stringResource(R.string.scanner_pay_choose_bank)
                    kind == LaunchKind.MANUAL -> stringResource(R.string.scanner_pay_show_details)
                    else -> stringResource(R.string.scanner_pay_open_bank, bank.name)
                },
                enabled = !state.busy,
            ) { if (bank == null) choosing = true else onIntent(PayIntent.OpenBank) }
            if (bank != null && kind != LaunchKind.MANUAL) {
                TextButton(
                    onClick = { onIntent(PayIntent.EnterByHand) },
                    enabled = !state.busy,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    // Only the filled-in form goes through a website.
                    val label = if (kind == LaunchKind.PREFILLED) R.string.scanner_pay_by_hand else R.string.scanner_pay_show_details
                    Text(stringResource(label))
                }
            }
        },
    ) {
        PayAmountCard(session)
        ScannerCard {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                Row(
                    Modifier.fillMaxWidth().clickable(role = Role.Button) { choosing = true }.heightIn(min = 52.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    RowText(
                        stringResource(R.string.scanner_pay_from),
                        bank?.name ?: stringResource(R.string.scanner_pay_choose_bank),
                        Modifier.weight(1f),
                    )
                    Icon(Icons.Filled.ExpandMore, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                PayDetails(session, codeAdded = state.addCode)
            }
        }
        if (session.codeAllowed) {
            PaySwitch(
                title = stringResource(R.string.scanner_pay_add_code),
                text = stringResource(R.string.scanner_pay_add_code_text),
                checked = state.addCode,
            ) { onIntent(PayIntent.AddCode(it)) }
        } else if (session.content != null) {
            PayNote(stringResource(R.string.scanner_pay_content_kept))
        }
        if (state.canReconcile && state.addCode) {
            PaySwitch(
                title = stringResource(R.string.scanner_pay_auto),
                text = stringResource(R.string.scanner_pay_auto_text),
                checked = state.autoRecord,
            ) { onIntent(PayIntent.AutoRecord(it)) }
        }
        if (bank != null) {
            PayNote(
                when (kind) {
                    LaunchKind.PREFILLED -> stringResource(R.string.scanner_pay_disclosure_prefill)
                    LaunchKind.QR_IMAGE -> stringResource(R.string.scanner_pay_disclosure_image, bank.name)
                    LaunchKind.APP_ONLY -> stringResource(R.string.scanner_pay_disclosure_app)
                    LaunchKind.MANUAL ->
                        if (bank.id in state.installed) stringResource(R.string.scanner_pay_disclosure_manual)
                        else stringResource(R.string.scanner_pay_disclosure_missing, bank.name)
                },
            )
        }
        PayNote(stringResource(R.string.scanner_pay_check_name))
    }
    if (choosing) BankSheet(state, { choosing = false }) { onIntent(PayIntent.ChooseBank(it)) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BankSheet(state: PayUiState, onDismiss: () -> Unit, onChoose: (String) -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        BankChoices(state) { onChoose(it); onDismiss() }
    }
}

/** The bank used last comes first. */
@Composable
internal fun BankChoices(
    state: PayUiState,
    title: String = stringResource(R.string.scanner_pay_choose_bank),
    onCash: (() -> Unit)? = null,
    onChoose: (String) -> Unit,
) {
    // The order stays while the list is open, so a tap never moves the rows.
    val banks = remember {
        state.kinds.keys.mapNotNull(PayBanks::find).sortedByDescending { it.id == state.bank?.id }
    }
    Column {
        Text(
            title,
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp).semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
        )
        Column(Modifier.weight(1f, fill = false).sheetScroll().padding(horizontal = 16.dp)) {
            if (onCash != null) {
                Column(
                    Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onCash).heightIn(min = 60.dp).padding(vertical = 8.dp),
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(stringResource(R.string.scanner_payment_cash), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.scanner_pay_cash_text), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
            val here = banks.filter { it.id in state.installed }
            if (here.isNotEmpty()) {
                Text(
                    stringResource(R.string.scanner_pay_installed),
                    Modifier.padding(top = 4.dp).semantics { heading() },
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                here.forEach { bank -> BankRow(state, bank) { onChoose(bank.id) } }
            }
            var all by rememberSaveable { mutableStateOf(here.isEmpty()) }
            if (all) {
                (banks - here.toSet()).forEach { bank -> BankRow(state, bank) { onChoose(bank.id) } }
            } else {
                TextButton(onClick = { all = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.scanner_pay_show_all))
                }
            }
        }
    }
}

@Composable
private fun BankRow(state: PayUiState, bank: PayBank, onClick: () -> Unit) {
    val selected = bank.id == state.bank?.id
    Row(
        Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 60.dp).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(bank.name, style = MaterialTheme.typography.titleMedium)
            val labels = listOfNotNull(
                stringResource(
                    when (state.kinds[bank.id]) {
                        LaunchKind.PREFILLED -> R.string.scanner_pay_kind_prefill
                        LaunchKind.QR_IMAGE -> R.string.scanner_pay_kind_image
                        LaunchKind.APP_ONLY -> R.string.scanner_pay_kind_app
                        else -> if (bank.id in state.installed) R.string.scanner_pay_kind_manual else R.string.scanner_pay_kind_missing
                    },
                ),
                if (bank.id in state.reconcilable) stringResource(R.string.scanner_pay_kind_reconcile) else null,
            )
            Text(
                labels.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        RadioButton(selected, onClick = null)
    }
}

@Composable
internal fun PayAmountCard(session: PaySession) {
    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.primaryContainer,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                MoneyFormatter.format(session.amount),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
            )
            session.recipientName?.let {
                Text(it, style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.scanner_pay_name_unverified), style = MaterialTheme.typography.bodySmall)
            }
            if (session.bankBin.isNotEmpty()) {
                Text(
                    VietnamBanks.findByBin(session.bankBin)?.shortName ?: session.bankBin,
                    Modifier.padding(top = 6.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (session.accountNumber.isNotEmpty()) PrivateAccount(session.accountNumber)
        }
    }
}

@Composable
internal fun PayDetails(session: PaySession, codeAdded: Boolean = false) {
    val none = stringResource(R.string.scanner_pay_no_content)
    RowText(stringResource(R.string.scanner_pay_content), session.transferContent.ifEmpty { if (codeAdded) "SX••••••••" else none })
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    RowText(
        stringResource(R.string.scanner_form_category),
        "${session.categoryEmoji} ${localizedScannerCategoryName(session.categoryName)}",
    )
    if (session.note.isNotBlank()) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        RowText(stringResource(R.string.scanner_form_note), session.note)
    }
}

@Composable
internal fun RowText(label: String, value: String, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 44.dp).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(label, Modifier.weight(.42f), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, Modifier.weight(.58f), style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.End)
    }
}

@Composable
internal fun PaySwitch(title: String, text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    ScannerCard {
        Row(
            Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked, onCheckedChange = null)
        }
    }
}

@Composable
internal fun PayNote(text: String, warning: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = if (warning) colors.errorContainer else colors.secondaryContainer,
    ) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(if (warning) Icons.Filled.Warning else Icons.Filled.Info, null, Modifier.size(20.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
internal fun PayError() = Text(
    stringResource(R.string.scanner_pay_failed),
    Modifier.padding(bottom = 8.dp),
    color = MaterialTheme.colorScheme.error,
    style = MaterialTheme.typography.bodyMedium,
)
