package com.example.student_wallet.feature.scanner.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.ui.theme.financeColors
import com.example.student_wallet.feature.scanner.common.form.DraftDates
import com.example.student_wallet.feature.scanner.common.ui.ScannerScaffold
import org.koin.compose.viewmodel.koinViewModel
import java.io.File

@Composable
fun ReceiptLibraryRoute(onBack: () -> Unit) {
    val viewModel: ReceiptLibraryViewModel = koinViewModel()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LifecycleResumeEffect(viewModel) {
        viewModel.onIntent(ReceiptLibraryIntent.Refresh)
        onPauseOrDispose { }
    }
    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is ReceiptLibraryEffect.ShowMessage ->
                    snackbarHostState.showSnackbar(effect.message)
            }
        }
    }

    // Only one of these is enabled at a time: the viewer closes first, then the selection.
    BackHandler(enabled = uiState.viewerItem != null) {
        viewModel.onIntent(ReceiptLibraryIntent.CloseViewer)
    }
    BackHandler(enabled = uiState.viewerItem == null && uiState.isSelecting) {
        viewModel.onIntent(ReceiptLibraryIntent.ClearSelection)
    }

    // Held here so the grid keeps its position while the viewer is open.
    val gridState = rememberLazyGridState()
    val viewerItem = uiState.viewerItem
    if (viewerItem != null) {
        ReceiptViewer(
            item = viewerItem,
            position = uiState.viewerIndex,
            count = uiState.receipts.size,
            isDeleting = uiState.isDeleting,
            snackbarHostState = snackbarHostState,
            onIntent = viewModel::onIntent,
        )
    } else {
        ScannerScaffold(
            title = "Thư viện hóa đơn",
            onBack = {
                if (uiState.isSelecting) {
                    viewModel.onIntent(ReceiptLibraryIntent.ClearSelection)
                } else {
                    onBack()
                }
            },
            snackbarHostState = snackbarHostState,
        ) { padding ->
            ReceiptLibraryContent(
                uiState = uiState,
                gridState = gridState,
                onIntent = viewModel::onIntent,
                modifier = Modifier.padding(padding),
            )
        }
    }

    uiState.deleteConfirmation?.let { confirmation ->
        DeleteReceiptsDialog(
            confirmation = confirmation,
            onConfirm = { viewModel.onIntent(ReceiptLibraryIntent.ConfirmDelete) },
            onDismiss = { viewModel.onIntent(ReceiptLibraryIntent.DismissDelete) },
        )
    }
}

