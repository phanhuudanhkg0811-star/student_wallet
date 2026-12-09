package com.example.student_wallet.feature.scanner.debt

import android.content.ClipData
import android.content.ClipboardManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.feature.scanner.common.form.DraftDates
import com.example.student_wallet.feature.scanner.common.ui.ScannerScaffold
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun DebtPaymentRoute(onBack: () -> Unit) {
    val viewModel: DebtViewModel = koinViewModel()
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    // Saved with the screen: the app may be recreated while the photo picker is open.
    var pickingForId by rememberSaveable { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        val requestId = pickingForId
        pickingForId = null
        if (uri != null && requestId != null) {
            viewModel.onIntent(
                DebtIntent.AttachReceipt(requestId) { store -> store.importFromUri(uri) },
            )
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is DebtEffect.ShowMessage -> launch {
                    snackbarHostState.showSnackbar(effect.message)
                }
            }
        }
    }

    DebtPaymentContent(
        state = state,
        snackbarHostState = snackbarHostState,
        onIntent = viewModel::onIntent,
        onBack = onBack,
        onPickReceipt = { requestId ->
            pickingForId = requestId
            picker.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
            )
        },
        onCopy = { label, value ->
            context.getSystemService(ClipboardManager::class.java)
                .setPrimaryClip(ClipData.newPlainText(label, value))
            scope.launch {
                snackbarHostState.currentSnackbarData?.dismiss()
                snackbarHostState.showSnackbar("Đã sao chép: $label")
            }
        },
    )
}

@Composable
private fun DebtPaymentContent(
    state: DebtUiState,
    snackbarHostState: SnackbarHostState,
    onIntent: (DebtIntent) -> Unit,
    onBack: () -> Unit,
    onPickReceipt: (requestId: String) -> Unit,
    onCopy: (label: String, value: String) -> Unit,
) {
    val page = state.page
    BackHandler(enabled = page != DebtPage.LIST) { onIntent(DebtIntent.Close) }

    ScannerScaffold(
        title = when (page) {
            DebtPage.LIST -> "Thu nợ bằng VietQR"
            DebtPage.ACCOUNT_FORM -> "Tài khoản nhận tiền"
            DebtPage.REQUEST_FORM -> "Yêu cầu trả nợ mới"
            DebtPage.DETAIL -> "Mã nhận tiền"
        },
        onBack = { if (page == DebtPage.LIST) onBack() else onIntent(DebtIntent.Close) },
        snackbarHostState = snackbarHostState,
    ) { padding ->
        val modifier = Modifier
            .fillMaxSize()
            .padding(padding)
        when {
            state.isLoading -> Box(modifier, contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            state.accountForm != null -> AccountFormPage(
                form = state.accountForm,
                error = state.accountError,
                isSaving = state.isSaving,
                onIntent = onIntent,
                modifier = modifier,
            )
            state.requestForm != null -> RequestFormPage(
                form = state.requestForm,
                account = state.account,
                error = state.requestError,
                isSaving = state.isSaving,
                onIntent = onIntent,
                modifier = modifier,
            )
            state.selected != null -> DebtDetailPage(
                request = state.selected,
                isAttaching = state.isAttaching,
                onIntent = onIntent,
                onPickReceipt = onPickReceipt,
                onCopy = onCopy,
                modifier = modifier,
            )
            else -> DebtListPage(state = state, onIntent = onIntent, modifier = modifier)
        }
    }

    state.pendingDelete?.let { DeleteRequestDialog(request = it, onIntent = onIntent) }
    state.pendingReceiptRemoval?.let { RemoveReceiptDialog(onIntent = onIntent) }
}

@Composable
private fun DebtListPage(
    state: DebtUiState,
    onIntent: (DebtIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val requests = when (state.tab) {
        DebtTab.UNPAID -> state.unpaid
        DebtTab.PAID -> state.paid
    }
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "account") {
            AccountCard(account = state.account, onEdit = { onIntent(DebtIntent.EditAccount) })
        }
        item(key = "new") {
            Button(
                onClick = { onIntent(DebtIntent.NewRequest) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(imageVector = Icons.Filled.Add, contentDescription = null)
                Text("  Tạo yêu cầu trả nợ")
            }
        }
        item(key = "tabs") {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = state.tab == DebtTab.UNPAID,
                        onClick = { onIntent(DebtIntent.SelectTab(DebtTab.UNPAID)) },
                        label = { Text("Chưa trả (${state.unpaid.size})") },
                    )
                    FilterChip(
                        selected = state.tab == DebtTab.PAID,
                        onClick = { onIntent(DebtIntent.SelectTab(DebtTab.PAID)) },
                        label = { Text("Đã trả (${state.paid.size})") },
                    )
                }
                Text(
                    text = "Còn phải thu: ${MoneyFormatter.format(state.unpaidTotal)}",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = "Đã thu: ${MoneyFormatter.format(state.paidTotal)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (requests.isEmpty()) {
            item(key = "empty") {
                Text(
                    text = when (state.tab) {
                        DebtTab.UNPAID -> "Không có khoản nào đang chờ trả."
                        DebtTab.PAID -> "Chưa có khoản nào đã trả."
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(requests, key = { "request_${it.id}" }) { request ->
            RequestCard(
                request = request,
                onClick = { onIntent(DebtIntent.OpenRequest(request.id)) },
            )
        }
    }
}

@Composable
private fun AccountCard(account: ReceivingAccount?, onEdit: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("Tài khoản nhận tiền", style = MaterialTheme.typography.titleSmall)
            if (account == null) {
                Text("Chưa có tài khoản. Hãy lưu một lần để tạo mã VietQR.")
            } else {
                Text("${account.bankName} · ${account.accountNumber}")
                Text(account.holderName)
            }
            TextButton(onClick = onEdit, modifier = Modifier.align(Alignment.End)) {
                Text(if (account == null) "Thiết lập" else "Sửa")
            }
        }
    }
}

@Composable
private fun RequestCard(request: RepaymentRequest, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = request.debtorName,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val paidAt = request.paidAtEpochMillis
                val status = if (paidAt == null) {
                    "Tạo ngày ${DraftDates.format(request.createdAtEpochMillis)}"
                } else {
                    "Đã trả ngày ${DraftDates.format(paidAt)}"
                }
                val receiptNote = if (request.receiptPath != null) " · Có biên lai" else ""
                Text(
                    text = status + receiptNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = MoneyFormatter.format(request.amount),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}
