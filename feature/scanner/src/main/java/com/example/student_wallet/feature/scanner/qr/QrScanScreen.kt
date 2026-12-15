package com.example.student_wallet.feature.scanner.qr

import android.content.ClipData
import android.content.ClipboardManager
import android.net.Uri
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import com.example.student_wallet.feature.scanner.common.ui.PrivateAccount
import com.example.student_wallet.feature.scanner.common.ui.maskedAccount
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.payment.PaymentQr
import com.example.student_wallet.feature.scanner.common.camera.CameraPermissionGate
import com.example.student_wallet.feature.scanner.common.form.DraftError
import com.example.student_wallet.feature.scanner.common.form.TransactionFormFields
import com.example.student_wallet.feature.scanner.common.ui.DetailToggle
import com.example.student_wallet.feature.scanner.common.ui.ScannerAction
import com.example.student_wallet.feature.scanner.common.ui.ScannerCard
import com.example.student_wallet.feature.scanner.common.ui.ScannerScaffold
import com.example.student_wallet.feature.scanner.common.ui.SuccessIcon
import com.example.student_wallet.feature.scanner.common.ui.rememberDraftExit
import org.koin.compose.viewmodel.koinViewModel

private const val NO_TRANSFER_NOTICE = "Chỉ ghi vào sổ, không chuyển tiền."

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
                        ?.setPrimaryClip(ClipData.newPlainText(effect.label, effect.text))
                    // Android 13 and later show a clipboard confirmation automatically.
                    if (android.os.Build.VERSION.SDK_INT < 33) {
                        snackbarHostState.showSnackbar("Đã sao chép ${effect.label.replaceFirstChar { it.lowercase() }}")
                    }
                }
            }
        }
    }

    val exit = rememberDraftExit(state.hasEdits && !state.isSaved, state.isSaving) {
        when {
            state.imageUri != null -> viewModel.onIntent(QrScanIntent.ScanAnother)
            state.isSaved || (state.payment == null && state.choices.isEmpty()) -> onBack()
            state.payment != null && state.choices.isNotEmpty() -> viewModel.onIntent(QrScanIntent.ReturnToChoices)
            else -> viewModel.onIntent(QrScanIntent.ScanAnother)
        }
    }
    val scanAgain = rememberDraftExit(state.hasEdits && !state.isSaved, state.isSaving) {
        viewModel.onIntent(QrScanIntent.ScanAnother)
    }
    BackHandler(enabled = state.payment != null || state.choices.isNotEmpty() || state.imageUri != null, onBack = exit)
    val haptic = LocalHapticFeedback.current
    var acknowledged by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.payment) {
        if (state.payment != null && !acknowledged) haptic.performHapticFeedback(HapticFeedbackType.Confirm)
        acknowledged = state.payment != null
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
        onBack = exit,
        onScanAgain = scanAgain,
    )
}

