package com.example.student_wallet.feature.scanner.qr.pay

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.student_wallet.core.domain.budget.walletTotals
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.repository.SavingGoalRepository
import com.example.student_wallet.core.domain.repository.TransactionRepository
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A question that must be answered before money or the wallet is touched. */
internal sealed interface PayQuestion {
    data class Repeat(val otherId: String, val options: StartOptions) : PayQuestion
    data class Untracked(val options: StartOptions) : PayQuestion
    data object Manual : PayQuestion
    data object NotPaid : PayQuestion
    data object Retry : PayQuestion
    data class Similar(val transaction: Transaction, val seen: PayMatch.Found?, val inCash: Boolean = false) : PayQuestion

    /** Another app, or cash when [bankId] is null. Paying twice is only possible here. */
    data class Switch(val bankId: String?) : PayQuestion
}

internal data class PayUiState(
    val loading: Boolean = true,
    val session: PaySession? = null,
    val bank: PayBank? = null,
    val addCode: Boolean = false,
    val kinds: Map<String, LaunchKind> = emptyMap(),
    /** Apps found on this phone. They are listed first. */
    val installed: Set<String> = emptySet(),
    val reconcilable: Set<String> = emptySet(),
    val hasEvidence: Boolean = false,
    val autoRecord: Boolean = false,
    val check: PayCheck = PayCheck(),
    val windowOver: Boolean = false,
    val transaction: Transaction? = null,
    val balance: Long? = null,
    val question: PayQuestion? = null,
    val busy: Boolean = false,
    val failed: Boolean = false,
) {
    val canReconcile: Boolean get() = bank?.id in reconcilable
    val found: PayMatch.Found? get() = check.match as? PayMatch.Found
}

internal sealed interface PayIntent {
    data class ChooseBank(val id: String) : PayIntent
    data class AddCode(val enabled: Boolean) : PayIntent
    data class AutoRecord(val enabled: Boolean) : PayIntent
    data object OpenBank : PayIntent

    /** Waits without sending anything to VietQR.io. */
    data object EnterByHand : PayIntent
    data object CheckAgain : PayIntent
    data object RecordFound : PayIntent
    data class Ask(val question: PayQuestion) : PayIntent
    data object Accept : PayIntent
    data object AlreadyInWallet : PayIntent

    /** Answers to "have you paid?". An equal expense is still asked about before recording. */
    data object Paid : PayIntent
    data object NotPaid : PayIntent

    /** Goes back to the bank app and scans the saved image there. */
    data object Reopen : PayIntent
    data object Dismiss : PayIntent
}

