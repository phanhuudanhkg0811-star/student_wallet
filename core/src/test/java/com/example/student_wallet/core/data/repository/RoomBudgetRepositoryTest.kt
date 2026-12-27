package com.example.student_wallet.core.data.repository

import com.example.student_wallet.core.data.local.dao.nextPrefixUpperBound
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RoomBudgetRepositoryTest {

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