@Composable
internal fun ReceiptLibraryContent(
    uiState: ReceiptLibraryUiState,
    gridState: LazyGridState,
    onIntent: (ReceiptLibraryIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    when {
        uiState.isLoading -> Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }

        uiState.receipts.isEmpty() -> EmptyLibrary(
            loadFailed = uiState.loadFailed,
            onRetry = { onIntent(ReceiptLibraryIntent.Refresh) },
            modifier = modifier,
        )

        else -> Column(modifier.fillMaxSize()) {
            if (uiState.isSelecting) {
                SelectionHeader(uiState = uiState, onIntent = onIntent)
            } else {
                LibraryHeader(count = uiState.receipts.size, totalBytes = uiState.totalSizeBytes)
            }
            if (uiState.isDeleting) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 150.dp),
                state = gridState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(uiState.receipts, key = { it.path }) { item ->
                    ReceiptCard(
                        item = item,
                        isSelecting = uiState.isSelecting,
                        isSelected = item.path in uiState.selectedPaths,
                        onClick = {
                            onIntent(
                                if (uiState.isSelecting) {
                                    ReceiptLibraryIntent.ToggleSelection(item.path)
                                } else {
                                    ReceiptLibraryIntent.OpenReceipt(item.path)
                                },
                            )
                        },
                        onLongClick = {
                            onIntent(ReceiptLibraryIntent.ToggleSelection(item.path))
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun LibraryHeader(count: Int, totalBytes: Long) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(
            text = "$count ảnh • ${StorageSizeFormatter.format(totalBytes)}",
            style = MaterialTheme.typography.titleMedium,
        )
        Text(
            text = "Nhấn giữ một ảnh để chọn nhiều ảnh.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SelectionHeader(
    uiState: ReceiptLibraryUiState,
    onIntent: (ReceiptLibraryIntent) -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(
            text = "Đã chọn ${uiState.selectedPaths.size}/${uiState.receipts.size} ảnh • " +
                StorageSizeFormatter.format(uiState.selectedSizeBytes),
            style = MaterialTheme.typography.titleMedium,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = { onIntent(ReceiptLibraryIntent.SelectAll) }) {
                Text("Chọn tất cả")
            }
            TextButton(onClick = { onIntent(ReceiptLibraryIntent.ClearSelection) }) {
                Text("Bỏ chọn")
            }
            Button(
                onClick = { onIntent(ReceiptLibraryIntent.RequestDeleteSelected) },
                enabled = !uiState.isDeleting,
            ) {
                Text("Xóa")
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ReceiptCard(
    item: ReceiptItem,
    isSelecting: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    var failed by remember(item.path) { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth()) {
        Column(
            Modifier.combinedClickable(
                onClickLabel = if (isSelecting) "Chọn ảnh" else "Xem ảnh",
                onLongClickLabel = "Chọn ảnh",
                onClick = onClick,
                onLongClick = onLongClick,
            ),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(3f / 4f)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                AsyncImage(
                    model = File(item.path),
                    contentDescription = "Ảnh hóa đơn ngày " +
                        DraftDates.format(item.lastModifiedMillis),
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    onSuccess = { failed = false },
                    onError = { failed = true },
                )
                if (failed) {
                    Icon(
                        imageVector = Icons.Filled.BrokenImage,
                        contentDescription = "Không mở được ảnh",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (isSelecting) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp),
                        shape = MaterialTheme.shapes.extraLarge,
                        color = MaterialTheme.colorScheme.surface,
                    ) {
                        Icon(
                            imageVector = if (isSelected) {
                                Icons.Filled.CheckCircle
                            } else {
                                Icons.Filled.RadioButtonUnchecked
                            },
                            contentDescription = if (isSelected) "Đã chọn" else "Chưa chọn",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .padding(2.dp)
                                .size(24.dp),
                        )
                    }
                }
            }
            Column(Modifier.padding(10.dp)) {
                Text(
                    text = DraftDates.format(item.lastModifiedMillis),
                    style = MaterialTheme.typography.labelLarge,
                )
                Text(
                    text = StorageSizeFormatter.format(item.sizeBytes),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LinkedTransactionSummary(item.transactions, item.debtRequestCount)
            }
        }
    }
}

/** Amount and category of the newest linked transaction. Always two lines so cards line up. */
@Composable
private fun LinkedTransactionSummary(transactions: List<Transaction>, debtRequestCount: Int) {
    val transaction = transactions.firstOrNull()
    if (transaction == null) {
        Text(
            text = if (debtRequestCount > 0) "Biên lai trả nợ" else "Chưa gắn giao dịch",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            minLines = 2,
        )
        return
    }
    val isIncome = transaction.type == TransactionType.INCOME
    Text(
        text = MoneyFormatter.formatSigned(transaction.amount, isIncome),
        style = MaterialTheme.typography.titleSmall,
        color = if (isIncome) {
            MaterialTheme.financeColors.income
        } else {
            MaterialTheme.financeColors.expense
        },
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
    val others = transactions.size - 1
    Text(
        text = "${transaction.categoryEmoji} ${transaction.categoryName}" +
            if (others > 0) " (+$others)" else "",
        style = MaterialTheme.typography.bodySmall,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun EmptyLibrary(loadFailed: Boolean, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = Icons.Filled.PhotoLibrary,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(56.dp),
        )
        Text(
            text = if (loadFailed) "Không đọc được thư viện ảnh" else "Chưa có ảnh hóa đơn",
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        if (loadFailed) {
            Button(onClick = onRetry) { Text("Thử lại") }
        } else {
            Text(
                text = "Ảnh hóa đơn bạn lưu khi quét sẽ xuất hiện ở đây.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun DeleteReceiptsDialog(
    confirmation: DeleteConfirmation,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val linked = confirmation.linkedTransactionCount
    val message = buildString {
        append("Giải phóng ")
        append(StorageSizeFormatter.format(confirmation.freedBytes))
        append(" bộ nhớ. Không thể hoàn tác.")
        if (linked > 0) {
            append("\n\n$linked giao dịch đang gắn ảnh vẫn được giữ lại, ")
            append("nhưng sẽ không còn ảnh hóa đơn.")
        }
        val debts = confirmation.linkedDebtRequestCount
        if (debts > 0) {
            append("\n\n$debts khoản nhận trả nợ đang dùng ảnh này làm biên lai ")
            append("sẽ không còn ảnh biên lai.")
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (confirmation.receiptCount == 1) {
                    "Xóa ảnh hóa đơn?"
                } else {
                    "Xóa ${confirmation.receiptCount} ảnh hóa đơn?"
                },
            )
        },
        text = { Text(message) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("Xóa", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Hủy") }
        },
    )
}