internal class PayViewModel(
    private val sessionId: String,
    private val payments: BankPayments,
    transactions: TransactionRepository,
    savings: SavingGoalRepository,
    private val now: () -> Long = System::currentTimeMillis,
) : ViewModel() {
    private val _uiState = MutableStateFlow(PayUiState())
    val uiState: StateFlow<PayUiState> = _uiState.asStateFlow()

    /** Session to show instead of this one. */
    private val _openSession = Channel<String>(Channel.BUFFERED)
    val openSession = _openSession.receiveAsFlow()

    private var watching: Job? = null

    init {
        viewModelScope.launch {
            combine(payments.data, payments.checks, payments.evidenceState) { data, checks, evidence ->
                Triple(data, checks[sessionId], evidence)
            }
                .catch { if (it is IOException) _uiState.update { s -> s.copy(loading = false, failed = true) } else throw it }
                .collect { (data, check, evidence) -> show(data, check ?: PayCheck(), evidence) }
        }
        viewModelScope.launch {
            combine(transactions.observeTransactions(), savings.observeTotalSavedAmount(), payments.data,
                transactions.observeBalanceOffset()) { rows, saved, data, offset ->
                val id = data.find(sessionId)?.transactionId
                val zone = ZoneId.systemDefault()
                val time = Instant.ofEpochMilli(now())
                rows.firstOrNull { it.id == id } to walletTotals(rows, saved, time.atZone(zone).toLocalDate(), zone, time, offset).available
            }.catch { if (it !is IOException) throw it }.collect { (row, balance) ->
                _uiState.update { it.copy(transaction = row, balance = balance) }
            }
        }
    }

    private fun show(data: PayData, check: PayCheck, evidence: EvidenceState) {
        val session = data.find(sessionId)
        _uiState.update { old ->
            val first = old.session == null && session != null
            // Without any content the bank form cannot be filled in, so the code is offered switched on.
            val addCode = if (first) session.codeAllowed else old.addCode
            old.copy(
                loading = false,
                session = session,
                bank = PayBanks.find(session?.bankId) ?: if (first) startBank(session, data.lastBank) else old.bank,
                addCode = addCode,
                kinds = if (first) kinds(session, addCode) else old.kinds,
                installed = if (first) payments.installed() else old.installed,
                reconcilable = evidence.banks,
                hasEvidence = evidence.covers(session?.bankId),
                autoRecord = data.autoRecord,
                check = check,
                windowOver = session != null && PayMatcher.windowOver(session, now()),
            )
        }
    }

    /** An empty content cannot be filled in, so agreeing to the code can change what a bank supports. */
    private fun kinds(session: PaySession, codeAdded: Boolean) = banksFor(session, payments.banks).associate { bank ->
        bank.id to payments.kind(if (codeAdded && session.status == PayStatus.DRAFT) session.copy(code = SAMPLE_CODE) else session, bank)
    }

    /** The app used last, or the only one on this phone. */
    private fun startBank(session: PaySession, last: String?): PayBank? {
        val banks = banksFor(session, payments.banks)
        val installed = payments.installed()
        return banks.find { it.id == last } ?: banks.filter { it.id in installed && it != PayBanks.demo }.singleOrNull()
    }

    /** Called when the screen is shown again, for example after coming back from the bank app. */
    fun resume() {
        watching?.cancel()
        watching = viewModelScope.launch {
            guarded { payments.recover() }
            // A few quick looks, then the user asks again. The 30-minute window is not polled.
            for (pause in PAUSES_SECONDS) {
                delay(pause * 1_000)
                guarded { payments.check(sessionId) }
                val session = _uiState.value.session ?: payments.data.first().find(sessionId)
                val check = payments.checks.value[sessionId] ?: break
                if (session?.open != true || check.match != PayMatch.None) break
            }
        }
    }

    fun pause() {
        watching?.cancel()
        watching = null
    }

    fun onIntent(intent: PayIntent) {
        when (intent) {
            is PayIntent.ChooseBank -> _uiState.update { it.copy(bank = PayBanks.find(intent.id)) }
            is PayIntent.AddCode -> _uiState.update { state ->
                val session = state.session?.takeIf { it.codeAllowed } ?: return
                state.copy(addCode = intent.enabled, kinds = kinds(session, intent.enabled))
            }
            is PayIntent.AutoRecord -> act { payments.setAutoRecord(intent.enabled) }
            PayIntent.OpenBank -> start(StartOptions(bankId(), _uiState.value.addCode))
            PayIntent.EnterByHand -> start(StartOptions(bankId(), _uiState.value.addCode, byHand = true))
            PayIntent.CheckAgain -> resume()
            PayIntent.RecordFound -> _uiState.value.found?.let { record(it) }
            is PayIntent.Ask -> _uiState.update { it.copy(question = intent.question) }
            PayIntent.Accept -> accept()
            PayIntent.AlreadyInWallet -> {
                _uiState.update { it.copy(question = null) }
                act { payments.markInWallet(sessionId) }
            }
            PayIntent.Paid -> record(null)
            PayIntent.NotPaid -> act { payments.markNotPaid(sessionId) }
            PayIntent.Reopen -> act { payments.reopen(sessionId) }
            PayIntent.Dismiss -> _uiState.update { it.copy(question = null, failed = false) }
        }
    }

    private fun accept() {
        val question = _uiState.value.question ?: return
        _uiState.update { it.copy(question = null) }
        when (question) {
            is PayQuestion.Repeat -> start(question.options.copy(acceptRepeat = true))
            is PayQuestion.Untracked -> start(question.options.copy(acceptRepeat = true, acceptUntracked = true))
            PayQuestion.Manual -> record(null)
            PayQuestion.NotPaid -> act { payments.markNotPaid(sessionId) }
            PayQuestion.Retry -> act { payments.retry(sessionId)?.let { _openSession.send(it) } }
            is PayQuestion.Similar -> record(question.seen, acceptSimilar = true, inCash = question.inCash)
            is PayQuestion.Switch ->
                if (question.bankId == null) record(null, inCash = true)
                else act { payments.switchBank(sessionId, question.bankId) }
        }
    }

    private fun bankId() = _uiState.value.bank?.id.orEmpty()

    private fun start(options: StartOptions) = act {
        when (val result = payments.start(sessionId, options)) {
            is StartResult.AlreadyWaiting -> ask(PayQuestion.Repeat(result.sessionId, options))
            StartResult.NotTracked -> ask(PayQuestion.Untracked(options))
            is StartResult.Opened, StartResult.Gone -> Unit
        }
    }

    private fun record(seen: PayMatch.Found?, acceptSimilar: Boolean = false, inCash: Boolean = false) = act {
        when (val result = payments.record(sessionId, seen, acceptSimilar, inCash)) {
            is RecordResult.Similar -> ask(PayQuestion.Similar(result.transaction, seen, inCash))
            is RecordResult.Done, RecordResult.Duplicate, RecordResult.Gone -> Unit
        }
    }

    private fun ask(question: PayQuestion) = _uiState.update { it.copy(question = question) }

    /** One action at a time, so a double tap cannot open the bank or record twice. */
    private fun act(action: suspend () -> Unit) {
        if (_uiState.value.busy) return
        _uiState.update { it.copy(busy = true, failed = false) }
        viewModelScope.launch {
            guarded(action)
            _uiState.update { it.copy(busy = false) }
        }
    }

    private suspend fun guarded(action: suspend () -> Unit) {
        try {
            action()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            _uiState.update { it.copy(failed = true) }
        }
    }

    private companion object {
        val PAUSES_SECONDS = listOf(0L, 5L, 10L, 20L, 40L)
        const val SAMPLE_CODE = "SX00000000"
    }
}

