package com.example.student_wallet.feature.scanner.debt

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.payment.PaymentInboxState
import com.example.student_wallet.feature.scanner.R
import com.example.student_wallet.feature.scanner.common.form.DraftDates
import com.example.student_wallet.feature.scanner.common.ui.ScannerAction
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

/** A code from an earlier day was sent some way, even when this app was not used for it. */
internal val RepaymentRequest.wasAsked: Boolean get() = askedAtEpochMillis != null || daysWaiting() > 0

/** Whether the next message is a reminder. A changed amount has to be sent like a new code. */
internal val RepaymentRequest.canRemind: Boolean get() = wasAsked && !changed

@Composable
internal fun RepaymentRequest.waitingText(): String {
    val days = daysWaiting()
    val asked = askedAtEpochMillis?.day(ZoneId.systemDefault()) == LocalDate.now()
    return when {
        changed -> stringResource(R.string.scanner_ask_resend)
        asked && !askedVia.isNullOrEmpty() -> stringResource(R.string.scanner_ask_opened_today, askedVia)
        asked -> stringResource(R.string.scanner_ask_shared_today)
        days > 0 -> stringResource(R.string.scanner_ask_waiting, days.toInt())
        else -> stringResource(R.string.scanner_ask_not_sent)
    }
}

/** The deep green of the brand carries white text in both themes. */
internal val headerColor: Color
    @Composable get() = if (MaterialTheme.colorScheme.background.luminance() < .5f) Color(0xFF0B3B2A) else Color(0xFF0A6847)
private val HeaderQuiet = Color(0xFFCFEBDD)
private val HeaderBar = Color(0xFF8BE3BE)

@Composable
internal fun DebtListPage(
    state: DebtUiState,
    onIntent: (DebtIntent) -> Unit,
    onAsk: (RepaymentRequest) -> Unit,
    onGroup: (DebtGroup) -> Unit,
    modifier: Modifier = Modifier,
) {
    val open = state.tab == DebtTab.UNPAID
    val groups = if (open) state.openGroups else state.doneGroups
    val busy = state.isSaving || state.isAttaching
    LazyColumn(modifier, contentPadding = PaddingValues(bottom = 16.dp)) {
        item(key = "summary") { Summary(state, onIntent) }
        item(key = "tabs") {
            Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 6.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                TabText(stringResource(R.string.scanner_ask_tab_open, state.openGroups.size), open) {
                    onIntent(DebtIntent.SelectTab(DebtTab.UNPAID))
                }
                TabText(stringResource(R.string.scanner_ask_tab_done, state.doneGroups.size), !open) {
                    onIntent(DebtIntent.SelectTab(DebtTab.PAID))
                }
            }
        }
        if (groups.isEmpty()) {
            item(key = "empty") {
                Text(
                    stringResource(if (open) R.string.scanner_debt_empty_unpaid else R.string.scanner_ask_empty_done),
                    Modifier.padding(vertical = 28.dp, horizontal = 20.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(groups, key = { it.key }) { group ->
            GroupCard(group, { onGroup(group) }) {
                group.requests.forEach { RequestRow(it, it.review(state.inbox), busy, onIntent) { onAsk(it) } }
                if (!open && group.canRepeat) {
                    OutlinedButton(
                        { onIntent(DebtIntent.Repeat(group.key)) },
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).heightIn(min = 46.dp),
                    ) {
                        Icon(Icons.Filled.Replay, null, Modifier.padding(end = 8.dp).size(18.dp))
                        Text(stringResource(R.string.scanner_ask_again))
                    }
                }
            }
        }
    }
}

/** What is still out, what came in, and the two things that are not a collection. */
@Composable
private fun Summary(state: DebtUiState, onIntent: (DebtIntent) -> Unit) {
    val left = state.unpaidTotal
    val received = state.openGroups.sumOf { it.received }
    Column(Modifier.fillMaxWidth().background(headerColor)) {
        Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 18.dp)) {
            Text(
                stringResource(if (left > 0) R.string.scanner_debt_unpaid_heading else R.string.scanner_ask_all_paid),
                color = HeaderQuiet,
            )
            Text(MoneyFormatter.format(left), color = Color.White, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
            if (left > 0) {
                Meter(received.toFloat() / (received + left), HeaderBar, Color.White.copy(alpha = .22f), Modifier.padding(top = 10.dp).height(8.dp))
                val people = state.unpaid.distinctBy { it.debtorName.lowercase() }.size
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        stringResource(R.string.scanner_ask_collected, MoneyFormatter.format(received)),
                        Modifier.weight(1f), color = HeaderQuiet, style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(stringResource(R.string.scanner_ask_people, people), color = HeaderQuiet, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = .18f)))
        Row(Modifier.height(IntrinsicSize.Min)) {
            HeaderButton(Icons.Filled.QrCode2, stringResource(R.string.scanner_ask_my), Modifier.weight(1f)) { onIntent(DebtIntent.OpenMyCode) }
            Box(Modifier.width(1.dp).fillMaxHeight().background(Color.White.copy(alpha = .18f)))
            HeaderButton(
                Icons.Filled.AccountBalance,
                stringResource(if (state.account == null) R.string.scanner_ask_account_add else R.string.scanner_ask_account),
                Modifier.weight(1f),
            ) { onIntent(DebtIntent.EditAccount) }
        }
    }
}

@Composable
private fun HeaderButton(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.clickable(role = Role.Button, onClick = onClick).heightIn(min = 52.dp).padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(20.dp), tint = Color.White)
        Text(label, color = Color.White, style = MaterialTheme.typography.titleSmall)
    }
}

