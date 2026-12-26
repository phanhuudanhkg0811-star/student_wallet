package com.example.student_wallet.feature.scanner.qr.pay

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.PriorityHigh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.feature.scanner.R
import com.example.student_wallet.feature.scanner.common.ui.DetailToggle
import com.example.student_wallet.feature.scanner.common.ui.ScannerAction
import com.example.student_wallet.feature.scanner.common.ui.ScannerCard

/** Shared by the waiting, unpaid and duplicate states, because late evidence can still arrive. */
@Composable
internal fun PayWaitingPage(
    state: PayUiState,
    session: PaySession,
    onIntent: (PayIntent) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier,
) {
    val found = state.found
    // Nothing is known yet, so the page simply asks.
    val asking = session.open && state.check.match == PayMatch.None
    val bank = PayBanks.find(session.bankId)?.name.orEmpty()
    PayPage(
        modifier,
        actions = {
            if (state.failed) PayError()
            when {
                asking -> {
                    ScannerAction(stringResource(R.string.scanner_pay_yes), !state.busy) { onIntent(PayIntent.Paid) }
                    OutlinedButton(
                        onClick = { onIntent(PayIntent.NotPaid) },
                        enabled = !state.busy,
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp).heightIn(min = 48.dp),
                    ) { Text(stringResource(R.string.scanner_pay_no)) }
                    if (session.launch != LaunchKind.MANUAL) {
                        TextButton(
                            onClick = { onIntent(PayIntent.Reopen) },
                            enabled = !state.busy,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                if (session.launch == LaunchKind.PREFILLED) stringResource(R.string.scanner_pay_use_image)
                                else stringResource(R.string.scanner_pay_reopen, bank),
                            )
                        }
                    }
                    if (state.hasEvidence) {
                        TextButton(
                            onClick = { onIntent(PayIntent.CheckAgain) },
                            enabled = !state.check.running,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(stringResource(R.string.scanner_pay_check_again)) }
                    }
                }
                session.status == PayStatus.DUPLICATE ->
                    ScannerAction(stringResource(R.string.scanner_action_done), onClick = onBack)
                found != null ->
                    ScannerAction(stringResource(R.string.scanner_pay_record_found), !state.busy) { onIntent(PayIntent.RecordFound) }
                session.status == PayStatus.NOT_PAID -> {
                    ScannerAction(stringResource(R.string.scanner_action_done), onClick = onBack)
                    TextButton(
                        onClick = { onIntent(PayIntent.Ask(PayQuestion.Retry)) },
                        enabled = !state.busy,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.scanner_pay_retry)) }
                }
                else -> {
                    if (state.hasEvidence) {
                        ScannerAction(stringResource(R.string.scanner_pay_check_again), !state.check.running) {
                            onIntent(PayIntent.CheckAgain)
                        }
                    }
                }
            }
            if (session.open && !asking) {
                OutlinedButton(
                    onClick = { onIntent(PayIntent.Ask(PayQuestion.Manual)) },
                    enabled = !state.busy,
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp).heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.scanner_pay_manual)) }
                TextButton(
                    onClick = { onIntent(PayIntent.Ask(PayQuestion.NotPaid)) },
                    enabled = !state.busy,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.scanner_pay_not_paid)) }
            }
        },
    ) {
        PayAmountCard(session)
        if (asking) PayingWith(state, session, bank) { onIntent(PayIntent.Ask(PayQuestion.Switch(it))) }
        when (session.status) {
            PayStatus.DUPLICATE -> PayNote(stringResource(R.string.scanner_pay_duplicate_text))
            PayStatus.NOT_PAID -> PayNote(
                stringResource(if (found == null) R.string.scanner_pay_closed_text else R.string.scanner_pay_closed_found_text),
                warning = found != null,
            )
            else -> {
                if (asking) PayAsk(session)
                if (asking && session.launch == LaunchKind.QR_IMAGE) PayNote(stringResource(R.string.scanner_pay_image_hint, bank))
                if (!asking || state.hasEvidence) PaySteps(state, session)
                if (asking && !state.hasEvidence) NoticeHint()
                if (!asking) PayNote(stringResource(R.string.scanner_pay_do_not_repeat), warning = true)
            }
        }
        if (session.launch == LaunchKind.PREFILLED || session.launch == LaunchKind.QR_IMAGE) {
            DetailToggle(stringResource(R.string.scanner_pay_transfer_details)) { CopyFields(session) }
        } else if (session.open) {
            ScannerCard { Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { CopyFields(session) } }
        }
        if (session.open && session.autoRecord) {
            PaySwitch(
                title = stringResource(R.string.scanner_pay_auto),
                text = stringResource(R.string.scanner_pay_auto_text),
                checked = state.autoRecord,
            ) { onIntent(PayIntent.AutoRecord(it)) }
        }
    }
}

