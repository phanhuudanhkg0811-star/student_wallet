package com.example.student_wallet.core.data.repository

import org.junit.Assert.assertEquals
import org.junit.Test

class BudgetAlertTierPolicyTest {
    @Test fun raisingLimitBelow80PercentResetsNotifiedTierToZero() {
        // Spent 95 on limit 100 was at 90%; raising limit to 200 drops spend to 47.5%.
        assertEquals(0, BudgetAlertTierPolicy.reconciledTier(previousTier = 90, spent = 95, newLimit = 200))
        assertEquals(0, BudgetAlertTierPolicy.reconciledTier(previousTier = 100, spent = 79, newLimit = 100))
    }

    @Test fun partialLimitRaiseClampsToReachedTierWithoutLosingHigherTiers() {
        // Spent 85 on limit 100 -> 85% reached -> stays 80 (no duplicate 80% spam, 90/100 re-enabled).
        assertEquals(80, BudgetAlertTierPolicy.reconciledTier(previousTier = 90, spent = 85, newLimit = 100))
        assertEquals(90, BudgetAlertTierPolicy.reconciledTier(previousTier = 100, spent = 90, newLimit = 100))
    }

    @Test fun loweringLimitPreservesLowerTierSoNewAlertCanFire() {
        // Spent 70 on limit 100 (previousTier = 0); lowering limit to 75 pushes spend to 93.3% (reached = 90).
        assertEquals(0, BudgetAlertTierPolicy.reconciledTier(previousTier = 0, spent = 70, newLimit = 75))
        assertEquals(80, BudgetAlertTierPolicy.reconciledTier(previousTier = 80, spent = 100, newLimit = 90))
    }

    @Test fun zeroLimitOrZeroSpendResetsTierToZero() {
        assertEquals(0, BudgetAlertTierPolicy.reconciledTier(previousTier = 100, spent = 50, newLimit = 0))
        assertEquals(0, BudgetAlertTierPolicy.reconciledTier(previousTier = 90, spent = 0, newLimit = 100))
        assertEquals(0, BudgetAlertTierPolicy.reachedTier(spent = 0, limit = 100))
        assertEquals(0, BudgetAlertTierPolicy.reachedTier(spent = 50, limit = 0))
    }

    @Test fun reachedTierUsesCeilingThresholdMatchingEvaluator() {
        // Matching BudgetAlertEvaluatorTest: limit 101 -> 80% ceil = (101*80+99)/100 = 81.
        assertEquals(0, BudgetAlertTierPolicy.reachedTier(spent = 80, limit = 101))
        assertEquals(80, BudgetAlertTierPolicy.reachedTier(spent = 81, limit = 101))
        assertEquals(90, BudgetAlertTierPolicy.reachedTier(spent = 91, limit = 101))
        assertEquals(100, BudgetAlertTierPolicy.reachedTier(spent = 101, limit = 101))
    }
}
