package com.example.student_wallet.feature.scanner.debt

import androidx.compose.foundation.background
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
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.ui.components.QrCodeImage
import com.example.student_wallet.feature.scanner.common.form.DraftDates
import java.io.File

@Composable
internal fun DebtDetailPage(
    request: RepaymentRequest,
    isAttaching: Boolean,
    onIntent: (DebtIntent) -> Unit,
    onPickReceipt: (requestId: String) -> Unit,
    onCopy: (label: String, value: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "${request.debtorName} · ${MoneyFormatter.format(request.amount)}",
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        val paidAt = request.paidAtEpochMillis
        Text(
            text = if (paidAt == null) "Chưa trả" else "Đã trả ngày ${DraftDates.format(paidAt)}",
            color = if (paidAt == null) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.primary
            },
        )

        val payload = remember(request) { DebtForms.payload(request) }
        if (payload == null) {
            Text("Không tạo được mã QR từ thông tin đã lưu.")
        } else {
            QrCodeImage(
                content = payload,
                modifier = Modifier
                    .widthIn(max = 384.dp)
                    .fillMaxWidth(),
                contentDescription = "Mã VietQR để ${request.debtorName} chuyển tiền",
            )
        }

        val account = request.account
        val qrContent = DebtForms.qrContent(request.content)
        Column(modifier = Modifier.fillMaxWidth()) {
            DetailRow("Ngân hàng", account.bankName, onCopy)
            DetailRow("Số tài khoản", account.accountNumber, onCopy)
            DetailRow("Chủ tài khoản", account.holderName, onCopy)
            DetailRow(
                label = "Số tiền",
                value = MoneyFormatter.format(request.amount),
                onCopy = onCopy,
                copyValue = request.amount.toString(),
            )
            if (qrContent.isEmpty()) {
                Text(
                    text = "Mã QR không kèm nội dung chuyển khoản.",
                    style = MaterialTheme.typography.bodySmall,
                )
            } else {
                DetailRow("Nội dung", qrContent, onCopy)
            }
            if (request.content.isNotEmpty() && request.content != qrContent) {
                Text(
                    text = "Ghi chú gốc: ${request.content}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (request.isPaid) {
            OutlinedButton(
                onClick = { onIntent(DebtIntent.SetPaid(request.id, paid = false)) },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Hoàn tác: chưa trả") }
        } else {
            Button(
                onClick = { onIntent(DebtIntent.SetPaid(request.id, paid = true)) },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Đánh dấu đã trả") }
        }

        ReceiptSection(
            request = request,
            isAttaching = isAttaching,
            onPick = { onPickReceipt(request.id) },
            onRemove = { onIntent(DebtIntent.AskRemoveReceipt(request.id)) },
        )

        TextButton(onClick = { onIntent(DebtIntent.AskDelete(request.id)) }) {
            Text("Xóa yêu cầu", color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun DetailRow(
    label: String,
    value: String,
    onCopy: (label: String, value: String) -> Unit,
    copyValue: String = value,
) {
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
            Text(text = value, style = MaterialTheme.typography.bodyLarge)
        }
        IconButton(onClick = { onCopy(label, copyValue) }) {
            Icon(
                imageVector = Icons.Filled.ContentCopy,
                contentDescription = "Sao chép ${label.lowercase()}",
            )
        }
    }
}

@Composable
private fun ReceiptSection(
    request: RepaymentRequest,
    isAttaching: Boolean,
    onPick: () -> Unit,
    onRemove: () -> Unit,
) {
    var viewing by rememberSaveable(request.id) { mutableStateOf(false) }
    val path = request.receiptPath

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "Biên lai chuyển khoản",
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.fillMaxWidth(),
        )
        if (path != null) {
            var failed by remember(path) { mutableStateOf(false) }
            if (failed) {
                Text("Không mở được ảnh biên lai.", color = MaterialTheme.colorScheme.error)
            } else {
                AsyncImage(
                    model = File(path),
                    contentDescription = "Ảnh biên lai, chạm để xem lớn",
                    contentScale = ContentScale.Fit,
                    onError = { failed = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(240.dp)
                        .clickable { viewing = true },
                )
            }
        }
        when {
            isAttaching -> CircularProgressIndicator()
            path == null -> OutlinedButton(onClick = onPick, modifier = Modifier.fillMaxWidth()) {
                Text("Đính kèm ảnh biên lai")
            }
            else -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onPick) { Text("Đổi ảnh") }
                TextButton(onClick = onRemove) { Text("Gỡ ảnh") }
            }
        }
    }

    if (viewing && path != null) {
        Dialog(
            onDismissRequest = { viewing = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .clickable { viewing = false },
            ) {
                AsyncImage(
                    model = File(path),
                    contentDescription = "Ảnh biên lai, chạm để đóng",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

@Composable
internal fun DeleteRequestDialog(request: RepaymentRequest, onIntent: (DebtIntent) -> Unit) {
    val pictureNote = if (request.receiptPath != null) {
        " Ảnh biên lai đính kèm cũng sẽ bị xóa."
    } else {
        ""
    }
    AlertDialog(
        onDismissRequest = { onIntent(DebtIntent.DismissDialog) },
        title = { Text("Xóa yêu cầu?") },
        text = {
            Text(
                "Xóa khoản ${MoneyFormatter.format(request.amount)} của " +
                    "${request.debtorName}. Không thể hoàn tác.$pictureNote",
            )
        },
        confirmButton = {
            TextButton(onClick = { onIntent(DebtIntent.ConfirmDelete) }) {
                Text("Xóa", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = { onIntent(DebtIntent.DismissDialog) }) { Text("Hủy") }
        },
    )
}

@Composable
internal fun RemoveReceiptDialog(onIntent: (DebtIntent) -> Unit) {
    AlertDialog(
        onDismissRequest = { onIntent(DebtIntent.DismissDialog) },
        title = { Text("Gỡ ảnh biên lai?") },
        text = { Text("Ảnh sẽ bị xóa khỏi ứng dụng. Ảnh gốc trong thư viện vẫn còn.") },
        confirmButton = {
            TextButton(onClick = { onIntent(DebtIntent.ConfirmRemoveReceipt) }) {
                Text("Gỡ ảnh", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = { onIntent(DebtIntent.DismissDialog) }) { Text("Hủy") }
        },
    )
}
