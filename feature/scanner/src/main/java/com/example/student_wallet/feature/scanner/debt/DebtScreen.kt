package com.example.student_wallet.feature.scanner.debt

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Surface
import android.content.ClipData
import android.content.ClipboardManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import com.example.student_wallet.feature.scanner.common.ui.ScannerAction
import com.example.student_wallet.feature.scanner.common.ui.ScannerCard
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
                    snackbarHostState.currentSnackbarData?.dismiss()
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
    val exit = com.example.student_wallet.feature.scanner.common.ui.rememberDraftExit(
        state.edited, state.isSaving || state.isAttaching,
    ) { if (page == DebtPage.LIST) onBack() else onIntent(DebtIntent.Close) }
    BackHandler(enabled = page != DebtPage.LIST, onBack = exit)

    ScannerScaffold(
        title = when (page) {
            DebtPage.LIST -> "Thu tiền bằng QR"
            DebtPage.ACCOUNT_FORM -> "Tài khoản nhận tiền"
            DebtPage.REQUEST_FORM -> "Yêu cầu thu tiền mới"
            DebtPage.DETAIL -> if (state.selected?.isPaid == true) "Khoản đã nhận" else "Mã nhận tiền"
        },
        onBack = exit,
        snackbarHostState = snackbarHostState,
        bottomBar = {
            if (page == DebtPage.DETAIL && state.selected != null) {
                DebtStatusAction(state.selected, state.linkedTransaction, onIntent, state.isSaving || state.isAttaching,
                    state.selected.review(state.inbox, state.serverCheck?.payment))
            }
        },
    ) { padding ->
        val modifier = Modifier
            .fillMaxSize()
            .padding(padding)
        when {
            state.loadFailed -> Column(modifier.padding(24.dp), verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Không đọc được danh sách thu nợ.")
                TextButton(onClick = { onIntent(DebtIntent.Retry) }) { Text("Thử lại") }
            }
            state.isLoading -> Box(modifier, contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            state.accountForm != null -> AccountFormPage(
                initialForm = state.accountForm,
                error = state.accountError,
                isSaving = state.isSaving,
                onIntent = onIntent,
                modifier = modifier,
            )
            state.requestForm != null -> RequestFormPage(
                initialForm = state.requestForm,
                account = state.account,
                error = state.requestError,
                isSaving = state.isSaving,
                onIntent = onIntent,
                modifier = modifier,
            )
            state.selected != null -> DebtDetailPage(
                request = state.selected,
                review = state.selected.review(state.inbox, state.serverCheck?.payment),
                transaction = state.linkedTransaction,
                serverCheck = state.serverCheck,
                isAttaching = state.isAttaching || state.isSaving,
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
        item(key = "summary") {
            ScannerCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Còn phải thu", style = MaterialTheme.typography.titleSmall)
                    Text(
                        MoneyFormatter.format(state.unpaidTotal),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        "Đã nhận ${MoneyFormatter.format(state.paidTotal)}",
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val account = state.account
                        Column(Modifier.weight(1f)) {
                            Text("Tài khoản nhận tiền", style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                account?.let { "${it.bankName} · ${com.example.student_wallet.feature.scanner.common.ui.maskedAccount(it.accountNumber)}" } ?: "Chưa thiết lập",
                                style = MaterialTheme.typography.titleSmall,
                            )
                        }
                        TextButton(onClick = { onIntent(DebtIntent.EditAccount) }) {
                            Text(if (account == null) "Thiết lập" else "Sửa")
                        }
                    }
                }
            }
        }
        item(key = "new") {
            ScannerAction(if (state.account == null) "Thiết lập tài khoản nhận tiền" else "Tạo yêu cầu thu tiền") {
                onIntent(if (state.account == null) DebtIntent.EditAccount else DebtIntent.NewRequest)
            }
        }
        item(key = "inbox") { NoticeSetup(state.inbox) }
        if (state.serverAvailable && state.account != null) {
            item(key = "server") { ServerSetup(state.serverHost, state.isSaving, state.serverError, onIntent) }
        }
        item(key = "tabs") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = state.tab == DebtTab.UNPAID,
                    onClick = { onIntent(DebtIntent.SelectTab(DebtTab.UNPAID)) },
                    label = { Text("Chờ nhận (${state.unpaid.size})") },
                )
                FilterChip(
                    selected = state.tab == DebtTab.PAID,
                    onClick = { onIntent(DebtIntent.SelectTab(DebtTab.PAID)) },
                    label = { Text("Đã nhận (${state.paid.size})") },
                )
            }
        }
        if (requests.isEmpty()) {
            item(key = "empty") {
                Text(
                    text = when (state.tab) {
                        DebtTab.UNPAID -> "Không có khoản nào đang chờ nhận."
                        DebtTab.PAID -> "Chưa có khoản nào đã nhận."
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(requests, key = { "request_${it.id}" }) { request ->
            RequestCard(
                request = request,
                review = request.review(state.inbox),
                onClick = { onIntent(DebtIntent.OpenRequest(request.id)) },
            )
        }
    }
}

@Composable
private fun RequestCard(request: RepaymentRequest, review: DebtReview, onClick: () -> Unit) {
    ScannerCard(Modifier.clickable(onClick = onClick)) {
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
                Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                    Text(request.debtorName.take(1).uppercase(), style = MaterialTheme.typography.titleMedium)
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = request.debtorName,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (request.content.isNotBlank()) {
                    Text(request.content, style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (!request.isPaid) {
                    Text(listOfNotNull(review.label, request.paymentCode).joinToString(" · "),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (review.requiresCheck) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                }
                val paidAt = request.paidAtEpochMillis
                val status = if (paidAt == null) {
                    "Tạo ngày ${DraftDates.format(request.createdAtEpochMillis)}"
                } else {
                    "Đã nhận ngày ${DraftDates.format(paidAt)}"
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
