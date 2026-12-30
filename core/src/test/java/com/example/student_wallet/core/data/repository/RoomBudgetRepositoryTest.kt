package com.example.student_wallet.core.data.repository

import com.example.student_wallet.core.data.local.dao.nextPrefixUpperBound
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RoomBudgetRepositoryTest {

    @Test
    fun `transfer spending cutoff advances at local midnight`() {
        val zone = ZoneId.of("Asia/Ho_Chi_Minh")
        val periodEndExclusive = Instant.parse("2027-01-31T17:00:00Z").toEpochMilli()
        val midnight = Instant.parse("2027-01-15T17:00:00Z")

        assertEquals(
            midnight.toEpochMilli(),
            transferSpendingCutoffMillis(periodEndExclusive, midnight.minusMillis(1), zone),
        )
        assertEquals(
            Instant.parse("2027-01-16T17:00:00Z").toEpochMilli(),
            transferSpendingCutoffMillis(periodEndExclusive, midnight, zone),
        )
    }

    @Test
    fun `transfer spending cutoff uses next midnight on a short DST day`() {
        val zone = ZoneId.of("America/New_York")
        val midnight = Instant.parse("2027-03-14T05:00:00Z")
        val periodEndExclusive = Instant.parse("2027-04-01T04:00:00Z").toEpochMilli()

        assertEquals(
            Instant.parse("2027-03-15T04:00:00Z").toEpochMilli(),
            transferSpendingCutoffMillis(periodEndExclusive, midnight, zone),
        )
    }

    @Test
    fun `transfer spending cutoff for an ended period stays at its end`() {
        val zone = ZoneId.of("Asia/Ho_Chi_Minh")
        val periodEndExclusive = Instant.parse("2027-01-31T17:00:00Z").toEpochMilli()

        assertEquals(
            periodEndExclusive,
            transferSpendingCutoffMillis(periodEndExclusive, Instant.parse("2027-02-02T05:00:00Z"), zone),
        )
    }

    @Test
    fun `transfer spending cutoff for a future period is before its start`() {
        val zone = ZoneId.of("Asia/Ho_Chi_Minh")
        val periodStart = Instant.parse("2027-01-31T17:00:00Z").toEpochMilli()
        val periodEndExclusive = Instant.parse("2027-02-28T17:00:00Z").toEpochMilli()
        val now = Instant.parse("2027-01-15T05:00:00Z")
        val cutoff = transferSpendingCutoffMillis(periodEndExclusive, now, zone)

        assertEquals(Instant.parse("2027-01-15T17:00:00Z").toEpochMilli(), cutoff)
        assertTrue(cutoff < periodStart)
    }

    @Test
    fun `BudgetAlertTierPolicy reconciles tier monotonically on limit changes`() {
        assertEquals(0, BudgetAlertTierPolicy.reachedTier(spent = 0L, limit = 100L))
        assertEquals(0, BudgetAlertTierPolicy.reachedTier(spent = 79L, limit = 100L))
        assertEquals(80, BudgetAlertTierPolicy.reachedTier(spent = 80L, limit = 100L))
        assertEquals(90, BudgetAlertTierPolicy.reachedTier(spent = 90L, limit = 100L))
        assertEquals(100, BudgetAlertTierPolicy.reachedTier(spent = 100L, limit = 100L))

        // Raising limit lowers reached tier so alerts can re-fire if spending climbs again.
        assertEquals(0, BudgetAlertTierPolicy.reconciledTier(previousTier = 90, spent = 80L, newLimit = 200L))
        assertEquals(80, BudgetAlertTierPolicy.reconciledTier(previousTier = 90, spent = 85L, newLimit = 100L))
        assertEquals(80, BudgetAlertTierPolicy.reconciledTier(previousTier = 80, spent = 120L, newLimit = 100L))
    }

    @Test
    fun `nextPrefixUpperBound handles ASCII, wildcard chars, empty, and max char`() {
        assertEquals("vcb}", nextPrefixUpperBound("vcb|"))
        assertEquals("abc", nextPrefixUpperBound("abb"))
        assertEquals("a*b?\\", nextPrefixUpperBound("a*b?["))
        assertNull(nextPrefixUpperBound(""))
        assertNull(nextPrefixUpperBound("\uFFFF"))
        assertEquals("a", nextPrefixUpperBound("`\uFFFF"))
    }
}
