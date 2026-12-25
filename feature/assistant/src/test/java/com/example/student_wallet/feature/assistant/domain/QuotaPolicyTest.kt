package com.example.student_wallet.feature.assistant.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class QuotaPolicyTest {

    private val zone = ZoneId.of("Asia/Ho_Chi_Minh")
    private var now = millis(2026, 11, 28, 10, 0)
    private val policy = QuotaPolicy(CloudLimits(requestsPerDay = 3), zoneId = zone, clock = { now })

    private fun millis(y: Int, m: Int, d: Int, h: Int, min: Int): Long =
        LocalDateTime.of(y, m, d, h, min).atZone(zone).toInstant().toEpochMilli()

    private fun reserve(stored: QuotaState) = policy.reserve(stored, emptyList(), "hash", tokens = 100).quota

    @Test
    fun `fresh state allows full quota`() {
        val decision = policy.check(QuotaState())
        assertTrue(decision.allowed)
        assertEquals(3, decision.remaining)
    }

    @Test
    fun `reservations add up within the same day until exhausted`() {
        var state = QuotaState()
        repeat(3) { state = reserve(state) }
        assertEquals(QuotaState("2026-11-28", 3, 300), state)
        val decision = policy.check(state)
        assertFalse(decision.allowed)
        assertEquals(0, decision.remaining)
    }

    @Test
    fun `count resets on a new local day`() {
        val exhausted = QuotaState("2026-11-28", 3)
        now = millis(2026, 11, 29, 0, 1)
        assertTrue(policy.check(exhausted).allowed)
        assertEquals(3, policy.check(exhausted).remaining)
        assertEquals(QuotaState("2026-11-29", 1, 100), reserve(exhausted))
    }

    @Test
    fun `day boundary follows the configured zone not UTC`() {
        // 23:30 local on the 28th is 16:30 UTC; still the 28th locally.
        now = millis(2026, 11, 28, 23, 30)
        assertEquals("2026-11-28", policy.todayKey())
    }

    @Test
    fun `default limit is ten`() {
        val defaultPolicy = QuotaPolicy(zoneId = zone, clock = { now })
        assertEquals(10, defaultPolicy.check(QuotaState("2026-11-28", 0)).remaining)
        assertFalse(defaultPolicy.check(QuotaState("2026-11-28", 10)).allowed)
    }
}
