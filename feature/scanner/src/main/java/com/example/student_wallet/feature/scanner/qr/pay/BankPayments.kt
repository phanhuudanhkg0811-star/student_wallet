package com.example.student_wallet.feature.scanner.qr.pay

import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.payment.PaymentQr
import com.example.student_wallet.core.domain.repository.TransactionRepository
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** What the scan screen needs from the bank flow. */
interface PaymentDrafts {
    /** Payments that left the review page, so the scan screen must not offer them again. */
    val started: Flow<Set<String>>
    val waiting: Flow<Int>

    /** Codes without a usable bank account can still be handed to another app as an image. */
    val byImage: Boolean

    /**
     * Keeps the checked form until the user reviews it. [original] is the text of the scanned code.
     * @throws IOException when it cannot be saved.
     */
    suspend fun create(payment: PaymentQr, expense: Transaction, original: String? = null): String

    object Disabled : PaymentDrafts {
        override val started = flowOf(emptySet<String>())
        override val waiting = flowOf(0)
        override val byImage = false
        override suspend fun create(payment: PaymentQr, expense: Transaction, original: String?) = throw IOException("Unavailable")
    }
}

/** Result of asking the evidence source. [match] survives a failed attempt, so [at] dates it. */
internal data class PayCheck(
    val match: PayMatch = PayMatch.None,
    val at: Long? = null,
    val offline: Boolean = false,
    val running: Boolean = false,
)

internal sealed interface StartResult {
    data class Opened(val kind: LaunchKind) : StartResult

    /** The same account and amount is still unresolved, so paying again needs a decision. */
    data class AlreadyWaiting(val sessionId: String) : StartResult

    /** The code could not be registered, so this payment will have to be recorded by hand. */
    data object NotTracked : StartResult
    data object Gone : StartResult
}

internal data class StartOptions(
    val bankId: String,
    val addCode: Boolean,
    val byHand: Boolean = false,
    val acceptRepeat: Boolean = false,
    val acceptUntracked: Boolean = false,
)

internal sealed interface RecordResult {
    data class Done(val transactionId: Long) : RecordResult

    /** An equal expense already exists around the same time. */
    data class Similar(val transaction: Transaction) : RecordResult
    data object Duplicate : RecordResult
    data object Gone : RecordResult
}

