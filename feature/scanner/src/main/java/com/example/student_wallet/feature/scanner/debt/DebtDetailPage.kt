package com.example.student_wallet.feature.scanner.debt

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import com.example.student_wallet.feature.scanner.common.ui.PrivateAccount
import com.example.student_wallet.feature.scanner.common.ui.maskedAccount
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.ui.components.QrCodeImage
import com.example.student_wallet.core.ui.locale.LocalAppLocale
import com.example.student_wallet.feature.scanner.R
import com.example.student_wallet.feature.scanner.common.form.DraftDates
import com.example.student_wallet.feature.scanner.common.ui.DetailToggle
import com.example.student_wallet.feature.scanner.common.ui.ScannerCard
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
    onCopy: (label: String, value: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val account = request.account
    val payload = remember(request) { DebtForms.payload(request) }
    var enlarged by rememberSaveable(request.id) { mutableStateOf(false) }
    val scroll = rememberScrollState()
    LaunchedEffect(request.isPaid) { scroll.scrollTo(0) }
    Column(
        modifier = modifier.verticalScroll(scroll).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(request.debtorName, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.secondaryContainer) {
                Text(
                    when {
                        request.isPaid -> stringResource(R.string.scanner_debt_status_paid)
                        review.hasEvidence -> review.label
                        else -> stringResource(R.string.scanner_debt_status_unpaid)
                    },
                    Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
            Box {
                var expanded by remember(request.id) { mutableStateOf(false) }
                IconButton(onClick = { expanded = true }, enabled = !isAttaching) {
                    Icon(Icons.Filled.MoreVert, stringResource(R.string.scanner_debt_cd_options))
                }
                DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                    if (request.receiptPath != null) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.scanner_debt_action_change_receipt)) }, onClick = {
                            expanded = false
                            onPickReceipt(request.id)
                        })
                        DropdownMenuItem(text = { Text(stringResource(R.string.scanner_debt_action_remove_receipt)) }, onClick = {
                            expanded = false
                            onIntent(DebtIntent.AskRemoveReceipt(request.id))
                        })
                    }
                    DropdownMenuItem(
                        text = {
                            Text(
                                stringResource(R.string.scanner_debt_action_delete_request),
                                color = MaterialTheme.colorScheme.error,
                            )
                        },
                        onClick = {
                            expanded = false
                            onIntent(DebtIntent.AskDelete(request.id))
                        },
                    )
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PaidTick(request.id, request.isPaid)
            Text(MoneyFormatter.format(request.amount), style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold)
        }
        if (request.content.isNotBlank()) {
            Text(request.content, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (request.isPaid) {
            Text(
                stringResource(R.string.scanner_debt_paid_date, DraftDates.format(requireNotNull(request.paidAtEpochMillis))),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(request.confirmedBy(),
                style = MaterialTheme.typography.bodySmall)
            WalletEntry(request, transaction)
        } else if (payload == null) {
            Text(stringResource(R.string.scanner_debt_qr_error), color = MaterialTheme.colorScheme.error)
        } else {
            if (review.hasEvidence) {
                Text(review.description(), style = MaterialTheme.typography.bodyMedium,
                    color = if (review.requiresCheck) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            }
            if (serverCheck != null) ServerCheckLine(serverCheck) { onIntent(DebtIntent.CheckServer) }
            ScannerCard {
                Column(
                    Modifier.fillMaxWidth().clickable(onClickLabel = stringResource(R.string.scanner_debt_cd_enlarge_qr)) {
                        enlarged = true
                    }.padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        stringResource(R.string.scanner_debt_vietqr_bank, account.localizedBankName()),
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.titleSmall,
                    )
                    QrCodeImage(
                        content = payload,
                        modifier = Modifier.widthIn(max = 240.dp).fillMaxWidth(),
                        contentDescription = stringResource(R.string.scanner_debt_cd_qr_from, request.debtorName),
                    )
                    Text(account.holderName, style = MaterialTheme.typography.titleMedium)
                    Text(maskedAccount(account.accountNumber), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (!request.isPaid) {
            if (request.transferContent.isNotBlank()) DetailRow(stringResource(R.string.scanner_field_content), request.transferContent, onCopy)
            if (payload != null) {
                QrExport(payload)
                Text("Ảnh QR chứa đầy đủ số tài khoản. Chỉ gửi cho người cần chuyển.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TransferDetails(request, onCopy)
        }
        ReceiptSection(
            request = request,
            isAttaching = isAttaching,
            onPick = { onPickReceipt(request.id) },
        )
        if (request.isPaid) TransferDetails(request, onCopy)
    }
    if (enlarged && payload != null && !request.isPaid) {
        Dialog(onDismissRequest = { enlarged = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                Column(
                    Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                ) {
                    Text(MoneyFormatter.format(request.amount), style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                    if (request.content.isNotBlank()) {
                        Text(request.content, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center)
                    }
                    QrCodeImage(
                        content = payload,
                        modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth(),
                        contentDescription = stringResource(R.string.scanner_debt_cd_vietqr_receive),
                    )
                    TextButton(onClick = { enlarged = false }) { Text(stringResource(R.string.scanner_action_close)) }
                }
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
    val sources = listOfNotNull(
        "kết quả SePay".takeIf { serverVersion != null },
        "thông báo ngân hàng".takeIf { notificationId != null },
    )
    return if (sources.isEmpty()) "Xác nhận thủ công" else "Bạn đã đối chiếu ${sources.joinToString(" và ")}"
}

@Composable
private fun TransferDetails(request: RepaymentRequest, onCopy: (String, String) -> Unit) {
    DetailToggle(stringResource(R.string.scanner_debt_transfer_details)) {
        val account = request.account
        val content = request.transferContent
        DetailRow(stringResource(R.string.scanner_field_bank), account.localizedBankName(), onCopy)
        DetailRow(stringResource(R.string.scanner_field_account_number), account.accountNumber, onCopy, sensitive = true)
        DetailRow(stringResource(R.string.scanner_field_account_holder), account.holderName, onCopy)
        DetailRow(
            stringResource(R.string.scanner_field_amount),
            MoneyFormatter.format(request.amount),
            onCopy,
            request.amount.toString(),
        )
        if (content.isBlank()) {
            Text(stringResource(R.string.scanner_debt_no_qr_content), style = MaterialTheme.typography.bodySmall)
        } else {
            if (request.isPaid) DetailRow(stringResource(R.string.scanner_field_content), content, onCopy)
        }
    }
}

@Composable
private fun DetailRow(
    label: String,
    value: String,
    onCopy: (label: String, value: String) -> Unit,
    copyValue: String = value,
    sensitive: Boolean = false,
) {
    val locale = LocalAppLocale.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (sensitive) PrivateAccount(value)
            else Text(text = value, style = MaterialTheme.typography.bodyLarge)
        }
        IconButton(onClick = { onCopy(label, copyValue) }) {
            Icon(
                imageVector = Icons.Filled.ContentCopy,
                contentDescription = stringResource(R.string.scanner_cd_copy_field, label.lowercase(locale)),
            )
        }
    }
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
internal fun DeleteRequestDialog(request: RepaymentRequest, onIntent: (DebtIntent) -> Unit) {
    val baseMessage = stringResource(
        R.string.scanner_debt_delete_message_base,
        MoneyFormatter.format(request.amount),
        request.debtorName,
    )
    val pictureNote = if (request.receiptPath != null) {
        stringResource(R.string.scanner_debt_delete_message_picture)
    } else {
        null
    }
    val walletNote = if (request.walletTransactionId != null) {
        stringResource(R.string.scanner_debt_delete_message_wallet)
    } else {
        null
    }
    AlertDialog(
        onDismissRequest = { onIntent(DebtIntent.DismissDialog) },
        title = { Text(stringResource(R.string.scanner_debt_delete_title)) },
        text = {
            Text(listOfNotNull(baseMessage, pictureNote, walletNote).joinToString(" "))
        },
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