internal data class PayListState(
    val loading: Boolean = true,
    val sessions: List<PaySession> = emptyList(),
    val checks: Map<String, PayCheck> = emptyMap(),
)

internal class PayListViewModel(private val payments: BankPayments) : ViewModel() {
    private val _uiState = MutableStateFlow(PayListState())
    val uiState: StateFlow<PayListState> = _uiState.asStateFlow()
    private var checking: Job? = null

    init {
        viewModelScope.launch {
            combine(payments.data, payments.checks) { data, checks ->
                PayListState(
                    loading = false,
                    sessions = data.sessions.filter { it.status != PayStatus.DRAFT }
                        .sortedWith(compareByDescending<PaySession> { it.open }.thenByDescending { it.createdAt }),
                    checks = checks,
                )
            }.catch { if (it is IOException) emit(PayListState(loading = false)) else throw it }
                .collect { _uiState.value = it }
        }
    }

    /** One look per waiting payment. Details keep looking for a little longer. */
    fun resume() {
        checking?.cancel()
        checking = viewModelScope.launch {
            try {
                payments.recover()
                payments.data.first().sessions.filter { it.open }.takeLast(MAX_CHECKS).forEach { payments.check(it.id) }
            } catch (_: IOException) {
                // The list stays readable. Opening a payment reports the problem.
            }
        }
    }

    fun pause() {
        checking?.cancel()
    }

    private companion object {
        const val MAX_CHECKS = 10
    }
}
