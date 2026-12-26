package com.example.student_wallet.feature.scanner.debt

import androidx.compose.foundation.BorderStroke
import com.example.student_wallet.feature.scanner.common.ui.ScannerAction
import com.example.student_wallet.feature.scanner.common.form.TransactionDrafts
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.feature.scanner.R
import com.example.student_wallet.feature.scanner.common.form.DraftDates
import com.example.student_wallet.feature.scanner.common.ui.SuccessIcon
import com.example.student_wallet.feature.scanner.receipt.ReceiptImageViewer
import java.io.File

@Composable
internal fun DebtDetailPage(
    request: RepaymentRequest,
    transaction: Transaction?,
    review: DebtReview,
    serverCheck: ServerCheck?,
    isAttaching: Boolean,
    onIntent: (DebtIntent) -> Unit,
    onPickReceipt: (requestId: String) -> Unit,
    onShow: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val payload = remember(request) { DebtForms.payload(request) }
    val scroll = rememberScrollState()
    LaunchedEffect(request.isPaid) { scroll.scrollTo(0) }
    Column(
        modifier = modifier.verticalScroll(scroll).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        when {
            request.isPaid -> PaidSummary(request, transaction)
            payload == null -> Text(stringResource(R.string.scanner_debt_qr_error), color = MaterialTheme.colorScheme.error)
            else -> {
                if (review.hasEvidence) {
                    Text(review.description(), style = MaterialTheme.typography.bodyMedium,
                        color = if (review.requiresCheck) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                }
                if (serverCheck != null) ServerCheckLine(serverCheck) { onIntent(DebtIntent.CheckServer) }
                PayCardView(
                    request.payCard(payload),
                    Modifier.clickable(onClickLabel = stringResource(R.string.scanner_debt_cd_enlarge_qr), onClick = onShow),
                )
                if (!review.hasEvidence) {
                    Text(request.waitingText(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (request.isPaid || request.receiptPath != null || isAttaching) {
            ReceiptSection(request = request, isAttaching = isAttaching, onPick = { onPickReceipt(request.id) })
        }
    }
}

@Composable
private fun PaidSummary(request: RepaymentRequest, transaction: Transaction?) {
    PaidTick(request.id, request.isPaid)
    Text(MoneyFormatter.format(request.amount), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
    if (request.content.isNotBlank()) Text(request.content, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(
        stringResource(R.string.scanner_debt_paid_date, DraftDates.format(requireNotNull(request.paidAtEpochMillis))),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
    )
    Text(request.confirmedBy(), style = MaterialTheme.typography.bodySmall)
    WalletEntry(request, transaction)
}

/** One tap records the money. The message that follows can take it back. */
@Composable
internal fun ReceiveActions(request: RepaymentRequest, busy: Boolean, onIntent: (DebtIntent) -> Unit, onAsk: () -> Unit) {
    val records = request.recordInWallet && request.amount <= TransactionDrafts.MAX_AMOUNT
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ScannerAction(
            stringResource(if (records) R.string.scanner_ask_received_record else R.string.scanner_ask_received_only), !busy,
        ) { onIntent(DebtIntent.Receive(request.id)) }
        OutlinedButton(onAsk, Modifier.fillMaxWidth().heightIn(min = 50.dp), !busy) {
            Text(stringResource(if (request.canRemind) R.string.scanner_ask_remind_to else R.string.scanner_ask_send_to, request.debtorName))
        }
    }
}

@Composable
internal fun DetailMenu(
    request: RepaymentRequest,
    enabled: Boolean,
    onIntent: (DebtIntent) -> Unit,
    onPickReceipt: (requestId: String) -> Unit,
    onCopy: (label: String, value: String) -> Unit,
) {
    var expanded by remember(request.id) { mutableStateOf(false) }
    val transfer = stringResource(R.string.scanner_debt_transfer_details)
    val account = "${request.account.localizedBankName()}: ${request.account.accountNumber}\n${request.account.holderName}\n${request.transferContent}"
    IconButton(onClick = { expanded = true }, enabled = enabled) {
        Icon(Icons.Filled.MoreVert, stringResource(R.string.scanner_debt_cd_options))
    }
    DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
        @Composable
        fun item(label: Int, danger: Boolean = false, action: () -> Unit) = DropdownMenuItem(
            text = { Text(stringResource(label), color = if (danger) MaterialTheme.colorScheme.error else Color.Unspecified) },
            onClick = {
                expanded = false
                action()
            },
        )
        if (!request.isPaid) {
            item(R.string.scanner_ask_copy_transfer) { onCopy(transfer, account) }
            if (request.recordInWallet && request.amount <= TransactionDrafts.MAX_AMOUNT) {
                item(R.string.scanner_ask_received_only) { onIntent(DebtIntent.Receive(request.id, record = false)) }
            }
        }
        if (request.receiptPath == null) {
            item(R.string.scanner_debt_action_attach_receipt) { onPickReceipt(request.id) }
        } else {
            item(R.string.scanner_debt_action_change_receipt) { onPickReceipt(request.id) }
            item(R.string.scanner_debt_action_remove_receipt) { onIntent(DebtIntent.AskRemoveReceipt(request.id)) }
        }
        item(R.string.scanner_ask_delete_one, danger = true) { onIntent(DebtIntent.AskDelete(request.id)) }
    }
}

/** Fills the screen, so someone next to the user can scan it. */
@Composable
internal fun ShowCode(request: RepaymentRequest, onDismiss: () -> Unit) {
    val payload = remember(request) { DebtForms.payload(request) } ?: return
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(
                Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
            ) {
                PayCardView(request.payCard(payload), Modifier.widthIn(max = 480.dp))
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.scanner_action_close)) }
            }
        }
    }
}

/** Draws the tick once, after the confirmation is saved. A request that was already paid opens with it done. */
@Composable
internal fun PaidTick(requestId: String, isPaid: Boolean) {
    var draw by remember(requestId) { mutableStateOf(!isPaid) }
    LaunchedEffect(requestId, isPaid) { if (!isPaid) draw = true }
    if (isPaid) SuccessIcon(animate = draw)
}

internal fun RepaymentRequest.confirmedBy(): String {
    if (byCash) return "Đưa tiền mặt"
    val sources = listOfNotNull(
        "kết quả SePay".takeIf { serverVersion != null },
        "thông báo ngân hàng".takeIf { notificationId != null },
    )
    return if (sources.isEmpty()) "Xác nhận thủ công" else "Bạn đã đối chiếu ${sources.joinToString(" và ")}"
}

@Composable
private fun ReceiptSection(
    request: RepaymentRequest,
    isAttaching: Boolean,
    onPick: () -> Unit,
) {
    val path = request.receiptPath
    var viewing by rememberSaveable(request.id, path) { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(R.string.scanner_debt_receipt_section_title),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.fillMaxWidth(),
        )
        if (path != null) {
            var failed by remember(path) { mutableStateOf(false) }
            if (failed) {
                Text(stringResource(R.string.scanner_debt_receipt_load_error), color = MaterialTheme.colorScheme.error)
            } else {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    AsyncImage(
                        model = File(path),
                        contentDescription = stringResource(R.string.scanner_debt_cd_receipt_image),
                        contentScale = ContentScale.Fit,
                        onError = { failed = true },
                        modifier = Modifier.fillMaxWidth().height(240.dp).padding(8.dp),
                    )
                }
                OutlinedButton(onClick = { viewing = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.scanner_debt_action_view_receipt))
                }
            }
        }
        when {
            isAttaching -> CircularProgressIndicator()
            path == null -> OutlinedButton(onClick = onPick, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.scanner_debt_action_attach_receipt))
            }
        }
    }

    if (viewing && path != null) {
        ReceiptImageViewer(
            path,
            contentDescription = stringResource(R.string.scanner_debt_cd_receipt_enlarged),
            onDismiss = { viewing = false },
        )
    }
}

