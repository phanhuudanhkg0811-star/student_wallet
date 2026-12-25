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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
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
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.student_wallet.core.domain.payment.VietnamBanks
import com.example.student_wallet.feature.scanner.R
import com.example.student_wallet.feature.scanner.common.ui.ScannerScaffold
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun DebtPaymentRoute(prefill: RequestForm? = null, onBack: () -> Unit) {
    val viewModel: DebtViewModel = koinViewModel()
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val resources = LocalResources.current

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

    // The request whose code is being sent, and the one shown large for someone to scan.
    var asking by rememberSaveable { mutableStateOf<String?>(null) }

    // Offered once: turning the phone or coming back must not bring a form back that was already created or left.
    var prefillUsed by rememberSaveable { mutableStateOf(false) }
    val ready = !state.isLoading && !state.loadFailed
    LaunchedEffect(ready) {
        if (ready && !prefillUsed && prefill != null) {
            prefillUsed = true
            viewModel.onIntent(DebtIntent.StartRequest(prefill))
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is DebtEffect.ShowMessage -> launch {
                    snackbarHostState.currentSnackbarData?.dismiss()
                    snackbarHostState.showSnackbar(effect.message)
                }
                is DebtEffect.Received -> launch {
                    snackbarHostState.currentSnackbarData?.dismiss()
                    val undo = resources.getString(R.string.scanner_action_undo)
                    val result = snackbarHostState.showSnackbar(effect.message, undo, duration = SnackbarDuration.Long)
                    if (result == SnackbarResult.ActionPerformed) viewModel.onIntent(DebtIntent.Undo(effect.id))
                }
                is DebtEffect.OpenSend -> asking = effect.id
            }
        }
    }

    DebtPaymentContent(
        state = state,
        snackbarHostState = snackbarHostState,
        onIntent = viewModel::onIntent,
        onBack = onBack,
        asking = asking,
        onAsk = { asking = it },
        onMessage = { message ->
            scope.launch {
                snackbarHostState.currentSnackbarData?.dismiss()
                snackbarHostState.showSnackbar(message)
            }
        },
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
                snackbarHostState.showSnackbar(resources.getString(R.string.scanner_debt_copied, label))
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
    asking: String?,
    onAsk: (id: String?) -> Unit,
    onMessage: (String) -> Unit,
    onPickReceipt: (requestId: String) -> Unit,
    onCopy: (label: String, value: String) -> Unit,
) {
    val page = state.page
    val exit = com.example.student_wallet.feature.scanner.common.ui.rememberDraftExit(
        state.edited, state.isSaving || state.isAttaching,
    ) { if (state.leavesOnBack) onBack() else onIntent(DebtIntent.Close) }
    var menu by rememberSaveable { mutableStateOf(false) }
    var notices by rememberSaveable { mutableStateOf(false) }
    var server by rememberSaveable { mutableStateOf(false) }
    var showing by rememberSaveable { mutableStateOf<String?>(null) }
    BackHandler(enabled = page != DebtPage.LIST, onBack = exit)

    ScannerScaffold(
        title = when (page) {
            DebtPage.LIST -> stringResource(R.string.scanner_debt_title)
            DebtPage.ACCOUNT_FORM -> stringResource(R.string.scanner_debt_account_title)
            DebtPage.REQUEST_FORM -> stringResource(R.string.scanner_debt_new_request_title)
            DebtPage.MY_CODE -> stringResource(R.string.scanner_ask_my)
            DebtPage.BATCH -> stringResource(R.string.scanner_ask_batch_title)
            DebtPage.DETAIL -> state.selected?.debtorName.orEmpty()
        },
        onBack = exit,
        snackbarHostState = snackbarHostState,
        bottomBar = {
            if (page == DebtPage.DETAIL && state.selected != null) {
                val busy = state.isSaving || state.isAttaching
                val review = state.selected.review(state.inbox, state.serverCheck?.payment)
                if (state.selected.isPaid || review.requiresCheck) {
                    DebtStatusAction(state.selected, state.linkedTransaction, onIntent, busy, review)
                } else {
                    ReceiveActions(state.selected, busy, onIntent) { onAsk(state.selected.id) }
                }
            }
        },
        actions = {
            when (page) {
                DebtPage.LIST -> IconButton(onClick = { menu = true }) {
                    Icon(Icons.Filled.MoreVert, stringResource(R.string.scanner_ask_menu))
                }
                DebtPage.DETAIL -> state.selected?.let { request ->
                    DetailMenu(request, !state.isSaving && !state.isAttaching, onIntent, onPickReceipt, onCopy)
                }
                else -> Unit
            }
        },
    ) { padding ->
        val modifier = Modifier
            .fillMaxSize()
            .padding(padding)
        when {
            state.loadFailed -> Column(modifier.padding(24.dp), verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text(stringResource(R.string.scanner_debt_load_failed))
                TextButton(onClick = { onIntent(DebtIntent.Retry) }) { Text(stringResource(R.string.scanner_action_retry)) }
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
                recent = state.recentNames,
                onIntent = onIntent,
                modifier = modifier,
            )
            state.myCode != null && state.account != null ->
                MyCodePage(state.account, state.myCode, state.isSaving, onIntent, onMessage, modifier)
            state.selected != null -> DebtDetailPage(
                request = state.selected,
                review = state.selected.review(state.inbox, state.serverCheck?.payment),
                transaction = state.linkedTransaction,
                serverCheck = state.serverCheck,
                isAttaching = state.isAttaching || state.isSaving,
                onIntent = onIntent,
                onPickReceipt = onPickReceipt,
                onShow = { showing = state.selected.id },
                modifier = modifier,
            )
            state.batch.isNotEmpty() -> BatchPage(state.batch, { onAsk(it.id) }, { onIntent(DebtIntent.Close) }, modifier)
            else -> DebtListPage(state, onIntent, { onAsk(it.id) }, modifier)
        }
    }

    val requests = state.unpaid + state.paid
    requests.firstOrNull { it.id == asking && !it.isPaid }?.let { request ->
        val payload = remember(request) { DebtForms.payload(request) }
        if (payload != null) {
            AskSheet(
                request = request,
                payload = payload,
                remind = request.wasAsked && state.batch.isEmpty(),
                onAsked = { onIntent(DebtIntent.Asked(request.id, it)) },
                onShow = {
                    onAsk(null)
                    showing = request.id
                },
                onMessage = onMessage,
                onDismiss = { onAsk(null) },
            )
        }
    }
    requests.firstOrNull { it.id == showing && !it.isPaid }?.let { ShowCode(it) { showing = null } }
    if (menu) {
        DebtMenu(
            state = state,
            onAccount = { menu = false; onIntent(DebtIntent.EditAccount) },
            onNotices = { menu = false; notices = true },
            onServer = { menu = false; server = true },
            onDismiss = { menu = false },
        )
    }
    if (notices) NoticeDialog { notices = false }
    if (server) ServerDialog(state.serverHost, state.isSaving, state.serverError, onIntent) { server = false }

    state.pendingDelete?.let { DeleteRequestDialog(request = it, onIntent = onIntent) }
    state.pendingReceiptRemoval?.let { RemoveReceiptDialog(onIntent = onIntent) }
}

@Composable
internal fun ReceivingAccount.localizedBankName(): String =
    VietnamBanks.findByBin(bankBin)?.shortName ?: stringResource(R.string.scanner_debt_unknown_bank, bankBin)
