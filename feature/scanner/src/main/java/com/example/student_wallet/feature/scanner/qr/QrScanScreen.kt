package com.example.student_wallet.feature.scanner.qr

import android.content.ClipData
import android.content.ClipboardManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.payment.PaymentQr
import com.example.student_wallet.feature.scanner.common.camera.CameraPermissionGate
import com.example.student_wallet.feature.scanner.common.form.TransactionDrafts
import com.example.student_wallet.feature.scanner.common.form.TransactionFormFields
import com.example.student_wallet.feature.scanner.common.ui.ScannerScaffold
import org.koin.compose.viewmodel.koinViewModel

private const val NO_TRANSFER_NOTICE =
    "Màn hình này chỉ ghi lại giao dịch, không chuyển tiền. " +
        "Hãy thanh toán trong ứng dụng ngân hàng hoặc MoMo của bạn."

@Composable
fun QrScanRoute(onBack: () -> Unit) {
    val viewModel = koinViewModel<QrScanViewModel>()
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val imagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) viewModel.onIntent(QrScanIntent.ImagePicked(uri.toString()))
    }

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is QrScanEffect.CopyToClipboard -> {
                    context.getSystemService(ClipboardManager::class.java)
                        ?.setPrimaryClip(ClipData.newPlainText("Số tài khoản", effect.text))
                    snackbarHostState.showSnackbar("Đã sao chép ${effect.text}")
                }
            }
        }
    }

    BackHandler(enabled = state.payment != null) {
        viewModel.onIntent(QrScanIntent.ScanAnother)
    }

    QrScanContent(
        state = state,
        snackbarHostState = snackbarHostState,
        onIntent = viewModel::onIntent,
        onPickImage = {
            imagePicker.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
            )
        },
        onBack = {
            if (state.payment != null) viewModel.onIntent(QrScanIntent.ScanAnother) else onBack()
        },
    )
}

@Composable
private fun QrScanContent(
    state: QrScanUiState,
    snackbarHostState: SnackbarHostState,
    onIntent: (QrScanIntent) -> Unit,
    onPickImage: () -> Unit,
    onBack: () -> Unit,
) {
    ScannerScaffold(
        title = "Quét mã VietQR / MoMo",
        onBack = onBack,
        snackbarHostState = snackbarHostState,
    ) { padding ->
        val modifier = Modifier
            .fillMaxSize()
            .padding(padding)
        val payment = state.payment
        if (payment == null) {
            ScanPane(state, onIntent, onPickImage, modifier)
        } else {
            ResultPane(payment, state, onIntent, modifier)
        }
    }
}

@Composable
private fun ScanPane(
    state: QrScanUiState,
    onIntent: (QrScanIntent) -> Unit,
    onPickImage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier) {
        CameraPermissionGate(
            rationale = "Cần quyền camera để quét mã QR thanh toán. " +
                "Bạn cũng có thể chọn ảnh mã QR có sẵn mà không cần camera.",
            modifier = Modifier.verticalScroll(rememberScrollState()),
            fallback = {
                ScanActions(state, onIntent, onPickImage)
            },
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                QrCameraScanner(
                    onFrameScanned = { onIntent(QrScanIntent.FrameScanned(it)) },
                    onFrameFailed = { onIntent(QrScanIntent.FrameFailed(it)) },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                )
                ScanActions(
                    state = state,
                    onIntent = onIntent,
                    onPickImage = onPickImage,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
    }
}

/** Scan feedback and the gallery button; usable with or without the camera. */
@Composable
private fun ScanActions(
    state: QrScanUiState,
    onIntent: (QrScanIntent) -> Unit,
    onPickImage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        state.scannerError?.let { ErrorText(it) }
        state.scanMessage?.let { message ->
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(start = 12.dp, top = 12.dp, end = 12.dp)) {
                    Text(message)
                    TextButton(
                        onClick = { onIntent(QrScanIntent.DismissScanMessage) },
                        modifier = Modifier.align(Alignment.End),
                    ) { Text("Đóng") }
                }
            }
        }
        if (state.isDecodingImage) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text("Đang đọc mã QR trong ảnh...")
        }
        OutlinedButton(
            onClick = onPickImage,
            enabled = !state.isDecodingImage,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(imageVector = Icons.Filled.PhotoLibrary, contentDescription = null)
            Text("  Chọn ảnh mã QR từ thư viện")
        }
        Text(
            text = NO_TRANSFER_NOTICE,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun ResultPane(
    payment: PaymentQr,
    state: QrScanUiState,
    onIntent: (QrScanIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PaymentDetails(
            payment = payment,
            onCopyAccountNumber = { onIntent(QrScanIntent.CopyAccountNumber) },
        )
        Text(
            text = NO_TRANSFER_NOTICE,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (state.isSaved) {
            SavedConfirmation(state)
        } else {
            Text("Ghi lại giao dịch", style = MaterialTheme.typography.titleMedium)
            state.amountNotice?.let { ErrorText(it) }
            TransactionFormFields(
                draft = state.draft,
                categories = state.categories,
                onDraftChange = { onIntent(QrScanIntent.ChangeDraft(it)) },
            )
            state.formError?.let { ErrorText(it) }
            Button(
                onClick = { onIntent(QrScanIntent.Save) },
                enabled = !state.isSaving,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (state.isSaving) "Đang lưu..." else "Lưu giao dịch")
            }
        }

        OutlinedButton(
            onClick = { onIntent(QrScanIntent.ScanAnother) },
            enabled = !state.isSaving,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Quét mã khác")
        }
    }
}

@Composable
private fun PaymentDetails(
    payment: PaymentQr,
    onCopyAccountNumber: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Thông tin trong mã", style = MaterialTheme.typography.titleMedium)
            DetailRow("Loại mã", PaymentQrDraftMapper.sourceLabel(payment.source))
            PaymentQrDraftMapper.bankLabel(payment)?.let { DetailRow("Ngân hàng", it) }
            payment.accountNumber?.let { accountNumber ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    DetailRow(
                        label = PaymentQrDraftMapper.accountLabel(payment),
                        value = accountNumber,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onCopyAccountNumber) {
                        Icon(
                            imageVector = Icons.Filled.ContentCopy,
                            contentDescription = "Sao chép số tài khoản",
                        )
                    }
                }
            }
            payment.recipientName?.let { DetailRow("Người nhận", it) }
            DetailRow(
                "Số tiền",
                payment.amount?.let { MoneyFormatter.format(it) } ?: "Mã không kèm số tiền",
            )
            payment.content?.let { DetailRow("Nội dung", it) }
        }
    }
}

@Composable
private fun DetailRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(text = value, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun SavedConfirmation(state: QrScanUiState) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("Đã lưu giao dịch", style = MaterialTheme.typography.titleMedium)
            TransactionDrafts.parseAmount(state.draft.amountText)?.let {
                Text(MoneyFormatter.format(it), style = MaterialTheme.typography.headlineSmall)
            }
            TransactionDrafts.selectedCategory(state.draft, state.categories)?.let {
                Text("${it.emoji} ${it.name}")
            }
        }
    }
}

@Composable
private fun ErrorText(message: String) {
    Text(
        text = message,
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodyMedium,
    )
}
