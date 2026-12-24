package com.example.student_wallet.feature.scanner.debt

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
internal fun ServerSetup(host: String?, busy: Boolean, error: String?, onIntent: (DebtIntent) -> Unit) {
    var show by remember { mutableStateOf(false) }
    TextButton(onClick = { show = true }) {
        Text(if (host == null) "Kết nối SePay (bản thử)" else "Đang kiểm tra qua SePay · $host",
            style = MaterialTheme.typography.labelLarge)
    }
    if (!show) return
    // Not saveable: the token must not end up in the saved instance state.
    var address by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    LaunchedEffect(host) { if (host != null) token = "" }
    AlertDialog(
        onDismissRequest = { if (!busy) show = false },
        title = { Text("Kiểm tra qua SePay") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (host != null) {
                    Text("Đã kết nối $host. Khi mở một khoản chờ nhận, ứng dụng sẽ hỏi máy chủ xem SePay đã báo tiền vào chưa. Khoản trả từ cùng ngân hàng này cũng được kiểm tra tiền ra. Bạn vẫn là người xác nhận.")
                } else {
                    Text("Chỉ dùng máy chủ của bạn. Ứng dụng gửi mã yêu cầu, mã SW hoặc SX, số tiền, ngân hàng và tài khoản của bạn. Không gửi tên người trả, tài khoản người bạn trả hoặc ghi chú.")
                    OutlinedTextField(address, { address = it }, Modifier.fillMaxWidth(), enabled = !busy,
                        label = { Text("Địa chỉ máy chủ") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri))
                    OutlinedTextField(token, { token = it }, Modifier.fillMaxWidth(), enabled = !busy,
                        label = { Text("Mã kết nối") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password))
                    if (error != null) Text(error, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            if (host == null) {
                TextButton(enabled = !busy && address.isNotBlank() && token.isNotBlank(),
                    onClick = { onIntent(DebtIntent.ConnectServer(address, token)) }) {
                    Text(if (busy) "Đang kết nối…" else "Kết nối")
                }
            } else {
                TextButton(enabled = !busy, onClick = { onIntent(DebtIntent.DisconnectServer) }) { Text("Ngắt kết nối") }
            }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = { show = false }) { Text("Đóng") } },
    )
}

@Composable
internal fun ServerCheckLine(check: ServerCheck, onRetry: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(check.summary(), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
            color = if (check.failure == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error)
        TextButton(onClick = onRetry, enabled = !check.checking) { Text("Kiểm tra lại") }
    }
}

private val TIME = DateTimeFormatter.ofPattern("HH:mm")

internal fun ServerCheck.summary(zone: ZoneId = ZoneId.systemDefault()): String {
    if (checking) return "Đang hỏi SePay…"
    val time = checkedAt?.let { "Cập nhật ${TIME.format(Instant.ofEpochMilli(it).atZone(zone))}." }
    val text = failure?.let { "${it.message} Bạn vẫn có thể tự xác nhận." } ?: when (payment?.status) {
        null -> "Chưa hỏi SePay."
        ServerStatus.PENDING -> "SePay chưa báo tiền vào."
        ServerStatus.EXPIRED -> "Đã quá hạn kiểm tra qua SePay. Hãy xem lịch sử ngân hàng."
        ServerStatus.CLOSED -> "Yêu cầu đã đóng trên máy chủ. Hãy xem lịch sử ngân hàng."
        else -> "Kết quả từ SePay."
    }
    return listOfNotNull(text, time).joinToString(" ")
}
