package com.example.student_wallet.feature.scanner.debt

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.feature.scanner.common.form.TransactionDrafts
import com.example.student_wallet.feature.scanner.common.image.ReceiptImageStore
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class DebtViewModel internal constructor(
    private val payments: DebtPayments,
    private val store: DebtStore,
    private val imageStore: ReceiptImageStore,
    private val deleteOrphan: suspend (String) -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
    private val newId: () -> String = { UUID.randomUUID().toString() },
) : ViewModel() {

    private val localState = MutableStateFlow(LocalDebtState())

    private val _effects = Channel<DebtEffect>(Channel.BUFFERED)
    val effects = _effects.receiveAsFlow()

    private val reload = MutableStateFlow(0)

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val snapshots = reload.flatMapLatest {
        store.data.map<DebtData, DebtData?> { it }.catch { e ->
            if (e !is IOException) throw e
            emit(null)
        }
    }

    private val server = payments.server
    private val serverChecks = ServerChecks(server, now)
    private val recheck = MutableStateFlow(0)
    private var recheckedAt = Long.MIN_VALUE

    /** The last payment recorded from the user's own code. */
    private var quickId: String? = null

    /** Runs only while the screen is visible, because [uiState] stops collecting in the background. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val serverCheck = combine(
        snapshots, localState.map { it.selectedId }.distinctUntilChanged(), server.host, recheck,
    ) { data, id, host, attempt ->
        val open = data?.requests?.firstOrNull { it.id == id && !it.isPaid && it.paymentCode != null }
        if (host == null || open == null) null else Triple(open.copy(receiptPath = null), host, attempt)
    }.distinctUntilChanged().flatMapLatest { open ->
        if (open == null) flowOf(null) else serverChecks.watch(open.first)
    }

    private val requests = combine(
        snapshots, localState, payments.inbox.state, server.host, serverCheck,
    ) { data, local, inbox, host, check ->
        if (data == null) return@combine DebtUiState(isLoading = false, loadFailed = true)
        fun find(id: String?) = data.requests.firstOrNull { it.id == id }
        val (paid, unpaid) = data.requests.partition { it.isPaid }
        DebtUiState(
            isLoading = false,
            inbox = inbox,
            serverAvailable = server.available,
            serverHost = host,
            serverError = local.serverError,
            serverCheck = check?.takeIf { it.requestId == local.selectedId },
            account = data.account,
            unpaid = unpaid.sortedByDescending { it.createdAtEpochMillis },
            paid = paid.sortedByDescending { it.paidAtEpochMillis },
            tab = local.tab,
            accountForm = local.accountForm,
            accountError = local.accountError,
            requestForm = local.requestForm,
            requestError = local.requestError,
            prefill = local.prefill,
            isSaving = local.isSaving,
            selected = find(local.selectedId),
            isAttaching = local.attachingId != null && local.attachingId == local.selectedId,
            pendingDelete = find(local.pendingDeleteId),
            pendingReceiptRemoval = find(local.pendingReceiptRemovalId),
            myCode = local.myCode,
            batch = local.batch.mapNotNull(::find),
            recentNames = data.requests.filter { it.paymentCode != null }.sortedByDescending { it.createdAtEpochMillis }
                .map { it.debtorName }.distinctBy { it.lowercase() }.take(RECENT_NAMES),
        )
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val uiState: StateFlow<DebtUiState> = requests.flatMapLatest { state ->
        val id = state.selected?.walletTransactionId
        if (id == null) flowOf(state) else payments.observe(id)
            .map { state.copy(linkedTransaction = it) }
            .catch { emit(state.copy(loadFailed = true)) }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DebtUiState(),
    )

    fun onIntent(intent: DebtIntent) {
        if (localState.value.isSaving || localState.value.attachingId != null) return
        when (intent) {
            DebtIntent.Retry -> reload.update { it + 1 }
            is DebtIntent.SelectTab -> localState.update { it.copy(tab = intent.tab) }
            DebtIntent.EditAccount -> openAccountForm()
            is DebtIntent.ChangeAccountForm -> localState.update {
                if (it.accountForm == null) it else it.copy(accountForm = intent.form, accountError = null)
            }
            DebtIntent.SaveAccount -> saveAccount()
            DebtIntent.NewRequest -> openRequestForm()
            is DebtIntent.StartRequest -> openRequestForm(intent.form)
            is DebtIntent.ChangeRequestForm -> localState.update {
                if (it.requestForm == null) it else it.copy(requestForm = intent.form, requestError = null)
            }
            DebtIntent.CreateRequest -> createRequest()
            is DebtIntent.OpenRequest -> localState.update { it.copy(selectedId = intent.id) }
            DebtIntent.Close -> closePage()
            is DebtIntent.SetPaid -> setPaid(intent)
            is DebtIntent.Receive -> receive(intent)
            is DebtIntent.Undo -> undo(intent.id)
            is DebtIntent.Asked -> markAsked(intent)
            DebtIntent.OpenMyCode -> openMyCode()
            is DebtIntent.ChangeMyCode -> localState.update { if (it.myCode == null) it else it.copy(myCode = intent.code) }
            is DebtIntent.ReceiveMyCode -> receiveMyCode(intent.label)
            is DebtIntent.ConnectServer -> connectServer(intent)
            DebtIntent.DisconnectServer -> disconnectServer()
            DebtIntent.CheckServer -> checkServer()
            is DebtIntent.AttachReceipt -> attachReceipt(intent.requestId, intent.importCopy)
            is DebtIntent.AskRemoveReceipt -> localState.update {
                it.copy(pendingReceiptRemovalId = intent.id)
            }
            DebtIntent.ConfirmRemoveReceipt -> removeReceipt()
            is DebtIntent.AskDelete -> localState.update { it.copy(pendingDeleteId = intent.id) }
            DebtIntent.ConfirmDelete -> deleteRequest()
            DebtIntent.DismissDialog -> localState.update {
                it.copy(pendingDeleteId = null, pendingReceiptRemovalId = null)
            }
        }
    }

    private fun openAccountForm() {
        val form = uiState.value.account?.let(DebtForms::toForm) ?: AccountForm()
        localState.update { it.copy(accountForm = form, accountError = null) }
    }

    private fun openRequestForm(prefill: RequestForm? = null) {
        localState.update { it.copy(prefill = prefill) }
        if (uiState.value.account == null) {
            openAccountForm()
            showMessage("Hãy lưu tài khoản nhận tiền trước khi tạo yêu cầu.")
            return
        }
        localState.update { it.copy(requestForm = prefill ?: DebtForms.newForm, requestError = null) }
    }

    private fun openMyCode() {
        if (uiState.value.account == null) {
            openAccountForm()
            showMessage("Hãy lưu tài khoản nhận tiền trước.")
        } else {
            localState.update { it.copy(myCode = MyCode()) }
        }
    }

    private fun closePage() {
        localState.update {
            when {
                it.accountForm != null -> it.copy(accountForm = null, accountError = null, prefill = null)
                it.requestForm != null -> it.copy(requestForm = null, requestError = null, prefill = null)
                it.myCode != null -> it.copy(myCode = null)
                it.selectedId != null -> it.copy(selectedId = null)
                else -> it.copy(batch = emptyList())
            }
        }
    }

    private fun saveAccount() {
        val local = localState.value
        val form = local.accountForm ?: return
        if (local.isSaving) return
        val account = DebtForms.toAccount(form)
        if (account == null) {
            localState.update { it.copy(accountError = DebtForms.validate(form)) }
            return
        }
        localState.update { it.copy(isSaving = true) }
        viewModelScope.launch {
            try {
                store.update { it.copy(account = account) }
                // The request that was waiting for an account comes next.
                localState.update { it.copy(accountForm = null, accountError = null, requestForm = it.prefill) }
                showMessage("Đã lưu tài khoản nhận tiền.")
            } catch (e: IOException) {
                showMessage("Không lưu được tài khoản. Vui lòng thử lại.")
            } finally {
                localState.update { it.copy(isSaving = false) }
            }
        }
    }

    private fun createRequest() {
        val local = localState.value
        val form = local.requestForm ?: return
        if (local.isSaving) return
        val error = DebtForms.validate(form)
        if (error != null) {
            localState.update { it.copy(requestError = error) }
            return
        }
        localState.update { it.copy(isSaving = true) }
        viewModelScope.launch {
            try {
                var created = emptyList<RepaymentRequest>()
                val time = now()
                store.update { data ->
                    val codes = data.requests.mapNotNullTo(mutableSetOf()) { it.paymentCode }
                    created = data.account?.let { DebtForms.toRequests(form, it, time, newId) }.orEmpty().map { request ->
                        val code = generateSequence { "SW" + UUID.randomUUID().toString().take(8).uppercase() }.first(codes::add)
                        request.copy(paymentCode = code)
                    }
                    data.copy(requests = data.requests + created)
                }
                if (created.isNotEmpty()) {
                    // The next step is always sending the code, so it is put on screen right away.
                    val single = created.singleOrNull()?.id
                    localState.update {
                        it.copy(
                            requestForm = null, requestError = null, prefill = null, tab = DebtTab.UNPAID,
                            selectedId = single, batch = if (single == null) created.map { one -> one.id } else emptyList(),
                        )
                    }
                    if (single != null) _effects.send(DebtEffect.OpenSend(single))
                } else {
                    showMessage("Chưa có tài khoản nhận tiền.")
                }
            } catch (e: IOException) {
                showMessage("Không lưu được yêu cầu. Vui lòng thử lại.")
            } finally {
                localState.update { it.copy(isSaving = false) }
            }
        }
    }

    private fun receive(intent: DebtIntent.Receive) {
        val state = uiState.value
        val request = state.unpaid.firstOrNull { it.id == intent.id } ?: return
        val review = request.review(state.inbox, state.serverCheck?.takeIf { it.requestId == request.id }?.payment)
        if (review.requiresCheck) {
            localState.update { it.copy(selectedId = request.id) }
            return
        }
        setPaid(
            DebtIntent.SetPaid(
                id = request.id,
                paid = true,
                recordInWallet = intent.record && request.recordInWallet && request.amount <= TransactionDrafts.MAX_AMOUNT,
                expectedTransactionId = request.walletTransactionId,
                notificationId = review.exact?.fingerprint,
                seenServer = review.server,
            ),
        )
    }

    private fun setPaid(intent: DebtIntent.SetPaid) = change { apply(intent) }

    private fun undo(id: String) = change {
        val request = store.data.first().requests.firstOrNull { it.id == id && it.isPaid }
        if (request != null &&
            apply(DebtIntent.SetPaid(id, paid = false, expectedTransactionId = request.walletTransactionId)) &&
            id == quickId
        ) {
            // It only existed to record a scan, so nothing is left to wait for.
            store.update { data -> data.copy(requests = data.requests.filterNot { it.id == id }) }
        }
    }

    private fun receiveMyCode(label: String) {
        val account = uiState.value.account ?: return
        val amount = localState.value.myCode?.amountText?.let(DebtForms::parseAmount) ?: return
        change {
            val request = RepaymentRequest(newId(), label, amount, "", account, now())
            store.update { it.copy(requests = it.requests + request) }
            quickId = request.id
            if (apply(DebtIntent.SetPaid(request.id, paid = true, recordInWallet = amount <= TransactionDrafts.MAX_AMOUNT))) {
                localState.update { it.copy(myCode = it.myCode?.copy(amountText = "")) }
            } else {
                store.update { data -> data.copy(requests = data.requests.filterNot { it.id == request.id }) }
            }
        }
    }

    private fun markAsked(intent: DebtIntent.Asked) {
        viewModelScope.launch {
            try {
                store.update { data ->
                    data.updateRequest(intent.id) {
                        if (it.isPaid || it.paymentCode == null) it else it.copy(askedAtEpochMillis = now(), askedVia = intent.via)
                    }
                }
            } catch (_: IOException) {
                // Only the reminder line is missing. The code itself was handed over.
            }
        }
    }

    /** Runs one change to the payments at a time. */
    private fun change(action: suspend () -> Unit) {
        localState.update { it.copy(isSaving = true) }
        viewModelScope.launch {
            try {
                action()
            } catch (e: IOException) {
                showMessage("Chưa cập nhật xong. Hãy kiểm tra Ví và thử lại.")
            } finally {
                localState.update { it.copy(isSaving = false) }
            }
        }
    }

    private suspend fun apply(intent: DebtIntent.SetPaid): Boolean {
        val request = store.data.first().requests.firstOrNull { it.id == intent.id }
        try {
            if (!withContext(NonCancellable) { payments.setPaid(intent, now()) }) {
                showMessage("Thông tin đã thay đổi. Hãy kiểm tra lại khoản thu.")
                recheck.update { it + 1 }
                return false
            }
            if (intent.paid && request != null) {
                val amount = MoneyFormatter.format(request.amount)
                _effects.send(
                    DebtEffect.Received(
                        intent.id,
                        when {
                            !intent.recordInWallet -> "Đã nhận $amount, không ghi vào Ví."
                            request.id == quickId -> "Đã ghi $amount vào Ví."
                            else -> "Đã ghi $amount của ${request.debtorName} vào Ví."
                        },
                    ),
                )
            } else {
                showMessage("Đã chuyển về chờ nhận.")
            }
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (_: AlreadyPosted) {
            showMessage("Thông báo đã ghi vào Ví. Hãy kiểm tra giao dịch trước khi xác nhận.")
        } catch (_: IncomeChanged) {
            showMessage("Giao dịch đã thay đổi. Hãy kiểm tra lại trong Ví.")
        } catch (_: Exception) {
            showMessage("Chưa cập nhật xong. Hãy kiểm tra Ví và thử lại.")
        }
        return false
    }

    private fun connectServer(intent: DebtIntent.ConnectServer) {
        val account = uiState.value.account
        val problem = when {
            account == null -> "Hãy lưu tài khoản nhận tiền trước."
            ServerAddress.parse(intent.address) == null -> "Địa chỉ phải bắt đầu bằng https:// và không kèm đường dẫn."
            else -> null
        }
        if (account == null || problem != null) {
            localState.update { it.copy(serverError = problem) }
            return
        }
        localState.update { it.copy(isSaving = true, serverError = null) }
        viewModelScope.launch {
            try {
                serverChecks.forget()
                server.connect(intent.address, intent.token, account)
                showMessage("Đã kết nối máy chủ SePay.")
            } catch (e: ServerException) {
                localState.update { it.copy(serverError = e.failure.message) }
            } catch (e: IOException) {
                localState.update { it.copy(serverError = "Không lưu được kết nối. Vui lòng thử lại.") }
            } finally {
                localState.update { it.copy(isSaving = false) }
            }
        }
    }

    private fun disconnectServer() {
        localState.update { it.copy(isSaving = true, serverError = null) }
        viewModelScope.launch {
            try {
                server.disconnect()
                showMessage("Đã ngắt kết nối. Bạn vẫn có thể đối chiếu thông báo và tự xác nhận.")
            } catch (e: IOException) {
                showMessage("Không ngắt được kết nối. Vui lòng thử lại.")
            } finally {
                localState.update { it.copy(isSaving = false) }
            }
        }
    }

    private fun checkServer() {
        val time = now()
        if (recheckedAt != Long.MIN_VALUE && time - recheckedAt in 0 until RECHECK_GAP_MS) {
            showMessage("Vừa kiểm tra xong. Hãy đợi vài giây.")
            return
        }
        recheckedAt = time
        recheck.update { it + 1 }
    }

    private fun attachReceipt(requestId: String, importCopy: suspend (ReceiptImageStore) -> File?) {
        if (localState.value.attachingId != null) {
            showMessage("Đang lưu ảnh trước đó, vui lòng đợi.")
            return
        }
        localState.update { it.copy(attachingId = requestId) }
        viewModelScope.launch {
            try {
                // Leaving the screen must not strand a temporary copy or a saved picture that
                // nothing points to; nothing cleans the capture cache later.
                withContext(NonCancellable) {
                    val temporary = importCopy(imageStore)
                    if (temporary == null) {
                        showMessage("Không đọc được ảnh đã chọn.")
                        return@withContext
                    }
                    val saved = try {
                        imageStore.saveAsReceipt(temporary)
                    } finally {
                        imageStore.delete(temporary.absolutePath)
                    }
                    linkReceipt(requestId, saved)
                }
            } catch (e: IOException) {
                showMessage("Không lưu được ảnh biên lai. Vui lòng thử lại.")
            } finally {
                localState.update { it.copy(attachingId = null) }
            }
        }
    }

    private suspend fun linkReceipt(requestId: String, path: String) {
        var found = false
        var previous: String? = null
        try {
            store.update { data ->
                found = false
                previous = null
                data.updateRequest(requestId) { request ->
                    found = true
                    previous = request.receiptPath
                    request.copy(receiptPath = path)
                }
            }
        } catch (e: IOException) {
            imageStore.delete(path)
            throw e
        }
        if (!found) {
            imageStore.delete(path)
            return
        }
        previous?.let { cleanUnused(it) }
        showMessage("Đã đính kèm ảnh biên lai.")
    }

    private fun removeReceipt() {
        val id = localState.value.pendingReceiptRemovalId ?: return
        localState.update { it.copy(pendingReceiptRemovalId = null) }
        localState.update { it.copy(isSaving = true) }
        viewModelScope.launch {
            try {
                withContext(NonCancellable) {
                    var removed: String? = null
                    store.update { data ->
                        removed = null
                        data.updateRequest(id) { request ->
                            removed = request.receiptPath
                            request.copy(receiptPath = null)
                        }
                    }
                    removed?.let { cleanUnused(it) }
                }
                showMessage("Đã gỡ ảnh biên lai.")
            } catch (e: IOException) {
                showMessage("Không gỡ được ảnh. Vui lòng thử lại.")
            } finally {
                localState.update { it.copy(isSaving = false) }
            }
        }
    }

    private fun deleteRequest() {
        val id = localState.value.pendingDeleteId ?: return
        localState.update { it.copy(pendingDeleteId = null) }
        localState.update { it.copy(isSaving = true) }
        viewModelScope.launch {
            try {
                withContext(NonCancellable) {
                    var receipt: String? = null
                    store.update { data ->
                        receipt = data.requests.firstOrNull { it.id == id }?.receiptPath
                        data.copy(requests = data.requests.filterNot { it.id == id })
                    }
                    receipt?.let { cleanUnused(it) }
                }
                localState.update {
                    it.copy(selectedId = it.selectedId.takeIf { open -> open != id }, batch = it.batch - id)
                }
                showMessage("Đã xóa yêu cầu.")
            } catch (e: IOException) {
                showMessage("Không xóa được yêu cầu. Vui lòng thử lại.")
            } finally {
                localState.update { it.copy(isSaving = false) }
            }
        }
    }

    private suspend fun cleanUnused(path: String) {
        try {
            deleteOrphan(path)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            showMessage("Ảnh cũ chưa được xóa. Hãy kiểm tra thư viện.")
        }
    }

    private fun showMessage(message: String) {
        viewModelScope.launch { _effects.send(DebtEffect.ShowMessage(message)) }
    }

    private data class LocalDebtState(
        val tab: DebtTab = DebtTab.UNPAID,
        val accountForm: AccountForm? = null,
        val accountError: AccountError? = null,
        val requestForm: RequestForm? = null,
        val requestError: RequestError? = null,
        val prefill: RequestForm? = null,
        val isSaving: Boolean = false,
        val selectedId: String? = null,
        val attachingId: String? = null,
        val pendingDeleteId: String? = null,
        val pendingReceiptRemovalId: String? = null,
        val serverError: String? = null,
        val myCode: MyCode? = null,
        val batch: List<String> = emptyList(),
    )

    private companion object {
        const val RECHECK_GAP_MS = 5_000L
        const val RECENT_NAMES = 6
    }
}
