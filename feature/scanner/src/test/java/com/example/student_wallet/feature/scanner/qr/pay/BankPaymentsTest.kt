package com.example.student_wallet.feature.scanner.qr.pay

import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.payment.PaymentQr
import com.example.student_wallet.core.domain.payment.PaymentQrSource
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BankPaymentsTest {
    private val transactions = FakeTransactions()
    private val writer = FakeWriter(transactions)
    private val evidence = FakeEvidence()
    private val launcher = FakeLauncher()
    private var time = START
    private var config = PayConfig(verifiedBanks = setOf("mb"))
    private var store = FakePayStore()
    private val payments by lazy { service() }
    private val rows get() = transactions.rows.value

    private fun service() = BankPayments(store, writer, launcher, evidence, config, transactions, { time }, { "SX12AB34CD" })
    private fun session(id: String) = store.data.value.find(id)!!
    private val coded = StartOptions("mb", addCode = true)

    private suspend fun started(auto: Boolean = true, options: StartOptions = coded): String {
        if (auto) payments.setAutoRecord(true)
        val id = payments.create(staticQr, expense())
        assertTrue(payments.start(id, options) is StartResult.Opened)
        return id
    }

    @Test
    fun `opening and returning never records`() = runTest {
        val id = started()
        repeat(3) { payments.check(id) }
        assertTrue(rows.isEmpty())
        assertEquals(PayStatus.WAITING, session(id).status)
        assertEquals("SX12AB34CD", launcher.opened.single().transferContent)
        assertEquals("mb", store.data.value.lastBank)
    }

    @Test
    fun `a code without an account keeps its text and records from the wallet that paid`() = runTest {
        val qr = PaymentQr(PaymentQrSource.MOMO, accountNumber = "0900000000")
        val id = payments.create(qr, expense(), "2|99|0900000000|MAU")
        assertEquals(listOf("", true), listOf(session(id).accountNumber, session(id).imageOnly))
        payments.start(id, StartOptions("momo", addCode = true))
        assertNull(session(id).code)
        payments.record(id, null)
        assertEquals(PaymentMethod.MOMO, rows.single().paymentMethod)
    }

    @Test
    fun `opening again never records and only works while waiting`() = runTest {
        val id = started()
        payments.reopen(id)
        assertEquals(LaunchKind.QR_IMAGE, session(id).launch)
        assertEquals(2, launcher.opened.size)
        payments.markNotPaid(id)
        payments.reopen(id)
        assertEquals(2, launcher.opened.size)
        assertTrue(rows.isEmpty())
    }

    @Test
    fun `changing the app keeps one session and one code`() = runTest {
        val id = started()
        launcher.result = LaunchKind.QR_IMAGE
        assertTrue(payments.switchBank(id, "vcb"))
        val session = session(id)
        assertEquals(listOf("vcb", "SX12AB34CD", PayStatus.WAITING), listOf(session.bankId, session.code, session.status))
        assertEquals(LaunchKind.QR_IMAGE, session.launch)
        // Only MB is checked through the server.
        assertFalse(session.registered || session.autoRecord)
        assertEquals("vcb", store.data.value.lastBank)
        assertEquals(1, store.data.value.sessions.size)
        assertTrue(rows.isEmpty())
        payments.record(id, null)
        payments.record(id, null)
        assertEquals(PaymentMethod.BANK_TRANSFER, rows.single().paymentMethod)
        assertFalse(payments.switchBank(id, "mb"))
    }

    @Test
    fun `the app cannot be changed once the money has left`() = runTest {
        val id = started(auto = false)
        evidence.signals = listOf(sepay())
        payments.check(id)
        assertFalse(payments.switchBank(id, "vcb"))
        assertEquals("mb", session(id).bankId)
        assertEquals(1, launcher.opened.size)
    }

    @Test
    fun `cash is recorded as cash and only once`() = runTest {
        val id = started()
        payments.record(id, null, inCash = true)
        payments.record(id, null)
        assertEquals(PaymentMethod.CASH, rows.single().paymentMethod)
        assertEquals(PayStatus.RECORDED, session(id).status)
    }

    @Test
    fun `the session is saved before the bank app opens`() = runTest {
        var statusWhenOpened: PayStatus? = null
        val spying = object : BankLauncher {
            override fun kind(session: PaySession, bank: PayBank) = LaunchKind.PREFILLED
            override suspend fun open(session: PaySession, bank: PayBank): LaunchKind {
                statusWhenOpened = store.data.value.find(session.id)?.status
                return LaunchKind.PREFILLED
            }
        }
        val service = BankPayments(store, writer, spying, evidence, config, transactions, { time })
        service.start(service.create(staticQr, expense()), coded)
        assertEquals(PayStatus.WAITING, statusWhenOpened)
    }

    @Test
    fun `an exact SePay debit is recorded once with the bank time`() = runTest {
        val id = started()
        time += 120_000
        evidence.signals = listOf(sepay())
        List(20) { async { payments.check(id) } }.awaitAll()
        val row = rows.single()
        assertEquals(35_000L, row.amount)
        assertEquals(TransactionType.EXPENSE, row.type)
        assertEquals(START + 60_000, row.timestampEpochMillis)
        assertEquals(RecordSource.SEPAY_AUTO, session(id).recordedBy)
        assertEquals(row.id, session(id).transactionId)
    }

    @Test
    fun `automatic recording needs every condition`() = runTest {
        suspend fun recordsWith(prepare: suspend (String) -> Unit): Boolean {
            transactions.rows.value = emptyList()
            writer.links.clear(); writer.claims.clear()
            store.data.value = PayData()
            evidence.signals = emptyList()
            val id = started()
            prepare(id)
            payments.check(id)
            return rows.isNotEmpty()
        }
        assertTrue(recordsWith { evidence.signals = listOf(sepay()) })
        assertFalse(recordsWith { evidence.signals = listOf(sepay()); payments.setAutoRecord(false) })
        assertFalse(recordsWith { evidence.signals = listOf(notice("SX12AB34CD")) })
        assertFalse(recordsWith { evidence.signals = listOf(sepay(amount = 34_999)) })
        assertFalse(recordsWith { evidence.signals = listOf(sepay(code = null)) })
        assertFalse(recordsWith { evidence.signals = listOf(sepay(code = "SX12AB34C")) })
        assertFalse(recordsWith { evidence.signals = listOf(sepay(), sepay(key = "2")) })
        assertFalse(recordsWith { evidence.signals = listOf(sepay(bank = "icb")) })
        assertFalse(recordsWith { evidence.signals = listOf(sepay(at = START + PayMatcher.WINDOW_MS + 1)) })
        assertFalse(recordsWith { payments.markNotPaid(it); evidence.signals = listOf(sepay()) })
        // The same amount was already entered elsewhere, for example from a statement.
        assertFalse(recordsWith {
            transactions.addTransaction(expense(at = START + 50_000)); evidence.signals = listOf(sepay())
            payments.check(it)
            assertEquals(1, rows.size)
            transactions.rows.value = emptyList()
            evidence.signals = emptyList()
        })
    }

    @Test
    fun `an unverified bank never records by itself`() = runTest {
        config = PayConfig()
        val id = started()
        assertTrue(evidence.registered.isEmpty())
        evidence.signals = listOf(sepay())
        payments.check(id)
        assertTrue(rows.isEmpty())
        assertTrue(payments.checks.value[id]?.match is PayMatch.Found)
    }

    @Test
    fun `merchant content is kept and gets no code`() = runTest {
        val qr = staticQr.copy(content = "DH 001", hasReference = true, isStatic = false, amount = 35_000)
        val id = payments.create(qr, expense())
        payments.start(id, coded)
        assertNull(session(id).code)
        assertEquals("DH 001", launcher.opened.single().transferContent)
        assertFalse(session(id).registered)
    }

    @Test
    fun `without consent nothing is added`() = runTest {
        val id = payments.create(staticQr, expense())
        payments.start(id, coded.copy(addCode = false))
        assertEquals("", launcher.opened.single().transferContent)
    }

    @Test
    fun `paying the same account and amount again needs a decision`() = runTest {
        val first = started()
        val second = payments.create(staticQr, expense())
        assertEquals(StartResult.AlreadyWaiting(first), payments.start(second, coded))
        assertEquals(1, launcher.opened.size)
        assertTrue(payments.start(second, coded.copy(acceptRepeat = true)) is StartResult.Opened)
        assertEquals(StartResult.Gone, payments.start(second, coded.copy(acceptRepeat = true)))
        assertEquals(2, launcher.opened.size)
    }

    @Test
    fun `failed registration is explained before leaving the app`() = runTest {
        evidence.offline = true
        val id = payments.create(staticQr, expense())
        assertEquals(StartResult.NotTracked, payments.start(id, coded))
        assertEquals(PayStatus.DRAFT, session(id).status)
        assertTrue(launcher.opened.isEmpty())
        assertTrue(payments.start(id, coded.copy(acceptUntracked = true)) is StartResult.Opened)
        assertFalse(session(id).autoRecord)
    }

    @Test
    fun `offline keeps the payment waiting and manual entry works`() = runTest {
        val id = started()
        evidence.offline = true
        payments.check(id)
        assertEquals(true, payments.checks.value[id]?.offline)
        assertTrue(payments.record(id, seen = null) is RecordResult.Done)
        assertEquals(RecordSource.MANUAL, session(id).recordedBy)
        assertEquals(1, rows.size)
    }

    @Test
    fun `a debit arriving after a manual entry is claimed but not added`() = runTest {
        val id = started()
        payments.record(id, seen = null)
        evidence.signals = listOf(sepay(), notice("SX12AB34CD"))
        payments.check(id)
        assertEquals(1, rows.size)
        assertTrue(writer.claims.containsAll(listOf("sepay:101", "hash")))
    }

    @Test
    fun `taps, webhook and notification together record once`() = runTest {
        val id = started()
        evidence.signals = listOf(sepay(), notice("SX12AB34CD"))
        val found = PayMatch.Found(evidence.signals, sure = true)
        List(10) { listOf(async { payments.check(id) }, async { payments.record(id, found) }, async { payments.record(id, null) }) }
            .flatten().awaitAll()
        assertEquals(1, rows.size)
    }

    @Test
    fun `a debit saved from the Budget screen is not added again`() = runTest {
        val id = started(auto = false)
        writer.claims += "hash"
        evidence.signals = listOf(notice())
        payments.check(id)
        assertEquals(RecordResult.Duplicate, payments.record(id, payments.checks.value[id]?.match as PayMatch.Found))
        assertEquals(PayStatus.DUPLICATE, session(id).status)
        assertTrue(rows.isEmpty())
    }

    @Test
    fun `an equal expense is shown before recording`() = runTest {
        val id = started(auto = false)
        transactions.addTransaction(expense(at = START + 5_000))
        assertTrue(payments.record(id, null) is RecordResult.Similar)
        assertEquals(1, rows.size)
        assertTrue(payments.record(id, null, acceptSimilar = true) is RecordResult.Done)
        assertEquals(2, rows.size)
    }

    @Test
    fun `deleting the entry never brings it back`() = runTest {
        val id = started()
        evidence.signals = listOf(sepay())
        payments.check(id)
        transactions.rows.value = emptyList()
        payments.check(id)
        payments.recover()
        payments.record(id, null)
        assertTrue(rows.isEmpty())
    }

    @Test
    fun `a new process repairs an entry whose link was not saved`() = runTest {
        val id = started()
        evidence.signals = listOf(sepay())
        payments.checks.first()
        val found = PayMatch.Found(evidence.signals, sure = true)
        store.failing = true
        assertTrue(payments.record(id, found) is RecordResult.Done)
        assertEquals(PayStatus.WAITING, session(id).status)
        store.failing = false

        val restarted = service()
        // Even the unpaid button must notice the entry first.
        restarted.markNotPaid(id)
        assertEquals(PayStatus.RECORDED, session(id).status)
        assertEquals(rows.single().id, session(id).transactionId)
        assertEquals(RecordSource.SEPAY, session(id).recordedBy)
        restarted.check(id)
        assertEquals(1, rows.size)
    }

    @Test
    fun `late evidence for an unpaid payment is only a suggestion`() = runTest {
        val id = started()
        payments.markNotPaid(id)
        evidence.signals = listOf(sepay())
        payments.check(id)
        assertTrue(rows.isEmpty())
        val match = payments.checks.value[id]?.match as PayMatch.Found
        assertTrue(payments.record(id, match) is RecordResult.Done)
        assertEquals(PayStatus.RECORDED, session(id).status)
    }

    @Test
    fun `retry starts a new draft with a new code`() = runTest {
        val id = started()
        assertNull(payments.retry(id))
        payments.markNotPaid(id)
        val again = payments.retry(id)!!
        assertEquals(PayStatus.DRAFT, session(again).status)
        assertNull(session(again).code)
        assertEquals(35_000L, session(again).amount)
        assertFalse(again in payments.started.first())
    }

    @Test
    fun `old closed payments are dropped but waiting ones stay`() = runTest {
        val waiting = started()
        val closed = payments.create(staticQr.copy(accountNumber = "999999"), expense())
        payments.start(closed, coded)
        payments.markNotPaid(closed)
        time += 8 * 24 * 3_600_000L
        payments.create(staticQr, expense())
        assertEquals(PayStatus.WAITING, session(waiting).status)
        assertNull(store.data.value.find(closed))
    }

    @Test
    fun `a notification still helps while the server is silent`() = runTest {
        val id = started()
        evidence.offline = true
        evidence.signals = listOf(notice("SX12AB34CD"))
        payments.check(id)
        val check = payments.checks.value.getValue(id)
        assertTrue(check.offline)
        val found = check.match as PayMatch.Found
        assertFalse(found.sure)
        assertTrue(rows.isEmpty())
        assertTrue(payments.record(id, found) is RecordResult.Done)
        assertEquals(RecordSource.NOTICE, session(id).recordedBy)
        assertEquals(found.signals, evidence.finished)
    }

    @Test
    fun `a partial answer never hides a warning from SePay`() = runTest {
        val id = started()
        evidence.signals = listOf(sepay(), sepay(key = "102"))
        payments.check(id)
        evidence.offline = true
        evidence.signals = listOf(notice("SX12AB34CD"))
        payments.check(id)
        val check = payments.checks.value.getValue(id)
        assertTrue(check.offline)
        assertTrue(check.match is PayMatch.Review)
        assertTrue(rows.isEmpty())
    }

    @Test
    fun `without automatic recording the user confirms once`() = runTest {
        val id = started(auto = false)
        evidence.signals = listOf(sepay(), notice("SX12AB34CD"))
        payments.check(id)
        assertTrue(rows.isEmpty())
        val seen = payments.checks.value.getValue(id).match as PayMatch.Found
        repeat(2) { payments.record(id, seen) }
        assertEquals(1, rows.size)
        assertEquals(RecordSource.SEPAY, session(id).recordedBy)
    }

    @Test
    fun `unpairing the server stops new codes from being tracked`() = runTest {
        evidence.state.value = EvidenceState(notices = true)
        val id = started()
        assertFalse(session(id).registered)
        assertTrue(evidence.registered.isEmpty())
    }

    @Test
    fun `a check started before switching banks cannot record against the new bank`() = runTest {
        val gate = CompletableDeferred<Evidence>()
        val delayed = object : ExpenseEvidence by evidence {
            override suspend fun find(session: PaySession): Evidence = gate.await()
        }
        val banks = setOf("mb", "icb")
        evidence.state.value = EvidenceState(banks = banks)
        val svc = BankPayments(store, writer, launcher, delayed, PayConfig(verifiedBanks = banks), transactions, { time }, { "SX12AB34CD" })
        svc.setAutoRecord(true)
        val id = svc.create(staticQr, expense())
        svc.start(id, coded)
        val running = async { svc.check(id) }
        runCurrent()
        assertTrue(svc.switchBank(id, "icb"))
        gate.complete(Evidence(listOf(sepay())))
        running.await()
        assertTrue(rows.isEmpty())
        assertEquals(PayStatus.WAITING, session(id).status)
        assertEquals(PayMatch.None, svc.checks.value[id]?.match)
    }

    @Test
    fun `concurrentChecksForSameSession_coalesceAndPreserveRunningState`() = runTest {
        val gate = CompletableDeferred<Evidence>()
        val findCalls = AtomicInteger(0)
        val gatedEvidence = object : ExpenseEvidence {
            override val state = MutableStateFlow(EvidenceState(banks = setOf("mb")))
            override suspend fun register(session: PaySession) = Unit
            override suspend fun find(session: PaySession): Evidence {
                findCalls.incrementAndGet()
                return gate.await()
            }
            override suspend fun finish(signals: List<DebitSignal>) = Unit
        }
        val svc = BankPayments(store, writer, launcher, gatedEvidence, config, transactions, { time }, { "SX12AB34CD" })
        val id = svc.create(staticQr, expense())
        svc.start(id, coded)

        val first = async { svc.check(id) }
        runCurrent()
        assertEquals(1, findCalls.get())
        assertEquals(true, svc.checks.value[id]?.running)

        val second = async { svc.check(id) }
        runCurrent()
        assertEquals(1, findCalls.get())
        assertEquals(true, svc.checks.value[id]?.running)

        gate.complete(Evidence(emptyList(), offline = false))
        first.await()
        second.await()
        assertEquals(1, findCalls.get())
        assertEquals(false, svc.checks.value[id]?.running)
    }

    @Test
    fun `write_cancelledDuringPostCommit_stillMarksSessionRecorded`() = runTest {
        val yieldingStore = object : PayStore {
            override val data = MutableStateFlow(PayData())
            override suspend fun update(transform: (PayData) -> PayData) {
                yield()
                data.update(transform)
            }
        }
        var targetJob: Job? = null
        val cancellingWriter = object : ExpenseWriter {
            override suspend fun write(
                sessionId: String,
                expense: Transaction,
                source: RecordSource,
                claims: List<String>,
            ): WriteResult {
                val result = writer.write(sessionId, expense, source, claims)
                targetJob?.cancel()
                return result
            }
            override suspend fun recorded(sessionId: String) = writer.recorded(sessionId)
            override suspend fun absorb(claims: List<String>) = writer.absorb(claims)
        }
        val svc = BankPayments(yieldingStore, cancellingWriter, launcher, evidence, config, transactions, { time }, { "SX12AB34CD" })
        val id = svc.create(staticQr, expense())
        svc.start(id, coded)

        val job = launch { svc.record(id, seen = null) }
        targetJob = job
        job.join()

        val saved = yieldingStore.data.value.find(id)!!
        assertEquals(PayStatus.RECORDED, saved.status)
        assertTrue(saved.transactionId != null)
    }

    @Test
    fun `setAutoRecord_serializesWithStart`() = runTest {
        val inUpdate = AtomicInteger(0)
        val maxConcurrent = AtomicInteger(0)
        val serialStore = object : PayStore {
            override val data = MutableStateFlow(PayData())
            override suspend fun update(transform: (PayData) -> PayData) {
                val current = inUpdate.incrementAndGet()
                maxConcurrent.accumulateAndGet(current, ::maxOf)
                try {
                    yield()
                    data.update(transform)
                } finally {
                    inUpdate.decrementAndGet()
                }
            }
        }
        val slowEvidence = object : ExpenseEvidence {
            override val state = MutableStateFlow(EvidenceState(banks = setOf("mb")))
            override suspend fun register(session: PaySession) {
                yield()
            }
            override suspend fun find(session: PaySession) = Evidence(emptyList(), offline = false)
            override suspend fun finish(signals: List<DebitSignal>) = Unit
        }
        val svc = BankPayments(serialStore, writer, launcher, slowEvidence, config, transactions, { time }, { "SX12AB34CD" })
        val id = svc.create(staticQr, expense())

        val startJob = async { svc.start(id, coded) }
        val autoJob = async { svc.setAutoRecord(true) }
        assertTrue(startJob.await() is StartResult.Opened)
        autoJob.await()

        assertEquals(1, maxConcurrent.get())
        assertTrue(serialStore.data.value.autoRecord)
        assertEquals(PayStatus.WAITING, serialStore.data.value.find(id)?.status)
    }

    @Test
    fun `PayCodec decode survives corrupt JSON and non-object entries`() {
        val bad = PayCodec.decode("not valid json")
        assertTrue(bad.sessions.isEmpty())
        assertTrue(bad.unreadable.isEmpty())

        val mixed = PayCodec.decode("""[123, "bad"]""")
        assertTrue(mixed.sessions.isEmpty())
        assertTrue(mixed.unreadable.isEmpty())
    }

    @Test
    fun `switchBank from unregistered to registered bank restores autoRecord from store setting`() = runTest {
        payments.setAutoRecord(true)
        val id = payments.create(staticQr, expense())
        assertTrue(payments.start(id, StartOptions("vcb", addCode = true)) is StartResult.Opened)
        assertFalse(session(id).autoRecord)

        assertTrue(payments.switchBank(id, "mb"))
        assertTrue(session(id).registered)
        assertTrue(session(id).autoRecord)
    }
}
