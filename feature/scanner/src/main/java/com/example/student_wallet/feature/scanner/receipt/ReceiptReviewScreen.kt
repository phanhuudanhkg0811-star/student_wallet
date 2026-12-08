package com.example.student_wallet.feature.scanner.receipt

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.feature.scanner.common.form.TransactionFormFields
import com.example.student_wallet.feature.scanner.common.ui.ScannerScaffold
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import java.io.File
import java.time.format.DateTimeFormatter

/**
 * Checks the values read from a receipt before they become a transaction.
 *
 * @param imagePath temporary picture; it is deleted once saved or when the user leaves.
 */
@Composable
fun ReceiptReviewRoute(
    imagePath: String,
    onBack: () -> Unit,
    onSaved: () -> Unit,
) {
    // Keyed by picture so that a new capture never reuses the previous screen state.
    val viewModel: ReceiptReviewViewModel = koinViewModel(key = "receipt-review:$imagePath") {
        parametersOf(imagePath)
    }
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val currentOnBack by rememberUpdatedState(onBack)
    val currentOnSaved by rememberUpdatedState(onSaved)

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                ReceiptReviewEffect.Saved -> currentOnSaved()
                ReceiptReviewEffect.Close -> currentOnBack()
            }
        }
    }

    BackHandler { viewModel.onIntent(ReceiptReviewIntent.Leave) }

    ReceiptReviewContent(state = state, onIntent = viewModel::onIntent)
}

@Composable
private fun ReceiptReviewContent(
    state: ReceiptReviewUiState,
    onIntent: (ReceiptReviewIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showPicture by rememberSaveable { mutableStateOf(false) }

    ScannerScaffold(
        title = "Đối chiếu hóa đơn",
        onBack = { onIntent(ReceiptReviewIntent.Leave) },
        modifier = modifier,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ReceiptPreview(imagePath = state.imagePath, onClick = { showPicture = true })

            ScanResultCard(
                status = state.scanStatus,
                detection = state.detection,
                onRetry = { onIntent(ReceiptReviewIntent.RetryScan) },
            )

            TransactionFormFields(
                draft = state.draft,
                categories = state.categories,
                onDraftChange = { onIntent(ReceiptReviewIntent.ChangeDraft(it)) },
            )

            state.errorMessage?.let {
                Text(text = it, color = MaterialTheme.colorScheme.error)
            }

            Button(
                onClick = { onIntent(ReceiptReviewIntent.Save) },
                enabled = !state.isSaving,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (state.isSaving) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("Đang lưu...")
                } else {
                    Text("Lưu giao dịch")
                }
            }
        }
    }

    if (showPicture) {
        ReceiptImageViewer(imagePath = state.imagePath, onDismiss = { showPicture = false })
    }
}

@Composable
private fun ReceiptPreview(imagePath: String, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        AsyncImage(
            model = File(imagePath),
            contentDescription = "Ảnh hóa đơn, chạm để phóng to",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxWidth()
                .height(240.dp)
                .clip(MaterialTheme.shapes.medium)
                .clickable(onClick = onClick),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Filled.ZoomIn,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = "Chạm vào ảnh để phóng to",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ScanResultCard(
    status: ReceiptScanStatus,
    detection: ReceiptDetection,
    onRetry: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when (status) {
                ReceiptScanStatus.Scanning -> {
                    Text("Đang đọc hóa đơn... Bạn vẫn có thể nhập tay.")
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                is ReceiptScanStatus.Failed -> {
                    Text(text = status.message, color = MaterialTheme.colorScheme.error)
                    OutlinedButton(onClick = onRetry) { Text("Thử lại") }
                }
                ReceiptScanStatus.Completed -> DetectionSummary(detection, onRetry)
            }
        }
    }
}

@Composable
private fun DetectionSummary(detection: ReceiptDetection, onRetry: () -> Unit) {
    Text(
        text = if (detection.isEmpty) {
            "Không nhận diện được thông tin nào. Hãy nhập tay."
        } else {
            "Kết quả nhận diện, hãy kiểm tra trước khi lưu"
        },
        style = MaterialTheme.typography.titleSmall,
    )
    DetectionLine("Tổng tiền", detection.totalAmount?.let { MoneyFormatter.format(it) })
    DetectionLine("Cửa hàng", detection.storeName)
    DetectionLine("Ngày", detection.date?.format(dateFormatter))
    DetectionLine("Danh mục gợi ý", detection.categoryName)
    if (detection.isEmpty) {
        OutlinedButton(onClick = onRetry) { Text("Thử lại") }
    }
}

@Composable
private fun DetectionLine(label: String, value: String?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = if (value != null) Icons.Filled.CheckCircle else Icons.Filled.ErrorOutline,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = if (value != null) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outline
            },
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = "$label: ${value ?: "chưa nhận diện được"}",
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

private val dateFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")
