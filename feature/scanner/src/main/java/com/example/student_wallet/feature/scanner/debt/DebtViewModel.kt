package com.example.student_wallet.feature.scanner.debt

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.payment.VietQrBuilder
import com.example.student_wallet.feature.scanner.common.form.TransactionDrafts
import com.example.student_wallet.feature.scanner.common.image.ReceiptImageStore
import com.example.student_wallet.feature.scanner.qr.QrDecodeException
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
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
    /** Reads the QR codes of a picture. */
    private val readPicture: suspend (uri: String) -> List<String> = { emptyList() },
    /** The bank account saved in the personal profile, if any. */
    private val profileAccount: suspend () -> ReceivingAccount? = { null },
    private val localBankProfile: com.example.student_wallet.core.domain.repository.LocalBankProfileRepository? = null,
    private val now: () -> Long = System::currentTimeMillis,
    private val newId: () -> String = { UUID.randomUUID().toString() },
) : ViewModel() {

    private val localState = MutableStateFlow(LocalDebtState())
    private var profileLookup: Job? = null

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

    /** Takes back the change behind the message on screen. */
    private var undoLast: (suspend () -> Unit)? = null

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
            order = data.requests.map { it.id },
            tab = local.tab,
            accountForm = local.accountForm,
            accountError = local.accountError,
            accountStep = local.accountStep,
            accountNote = local.accountNote,
            accountFill = local.accountFill,
            profileAccount = local.profile,
            requestForm = local.requestForm,
            requestError = local.requestError,
            prefill = local.prefill,
            formStart = local.formStart,
            isSaving = local.isSaving,
            selected = find(local.selectedId),
            isAttaching = local.attachingId != null && local.attachingId == local.selectedId,
            pendingDelete = find(local.pendingDeleteId),
            pendingGroupDelete = local.pendingGroupKey?.let { key -> data.requests.groups().find { it.key == key } },
            pendingReceive = find(local.pendingReceive?.id),
            receiveRecords = local.pendingReceive?.record != false,
            askBeforeReceive = data.askBeforeReceive,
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
            is DebtIntent.ShowAccountStep -> localState.update { it.copy(accountStep = intent.step, accountNote = null) }
            is DebtIntent.ReadAccountCodes -> readAccount(intent.codes)
            is DebtIntent.ReadAccountPicture -> readAccountPicture(intent.uri)
            DebtIntent.UseProfileAccount -> localState.value.profile?.let { fillAccount(DebtForms.toForm(it), note = null) }
            DebtIntent.NewRequest -> openRequestForm(DebtForms.newForm)
            is DebtIntent.StartRequest -> openRequestForm(intent.form, prefilled = true)
            is DebtIntent.Repeat -> group(intent.groupKey)?.let { openRequestForm(DebtForms.repeat(it)) }
            is DebtIntent.AddPeople -> addPeople(intent)
            is DebtIntent.Edit -> edit(intent)
            is DebtIntent.ChangeRequestForm -> localState.update {
                if (it.requestForm == null) it else it.copy(requestForm = intent.form, requestError = null)
            }
            DebtIntent.CreateRequest -> createRequest()
            is DebtIntent.OpenRequest -> localState.update { it.copy(selectedId = intent.id) }
            DebtIntent.Close -> closePage()
            is DebtIntent.SetPaid -> setPaid(intent)
            is DebtIntent.Receive -> receive(intent)
            is DebtIntent.Undo -> undo(intent.id)
            is DebtIntent.TakeBack -> takeBack(intent)
            is DebtIntent.ConfirmReceive -> confirmReceive(intent.stopAsking)
            is DebtIntent.AskBeforeReceive -> change { store.update { it.copy(askBeforeReceive = intent.enabled) } }
            DebtIntent.UndoLast -> undoLast?.let { step ->
                undoLast = null
                change { step() }
            }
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
            is DebtIntent.AskDelete -> askDelete(intent.id)
            is DebtIntent.AskDeleteGroup -> localState.update { it.copy(pendingGroupKey = intent.key) }
            DebtIntent.ConfirmDelete -> deleteRequest()
            DebtIntent.DismissDialog -> localState.update {
                it.copy(pendingDeleteId = null, pendingGroupKey = null, pendingReceive = null, pendingReceiptRemovalId = null)
            }
        }
    }

    private fun group(key: String) = uiState.value.groups.find { it.key == key }

    private fun openAccountForm() {
        profileLookup?.cancel()
        val account = uiState.value.account
        localState.update {
            it.copy(
                accountForm = account?.let(DebtForms::toForm) ?: AccountForm(), accountError = null, accountNote = null,
                accountStep = if (account == null) AccountStep.CHOOSE else AccountStep.FORM, profile = null,
            )
        }
        profileLookup = viewModelScope.launch {
            val profile = profileAccount()
            ensureActive()
            localState.update { if (it.accountForm == null) it else it.copy(profile = profile) }
        }
    }

    /** The camera reports every frame, so only the first usable code counts. */
    private fun readAccount(codes: List<String>) {
        if (codes.isEmpty() || localState.value.accountForm == null || localState.value.accountStep != AccountStep.SCAN) return
        val form = codes.firstNotNullOfOrNull(DebtForms::accountFrom)
        if (form != null) fillAccount(form) else localState.update { it.copy(accountNote = AccountNote.NOT_AN_ACCOUNT) }
    }

    private fun readAccountPicture(uri: String) = change {
        try {
            val codes = readPicture(uri)
            val form = codes.firstNotNullOfOrNull(DebtForms::accountFrom)
            when {
                form != null -> fillAccount(form)
                codes.isEmpty() -> showMessage("Không thấy mã QR trong ảnh. Hãy chọn ảnh rõ hơn.")
                else -> showMessage("Mã này không có số tài khoản ngân hàng.")
            }
        } catch (e: QrDecodeException) {
            showMessage(e.failure.message)
        }
    }

    private fun fillAccount(
        form: AccountForm,
        note: AccountNote? = if (form.holderName.isBlank()) AccountNote.NAME_MISSING else AccountNote.READ,
    ) = localState.update {
        it.copy(accountForm = form, accountError = null, accountNote = note, accountStep = AccountStep.FORM, accountFill = it.accountFill + 1)
    }

    private fun openRequestForm(form: RequestForm, prefilled: Boolean = false) {
        localState.update { it.copy(prefill = form.takeIf { prefilled }, formStart = form) }
        if (uiState.value.account == null) {
            openAccountForm()
            showMessage("Hãy lưu tài khoản nhận tiền trước khi tạo yêu cầu.")
            return
        }
        localState.update { it.copy(requestForm = form, requestError = null) }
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
        val account = uiState.value.account
        val first = if (account == null) AccountStep.CHOOSE else AccountStep.FORM
        val local = localState.value
        if (local.accountForm != null && local.accountStep == first) profileLookup?.cancel()

        localState.update {
            when {
                it.accountForm != null && it.accountStep != first -> it.copy(
                    accountForm = account?.let(DebtForms::toForm) ?: AccountForm(), accountFill = it.accountFill + 1,
                    accountError = null, accountNote = null, accountStep = first,
                )
                it.accountForm != null -> it.copy(accountForm = null, accountError = null, profile = null, prefill = null)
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
                localBankProfile?.saveBankProfile(
                    com.example.student_wallet.core.account.BankProfile(
                        bankBin = account.bankBin,
                        bankName = account.bankName,
                        accountNumber = account.accountNumber,
                        accountName = account.holderName,
                    ),
                )
                profileLookup?.cancel()
                // The request that was waiting for an account comes next.
                localState.update { it.copy(accountForm = null, accountError = null, profile = null, requestForm = it.prefill) }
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
                    val made = data.account?.let { DebtForms.toRequests(form, it, time, newId) }.orEmpty()
                    created = data.withCodes(made)
                    data.copy(requests = data.requests + created)
                }
                if (created.isEmpty()) {
                    showMessage("Chưa có tài khoản nhận tiền.")
                    return@launch
                }
                created.filter { it.byCash }.forEach { recordCash(it) }
                // The next step is always sending the code, so it is put on screen right away.
                val coded = created.filterNot { it.byCash }.map { it.id }
                val single = coded.singleOrNull()
                localState.update {
                    it.copy(
                        requestForm = null, requestError = null, prefill = null,
                        tab = if (coded.isEmpty()) DebtTab.PAID else DebtTab.UNPAID,
                        selectedId = single, batch = if (single == null) coded else emptyList(),
                    )
                }
                if (single != null) _effects.send(DebtEffect.OpenSend(single))
                offerUndo(if (coded.isEmpty()) "Đã ghi tiền mặt vào Ví." else "Đã tạo ${coded.size} mã.") {
                    if (withdraw(created.map { it.id })) localState.update {
                        it.copy(requestForm = form, prefill = local.prefill, selectedId = null, batch = emptyList())
                    }
                }
            } catch (e: IOException) {
                showMessage("Không lưu được yêu cầu. Vui lòng thử lại.")
            } finally {
                localState.update { it.copy(isSaving = false) }
            }
        }
    }

    private fun DebtData.withCodes(made: List<RepaymentRequest>): List<RepaymentRequest> {
        val used = requests.mapNotNullTo(mutableSetOf()) { it.paymentCode }
        return made.map { request ->
            request.copy(paymentCode = generateSequence { "SW" + UUID.randomUUID().toString().take(8).uppercase() }.first(used::add))
        }
    }

    private suspend fun offerUndo(message: String, step: suspend () -> Unit) {
        undoLast = step
        _effects.send(DebtEffect.Undoable(message))
    }

    /** Cash is already in the user's hands, so it never waits. When it cannot be recorded nothing of it stays behind. */
    private suspend fun recordCash(request: RepaymentRequest) {
        val record = request.recordInWallet && request.amount <= TransactionDrafts.MAX_AMOUNT
        if (!apply(DebtIntent.SetPaid(request.id, paid = true, recordInWallet = record), quiet = true)) {
            store.update { data -> data.copy(requests = data.requests.filterNot { it.id == request.id }) }
        }
    }

    /** Removes requests that were just made, together with the cash recorded for them. */
    private suspend fun withdraw(ids: List<String>): Boolean {
        val rows = store.data.first().requests.filter { it.id in ids }
        for (row in rows) {
            if (row.isPaid && !apply(DebtIntent.SetPaid(row.id, paid = false, expectedTransactionId = row.walletTransactionId), quiet = true)) {
                return false
            }
        }
        store.update { data -> data.copy(requests = data.requests.filterNot { it.id in ids }) }
        return true
    }

    private fun addPeople(intent: DebtIntent.AddPeople) = change {
        val group = group(intent.groupKey) ?: return@change
        val known = group.requests.mapTo(mutableSetOf()) { it.debtorName.lowercase() }
        val names = DebtForms.splitNames(intent.names).distinctBy { it.lowercase() }.filter { it.lowercase() !in known }
        val form = RequestForm(
            intent.amount.toString(), group.title, names.map { Payer(it) }, recordInWallet = group.requests.first().recordInWallet,
        )
        var created = emptyList<RepaymentRequest>()
        store.update { data ->
            val made = data.account?.let { DebtForms.toRequests(form, it, now(), newId) }.orEmpty()
            val shared = group.requests.firstNotNullOfOrNull { it.groupId } ?: made.firstOrNull()?.groupId
            created = data.withCodes(made.map { it.copy(groupId = shared) })
            val members = group.requests.mapTo(mutableSetOf()) { it.id }
            data.copy(requests = data.requests.map { if (it.id in members && it.paymentCode != null) it.copy(groupId = shared) else it } + created)
        }
        if (created.isEmpty()) {
            showMessage(if (names.isEmpty()) "Những người này đã có trong đợt." else "Hãy kiểm tra lại số tiền.")
            return@change
        }
        val ids = created.map { it.id }
        localState.update { if (it.batch.isEmpty()) it else it.copy(batch = it.batch + ids) }
        offerUndo("Đã thêm ${created.joinToString { it.debtorName }}.") {
            if (withdraw(ids)) localState.update { it.copy(batch = it.batch - ids.toSet()) }
        }
    }

    /** A new amount gets a new code, so money sent with the old one is never taken for the new one. */
    private fun edit(intent: DebtIntent.Edit) = change {
        val name = intent.name.trim().take(DebtForms.MAX_NAME_INPUT_LENGTH)
        if (name.isEmpty() || intent.amount !in 0..VietQrBuilder.MAX_AMOUNT) return@change
        var appliedOld: RepaymentRequest? = null
        var made = emptyList<RepaymentRequest>()
        var cashRow: RepaymentRequest? = null
        fun prepare(data: DebtData, current: RepaymentRequest) {
            val less = current.amount - intent.amount
            val cash = if (intent.cash) less.coerceAtLeast(0) else 0
            if (intent.amount == 0L && cash == 0L) return
            appliedOld = current
            made = if (less == 0L) listOf(current.copy(debtorName = name)) else data.withCodes(
                listOfNotNull(
                    if (intent.amount == 0L) null else current.copy(
                        id = newId(), debtorName = name, amount = intent.amount, askedAtEpochMillis = null, askedVia = null,
                        changed = current.changed || current.wasAsked,
                    ),
                    if (cash == 0L) null else current.copy(
                        id = newId(), debtorName = name, amount = cash, askedAtEpochMillis = null, askedVia = null,
                        changed = false, byCash = true, receiptPath = null,
                    ),
                ),
            )
            if (cash > 0) cashRow = made.last()
        }
        val snapshot = if (intent.cash) store.data.first() else null
        val original = snapshot?.requests?.firstOrNull { it.id == intent.id && !it.isPaid }
        if (snapshot != null && original != null && intent.amount < original.amount) {
            prepare(snapshot, original)
        } else {
            store.update { data ->
                val current = data.requests.firstOrNull { it.id == intent.id && !it.isPaid } ?: return@update data
                prepare(data, current)
                if (appliedOld == null || cashRow != null) data else data.replace(current.id, made)
            }
        }
        val old = appliedOld ?: return@change
        val cash = cashRow
        if (cash != null) {
            val saved = try {
                payments.editForCash(old, made.dropLast(1).singleOrNull(), cash, now())
            } catch (e: CancellationException) {
                throw e
            } catch (_: CashEditCompensationFailed) {
                false
            } catch (_: Exception) {
                showMessage("Chưa cập nhật xong. Hãy kiểm tra Ví và thử lại.")
                return@change
            }
            if (!saved) {
                showMessage("Thông tin đã thay đổi. Hãy kiểm tra lại khoản thu.")
                return@change
            }
        } else {
            made.filter { it.byCash }.forEach { recordCash(it) }
        }
        val next = made.firstOrNull { !it.byCash }?.id
        moveTo(old.id, next)
        offerUndo("Đã sửa khoản của $name.") {
            if (next != null && store.data.first().requests.firstOrNull { it.id == next }?.isPaid == true) {
                return@offerUndo
            }
            val cashIds = made.filter { it.byCash }.map { it.id }
            if (withdraw(cashIds)) {
                store.update { data ->
                    if (next == null) data.copy(requests = data.requests + old) else data.replace(next, listOf(old))
                }
                if (next != null) moveTo(next, old.id)
            }
        }
    }

    /** Keeps the open page on a request whose id changed. */
    private fun moveTo(old: String, new: String?) = localState.update {
        it.copy(
            selectedId = if (it.selectedId == old) new else it.selectedId,
            batch = it.batch.mapNotNull { id -> if (id == old) new else id },
        )
    }

    private fun receive(intent: DebtIntent.Receive, confirmed: Boolean = false) {
        val state = uiState.value
        val request = state.unpaid.firstOrNull { it.id == intent.id } ?: return
        val review = request.review(state.inbox, state.serverCheck?.takeIf { it.requestId == request.id }?.payment)
        if (review.requiresCheck) {
            localState.update { it.copy(selectedId = request.id) }
            return
        }
        if (state.askBeforeReceive && !confirmed) {
            localState.update { it.copy(pendingReceive = intent) }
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

    private fun takeBack(intent: DebtIntent.TakeBack) {
        if (uiState.value.askBeforeReceive) localState.update { it.copy(pendingReceive = DebtIntent.Receive(intent.id)) } else undo(intent.id)
    }

    private fun confirmReceive(stopAsking: Boolean) {
        val intent = localState.value.pendingReceive ?: return
        localState.update { it.copy(pendingReceive = null) }
        if (stopAsking) viewModelScope.launch {
            try {
                store.update { it.copy(askBeforeReceive = false) }
            } catch (_: IOException) {
                // It simply asks again next time.
            }
        }
        if (uiState.value.paid.any { it.id == intent.id }) undo(intent.id) else receive(intent, confirmed = true)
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
                        if (it.isPaid || it.paymentCode == null) it else it.copy(askedAtEpochMillis = now(), askedVia = intent.via, changed = false)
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

    /** [quiet] leaves the message to the change this is a part of. */
    private suspend fun apply(intent: DebtIntent.SetPaid, quiet: Boolean = false): Boolean {
        val request = store.data.first().requests.firstOrNull { it.id == intent.id }
        try {
            if (!withContext(NonCancellable) { payments.setPaid(intent, now()) }) {
                showMessage("Thông tin đã thay đổi. Hãy kiểm tra lại khoản thu.")
                recheck.update { it + 1 }
                return false
            }
            if (quiet) return true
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

    /** Asks only when something cannot come back, or when the wallet keeps an entry. */
    private fun askDelete(id: String) {
        val request = (uiState.value.unpaid + uiState.value.paid).firstOrNull { it.id == id } ?: return
        if (request.receiptPath == null && request.walletTransactionId == null) remove(setOf(id), request.debtorName)
        else localState.update { it.copy(pendingDeleteId = id) }
    }

    private fun deleteRequest() {
        val id = localState.value.pendingDeleteId
        val group = localState.value.pendingGroupKey?.let(::group)
        localState.update { it.copy(pendingDeleteId = null, pendingGroupKey = null) }
        val name = (uiState.value.unpaid + uiState.value.paid).firstOrNull { it.id == id }?.debtorName
        when {
            id != null && name != null -> remove(setOf(id), name)
            group != null -> remove(group.requests.mapTo(mutableSetOf()) { it.id }, group.title)
        }
    }

    private fun remove(ids: Set<String>, title: String) {
        localState.update { it.copy(isSaving = true) }
        viewModelScope.launch {
            try {
                var before = emptyList<RepaymentRequest>()
                withContext(NonCancellable) {
                    store.update { data ->
                        before = data.requests
                        data.copy(requests = data.requests.filterNot { it.id in ids })
                    }
                    before.filter { it.id in ids }.mapNotNull { it.receiptPath }.distinct().forEach { cleanUnused(it) }
                }
                localState.update {
                    it.copy(selectedId = it.selectedId.takeIf { open -> open !in ids }, batch = it.batch.filterNot { id -> id in ids })
                }
                val gone = before.filter { it.id in ids }
                val message = if (title.isBlank()) "Đã xóa." else "Đã xóa khoản \"$title\"."
                if (gone.any { it.receiptPath != null }) showMessage(message) else offerUndo(message) {
                    store.update { data ->
                        val order = before.withIndex().associate { (index, row) -> row.id to index }
                        data.copy(requests = (data.requests + gone).distinctBy { it.id }.sortedBy { order[it.id] ?: Int.MAX_VALUE })
                    }
                }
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
        val accountStep: AccountStep = AccountStep.FORM,
        val accountNote: AccountNote? = null,
        val accountFill: Int = 0,
        val profile: ReceivingAccount? = null,
        val requestForm: RequestForm? = null,
        val requestError: RequestError? = null,
        val prefill: RequestForm? = null,
        val formStart: RequestForm = RequestForm(),
        val isSaving: Boolean = false,
        val selectedId: String? = null,
        val attachingId: String? = null,
        val pendingDeleteId: String? = null,
        val pendingGroupKey: String? = null,
        val pendingReceive: DebtIntent.Receive? = null,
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