/** Which app is used now, and the way to another one or to cash without starting over. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PayingWith(state: PayUiState, session: PaySession, bank: String, onSwitch: (bankId: String?) -> Unit) {
    var choosing by rememberSaveable(session.bankId) { mutableStateOf(false) }
    ScannerCard {
        Row(Modifier.padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.scanner_pay_using), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(bank, style = MaterialTheme.typography.titleMedium)
            }
            TextButton({ choosing = true }, enabled = !state.busy) { Text(stringResource(R.string.scanner_pay_change)) }
        }
    }
    if (!choosing) return
    ModalBottomSheet(
        onDismissRequest = { choosing = false },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        BankChoices(
            state.copy(kinds = state.kinds - session.bankId.orEmpty()),
            title = stringResource(R.string.scanner_pay_change),
            onCash = { choosing = false; onSwitch(null) },
        ) { choosing = false; onSwitch(it) }
    }
}

@Composable
private fun PayAsk(session: PaySession) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            stringResource(R.string.scanner_pay_ask_title, MoneyFormatter.format(session.amount)),
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
        )
        Text(
            stringResource(R.string.scanner_pay_ask_text),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Reading notifications is optional and needs a permission, so it is only offered. */
@Composable
private fun NoticeHint() {
    val context = LocalContext.current
    var show by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { show = true }) { Text(stringResource(R.string.scanner_pay_notice_link)) }
    if (!show) return
    AlertDialog(
        onDismissRequest = { show = false },
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(stringResource(R.string.scanner_pay_notice_link)) },
        text = { Text(stringResource(R.string.scanner_pay_notice_text)) },
        confirmButton = {
            TextButton(onClick = {
                show = false
                // Some phones hide this page. The steps in the text still work.
                runCatching { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
            }) { Text(stringResource(R.string.scanner_pay_notice_open)) }
        },
        dismissButton = { TextButton(onClick = { show = false }) { Text(stringResource(R.string.scanner_action_cancel)) } },
    )
}

private enum class StepLook { DONE, RUNNING, ATTENTION, OPEN }

/** Each line states one known fact. A step is only ticked after it really happened. */
@Composable
private fun PaySteps(state: PayUiState, session: PaySession) {
    val bank = PayBanks.find(session.bankId)?.name.orEmpty()
    val check = state.check
    ScannerCard {
        Column(Modifier.padding(16.dp)) {
            Step(StepLook.DONE, stringResource(R.string.scanner_pay_step_saved))
            if (session.launch == LaunchKind.MANUAL) {
                Step(StepLook.OPEN, stringResource(R.string.scanner_pay_step_by_hand, bank))
            } else {
                Step(StepLook.DONE, stringResource(R.string.scanner_pay_step_opened, bank))
            }
            val match = check.match
            val look = when {
                match is PayMatch.Found -> StepLook.DONE
                match is PayMatch.Review || check.offline -> StepLook.ATTENTION
                check.running -> StepLook.RUNNING
                else -> StepLook.OPEN
            }
            Step(
                look, debitTitle(state, match),
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                text = debitText(state, session, match),
            )
            Step(StepLook.OPEN, stringResource(R.string.scanner_pay_step_not_recorded), last = true)
        }
    }
}