@Composable
internal fun DeleteRequestDialog(request: RepaymentRequest, onIntent: (DebtIntent) -> Unit) =
    DeleteDialog(null, listOf(request), onIntent)

/** [group] is the title of a whole collection. Null deletes a single request. */
@Composable
internal fun DeleteDialog(group: String?, requests: List<RepaymentRequest>, onIntent: (DebtIntent) -> Unit) {
    val first = requests.first()
    val base = if (group == null) {
        stringResource(R.string.scanner_debt_delete_message_base, MoneyFormatter.format(first.amount), first.debtorName)
    } else {
        stringResource(R.string.scanner_ask_delete_group_text, requests.distinctBy { it.debtorName.lowercase() }.size)
    }
    val notes = listOfNotNull(
        if (requests.any { it.walletTransactionId != null }) stringResource(R.string.scanner_debt_delete_message_wallet) else null,
        if (requests.any { it.receiptPath != null }) stringResource(R.string.scanner_debt_delete_message_picture) else null,
    )
    AlertDialog(
        onDismissRequest = { onIntent(DebtIntent.DismissDialog) },
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                if (group == null) stringResource(R.string.scanner_debt_delete_title)
                else stringResource(R.string.scanner_ask_delete_group_title, group.ifEmpty { stringResource(R.string.scanner_ask_other_group) }),
            )
        },
        text = { Text((listOf(base) + notes).joinToString(" ")) },
        confirmButton = {
            TextButton(onClick = { onIntent(DebtIntent.ConfirmDelete) }) {
                Text(stringResource(R.string.scanner_action_delete), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = { onIntent(DebtIntent.DismissDialog) }) { Text(stringResource(R.string.scanner_action_cancel)) }
        },
    )
}

@Composable
internal fun RemoveReceiptDialog(onIntent: (DebtIntent) -> Unit) {
    AlertDialog(
        onDismissRequest = { onIntent(DebtIntent.DismissDialog) },
        title = { Text(stringResource(R.string.scanner_debt_remove_receipt_title)) },
        text = { Text(stringResource(R.string.scanner_debt_remove_receipt_message)) },
        confirmButton = {
            TextButton(onClick = { onIntent(DebtIntent.ConfirmRemoveReceipt) }) {
                Text(stringResource(R.string.scanner_debt_action_remove_receipt), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = { onIntent(DebtIntent.DismissDialog) }) { Text(stringResource(R.string.scanner_action_cancel)) }
        },
    )
}
