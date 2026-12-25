package com.example.student_wallet.feature.scanner.debt

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.feature.scanner.R
import com.example.student_wallet.feature.scanner.common.form.DraftDates
import com.example.student_wallet.feature.scanner.common.form.label
import com.example.student_wallet.feature.scanner.common.form.TransactionDrafts
import com.example.student_wallet.feature.scanner.common.ui.ScannerAction
import com.example.student_wallet.feature.scanner.common.ui.localizedScannerCategoryName

@Composable
internal fun WalletEntry(request: RepaymentRequest, transaction: Transaction?) {
    var viewing by rememberSaveable(request.id) { mutableStateOf(false) }
    when {
        request.walletTransactionId == null -> Text(stringResource(R.string.scanner_debt_wallet_not_recorded))
        transaction == null -> Text(stringResource(R.string.scanner_debt_wallet_tx_missing))
        transaction.isDeleted -> Text(stringResource(R.string.scanner_debt_wallet_tx_deleting))
        else -> {
            val unchanged = request.matchesIncome(transaction)
            Text(
                if (unchanged) {
                    stringResource(
                        R.string.scanner_debt_wallet_recorded_with_category,
                        stringResource(R.string.scanner_debt_recovery_category),
                    )
                } else {
                    stringResource(R.string.scanner_debt_wallet_tx_edited)
                },
            )
            TextButton(onClick = { viewing = true }) { Text(stringResource(R.string.scanner_debt_action_view_tx)) }
            if (viewing) {
                DebtSheet(onDismiss = { viewing = false }) {
                    Text(stringResource(R.string.scanner_debt_wallet_tx_title), style = MaterialTheme.typography.titleLarge)
                    Text(
                        MoneyFormatter.formatSigned(transaction.amount, transaction.type == TransactionType.INCOME),
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text("${transaction.categoryEmoji} ${localizedScannerCategoryName(transaction.categoryName)}")
                    if (transaction.note.isNotBlank()) Text(transaction.note)
                    Text(DraftDates.format(transaction.timestampEpochMillis))
                    Text(transaction.paymentMethod.label())
                    ScannerAction(stringResource(R.string.scanner_action_close)) { viewing = false }
                }
            }
        }
    }
}

@Composable
internal fun DebtStatusAction(
    request: RepaymentRequest,
    transaction: Transaction?,
    onIntent: (DebtIntent) -> Unit,
    busy: Boolean,
    review: DebtReview = DebtReview(emptyList(), request.amount),
) {
    var confirming by rememberSaveable(request.id, request.isPaid, transaction, review) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        if (request.isPaid) {
            OutlinedButton(
                enabled = !busy,
                onClick = { confirming = true },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.scanner_debt_action_undo_confirm)) }
        } else {
            ScannerAction(when {
                review.requiresCheck -> "Kiểm tra khoản thu"
                review.matched -> "Đối chiếu và xác nhận"
                else -> stringResource(R.string.scanner_debt_action_mark_paid)
            }, !busy) { confirming = true }
        }
    }
    if (confirming) {
        DebtSheet(onDismiss = { confirming = false }) {
            val eligible = request.amount in 1..TransactionDrafts.MAX_AMOUNT
            var record by rememberSaveable(request.id) { mutableStateOf(eligible && request.recordInWallet) }
            var checked by rememberSaveable(request.id, review) { mutableStateOf(false) }
            val changed = transaction != null && !request.matchesIncome(transaction)
            Text(
                stringResource(
                    if (request.isPaid) {
                        R.string.scanner_debt_undo_confirm_title
                    } else {
                        R.string.scanner_debt_mark_paid_title
                    },
                ),
                style = MaterialTheme.typography.titleLarge,
            )
            Text(MoneyFormatter.format(request.amount), style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            Text(listOf(request.debtorName, request.content).filter { it.isNotBlank() }.joinToString(" · "))
            if (request.isPaid) {
                Text(when {
                    changed -> stringResource(R.string.scanner_debt_undo_blocked_changed)
                    transaction != null -> stringResource(R.string.scanner_debt_undo_with_wallet)
                    else -> stringResource(R.string.scanner_debt_undo_without_wallet)
                })
            } else {
                Text(if (review.hasEvidence) review.description()
                    else stringResource(R.string.scanner_debt_confirm_check_bank))
                if (review.requiresCheck) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .toggleable(checked, role = Role.Checkbox) { checked = it },
                        verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked, null)
                        Text("Tôi đã kiểm tra và nhận đủ số tiền yêu cầu. Xác nhận thủ công.")
                    }
                }
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 52.dp)
                        .toggleable(value = record, enabled = eligible, role = Role.Checkbox) { record = it },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Checkbox(checked = record, onCheckedChange = null, enabled = eligible)
                    Text(stringResource(R.string.scanner_debt_record_in_wallet), style = MaterialTheme.typography.titleMedium)
                }
                Text(when {
                    !eligible -> stringResource(
                        R.string.scanner_debt_over_limit_note,
                        MoneyFormatter.format(TransactionDrafts.MAX_AMOUNT),
                    )
                    record -> stringResource(
                        R.string.scanner_debt_record_wallet_note,
                        stringResource(R.string.scanner_debt_recovery_category),
                        stringResource(R.string.scanner_payment_bank_transfer),
                    )
                    else -> stringResource(R.string.scanner_debt_status_only_note)
                }, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            ScannerAction(
                stringResource(if (request.isPaid) R.string.scanner_action_undo else R.string.scanner_action_confirm),
                !busy && !changed && (!review.requiresCheck || checked),
            ) {
                confirming = false
                onIntent(DebtIntent.SetPaid(
                    id = request.id,
                    paid = !request.isPaid,
                    recordInWallet = !request.isPaid && record,
                    expectedTransactionId = request.walletTransactionId,
                    notificationId = review.exact?.fingerprint,
                    manuallyReviewed = if (review.noticesNeedCheck && checked) {
                        review.candidates.mapTo(mutableSetOf()) { it.fingerprint }
                    } else emptySet(),
                    seenServer = review.server.takeIf { !request.isPaid },
                ))
            }
            TextButton(onClick = { confirming = false }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.scanner_action_cancel))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DebtSheet(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) { content() }
    }
}
