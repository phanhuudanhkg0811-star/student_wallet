package com.example.student_wallet.core.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AmountPolicyTest {

    @Test
    fun sanitizeDigits_handlesBoundaryMatrix() {
        assertEquals("", AmountPolicy.sanitizeDigits("", trimLeadingZeros = false))
        assertEquals("", AmountPolicy.sanitizeDigits("", trimLeadingZeros = true))

        assertEquals("0", AmountPolicy.sanitizeDigits("0", trimLeadingZeros = false))
        assertEquals("", AmountPolicy.sanitizeDigits("0", trimLeadingZeros = true))

        assertEquals("000100", AmountPolicy.sanitizeDigits("000100", trimLeadingZeros = false))
        assertEquals("100", AmountPolicy.sanitizeDigits("000100", trimLeadingZeros = true))

        assertEquals("999000000", AmountPolicy.sanitizeDigits("999000000", trimLeadingZeros = false))
        assertEquals("999000001", AmountPolicy.sanitizeDigits("999000001", trimLeadingZeros = false))

        assertEquals("999999999", AmountPolicy.sanitizeDigits("9".repeat(20), trimLeadingZeros = false))
        assertEquals("999999999", AmountPolicy.sanitizeDigits("9".repeat(20), trimLeadingZeros = true))

        assertEquals("1250000", AmountPolicy.sanitizeDigits("1.250.000 đ", trimLeadingZeros = false))
        assertEquals("1250000", AmountPolicy.sanitizeDigits("abc12.500.000?xyz", maxDigits = 7))
    }

    @Test
    fun parseNonNegative_handlesBoundaryMatrix() {
        assertNull(AmountPolicy.parseNonNegative(""))
        assertEquals(0L, AmountPolicy.parseNonNegative("0"))
        assertEquals(100L, AmountPolicy.parseNonNegative("000100"))
        assertEquals(999_000_000L, AmountPolicy.parseNonNegative("999000000"))
        assertNull(AmountPolicy.parseNonNegative("999000001"))
        assertNull(AmountPolicy.parseNonNegative("9".repeat(20)))
        assertEquals(1_250_000L, AmountPolicy.parseNonNegative("1.250.000 đ"))
        assertNull(AmountPolicy.parseNonNegative("-100"))
        assertNull(AmountPolicy.parseNonNegative("abc"))
    }

    @Test
    fun parsePositive_rejectsZeroAndExceedingMax() {
        assertNull(AmountPolicy.parsePositive(""))
        assertNull(AmountPolicy.parsePositive("0"))
        assertEquals(100L, AmountPolicy.parsePositive("000100"))
        assertEquals(999_000_000L, AmountPolicy.parsePositive("999000000"))
        assertNull(AmountPolicy.parsePositive("999000001"))
        assertNull(AmountPolicy.parsePositive("9".repeat(20)))
        assertEquals(1_250_000L, AmountPolicy.parsePositive("1.250.000 đ"))
        assertNull(AmountPolicy.parsePositive("-500"))
    }
}
