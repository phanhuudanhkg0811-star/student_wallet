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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.ui.components.QrCodeImage
import com.example.student_wallet.feature.scanner.common.form.DraftDates
import com.example.student_wallet.feature.scanner.common.ui.DetailToggle
import com.example.student_wallet.feature.scanner.common.ui.ScannerAction
import com.example.student_wallet.feature.scanner.common.ui.ScannerCard
import com.example.student_wallet.feature.scanner.common.ui.SuccessIcon
import com.example.student_wallet.feature.scanner.receipt.ReceiptImageViewer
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
                    if (request.isPaid) "Đã nhận" else "Chờ nhận",
                    Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
            Box {
                var expanded by remember(request.id) { mutableStateOf(false) }
                IconButton(onClick = { expanded = true }, enabled = !isAttaching) {
                    Icon(Icons.Filled.MoreVert, "Tùy chọn yêu cầu")
                }
                DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                    if (request.receiptPath != null) {
                        DropdownMenuItem(text = { Text("Đổi ảnh") }, onClick = {
                            expanded = false
                            onPickReceipt(request.id)
                        })
                        DropdownMenuItem(text = { Text("Gỡ ảnh") }, onClick = {
                            expanded = false
                            onIntent(DebtIntent.AskRemoveReceipt(request.id))
                        })
                    }
                    DropdownMenuItem(text = { Text("Xóa yêu cầu", color = MaterialTheme.colorScheme.error) },
                        onClick = {
                            expanded = false
                            onIntent(DebtIntent.AskDelete(request.id))
                        })
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (request.isPaid) SuccessIcon()
            Text(MoneyFormatter.format(request.amount), style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold)
        }
        if (request.content.isNotBlank()) {
            Text(request.content, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (request.isPaid) {
            Text(
                "Đã nhận ngày ${DraftDates.format(requireNotNull(request.paidAtEpochMillis))}",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            Text("Mục này chỉ xác nhận đã nhận số tiền trên. Khoản tiền chưa được ghi vào Ví.",
                style = MaterialTheme.typography.bodyMedium)
        } else if (payload == null) {
            Text("Không tạo được mã QR từ thông tin đã lưu.", color = MaterialTheme.colorScheme.error)
        } else {
            ScannerCard {
                Column(
                    Modifier.fillMaxWidth().clickable(onClickLabel = "Phóng to mã QR") {
                        enlarged = true
                    }.padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("VietQR · ${account.bankName}", color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.titleSmall)
                    QrCodeImage(
                        content = payload,
                        modifier = Modifier.widthIn(max = 240.dp).fillMaxWidth(),
                        contentDescription = "Mã nhận tiền từ ${request.debtorName}",
                    )
                    Text(account.holderName, style = MaterialTheme.typography.titleMedium)
                    Text(maskedAccount(account.accountNumber), style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (!request.isPaid) TransferDetails(request, onCopy)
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
                        contentDescription = "Mã VietQR nhận tiền",
                    )
                    TextButton(onClick = { enlarged = false }) { Text("Đóng") }
                }
            }
        }
    }
}

@Composable
internal fun DebtStatusAction(request: RepaymentRequest, onIntent: (DebtIntent) -> Unit, busy: Boolean) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (request.isPaid) {
            OutlinedButton(
                enabled = !busy,
                onClick = { onIntent(DebtIntent.SetPaid(request.id, paid = false)) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text("Hoàn tác xác nhận") }
        } else {
            Text(
                "Kiểm tra tiền về trong ứng dụng ngân hàng. Thao tác này chỉ đánh dấu đã nhận và chưa ghi vào Ví.",
                Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            ScannerAction("Đánh dấu đã nhận tiền", !busy) {
                onIntent(DebtIntent.SetPaid(request.id, paid = true))
            }
        }
    }
}

@Composable
private fun TransferDetails(request: RepaymentRequest, onCopy: (String, String) -> Unit) {
    DetailToggle("Thông tin chuyển khoản") {
        val account = request.account
        val content = DebtForms.qrContent(request.content)
        DetailRow("Ngân hàng", account.bankName, onCopy)
        DetailRow("Số tài khoản", account.accountNumber, onCopy, sensitive = true)
        DetailRow("Chủ tài khoản", account.holderName, onCopy)
        DetailRow("Số tiền", MoneyFormatter.format(request.amount), onCopy, request.amount.toString())
        if (content.isBlank()) {
            Text("Mã QR không kèm nội dung chuyển khoản.", style = MaterialTheme.typography.bodySmall)
        } else {
            DetailRow("Nội dung", content, onCopy)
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
) {
    val path = request.receiptPath
    var viewing by rememberSaveable(request.id, path) { mutableStateOf(false) }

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
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    AsyncImage(
                        model = File(path),
                        contentDescription = "Ảnh biên lai chuyển khoản",
                        contentScale = ContentScale.Fit,
                        onError = { failed = true },
                        modifier = Modifier.fillMaxWidth().height(240.dp).padding(8.dp),
                    )
                }
                OutlinedButton(onClick = { viewing = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("Xem biên lai")
                }
            }
        }
        when {
            isAttaching -> CircularProgressIndicator()
            path == null -> OutlinedButton(onClick = onPick, modifier = Modifier.fillMaxWidth()) {
                Text("Đính kèm ảnh biên lai")
            }
        }
    }

    if (viewing && path != null) {
        ReceiptImageViewer(path, contentDescription = "Ảnh biên lai phóng to", onDismiss = { viewing = false })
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
