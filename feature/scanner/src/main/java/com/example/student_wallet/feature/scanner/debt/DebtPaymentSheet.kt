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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.feature.scanner.common.form.DraftDates
import com.example.student_wallet.feature.scanner.common.form.label
import com.example.student_wallet.feature.scanner.common.form.TransactionDrafts
import com.example.student_wallet.feature.scanner.common.ui.ScannerAction

@Composable
internal fun WalletEntry(request: RepaymentRequest, transaction: Transaction?) {
    var viewing by rememberSaveable(request.id) { mutableStateOf(false) }
    when {
        request.walletTransactionId == null -> Text("Đã nhận, không ghi vào Ví.")
        transaction == null -> Text("Không tìm thấy giao dịch trong Ví. Kiểm tra sổ hoặc hoàn tác xác nhận để về Chờ nhận.")
        transaction.isDeleted -> Text("Giao dịch đang chờ xóa trong Ví. Hãy đợi quá trình xóa kết thúc.")
        else -> {
            val unchanged = request.matchesIncome(transaction)
            Text(if (unchanged) "Đã ghi vào Ví · $RECOVERY_CATEGORY" else "Giao dịch đã được sửa trong Ví.")
            TextButton(onClick = { viewing = true }) { Text("Xem giao dịch") }
            if (viewing) {
                DebtSheet(onDismiss = { viewing = false }) {
                    Text("Giao dịch trong Ví", style = MaterialTheme.typography.titleLarge)
                    Text(
                        MoneyFormatter.formatSigned(transaction.amount, transaction.type == TransactionType.INCOME),
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text("${transaction.categoryEmoji} ${transaction.categoryName}")
                    if (transaction.note.isNotBlank()) Text(transaction.note)
                    Text(DraftDates.format(transaction.timestampEpochMillis))
                    Text(transaction.paymentMethod.label())
                    ScannerAction("Đóng") { viewing = false }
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
            ) { Text("Hoàn tác xác nhận") }
        } else {
            ScannerAction(when {
                review.requiresCheck -> "Kiểm tra khoản thu"
                review.matched -> "Đối chiếu và xác nhận"
                else -> "Đánh dấu đã nhận tiền"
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
                if (request.isPaid) "Hoàn tác xác nhận?" else "Xác nhận đã nhận tiền?",
                style = MaterialTheme.typography.titleLarge,
            )
            Text(MoneyFormatter.format(request.amount), style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            Text(listOf(request.debtorName, request.content).filter { it.isNotBlank() }.joinToString(" · "))
            if (request.isPaid) {
                Text(when {
                    changed -> "Giao dịch đã sửa hoặc đang chờ xóa. Hãy kiểm tra và xử lý trong Ví trước khi hoàn tác."
                    transaction != null -> "Xóa khoản thu này khỏi Ví và chuyển yêu cầu về Chờ nhận. Biên lai vẫn được giữ."
                    else -> "Chuyển yêu cầu về Chờ nhận. Số dư Ví không thay đổi."
                })
            } else {
                Text(if (review.hasEvidence) review.description()
                    else "Hãy kiểm tra tiền đã về tài khoản ngân hàng trước khi xác nhận.")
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
                    Text("Ghi vào Ví", style = MaterialTheme.typography.titleMedium)
                }
                Text(when {
                    !eligible -> "Vượt mức ${MoneyFormatter.format(TransactionDrafts.MAX_AMOUNT)} mỗi giao dịch. Chỉ xác nhận đã nhận."
                    record -> "$RECOVERY_CATEGORY · Chuyển khoản. Khoản này được tính vào tổng thu."
                    else -> "Chỉ đổi trạng thái. Số dư Ví không thay đổi."
                }, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            ScannerAction(if (request.isPaid) "Hoàn tác" else "Xác nhận", !busy && !changed && (!review.requiresCheck || checked)) {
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
            TextButton(onClick = { confirming = false }, modifier = Modifier.fillMaxWidth()) { Text("Hủy") }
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