/** Repeats what the text beside it says, so a screen reader skips it. */
@Composable
private fun Meter(progress: Float, color: Color, track: Color, modifier: Modifier) = LinearProgressIndicator(
    progress = { progress },
    modifier = modifier.fillMaxWidth().clearAndSetSemantics { },
    color = color, trackColor = track, strokeCap = StrokeCap.Round, gapSize = 0.dp, drawStopIndicator = {},
)

@Composable
private fun TabText(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.width(IntrinsicSize.Max).selectable(selected, role = Role.Tab, onClick = onClick)) {
        Box(Modifier.heightIn(min = 44.dp), contentAlignment = Alignment.Center) {
            Text(
                label, color = if (selected) colors.primary else colors.onSurfaceVariant, style = MaterialTheme.typography.titleSmall,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            )
        }
        Box(Modifier.fillMaxWidth().height(3.dp).background(if (selected) colors.primary else Color.Transparent, CircleShape))
    }
}

@Composable
private fun GroupCard(group: DebtGroup, onMenu: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val title = group.title.ifEmpty { stringResource(R.string.scanner_ask_other_group) }
    Surface(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp), shape = MaterialTheme.shapes.large) {
        Column(Modifier.padding(bottom = 6.dp)) {
            Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        listOf(
                            stringResource(R.string.scanner_ask_paid_count, group.paidPeople, group.people),
                            DraftDates.format(group.createdAtEpochMillis),
                        ).joinToString(" · "),
                        color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
                    )
                }
                IconButton(onMenu) {
                    Icon(Icons.Filled.MoreVert, stringResource(R.string.scanner_ask_options_of, title), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Meter(
                group.received.toFloat() / group.total.coerceAtLeast(1), MaterialTheme.colorScheme.primary,
                MaterialTheme.colorScheme.secondaryContainer, Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp).height(5.dp),
            )
            content()
        }
    }
}