@Composable
private fun debitTitle(state: PayUiState, match: PayMatch) = stringResource(
    when {
        match is PayMatch.Found -> R.string.scanner_pay_step_debit_found
        match is PayMatch.Review -> R.string.scanner_pay_step_debit_review
        state.check.offline -> R.string.scanner_pay_step_offline
        state.check.running -> R.string.scanner_pay_step_checking
        else -> R.string.scanner_pay_step_debit_none
    },
)

@Composable
private fun debitText(state: PayUiState, session: PaySession, match: PayMatch): String = when {
    match is PayMatch.Found && match.sure -> stringResource(R.string.scanner_pay_found_sepay, MoneyFormatter.format(session.amount))
    match is PayMatch.Found && match.signals.all { it.code != null } ->
        stringResource(R.string.scanner_pay_found_notice, MoneyFormatter.format(session.amount))
    match is PayMatch.Found -> stringResource(R.string.scanner_pay_found_similar, MoneyFormatter.format(session.amount))
    match is PayMatch.Review -> stringResource(
        when (match.reason) {
            ReviewReason.SEVERAL -> R.string.scanner_pay_review_several
            ReviewReason.AMOUNT -> R.string.scanner_pay_review_amount
            ReviewReason.TIME -> R.string.scanner_pay_review_time
            ReviewReason.BANK -> R.string.scanner_pay_review_bank
        },
    )
    state.check.offline -> stringResource(R.string.scanner_pay_offline_text)
    !state.hasEvidence -> stringResource(R.string.scanner_pay_no_evidence_text)
    state.windowOver -> stringResource(R.string.scanner_pay_window_over)
    else -> stringResource(R.string.scanner_pay_wait_text)
}

@Composable
private fun Step(look: StepLook, title: String, modifier: Modifier = Modifier, text: String? = null, last: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                when (look) {
                    StepLook.DONE -> Dot(colors.primary) { Icon(Icons.Filled.Check, null, Modifier.size(16.dp), tint = colors.onPrimary) }
                    StepLook.ATTENTION -> Dot(colors.error) { Icon(Icons.Filled.PriorityHigh, null, Modifier.size(16.dp), tint = colors.onError) }
                    StepLook.RUNNING -> CircularProgressIndicator(
                        Modifier.size(20.dp).clearAndSetSemantics { }, strokeWidth = 2.dp,
                    )
                    StepLook.OPEN -> Box(Modifier.size(20.dp).border(2.dp, colors.outline, CircleShape))
                }
            }
            if (!last) Box(Modifier.width(2.dp).weight(1f).background(colors.outlineVariant))
        }
        Column(Modifier.weight(1f).padding(bottom = if (last) 0.dp else 16.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (text != null) Text(text, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun Dot(color: androidx.compose.ui.graphics.Color, content: @Composable () -> Unit) =
    Box(Modifier.size(24.dp).background(color, CircleShape), contentAlignment = Alignment.Center) { content() }

@Composable
private fun CopyFields(session: PaySession) {
    if (session.accountNumber.isNotEmpty()) {
        CopyField(stringResource(R.string.scanner_field_account_number), session.accountNumber)
    }
    CopyField(stringResource(R.string.scanner_field_amount), session.amount.toString(), MoneyFormatter.format(session.amount))
    if (session.transferContent.isNotEmpty()) {
        CopyField(stringResource(R.string.scanner_pay_content), session.transferContent)
    }
}

@Composable
private fun CopyField(label: String, value: String, shown: String = value) {
    val context = LocalContext.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        RowText(label, shown, Modifier.weight(1f))
        IconButton(onClick = {
            context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(label, value))
        }) {
            Icon(
                Icons.Filled.ContentCopy,
                stringResource(R.string.scanner_cd_copy_field, label.lowercase()),
                Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}
