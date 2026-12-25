package com.example.student_wallet.feature.scanner.debt

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.payment.PaymentInboxState
import com.example.student_wallet.feature.scanner.R
import com.example.student_wallet.feature.scanner.common.form.DraftDates
import com.example.student_wallet.feature.scanner.common.ui.ScannerAction
import com.example.student_wallet.feature.scanner.common.ui.ScannerCard
import com.example.student_wallet.feature.scanner.common.ui.maskedAccount
import com.example.student_wallet.feature.scanner.common.ui.sheetScroll
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Calendar days, so a code from last night has waited one day this morning. */
internal fun RepaymentRequest.daysWaiting(today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): Long =
    ChronoUnit.DAYS.between(createdAtEpochMillis.day(zone), today).coerceAtLeast(0)

private fun Long.day(zone: ZoneId) = Instant.ofEpochMilli(this).atZone(zone).toLocalDate()

@Composable
internal fun RepaymentRequest.waitingText(): String {
    val days = daysWaiting()
    val asked = askedAtEpochMillis?.day(ZoneId.systemDefault()) == LocalDate.now()
    return when {
        asked && askedVia != null -> stringResource(R.string.scanner_ask_opened_today, askedVia)
        asked -> stringResource(R.string.scanner_ask_shared_today)
        days > 0 -> stringResource(R.string.scanner_ask_waiting, days.toInt())
        else -> stringResource(R.string.scanner_ask_not_sent)
    }
}