/** Owns every step of a bank payment. Opening or leaving a bank app never records anything. */
internal class BankPayments(
    private val store: PayStore,
    private val writer: ExpenseWriter,
    private val launcher: BankLauncher,
    private val evidence: ExpenseEvidence,
    private val config: PayConfig,
    private val transactions: TransactionRepository,
    private val now: () -> Long = System::currentTimeMillis,
    private val newCode: () -> String = ExpenseCodes::create,
) : PaymentDrafts {
    private val mutex = Mutex()
    private val activeChecks = ConcurrentHashMap.newKeySet<String>()

    val data: Flow<PayData> = store.data
    private val _checks = MutableStateFlow<Map<String, PayCheck>>(emptyMap())
    val checks: StateFlow<Map<String, PayCheck>> = _checks.asStateFlow()

    override val started = data.map { all ->
        all.sessions.filter { it.status != PayStatus.DRAFT }.mapTo(mutableSetOf()) { it.id }
    }
    override val waiting = data.map { all -> all.sessions.count { it.open } }

    val evidenceState: Flow<EvidenceState> = evidence.state.map { state ->
        state.copy(banks = state.banks.filterTo(mutableSetOf(), config::canReconcile))
    }

    private suspend fun canReconcile(bankId: String?) = bankId in evidenceState.first().banks

    val banks: List<PayBank> get() = launcher.banks
    override val byImage get() = launcher.savesImages

    fun installed() = launcher.installed()

    fun kind(session: PaySession, bank: PayBank) = launcher.kind(session, bank)

    override suspend fun create(payment: PaymentQr, expense: Transaction, original: String?): String = mutex.withLock {
        val imageOnly = transferBlock(payment) != null
        require(!imageOnly || (original != null && transferBlock(payment, byImage) == null))
        require(expense.type == TransactionType.EXPENSE)
        require(payment.amount == null || payment.amount == expense.amount)
        val time = now()
        val draft = PaySession(
            id = UUID.randomUUID().toString(),
            bankBin = payment.bankBin.orEmpty(),
            accountNumber = if (imageOnly) "" else requireNotNull(payment.accountNumber),
            recipientName = payment.recipientName,
            amount = expense.amount,
            content = payment.content,
            codeAllowed = canAddCode(payment),
            categoryId = expense.categoryId,
            categoryName = expense.categoryName,
            categoryEmoji = expense.categoryEmoji,
            note = expense.note,
            createdAt = time,
            original = original,
            imageOnly = imageOnly,
        )
        addDraft(draft)
    }

    /** Starts over with a new code after the user found that nothing was paid. */
    suspend fun retry(id: String): String? = mutex.withLock {
        val old = store.data.first().find(id)?.takeIf { it.status == PayStatus.NOT_PAID } ?: return null
        addDraft(
            old.copy(
                id = UUID.randomUUID().toString(), createdAt = now(), code = null, launch = null,
                registered = false, autoRecord = false, status = PayStatus.DRAFT, closedAt = null,
            ),
        )
    }

    private suspend fun addDraft(draft: PaySession): String {
        val old = now() - KEEP_CLOSED_MS
        store.update { all ->
            val kept = all.sessions.filter {
                it.status != PayStatus.DRAFT && (it.open || (it.closedAt ?: it.createdAt) > old)
            }
            all.copy(sessions = kept + draft)
        }
        return draft.id
    }

    suspend fun start(id: String, options: StartOptions): StartResult = mutex.withLock {
        val all = store.data.first()
        val draft = all.find(id)?.takeIf { it.status == PayStatus.DRAFT } ?: return StartResult.Gone
        val bank = PayBanks.find(options.bankId) ?: return StartResult.Gone
        if (!options.acceptRepeat) {
            all.sessions.firstOrNull {
                it.open && it.bankBin == draft.bankBin && it.accountNumber == draft.accountNumber && it.amount == draft.amount &&
                    (!draft.imageOnly || it.original == draft.original)
            }?.let { return StartResult.AlreadyWaiting(it.id) }
        }
        val code = if (options.addCode && draft.codeAllowed) newCode() else null
        val planned = draft.copy(bankId = bank.id, code = code, createdAt = now(), status = PayStatus.WAITING)
        val trackable = code != null && canReconcile(bank.id)
        val registered = trackable && try {
            evidence.register(planned)
            true
        } catch (_: EvidenceException) {
            false
        }
        if (trackable && !registered && !options.acceptUntracked) return StartResult.NotTracked

        val session = planned.copy(
            registered = registered,
            autoRecord = registered && all.autoRecord,
            launch = if (options.byHand) LaunchKind.MANUAL else launcher.kind(planned, bank),
        )
        // Saved before leaving the app: Android may stop this process while the bank app is open.
        store.update { data -> data.change(id) { session }.copy(lastBank = bank.id) }
        if (session.launch == LaunchKind.MANUAL) return StartResult.Opened(LaunchKind.MANUAL)
        val opened = launcher.open(session, bank)
        if (opened != session.launch) store.update { data -> data.change(id) { it.copy(launch = opened) } }
        StartResult.Opened(opened)
    }

    /** Opens the app again with an image to scan. It never changes what is known about the payment. */
    suspend fun reopen(id: String) = mutex.withLock {
        val session = store.data.first().find(id)?.takeIf { it.open } ?: return
        val bank = PayBanks.find(session.bankId) ?: return
        val launch = launcher.openByImage(session, bank)
        if (launch != session.launch) store.update { data -> data.change(id) { it.copy(launch = launch) } }
    }

    /**
     * Pays the same thing from another app. The session and its code stay, so it is still recorded only once. Returns false
     * when a debit is already known, because then the money has left.
     */
    suspend fun switchBank(id: String, bankId: String): Boolean = mutex.withLock {
        val session = store.data.first().find(id)?.let { sync(it) }?.takeIf { it.open } ?: return false
        val bank = PayBanks.find(bankId) ?: return false
        if (moneyLeft(id)) return false
        val planned = session.copy(bankId = bank.id)
        val registered = session.code != null && canReconcile(bank.id) && try {
            evidence.register(planned)
            true
        } catch (_: EvidenceException) {
            // Without the server the user is still asked after coming back.
            false
        }
        val next = planned.copy(registered = registered, autoRecord = registered && session.autoRecord, launch = launcher.kind(planned, bank))
        store.update { data -> data.change(id) { next }.copy(lastBank = bank.id) }
        if (next.launch == LaunchKind.MANUAL) return true
        val opened = launcher.open(next, bank)
        if (opened != next.launch) store.update { data -> data.change(id) { it.copy(launch = opened) } }
        true
    }

    private fun moneyLeft(id: String) = _checks.value[id]?.match.let { it != null && it != PayMatch.None }

    suspend fun setAutoRecord(enabled: Boolean) = mutex.withLock {
        store.update { it.copy(autoRecord = enabled) }
    }

    /** Repairs sessions whose expense was committed right before the app stopped. */
    suspend fun recover() = mutex.withLock {
        store.data.first().sessions
            .filter { it.open || it.status == PayStatus.NOT_PAID }
            .forEach { sync(it) }
    }

    /** Asks once. Only a verified server match or a qualifying bank notice may record automatically. */
    suspend fun check(id: String) {
        if (!activeChecks.add(id)) return
        try {
            val asked = mutex.withLock { store.data.first().find(id)?.let { sync(it) } } ?: return
            if (!evidence.state.first().covers(asked.bankId) || asked.status == PayStatus.DRAFT || asked.status == PayStatus.DUPLICATE) return
            setCheck(id) { it.copy(running = true) }
            // Not under the lock, so a slow connection never blocks a manual entry.
            val found = try {
                evidence.find(asked)
            } finally {
                setCheck(id) { it.copy(running = false) }
            }
            val match = PayMatcher.match(asked, found.signals)
            if (found.offline && (match == PayMatch.None || _checks.value[id]?.match != PayMatch.None)) {
                // A weaker answer never replaces what a complete check already showed.
                setCheck(id) { it.copy(offline = true) }
                return
            }
            mutex.withLock {
                val session = store.data.first().find(id) ?: return
                // The user can change banks while the previous bank is still being checked.
                if (session.bankId != asked.bankId) return
                setCheck(id) { PayCheck(match, now(), found.offline) }
                if (match !is PayMatch.Found) return
                when {
                    // The debit reached us after a manual entry. Claim it so no other screen adds it again.
                    session.status == PayStatus.RECORDED ->
                        if (match.signals.all { it.code != null }) {
                            writer.absorb(match.signals.map { it.claim })
                            evidence.finish(match.signals)
                        }
                    similar(session, match.signals) != null -> Unit
                    mayRecordAlone(session, match) -> write(session, match.signals, RecordSource.SEPAY_AUTO)
                    noticeRecordsAlone(session, match) -> write(session, match.signals, RecordSource.NOTICE_AUTO)
                }
            }
        } finally {
            activeChecks.remove(id)
        }
    }

    private suspend fun mayRecordAlone(session: PaySession, match: PayMatch.Found) =
        session.open && match.sure && session.registered && session.autoRecord &&
            canReconcile(session.bankId) && store.data.first().autoRecord

    /**
     * The bank the user paid from reported the exact amount, with the app's own code or with the receiver's account. The match
     * already rules out a second debit. Without the code, two equal payments waiting at once could still be mixed up.
     */
    private suspend fun noticeRecordsAlone(session: PaySession, match: PayMatch.Found): Boolean {
        if (!session.open || session.bankId == null || !evidence.state.first().noticesRecord) return false
        val notice = match.signals.singleOrNull { it.source == SignalSource.NOTICE } ?: return false
        if (notice.changed || notice.bankId != session.bankId) return false
        if (session.code != null && notice.code == session.code) return true
        val alone = store.data.first().sessions.none {
            it.id != session.id && it.open && it.accountNumber == session.accountNumber && it.amount == session.amount
        }
        return notice.code == null && session.isPaidTo(notice.mentions) && notice.at >= session.createdAt && alone
    }

    /**
     * Records after the user confirmed. [seen] is the evidence shown on screen, or null for a
     * manual entry. [inCash] records that no bank was used after all. Evidence that needs review is never claimed on the user's behalf.
     */
    suspend fun record(id: String, seen: PayMatch.Found?, acceptSimilar: Boolean = false, inCash: Boolean = false): RecordResult = mutex.withLock {
        val session = store.data.first().find(id)?.let { sync(it) } ?: return RecordResult.Gone
        when (session.status) {
            PayStatus.RECORDED -> return RecordResult.Done(requireNotNull(session.transactionId))
            PayStatus.DUPLICATE -> return RecordResult.Duplicate
            PayStatus.DRAFT -> return RecordResult.Gone
            PayStatus.WAITING, PayStatus.NOT_PAID -> Unit
        }
        val signals = seen?.signals.orEmpty()
        if (!acceptSimilar) similar(session, signals)?.let { return RecordResult.Similar(it) }
        val source = when {
            signals.any { it.source == SignalSource.SEPAY } -> RecordSource.SEPAY
            signals.isNotEmpty() -> RecordSource.NOTICE
            else -> RecordSource.MANUAL
        }
        write(session, signals, source, inCash)
    }

    suspend fun markNotPaid(id: String) = close(id, PayStatus.NOT_PAID)

    /** The user recognised the payment in an entry made elsewhere. */
    suspend fun markInWallet(id: String) = close(id, PayStatus.DUPLICATE)

    /** Does nothing when the expense was recorded in the meantime. */
    private suspend fun close(id: String, status: PayStatus) = mutex.withLock {
        val session = store.data.first().find(id)?.let { sync(it) }
        if (session != null && (session.open || session.status == PayStatus.NOT_PAID)) {
            store.update { all -> all.change(id) { it.copy(status = status, closedAt = now()) } }
        }
    }

    private suspend fun write(
        session: PaySession, signals: List<DebitSignal>, source: RecordSource, inCash: Boolean = false,
    ): RecordResult {
        val time = signals.minOfOrNull { it.at } ?: session.createdAt
        val expense = Transaction(
            amount = session.amount,
            type = TransactionType.EXPENSE,
            categoryId = session.categoryId,
            categoryName = session.categoryName,
            categoryEmoji = session.categoryEmoji,
            note = session.note,
            paymentMethod = when {
                inCash -> PaymentMethod.CASH
                session.bankId == "momo" -> PaymentMethod.MOMO
                else -> PaymentMethod.BANK_TRANSFER
            },
            timestampEpochMillis = minOf(time, now()),
        )
        val result = writer.write(session.id, expense, source, signals.map { it.claim })
        return withContext(NonCancellable) {
            evidence.finish(signals)
            when (result) {
                is WriteResult.Saved -> {
                    try {
                        markRecorded(session.id, result.recorded)
                    } catch (_: IOException) {
                        // The expense is safe in Room. The next sync copies the link again.
                    }
                    RecordResult.Done(result.recorded.transactionId)
                }
                WriteResult.Duplicate -> {
                    store.update { all -> all.change(session.id) { it.copy(status = PayStatus.DUPLICATE, closedAt = now()) } }
                    RecordResult.Duplicate
                }
            }
        }
    }

    private suspend fun sync(session: PaySession): PaySession {
        if (!session.open && session.status != PayStatus.NOT_PAID) return session
        val recorded = writer.recorded(session.id) ?: return session
        markRecorded(session.id, recorded)
        return store.data.first().find(session.id) ?: session
    }

    private suspend fun markRecorded(id: String, recorded: Recorded) = store.update { all ->
        all.change(id) {
            it.copy(
                status = PayStatus.RECORDED, transactionId = recorded.transactionId,
                recordedBy = recorded.source, closedAt = now(),
            )
        }
    }

    /** Statement imports and notifications without a code cannot be linked, so the user decides. */
    private suspend fun similar(session: PaySession, signals: List<DebitSignal>): Transaction? {
        val time = signals.minOfOrNull { it.at } ?: session.createdAt
        return transactions.observeTransactions().first().firstOrNull {
            !it.isDeleted && it.type == TransactionType.EXPENSE && it.amount == session.amount &&
                abs(it.timestampEpochMillis - time) <= PayMatcher.WINDOW_MS
        }
    }

    private fun setCheck(id: String, transform: (PayCheck) -> PayCheck) =
        _checks.update { it + (id to transform(it[id] ?: PayCheck())) }

    private companion object {
        const val KEEP_CLOSED_MS = 7 * 24 * 3_600_000L
    }
}
