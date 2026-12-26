package com.example.student_wallet.feature.scanner.qr.pay

import com.example.student_wallet.core.domain.payment.DebitNotice
import com.example.student_wallet.core.domain.payment.PaymentInboxState
import com.example.student_wallet.core.domain.payment.PaymentNoticeInbox
import com.example.student_wallet.feature.scanner.debt.PaymentServer
import com.example.student_wallet.feature.scanner.debt.ServerDebit
import com.example.student_wallet.feature.scanner.debt.ServerException
import com.example.student_wallet.feature.scanner.debt.ServerFailure
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BankEvidenceTest {
    private val bank = MutableStateFlow<String?>("970422")
    private var debits = listOf(ServerDebit(101, 35_000, START + 60_000, changed = false))
    private var failure: ServerFailure? = null
    private val asked = mutableListOf<List<Any>>()
    private val server = object : PaymentServer by PaymentServer.Disabled {
        override val bankBin = bank
        override suspend fun expense(id: String, code: String, amount: Long, bankBin: String): List<ServerDebit> {
            asked += listOf(id, code, amount, bankBin)
            failure?.let { throw ServerException(it) }
            return debits
        }
    }
    private val inbox = object : PaymentNoticeInbox {
        override val state = MutableStateFlow(PaymentInboxState())
        val finished = mutableListOf<String>()
        var failing = false
        override suspend fun finish(fingerprint: String) {
            if (failing) throw IOException()
            finished += fingerprint
        }
    }
    private val evidence = BankEvidence(server, inbox)
    private val session = waitingSession()
    private val coded = DebitNotice("SX12AB34CD", 35_000, START + 61_000, "hash")

    @Test
    fun `each source works alone and only the linked bank is tied to the code`() = runTest {
        assertEquals(EvidenceState(false, setOf("mb")), evidence.state.first())
        bank.value = null
        assertEquals(EvidenceState(false, emptySet()), evidence.state.first())
        inbox.state.value = PaymentInboxState(enabled = true)
        assertEquals(EvidenceState(true, emptySet()), evidence.state.first())
        // Allowed, but the phone does not deliver anything.
        inbox.state.value = PaymentInboxState(enabled = true, connected = false)
        assertEquals(EvidenceState(false, emptySet()), evidence.state.first())
        bank.value = "999999"
        assertTrue(evidence.state.first().banks.isEmpty())
    }

    @Test
    fun `server and notification describe one sure debit`() = runTest {
        inbox.state.value = PaymentInboxState(enabled = true, debits = listOf(coded))
        val found = evidence.find(session)
        assertFalse(found.offline)
        val match = PayMatcher.match(session, found.signals) as PayMatch.Found
        assertTrue(match.sure)
        assertEquals(setOf("sepay:101", "hash"), match.signals.map { it.claim }.toSet())
        assertEquals(listOf<Any>("s1", "SX12AB34CD", 35_000L, "970422"), asked.single())
    }

    @Test
    fun `without the server a notification is only a suggestion`() = runTest {
        inbox.state.value = PaymentInboxState(enabled = true, debits = listOf(coded))
        for (reason in ServerFailure.entries) {
            failure = reason
            val found = evidence.find(session)
            assertTrue(found.offline)
            assertFalse((PayMatcher.match(session, found.signals) as PayMatch.Found).sure)
        }
    }

    @Test
    fun `a payment that was not registered never asks the server`() = runTest {
        assertEquals(Evidence(), evidence.find(session.copy(registered = false)))
        assertTrue(asked.isEmpty())
        failure = ServerFailure.OFFLINE
        assertThrows(EvidenceException::class.java) { kotlinx.coroutines.runBlocking { evidence.register(session) } }
    }

    @Test
    fun `data changed by SePay needs a person`() = runTest {
        debits = listOf(debits.single().copy(changed = true))
        val match = PayMatcher.match(session, evidence.find(session).signals)
        assertTrue(match is PayMatch.Review)
    }

    @Test
    fun `finishing clears notifications only and survives a storage error`() = runTest {
        evidence.finish(listOf(sepay(), notice("SX12AB34CD")))
        assertEquals(listOf("hash"), inbox.finished)
        inbox.failing = true
        evidence.finish(listOf(notice()))
    }
}
