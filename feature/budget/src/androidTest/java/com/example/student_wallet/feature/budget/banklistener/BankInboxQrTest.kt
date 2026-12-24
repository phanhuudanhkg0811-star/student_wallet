package com.example.student_wallet.feature.budget.banklistener

import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BankInboxQrTest {
    @Test fun onlySelectedCreditsFlowToQrAndDismissalBlocksReplay() = runBlocking {
        val inbox = BankInbox(InstrumentationRegistry.getInstrumentation().targetContext)
        val source = "test.bank." + UUID.randomUUID()
        fun item(text: String) = BankInboxItem(
            requireNotNull(BankNotificationParser.parse(source, text, setOf(source), "n")), source, 40,
        )
        val credit = item("+120.000 VND ND: SW12345678 CHIA TIEN")
        val debit = item("-120.000 VND ND: SW12345678 CHIA TIEN")
        val other = item("+120.000 VND ND: CHIA TIEN")
        suspend fun matches() = inbox.state.first().credits.filter { it.fingerprint == credit.draft.fingerprint }
        try {
            inbox.add(credit)
            assertTrue(inbox.pending.first().none { it.source == source })
            inbox.select(source, true)
            listOf(credit, credit, debit, other).forEach { inbox.add(it) }
            assertEquals(3, inbox.pending.first().count { it.source == source })
            assertEquals("SW12345678", matches().single().code)
            assertEquals(120_000L, matches().single().amount)
            assertTrue(inbox.state.first().credits.none {
                it.fingerprint in setOf(debit.draft.fingerprint, other.draft.fingerprint)
            })
            inbox.select(source, false)
            assertTrue(matches().isEmpty())
            inbox.select(source, true)
            inbox.finish(credit.draft.fingerprint)
            inbox.add(credit)
            assertTrue(matches().isEmpty())
        } finally {
            inbox.select(source, false)
            listOf(credit, debit, other).forEach { inbox.finish(it.draft.fingerprint) }
        }
    }

    @Test fun debitsFlowToQrPaymentsWithOrWithoutACode() = runBlocking {
        val inbox = BankInbox(InstrumentationRegistry.getInstrumentation().targetContext)
        val source = "test.bank." + UUID.randomUUID()
        fun item(text: String) = BankInboxItem(
            requireNotNull(BankNotificationParser.parse(source, text, setOf(source), "n")), source, 40,
        )
        val coded = item("-35.000 VND ND: SX12345678 COM TRUA")
        val plain = item("-35.000 VND ND: COM TRUA")
        val credit = item("+35.000 VND ND: SX12345678")
        val ids = listOf(coded, plain, credit).map { it.draft.fingerprint }
        suspend fun debits() = inbox.state.first().debits.filter { it.fingerprint in ids }
        try {
            inbox.select(source, true)
            listOf(coded, plain, credit).forEach { inbox.add(it) }
            assertEquals(
                mapOf(ids[0] to "SX12345678", ids[1] to null),
                debits().associate { it.fingerprint to it.code },
            )
            inbox.finish(ids[0])
            inbox.add(coded)
            assertEquals(listOf(ids[1]), debits().map { it.fingerprint })
            inbox.select(source, false)
            assertTrue(debits().isEmpty())
        } finally {
            inbox.select(source, false)
            ids.forEach { inbox.finish(it) }
        }
    }
}
