package com.example.student_wallet.feature.scanner.qr.pay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PayMatcherTest {
    private val session = waitingSession()
    private fun match(vararg signals: DebitSignal, from: PaySession = session) = PayMatcher.match(from, signals.toList())
    private fun reason(vararg signals: DebitSignal) = (match(*signals) as PayMatch.Review).reason

    @Test
    fun `only SePay with the exact code is sure`() {
        assertEquals(PayMatch.Found(listOf(sepay()), sure = true), match(sepay(), sepay()))
        assertEquals(PayMatch.Found(listOf(notice("SX12AB34CD")), sure = false), match(notice("SX12AB34CD")))
        assertEquals(PayMatch.Found(listOf(notice()), sure = false), match(notice()))
        assertEquals(PayMatch.Found(listOf(sepay(code = null)), sure = false), match(sepay(code = null)))
    }

    @Test
    fun `both sources may report the same debit`() {
        val both = match(sepay(), notice("SX12AB34CD")) as PayMatch.Found
        assertTrue(both.sure)
        assertEquals(listOf("sepay:101", "hash"), both.signals.map { it.claim })
    }

    @Test
    fun `anything unclear needs a person`() {
        assertEquals(ReviewReason.SEVERAL, reason(sepay(), sepay(key = "102")))
        assertEquals(ReviewReason.AMOUNT, reason(sepay(amount = 34_000)))
        assertEquals(ReviewReason.AMOUNT, reason(sepay(), notice("SX12AB34CD", amount = 1)))
        assertEquals(ReviewReason.TIME, reason(sepay(at = START + PayMatcher.WINDOW_MS + 1)))
        assertEquals(ReviewReason.TIME, reason(sepay(at = START - 3 * 60_000)))
        assertEquals(ReviewReason.BANK, reason(sepay(bank = "icb")))
        assertEquals(ReviewReason.SEVERAL, reason(notice(), notice(key = "other")))
    }

    @Test
    fun `window follows the bank time including both edges`() {
        assertTrue(match(sepay(at = START + PayMatcher.WINDOW_MS)) is PayMatch.Found)
        assertTrue(match(sepay(at = START - 60_000)) is PayMatch.Found)
        assertEquals(PayMatch.None, match(notice(at = START + PayMatcher.WINDOW_MS + 1)))
    }

    @Test
    fun `other payments are ignored`() {
        assertEquals(PayMatch.None, match())
        assertEquals(PayMatch.None, match(sepay(code = "SX00000001"), notice(amount = 36_000)))
        val merchantContent = session.copy(code = null, content = "DH123")
        assertEquals(PayMatch.None, match(sepay(), from = merchantContent))
        assertEquals(PayMatch.Found(listOf(sepay(code = null)), sure = false), match(sepay(code = null), from = merchantContent))
    }
}