@Composable
internal fun PersonMark(name: String, quiet: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = CircleShape, color = if (quiet) colors.secondaryContainer else colors.primaryContainer) {
        Box(Modifier.size(38.dp).clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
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
    val paidAt = request.paidAtEpochMillis
    val status = when {
        request.isPaid && request.byCash -> stringResource(R.string.scanner_ask_by_cash)
        paidAt != null -> stringResource(R.string.scanner_debt_paid_date, DraftDates.format(paidAt))
        review.matched -> stringResource(R.string.scanner_ask_bank_match)
        review.hasEvidence -> review.label
        else -> request.waitingText()
    }
    val statusColor = when {
        request.isPaid -> colors.onSurfaceVariant
        review.requiresCheck || request.changed -> colors.error
        review.hasEvidence -> colors.primary
        else -> colors.onSurfaceVariant
    }
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button) { onIntent(DebtIntent.OpenRequest(request.id)) }
            .padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        PersonMark(request.debtorName, quiet = request.isPaid)
        Column(Modifier.weight(1f).padding(start = 4.dp)) {
            Text(
                request.debtorName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (request.isPaid) colors.onSurfaceVariant else colors.onSurface,
            )
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(if (request.isPaid) colors.onSurfaceVariant else colors.onSurface, fontWeight = FontWeight.SemiBold)) {
                        append(MoneyFormatter.format(request.amount).replace(' ', '\u00A0'))
                    }
                    withStyle(SpanStyle(statusColor)) { append(" · $status") }
                },
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        when {
            request.isPaid || review.matched -> Unit
            review.requiresCheck -> SmallAction(stringResource(R.string.scanner_ask_check), !busy) { onIntent(DebtIntent.Receive(request.id)) }
            else -> SmallAction(
                stringResource(if (request.canRemind) R.string.scanner_ask_remind else R.string.scanner_ask_send), !busy, onAsk,
            )
        }
        if (request.isPaid || !review.requiresCheck) {
            Tick(
                request.isPaid,
                stringResource(if (request.isPaid) R.string.scanner_ask_unmark_cd else R.string.scanner_ask_mark_cd, request.debtorName),
                !busy,
            ) { onIntent(if (request.isPaid) DebtIntent.TakeBack(request.id) else DebtIntent.Receive(request.id)) }
        }
    }
}

@Composable
private fun SmallAction(label: String, enabled: Boolean, onClick: () -> Unit) = FilledTonalButton(
    onClick, Modifier.heightIn(min = 44.dp), enabled, contentPadding = PaddingValues(horizontal = 14.dp),
) { Text(label, maxLines = 1) }

@Composable
private fun Tick(done: Boolean, label: String, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    IconButton(onClick, enabled = enabled) {
        Surface(
            Modifier.size(30.dp), shape = CircleShape, color = if (done) colors.primary else Color.Transparent,
            border = if (done) null else BorderStroke(2.dp, colors.outline),
        ) {
            Icon(Icons.Filled.Check, label, Modifier.padding(5.dp), tint = if (done) colors.onPrimary else colors.outline)
        }
    }
}

