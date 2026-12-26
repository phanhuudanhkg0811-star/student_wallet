package com.example.student_wallet.feature.scanner.notice

import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.payment.DebitNotice
import com.example.student_wallet.core.domain.payment.PaymentInboxState
import com.example.student_wallet.core.domain.payment.PaymentNotice
import com.example.student_wallet.core.domain.payment.PaymentNoticeInbox
import com.example.student_wallet.feature.scanner.debt.DebtData
import com.example.student_wallet.feature.scanner.debt.DebtPayments
import com.example.student_wallet.feature.scanner.debt.DebtStore
import com.example.student_wallet.feature.scanner.debt.DebtWallet
import com.example.student_wallet.feature.scanner.debt.PaymentServer
import com.example.student_wallet.feature.scanner.debt.ReceivingAccount
import com.example.student_wallet.feature.scanner.debt.RepaymentRequest
import com.example.student_wallet.feature.scanner.qr.pay.BankEvidence
import com.example.student_wallet.feature.scanner.qr.pay.BankPayments
import com.example.student_wallet.feature.scanner.qr.pay.FakeLauncher
import com.example.student_wallet.feature.scanner.qr.pay.FakePayStore
import com.example.student_wallet.feature.scanner.qr.pay.FakeTransactions
import com.example.student_wallet.feature.scanner.qr.pay.FakeWriter
import com.example.student_wallet.feature.scanner.qr.pay.PayConfig
import com.example.student_wallet.feature.scanner.qr.pay.PayData
import com.example.student_wallet.feature.scanner.qr.pay.PayMatch
import com.example.student_wallet.feature.scanner.qr.pay.PayStatus
import com.example.student_wallet.feature.scanner.qr.pay.RecordSource
import com.example.student_wallet.feature.scanner.qr.pay.START
import com.example.student_wallet.feature.scanner.qr.pay.expense
import com.example.student_wallet.feature.scanner.qr.pay.waitingSession
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NoticeRecorderTest {
    private val vcb = "com.VCB"
    private val mb = "com.mbmobile"
    private val request = RepaymentRequest(
        "r", "An", 25_000, "Xiên", ReceivingAccount("970436", "0011001234567", "A"), START, paymentCode = "SW12AB34CD",
    )
    private val credit = PaymentNotice("SW12AB34CD", 25_000, START + 1_000, "in", vcb)
    private val debit = DebitNotice("SX12AB34CD", 35_000, START + 1_000, "out", mb)

    private val debts = object : DebtStore {
        override val data = MutableStateFlow(DebtData(requests = listOf(request)))
        override suspend fun update(transform: (DebtData) -> DebtData) = data.update(transform)
    }
    private val inbox = object : PaymentNoticeInbox {
        override val state = MutableStateFlow(PaymentInboxState(enabled = true, autoRecord = true))
        val finished = mutableListOf<String>()
        override suspend fun finish(fingerprint: String) {
            finished += fingerprint
            state.update { s -> s.copy(credits = s.credits.filter { it.fingerprint != fingerprint }, debits = s.debits.filter { it.fingerprint != fingerprint }) }
        }
    }
    private val wallet = object : DebtWallet {
        val posted = mutableListOf<RepaymentRequest>()
        override fun observe(id: Long) = flowOf<Transaction?>(null)
        override suspend fun post(request: RepaymentRequest, at: Long, link: suspend (Long) -> Unit) {
            posted += request
            link(posted.size.toLong())
        }
        override suspend fun reverse(request: RepaymentRequest) = Unit
    }
    private val transactions = FakeTransactions()
    private val sessions = FakePayStore(PayData(listOf(waitingSession().copy(registered = false, autoRecord = false))))
    private val payments = BankPayments(
        sessions, FakeWriter(transactions), FakeLauncher(), BankEvidence(PaymentServer.Disabled, inbox), PayConfig(), transactions, { START + 2_000 },
    )
    private val told = mutableListOf<AutoRecorded>()

    private fun TestScope.start() {
        val recorder = NoticeRecorder(inbox, debts, DebtPayments(debts, wallet, inbox), payments, { told += it }, { START + 2_000 })
        backgroundScope.launch { recorder.run() }
        runCurrent()
    }

    private fun TestScope.report(credits: List<PaymentNotice> = emptyList(), debits: List<DebitNotice> = emptyList()) {
        inbox.state.update { it.copy(credits = credits, debits = debits) }
        runCurrent()
    }

    private val saved get() = debts.data.value.requests.single()
    private val session get() = sessions.data.value.sessions.single()

    @Test
    fun `an exact credit is recorded once and told`() = runTest {
        start()
        report(credits = listOf(credit))
        assertTrue(saved.isPaid)
        assertEquals("in", saved.notificationId)
        assertEquals(1, wallet.posted.size)
        assertEquals(listOf("in"), inbox.finished)
        assertEquals("An", told.single().who)
        report(credits = listOf(credit))
        assertEquals(1, wallet.posted.size)
    }

    @Test
    fun `an exact debit is recorded once and told`() = runTest {
        start()
        report(debits = listOf(debit))
        assertEquals(PayStatus.RECORDED to RecordSource.NOTICE_AUTO, session.status to session.recordedBy)
        assertEquals(35_000L to PaymentMethod.BANK_TRANSFER, transactions.rows.value.single().let { it.amount to it.paymentMethod })
        assertFalse(told.single().income)
        report(debits = listOf(debit))
        assertEquals(1, transactions.rows.value.size)
    }

    @Test
    fun `anything that is not exact waits for the user`() = runTest {
        start()
        report(credits = listOf(credit.copy(amount = 24_999)))
        report(credits = listOf(credit, credit.copy(fingerprint = "second")))
        report(credits = listOf(credit.copy(source = mb)))
        report(credits = listOf(credit.copy(source = "com.shopee.vn")))
        report(credits = listOf(credit.copy(at = START - 1)))
        report(credits = listOf(credit.copy(code = "SW00000000")))
        report(debits = listOf(debit.copy(amount = 1)))
        report(debits = listOf(debit.copy(code = null)))
        report(debits = listOf(debit.copy(source = vcb)))
        report(debits = listOf(debit.copy(source = null)))
        report(debits = listOf(debit, debit.copy(fingerprint = "second")))
        assertFalse(saved.isPaid)
        assertEquals(PayStatus.WAITING, session.status)
        assertTrue(wallet.posted.isEmpty() && transactions.rows.value.isEmpty() && told.isEmpty())
    }

    @Test
    fun `an order reference equal to the account cannot replace a missing SX code`() = runTest {
        start()
        val reference = debit.copy(code = null, mentions = setOf(session.accountNumber))
        report(debits = listOf(reference))
        assertEquals(PayStatus.WAITING, session.status)
        payments.check(session.id)
        assertEquals(PayStatus.WAITING, session.status)
        assertTrue(transactions.rows.value.isEmpty() && told.isEmpty() && inbox.finished.isEmpty())
        assertEquals(listOf(reference), inbox.state.value.debits)
        report(debits = listOf(reference.copy(code = "SX00000000")))
        payments.check(session.id)
        assertEquals(PayMatch.None, payments.checks.value.getValue(session.id).match)
        assertTrue(transactions.rows.value.isEmpty())
    }

    @Test
    fun `a shop QR without a code stays a suggestion until the user confirms once`() = runTest {
        val shop = waitingSession(code = null).copy(accountNumber = "VQRDEMO00102", registered = false, autoRecord = false)
        val paid = debit.copy(code = null, mentions = setOf("10000000001", "VQRDEMO00102"))
        sessions.data.value = PayData(listOf(shop))
        start()
        report(debits = listOf(paid.copy(mentions = setOf("VQRDEMO00103"))))
        report(debits = listOf(paid.copy(amount = 34_000)))
        report(debits = listOf(paid.copy(source = vcb)))
        report(debits = listOf(paid.copy(at = START - 1_000)))
        report(debits = listOf(paid, paid.copy(fingerprint = "second")))
        payments.check(shop.id)
        assertTrue(payments.checks.value.getValue(shop.id).match is PayMatch.Review)
        report()
        assertEquals(PayStatus.WAITING, session.status)
        sessions.data.value = PayData(listOf(shop, shop.copy(id = "s2")))
        report(debits = listOf(paid))
        assertTrue(transactions.rows.value.isEmpty())
        sessions.data.value = PayData(listOf(shop))
        runCurrent()
        payments.check(shop.id)
        assertEquals(PayStatus.WAITING, session.status)
        assertTrue(transactions.rows.value.isEmpty() && told.isEmpty() && inbox.finished.isEmpty())
        val suggestion = payments.checks.value.getValue(shop.id).match as PayMatch.Found
        assertFalse(suggestion.sure)
        payments.record(shop.id, suggestion)
        payments.record(shop.id, suggestion)
        assertEquals(PayStatus.RECORDED to RecordSource.NOTICE, session.status to session.recordedBy)
        assertEquals(1, transactions.rows.value.size)
        assertEquals(listOf(paid.fingerprint), inbox.finished)
        assertTrue(told.isEmpty())
    }

    @Test
    fun `an equal expense made by hand stops the automatic one`() = runTest {
        transactions.addTransaction(expense())
        start()
        report(debits = listOf(debit))
        assertEquals(PayStatus.WAITING, session.status)
        assertEquals(1, transactions.rows.value.size)
    }

    @Test
    fun `nothing happens until it is switched on and then the waiting ones count`() = runTest {
        inbox.state.update { it.copy(autoRecord = false) }
        start()
        report(credits = listOf(credit), debits = listOf(debit))
        assertFalse(saved.isPaid)
        inbox.state.update { it.copy(autoRecord = true) }
        runCurrent()
        assertTrue(saved.isPaid)
        assertEquals(PayStatus.RECORDED, session.status)
        assertEquals(2, told.size)
    }

    @Test
    fun `switching bankId on an open session re-evaluates notice matching`() = runTest {
        sessions.data.value = PayData(
            listOf(waitingSession().copy(bankId = "vcb", registered = false, autoRecord = false)),
        )
        start()
        report(debits = listOf(debit))
        assertEquals(PayStatus.WAITING, session.status)

        sessions.data.update { d -> d.copy(sessions = d.sessions.map { it.copy(bankId = "mb") }) }
        runCurrent()
        assertEquals(PayStatus.RECORDED, session.status)
    }
}
