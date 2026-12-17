package com.example.student_wallet.feature.budget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class BudgetAmountValidationTest {

    @Test
    fun amount_acceptsValidBoundaryValues() {
        assertEquals(0L, amount("0"))
        assertEquals(100L, amount("000100"))
        assertEquals(999_000_000L, amount("999000000"))
    }

    @Test
    fun amount_rejectsBlankAndOverLimitWithIllegalArgumentException() {
        assertThrows(IllegalArgumentException::class.java) { amount("") }
        assertThrows(IllegalArgumentException::class.java) { amount("999000001") }
        assertThrows(IllegalArgumentException::class.java) { amount("-100") }
        assertThrows(IllegalArgumentException::class.java) { amount("abc") }
    }
}
