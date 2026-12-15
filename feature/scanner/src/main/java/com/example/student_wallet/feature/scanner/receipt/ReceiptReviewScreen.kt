package com.example.student_wallet.feature.scanner.receipt

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.feature.scanner.common.form.DraftError
import com.example.student_wallet.feature.scanner.common.form.TransactionDrafts
import com.example.student_wallet.feature.scanner.common.form.TransactionFormFields
import com.example.student_wallet.feature.scanner.common.ui.DetailToggle
import com.example.student_wallet.feature.scanner.common.ui.rememberDraftExit
import com.example.student_wallet.feature.scanner.common.ui.ScannerAction
import com.example.student_wallet.feature.scanner.common.ui.ScannerCard
import com.example.student_wallet.feature.scanner.common.ui.ScannerScaffold
import java.io.File
import java.time.format.DateTimeFormatter
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

/**
 * Checks the values read from a receipt before they become a transaction.
 *
 * @param imagePath temporary picture; it is deleted once saved or when the user leaves.
 */
@Composable
fun ReceiptReviewRoute(
    imagePath: String,
    onBack: () -> Unit,
    onSaved: (String, String) -> Unit,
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
                is ReceiptReviewEffect.Saved -> {
                    val saved = viewModel.uiState.value
                    val draft = saved.draft
                    val amount = MoneyFormatter.format(draft.amountText.toLong())
                    val category = TransactionDrafts.selectedCategory(draft, saved.categories)?.name
                    currentOnSaved(effect.path, listOfNotNull(amount, category).joinToString(" · "))
                }
                ReceiptReviewEffect.Close -> currentOnBack()
            }
        }
    }

    ReceiptReviewContent(state = state, onIntent = viewModel::onIntent)
}

@Composable
private fun ReceiptReviewContent(
    state: ReceiptReviewUiState,
    onIntent: (ReceiptReviewIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showPicture by rememberSaveable { mutableStateOf(false) }

    var inspectTotal by rememberSaveable { mutableStateOf(false) }
    val exit = rememberDraftExit(state.hasEdits, state.isSaving) { onIntent(ReceiptReviewIntent.Leave) }
    BackHandler(onBack = exit)
    var attempt by rememberSaveable { mutableIntStateOf(0) }
    ScannerScaffold(
        title = "Đối chiếu hóa đơn",
        onBack = exit,
        modifier = modifier,
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ScannerCard {
                    Row(
                        Modifier.fillMaxWidth().clickable { inspectTotal = false; showPicture = true }.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AsyncImage(
                            model = File(state.imagePath),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(48.dp, 60.dp).clip(MaterialTheme.shapes.small),
                        )
                        Column(Modifier.weight(1f)) {
                            Text(state.detection.storeName ?: "Ảnh hóa đơn", style = MaterialTheme.typography.titleMedium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                when (state.scanStatus) {
                                    ReceiptScanStatus.Scanning -> "Đang đọc ảnh…"
                                    is ReceiptScanStatus.Failed -> "Không đọc được ảnh"
                                    ReceiptScanStatus.Completed -> if (state.detection.isEmpty) {
                                        "Chưa nhận diện được"
                                    } else "Đã đọc từ ảnh"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text("Xem ảnh", color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.titleSmall)
                    }
                }
                val retry = { onIntent(ReceiptReviewIntent.RetryScan) }
                when (val status = state.scanStatus) {
                    ReceiptScanStatus.Scanning -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    is ReceiptScanStatus.Failed -> {
                        Text(status.message, color = MaterialTheme.colorScheme.error)
                        OutlinedButton(onClick = retry) { Text("Thử lại") }
                    }
                    ReceiptScanStatus.Completed -> if (state.detection.isEmpty) {
                        Text("Hãy nhập tay hoặc thử đọc lại ảnh.")
                        OutlinedButton(onClick = retry) { Text("Thử lại") }
                    }
                }
                if (state.scanStatus == ReceiptScanStatus.Completed && !state.detection.isEmpty) {
                    val missing = buildList {
                        if (state.detection.totalAmount == null && state.draft.amountText.isEmpty()) add("số tiền")
                        if (state.detection.storeName == null && state.draft.note.isBlank()) add("cửa hàng")
                        if (state.detection.date == null) add("ngày")
                        if (state.draft.categoryId == null) add("danh mục")
                    }
                    if (missing.isNotEmpty()) {
                        Text(
                            "Cần kiểm tra thêm: ${missing.joinToString()}.",
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                Text("Kiểm tra trước khi lưu", style = MaterialTheme.typography.titleMedium)
                if (state.detection.estimated) {
                    Text(
                        "Chưa xác định được dòng tổng. Hãy đối chiếu số tiền gợi ý với ảnh trước khi lưu.",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                TransactionFormFields(
                    inspectLabel = when {
                        state.detection.totalRegion == null -> "Xem ảnh gốc"
                        state.detection.estimated -> "Soi số gợi ý"
                        else -> "Soi dòng tổng"
                    },
                    draft = state.draft,
                    categories = state.categories,
                    onDraftChange = { onIntent(ReceiptReviewIntent.ChangeDraft(it)) },
                    validationAttempt = attempt,
                    noteLabel = "Cửa hàng / ghi chú",
                    readingAmount = state.scanStatus == ReceiptScanStatus.Scanning,
                    detectedTotal = state.detection.totalAmount,
                    onInspectTotal = {
                        inspectTotal = true
                        showPicture = true
                    },
                )
                if (!state.detection.isEmpty) {
                    DetailToggle("Kết quả đọc từ ảnh") {
                        val detection = state.detection
                        DetectionLine(if (detection.estimated) "Số tiền gợi ý" else "Tổng tiền", detection.totalAmount?.let { MoneyFormatter.format(it) })
                        DetectionLine("Cửa hàng", detection.storeName)
                        DetectionLine("Ngày", detection.date?.format(dateFormatter))
                        DetectionLine("Danh mục gợi ý", detection.categoryName)
                    }
                }
            }
            state.errorMessage?.takeUnless { message -> DraftError.entries.any { it.message == message } }
                ?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Column(Modifier.padding(vertical = 12.dp)) {
                val waitingForAmount = state.scanStatus == ReceiptScanStatus.Scanning &&
                    TransactionDrafts.parseAmount(state.draft.amountText) == null
                ScannerAction(if (state.isSaving) "Đang lưu…" else "Lưu giao dịch", !state.isSaving && !waitingForAmount) {
                    attempt++
                    onIntent(ReceiptReviewIntent.Save)
                }
            }
        }
    }

    if (showPicture) {
        ReceiptImageViewer(
            imagePath = state.imagePath,
            region = state.detection.totalRegion.takeIf { inspectTotal },
            onDismiss = { showPicture = false },
        )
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
