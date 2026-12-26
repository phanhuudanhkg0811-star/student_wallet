package com.example.student_wallet.feature.scanner.qr.pay

import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.payment.PaymentQr
import com.example.student_wallet.core.domain.payment.PaymentQrSource
import com.example.student_wallet.core.domain.repository.TransactionRepository
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update

internal const val START = 1_800_000_000_000L

internal val staticQr = PaymentQr(
    source = PaymentQrSource.VIETQR, bankBin = "970436", accountNumber = "0011001234567",
    recipientName = "QUAN COM", service = PaymentQr.ACCOUNT_TRANSFER, isStatic = true,
)

internal fun expense(amount: Long = 35_000, at: Long = START) = Transaction(
    amount = amount, type = TransactionType.EXPENSE, categoryId = 1, categoryName = "Ăn uống", categoryEmoji = "🍜",
    note = "Cơm trưa", paymentMethod = PaymentMethod.BANK_TRANSFER, timestampEpochMillis = at,
)

internal fun waitingSession(code: String? = "SX12AB34CD") = PaySession(
    id = "s1", bankBin = "970436", accountNumber = "0011001234567", recipientName = "QUAN COM", amount = 35_000,
    content = null, codeAllowed = true, categoryId = 1, categoryName = "Ăn uống", categoryEmoji = "🍜", note = "Cơm trưa",
    createdAt = START, bankId = "mb", code = code, launch = LaunchKind.PREFILLED, registered = true,
    autoRecord = true, status = PayStatus.WAITING,
)

internal class FakePayStore(initial: PayData = PayData()) : PayStore {
    override val data = MutableStateFlow(initial)
    var failing = false
    override suspend fun update(transform: (PayData) -> PayData) {
        if (failing) throw IOException()
        data.update(transform)
    }
}

internal class FakeTransactions : TransactionRepository {
    val rows = MutableStateFlow<List<Transaction>>(emptyList())
    override fun observeTransactions(): Flow<List<Transaction>> = rows
    override fun observeCategories(): Flow<List<Category>> = flowOf(emptyList())
    override suspend fun addTransaction(transaction: Transaction): Long {
        val id = rows.value.size + 1L
        rows.update { it + transaction.copy(id = id) }
        return id
    }
}

/** Same rules as the Room writer. The Room version has its own tests on a device. */
internal class FakeWriter(private val transactions: FakeTransactions) : ExpenseWriter {
    val claims = mutableSetOf<String>()
    val links = mutableMapOf<String, Recorded>()

    override suspend fun write(sessionId: String, expense: Transaction, source: RecordSource, claims: List<String>): WriteResult {
        links[sessionId]?.let { return WriteResult.Saved(it) }
        if (claims.any { it in this.claims }) return WriteResult.Duplicate
        this.claims += claims
        return WriteResult.Saved(Recorded(transactions.addTransaction(expense), source).also { links[sessionId] = it })
    }

    override suspend fun recorded(sessionId: String) = links[sessionId]
    override suspend fun absorb(claims: List<String>) { this.claims += claims }
}

internal class FakeEvidence : ExpenseEvidence {
    override val state = MutableStateFlow(EvidenceState(notices = true, banks = setOf("mb")))
    val finished = mutableListOf<DebitSignal>()
    var offline = false
    var signals = emptyList<DebitSignal>()
    var questions = 0
    val registered = mutableListOf<PaySession>()

    override suspend fun register(session: PaySession) {
        if (offline) throw EvidenceException()
        registered += session
    }

    override suspend fun find(session: PaySession): Evidence {
        questions++
        return Evidence(signals, offline)
    }

    override suspend fun finish(signals: List<DebitSignal>) {
        finished += signals
    }
}

/** Every app is on the phone unless [missing] names it. */
internal class FakeApps(private val missing: Set<String> = emptySet()) : InstalledApps {
    val opened = mutableListOf<String>()
    override fun has(app: String) = app !in missing
    override fun open(app: String) = opened.add(app)
}

internal class FakeLauncher(var result: LaunchKind = LaunchKind.PREFILLED) : BankLauncher {
    val opened = mutableListOf<PaySession>()
    override val savesImages = true
    override fun kind(session: PaySession, bank: PayBank) = LaunchKind.PREFILLED
    override suspend fun open(session: PaySession, bank: PayBank): LaunchKind {
        opened += session
        return result
    }

    override suspend fun openByImage(session: PaySession, bank: PayBank): LaunchKind {
        opened += session
        return LaunchKind.QR_IMAGE
    }
}

internal fun sepay(code: String? = "SX12AB34CD", amount: Long = 35_000, at: Long = START + 60_000, key: String = "101", bank: String? = "mb") =
    DebitSignal(SignalSource.SEPAY, key, amount, at, code, bank)

internal fun notice(code: String? = null, amount: Long = 35_000, at: Long = START + 60_000, key: String = "hash") =
    DebitSignal(SignalSource.NOTICE, key, amount, at, code)