@Composable
internal fun DebtListPage(
    state: DebtUiState,
    onIntent: (DebtIntent) -> Unit,
    onAsk: (RepaymentRequest) -> Unit,
    modifier: Modifier = Modifier,
) {
    val requests = if (state.tab == DebtTab.UNPAID) state.unpaid else state.paid
    val groups = requests.groupBy { it.content.trim() }.toList()
    val busy = state.isSaving || state.isAttaching
    LazyColumn(modifier, contentPadding = PaddingValues(16.dp)) {
        item(key = "summary") {
            Column(Modifier.padding(horizontal = 4.dp)) {
                Text(stringResource(R.string.scanner_debt_unpaid_heading), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(MoneyFormatter.format(state.unpaidTotal), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
                val people = state.unpaid.distinctBy { it.debtorName.lowercase() }.size
                Text(
                    if (people > 0) stringResource(R.string.scanner_ask_people, people) else stringResource(R.string.scanner_ask_all_paid),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item(key = "actions") {
            Box(Modifier.padding(top = 16.dp)) {
                if (state.account == null) {
                    ScannerAction(stringResource(R.string.scanner_debt_action_setup_account)) { onIntent(DebtIntent.EditAccount) }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button({ onIntent(DebtIntent.NewRequest) }, Modifier.weight(1f).heightIn(min = 50.dp)) {
                            Text(stringResource(R.string.scanner_ask_new), style = MaterialTheme.typography.titleMedium)
                        }
                        OutlinedButton({ onIntent(DebtIntent.OpenMyCode) }, Modifier.weight(1f).heightIn(min = 50.dp)) {
                            Text(stringResource(R.string.scanner_ask_my), style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
            }
        }
        item(key = "tabs") {
            FlowRow(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = state.tab == DebtTab.UNPAID,
                    onClick = { onIntent(DebtIntent.SelectTab(DebtTab.UNPAID)) },
                    label = { Text(stringResource(R.string.scanner_debt_tab_unpaid, state.unpaid.size)) },
                )
                FilterChip(
                    selected = state.tab == DebtTab.PAID,
                    onClick = { onIntent(DebtIntent.SelectTab(DebtTab.PAID)) },
                    label = { Text(stringResource(R.string.scanner_debt_tab_paid, state.paid.size)) },
                )
            }
        }
        if (groups.isEmpty()) {
            item(key = "empty") {
                Text(
                    stringResource(if (state.tab == DebtTab.UNPAID) R.string.scanner_debt_empty_unpaid else R.string.scanner_debt_empty_paid),
                    Modifier.padding(vertical = 24.dp, horizontal = 4.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(groups, key = { (reason, _) -> "${state.tab}_$reason" }) { (reason, rows) ->
            Column(Modifier.padding(top = 16.dp)) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        reason.ifEmpty { stringResource(R.string.scanner_ask_other_group) },
                        Modifier.weight(1f).semantics { heading() },
                        style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Text(MoneyFormatter.format(rows.sumOf { it.amount }), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                ScannerCard {
                    rows.forEachIndexed { index, request ->
                        if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        RequestRow(request, request.review(state.inbox), busy, onIntent) { onAsk(request) }
                    }
                }
            }
        }
    }
}

@Composable
internal fun PersonMark(name: String) {
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
        Box(Modifier.size(38.dp), contentAlignment = Alignment.Center) {
            Text(name.take(1).uppercase(), style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun RequestRow(
    request: RepaymentRequest,
    review: DebtReview,
    busy: Boolean,
    onIntent: (DebtIntent) -> Unit,
    onAsk: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.clickable(role = Role.Button) { onIntent(DebtIntent.OpenRequest(request.id)) }
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PersonMark(request.debtorName)
            Column(Modifier.weight(1f)) {
                Text(request.debtorName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val paidAt = request.paidAtEpochMillis
                Text(
                    when {
                        paidAt != null -> stringResource(R.string.scanner_debt_paid_date, DraftDates.format(paidAt))
                            .let { if (request.receiptPath == null) it else stringResource(R.string.scanner_debt_status_with_receipt, it) }
                        review.matched -> stringResource(R.string.scanner_ask_bank_match)
                        review.hasEvidence -> review.label
                        else -> request.waitingText()
                    },
                    color = when {
                        paidAt != null || !review.hasEvidence -> colors.onSurfaceVariant
                        review.requiresCheck -> colors.error
                        else -> colors.primary
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Text(MoneyFormatter.format(request.amount), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
        if (request.isPaid) return@Column
        FlowRow(Modifier.padding(start = 50.dp, top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val received = { onIntent(DebtIntent.Receive(request.id)) }
            val tall = Modifier.heightIn(min = 44.dp)
            when {
                review.requiresCheck -> OutlinedButton(received, tall, !busy) { Text(stringResource(R.string.scanner_ask_check)) }
                review.matched -> Button(received, tall, !busy) { Text(stringResource(R.string.scanner_ask_received)) }
                else -> {
                    OutlinedButton(onAsk, tall, !busy) {
                        Text(stringResource(if (request.wasAsked) R.string.scanner_ask_remind else R.string.scanner_ask_send))
                    }
                    OutlinedButton(received, tall, !busy) { Text(stringResource(R.string.scanner_ask_received)) }
                }
            }
        }
    }
}

/** A code from an earlier day was sent some way, even when this app was not used for it. */
internal val RepaymentRequest.wasAsked: Boolean get() = askedAtEpochMillis != null || daysWaiting() > 0

@Composable
internal fun BatchPage(requests: List<RepaymentRequest>, onAsk: (RepaymentRequest) -> Unit, onDone: () -> Unit, modifier: Modifier) {
    Column(modifier.padding(horizontal = 16.dp)) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 12.dp)) {
            item {
                Text(stringResource(R.string.scanner_ask_batch_text), Modifier.padding(start = 4.dp, end = 4.dp, bottom = 12.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                ScannerCard {
                    requests.forEachIndexed { index, request ->
                        if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Row(
                            Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            PersonMark(request.debtorName)
                            Column(Modifier.weight(1f)) {
                                Text(request.debtorName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(MoneyFormatter.format(request.amount), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            when {
                                request.isPaid -> Text(stringResource(R.string.scanner_ask_received), color = MaterialTheme.colorScheme.primary)
                                request.askedAtEpochMillis == null ->
                                    Button({ onAsk(request) }) { Text(stringResource(R.string.scanner_ask_send)) }
                                else -> OutlinedButton({ onAsk(request) }) { Text(stringResource(R.string.scanner_ask_send_again)) }
                            }
                        }
                    }
                }
            }
        }
        val left = requests.any { !it.isPaid && it.askedAtEpochMillis == null }
        Box(Modifier.padding(vertical = 10.dp)) {
            if (left) {
                OutlinedButton(onDone, Modifier.fillMaxWidth().heightIn(min = 50.dp)) { Text(stringResource(R.string.scanner_ask_later)) }
            } else {
                ScannerAction(stringResource(R.string.scanner_action_done), onClick = onDone)
            }
        }
    }
}

/** Set-up is rarely needed, so it stays out of the list. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DebtMenu(state: DebtUiState, onAccount: () -> Unit, onNotices: () -> Unit, onServer: () -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(Modifier.sheetScroll().padding(horizontal = 8.dp, vertical = 4.dp)) {
            MenuRow(
                Icons.Filled.AccountBalance, stringResource(R.string.scanner_debt_account_title),
                state.account?.let { "${it.localizedBankName()} · ${maskedAccount(it.accountNumber)}" }
                    ?: stringResource(R.string.scanner_debt_account_unset),
                onAccount,
            )
            MenuRow(
                Icons.Filled.Notifications, stringResource(R.string.scanner_ask_menu_notice),
                stringResource(if (state.inbox.isOn) R.string.scanner_ask_on else R.string.scanner_ask_off), onNotices,
            )
            if (state.serverAvailable && state.account != null) {
                MenuRow(Icons.Filled.Link, stringResource(R.string.scanner_ask_menu_sepay),
                    state.serverHost ?: stringResource(R.string.scanner_ask_test_only), onServer)
            }
        }
    }
}

private val PaymentInboxState.isOn get() = enabled && !unavailable

@Composable
private fun MenuRow(icon: ImageVector, title: String, text: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 60.dp).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