@Composable
internal fun BatchPage(
    requests: List<RepaymentRequest>,
    onAsk: (RepaymentRequest) -> Unit,
    onOpen: (RepaymentRequest) -> Unit,
    onMore: (RepaymentRequest) -> Unit,
    modifier: Modifier,
) {
    LazyColumn(modifier, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
        item {
            Text(
                stringResource(R.string.scanner_ask_batch_text), Modifier.padding(start = 4.dp, end = 4.dp, bottom = 12.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Surface(shape = MaterialTheme.shapes.large) {
                Column(Modifier.padding(vertical = 6.dp)) { requests.forEach { BatchRow(it, onAsk, onOpen, onMore) } }
            }
        }
    }
}

/** In the bottom bar, so a message with "Undo" appears above it and never on top of it. */
@Composable
internal fun BatchAction(requests: List<RepaymentRequest>, onDone: () -> Unit) {
    if (requests.any { !it.isPaid && it.askedAtEpochMillis == null }) {
        OutlinedButton(onDone, Modifier.fillMaxWidth().heightIn(min = 50.dp)) { Text(stringResource(R.string.scanner_ask_later)) }
    } else {
        ScannerAction(stringResource(R.string.scanner_action_done), onClick = onDone)
    }
}

@Composable
private fun BatchRow(
    request: RepaymentRequest, onAsk: (RepaymentRequest) -> Unit, onOpen: (RepaymentRequest) -> Unit, onMore: (RepaymentRequest) -> Unit,
) = Row(
    Modifier.clickable(role = Role.Button) { onOpen(request) }.padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(8.dp),
) {
    PersonMark(request.debtorName, quiet = request.isPaid)
    Column(Modifier.weight(1f)) {
        Text(request.debtorName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(MoneyFormatter.format(request.amount), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (request.isPaid) Text(stringResource(R.string.scanner_ask_received), color = MaterialTheme.colorScheme.primary)
    else SmallAction(stringResource(if (request.askedAtEpochMillis == null) R.string.scanner_ask_send else R.string.scanner_ask_send_again), true) {
        onAsk(request)
    }
    IconButton({ onMore(request) }) {
        Icon(Icons.Filled.MoreVert, stringResource(R.string.scanner_ask_options_of, request.debtorName), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AskBottomSheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) = ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    containerColor = MaterialTheme.colorScheme.surface,
    content = content,
)

/** Set-up is rarely needed, so it stays out of the list. */
@Composable
internal fun DebtMenu(
    state: DebtUiState, onAccount: () -> Unit, onNotices: () -> Unit, onServer: () -> Unit, onAskBefore: (Boolean) -> Unit, onDismiss: () -> Unit,
) = AskBottomSheet(onDismiss) {
    Column(Modifier.sheetScroll().padding(horizontal = 8.dp, vertical = 4.dp)) {
        MenuRow(
            Icons.Filled.AccountBalance, stringResource(R.string.scanner_debt_account_title),
            state.account?.let { "${it.localizedBankName()} · ${maskedAccount(it.accountNumber)}" }
                ?: stringResource(R.string.scanner_debt_account_unset),
            onClick = onAccount,
        )
        MenuRow(
            Icons.Filled.Notifications, stringResource(R.string.scanner_ask_menu_notice),
            stringResource(if (state.inbox.isOn) R.string.scanner_ask_on else R.string.scanner_ask_off), onClick = onNotices,
        )
        if (state.serverAvailable && state.account != null) {
            MenuRow(
                Icons.Filled.Link, stringResource(R.string.scanner_ask_menu_sepay),
                state.serverHost ?: stringResource(R.string.scanner_ask_test_only), onClick = onServer,
            )
        }
        Row(
            Modifier.fillMaxWidth().toggleable(state.askBeforeReceive, role = Role.Switch, onValueChange = onAskBefore)
                .heightIn(min = 60.dp).padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Icon(Icons.Filled.Check, null, tint = MaterialTheme.colorScheme.primary)
            Text(stringResource(R.string.scanner_ask_setting), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Switch(state.askBeforeReceive, onCheckedChange = null)
        }
    }
}

@Composable
internal fun GroupMenu(group: DebtGroup, onAdd: () -> Unit, onRepeat: () -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit) =
    AskBottomSheet(onDismiss) {
        Column(Modifier.sheetScroll().padding(horizontal = 8.dp, vertical = 4.dp)) {
            SheetTitle(group.title.ifEmpty { stringResource(R.string.scanner_ask_other_group) })
            if (group.canRepeat) {
                MenuRow(Icons.Filled.PersonAdd, stringResource(R.string.scanner_ask_add_to_group), onClick = onAdd)
                MenuRow(Icons.Filled.Replay, stringResource(R.string.scanner_ask_again), stringResource(R.string.scanner_ask_again_text), onClick = onRepeat)
            }
            MenuRow(
                Icons.Filled.Delete, stringResource(R.string.scanner_ask_delete_group),
                stringResource(R.string.scanner_ask_group_size, group.people), danger = true, onClick = onDelete,
            )
        }
    }

@Composable
internal fun PersonMenu(request: RepaymentRequest, onEdit: () -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit) = AskBottomSheet(onDismiss) {
    Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
        SheetTitle("${request.debtorName} · ${MoneyFormatter.format(request.amount)}")
        if (!request.isPaid) MenuRow(Icons.Filled.Edit, stringResource(R.string.scanner_ask_edit), onClick = onEdit)
        MenuRow(Icons.Filled.Delete, stringResource(R.string.scanner_ask_delete_one), danger = true, onClick = onDelete)
    }
}

@Composable
internal fun SheetTitle(text: String, modifier: Modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) =
    Text(text, modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)

private val PaymentInboxState.isOn get() = enabled && connected && !unavailable

@Composable
private fun MenuRow(icon: ImageVector, title: String, text: String? = null, danger: Boolean = false, onClick: () -> Unit) {
    val color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 60.dp).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(icon, null, tint = if (danger) color else MaterialTheme.colorScheme.primary)
        Column {
            Text(title, color = color, style = MaterialTheme.typography.titleMedium)
            if (text != null) Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