@Composable
private fun QrScanContent(
    state: QrScanUiState,
    snackbarHostState: SnackbarHostState,
    onIntent: (QrScanIntent) -> Unit,
    onPickImage: () -> Unit,
    onBack: () -> Unit,
    onScanAgain: () -> Unit,
) {
    ScannerScaffold(
        title = when {
            state.payment == null -> "Quét mã QR"
            else -> "Ghi giao dịch từ QR"
        },
        onBack = onBack,
        snackbarHostState = snackbarHostState,
    ) { padding ->
        val modifier = Modifier
            .fillMaxSize()
            .padding(padding)
        val payment = state.payment
        if (payment == null && state.choices.isNotEmpty()) {
            Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Chọn người nhận", style = MaterialTheme.typography.headlineSmall)
                Text("Có ${state.choices.size} mã thanh toán. Hãy kiểm tra số tiền và tài khoản.")
                for (choice in state.choices) {
                    ScannerCard {
                        Column(Modifier.fillMaxWidth().padding(12.dp)) {
                            Text(
                                choice.amount?.let { MoneyFormatter.format(it) } ?: "Nhập số tiền sau",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            choice.recipientName?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
                            Text(
                                listOfNotNull(PaymentQrDraftMapper.sourceLabel(choice.source),
                                    PaymentQrDraftMapper.bankLabel(choice)).joinToString(" · "),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            choice.accountNumber?.let { PrivateAccount(it) }
                            choice.content?.let { Text(it, maxLines = 2) }
                            OutlinedButton(
                                onClick = { onIntent(QrScanIntent.Choose(choice)) },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text("Chọn mã này") }
                        }
                    }
                }
                TextButton(onClick = onBack) { Text("Quét lại") }
            }
        } else if (payment == null) {
            ScanPane(state, onIntent, onPickImage, modifier)
        } else {
            ResultPane(payment, state, onIntent, onBack, onScanAgain, modifier)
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
    val imageUri = state.imageUri
    if (imageUri != null) {
        Column(modifier) {
            Box(
                Modifier.weight(1f).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant),
            ) {
                AsyncImage(
                    model = remember(imageUri) { Uri.parse(imageUri) },
                    contentDescription = "Ảnh mã QR đã chọn",
                    modifier = Modifier.matchParentSize().padding(12.dp),
                    contentScale = ContentScale.Fit,
                )
                val message = if (state.isDecodingImage) "Đang đọc mã…" else state.scanMessage
                if (message != null) {
                    Surface(
                        modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp).fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        color = if (state.isDecodingImage) MaterialTheme.colorScheme.surface
                            else MaterialTheme.colorScheme.errorContainer,
                    ) {
                        Text(message, Modifier.padding(12.dp), textAlign = TextAlign.Center)
                    }
                }
            }
            ScanActions(
                state, onIntent, onPickImage, Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                showGuide = false,
            )
            TextButton(
                onClick = { onIntent(QrScanIntent.ScanAnother) },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Quét bằng camera") }
        }
        return
    }
    Box(modifier = modifier) {
        CameraPermissionGate(
            rationale = "Cần quyền camera để quét mã QR thanh toán. " +
                "Bạn cũng có thể chọn ảnh mã QR có sẵn mà không cần camera.",
            fallback = {
                ScanActions(state, onIntent, onPickImage, showGuide = false)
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
    showGuide: Boolean = true,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (showGuide && state.scannerError == null && !state.isDecodingImage) {
            Text("Đưa mã VietQR hoặc MoMo vào khung", style = MaterialTheme.typography.titleSmall)
        }
        state.scannerError?.let { ErrorText(it) }
        state.scanMessage?.takeIf { state.imageUri == null }?.let { message ->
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
        OutlinedButton(
            onClick = onPickImage,
            enabled = !state.isDecodingImage,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(imageVector = Icons.Filled.PhotoLibrary, contentDescription = null)
            Text(if (showGuide || state.imageUri != null) "Chọn ảnh mã QR từ thư viện" else "Chọn ảnh có sẵn",
                modifier = Modifier.padding(start = 8.dp))
        }
        Text(
            text = NO_TRANSFER_NOTICE,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ResultPane(
    payment: PaymentQr,
    state: QrScanUiState,
    onIntent: (QrScanIntent) -> Unit,
    onExit: () -> Unit,
    onScanAgain: () -> Unit,
    modifier: Modifier,
) {
    var attempt by rememberSaveable { mutableIntStateOf(0) }
    val scroll = rememberScrollState()
    if (state.isSaved) {
        Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            state.savedTransaction?.let { saved ->
                val recipient = payment.recipientName?.takeIf { it.isNotBlank() }
                    ?: payment.accountNumber?.let { "${PaymentQrDraftMapper.accountLabel(payment).lowercase()} ${maskedAccount(it)}" }
                    ?: PaymentQrDraftMapper.sourceLabel(payment.source)
                SavedConfirmation("Đã ghi sổ ${MoneyFormatter.format(saved.amount)} cho $recipient vào danh mục ${saved.categoryName}.")
            }
            Text(NO_TRANSFER_NOTICE, style = MaterialTheme.typography.bodyMedium)
            ScannerAction("Xong", onClick = onExit)
            OutlinedButton(onClick = { onIntent(QrScanIntent.ScanAnother) },
                modifier = Modifier.fillMaxWidth()) { Text("Quét tiếp") }
        }
        return
    }
    val progress = remember(payment) { Animatable(0f) }
    LaunchedEffect(payment) { progress.animateTo(1f, tween(380)) }
    val accent = MaterialTheme.colorScheme.primary
    Column(modifier.padding(horizontal = 16.dp)) {
        Column(
            Modifier.weight(1f).padding(bottom = 10.dp).verticalScroll(scroll).padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ScannerCard(Modifier.drawWithContent {
                val p = progress.value
                if (p < 1f) {
                    val side = size.width * .78f
                    val w = side + (size.width - side) * p
                    val h = side + (size.height - side) * p
                    drawRoundRect(accent.copy(alpha = 1f - p),
                        topLeft = Offset((size.width - w) / 2, side * .55f * (1f - p)),
                        size = Size(w, h), cornerRadius = CornerRadius(16.dp.toPx()),
                        style = Stroke(3.dp.toPx()))
                }
                drawContent()
            }.graphicsLayer {
                alpha = progress.value
                translationY = (1f - progress.value) * 32.dp.toPx()
            }) {
                Row(
                    Modifier.fillMaxWidth().padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.primaryContainer) {
                        Icon(Icons.Filled.AccountBalance, null, Modifier.padding(10.dp).size(24.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            listOfNotNull(
                                PaymentQrDraftMapper.sourceLabel(payment.source),
                                PaymentQrDraftMapper.bankLabel(payment),
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        payment.recipientName?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
                        payment.accountNumber?.let { PrivateAccount(it) }
                    }
                    if (payment.accountNumber != null) {
                        IconButton(onClick = { onIntent(QrScanIntent.CopyAccountNumber) }) {
                            Icon(
                                Icons.Filled.ContentCopy,
                                "Sao chép ${PaymentQrDraftMapper.accountLabel(payment).replaceFirstChar { it.lowercase() }}",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
            Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.primaryContainer) {
                Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Filled.Info, null, Modifier.size(20.dp))
                    Text(NO_TRANSFER_NOTICE, style = MaterialTheme.typography.bodyMedium)
                }
            }
            state.amountNotice?.let { ErrorText(it) }
            TransactionFormFields(
                draft = state.draft,
                categories = state.categories,
                onDraftChange = { onIntent(QrScanIntent.ChangeDraft(it)) },
                validationAttempt = attempt,
                noteLabel = "Ghi chú",
                categoryRequired = payment.amount == null,
            )
            DetailToggle("Nội dung mã gốc") {
                payment.accountNumber?.let { Text("${PaymentQrDraftMapper.accountLabel(payment)}: ${maskedAccount(it)}") }
                Text(payment.amount?.let { "Số tiền: ${MoneyFormatter.format(it)}" } ?: state.amountNotice ?: "Mã không kèm số tiền")
                payment.content?.let { Text("Nội dung: $it") }
            }
        }
        state.formError?.takeUnless { message -> DraftError.entries.any { it.message == message } }
            ?.let { ErrorText(it) }
        ScannerAction(if (state.isSaving) "Đang lưu…" else "Lưu giao dịch", !state.isSaving) {
            attempt++
            onIntent(QrScanIntent.Save)
        }
        if (!WindowInsets.isImeVisible) {
            if (state.choices.isNotEmpty()) {
                TextButton(onClick = onExit, enabled = !state.isSaving, modifier = Modifier.fillMaxWidth()) {
                    Text("Đổi người nhận")
                }
            }
            TextButton(onClick = onScanAgain, enabled = !state.isSaving, modifier = Modifier.fillMaxWidth()) {
                Text("Quét mã khác")
            }
        }
    }
}

@Composable
private fun SavedConfirmation(message: String) {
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
            SuccessIcon()
            Text(message, style = MaterialTheme.typography.titleMedium)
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
