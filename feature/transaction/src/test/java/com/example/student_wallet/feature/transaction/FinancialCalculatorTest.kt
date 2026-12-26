package com.example.student_wallet.feature.transaction

import com.example.student_wallet.feature.transaction.entry.AmountError
import com.example.student_wallet.feature.transaction.entry.AmountException
import com.example.student_wallet.feature.transaction.entry.FinancialCalculator as Calculator
import org.junit.Assert.*
import org.junit.Test

class FinancialCalculatorTest {
    @Test fun precedenceAndDecimalArithmeticAreExact() {
        assertEquals(90_000L, Calculator.amount("50000+20000×2"))
        assertEquals(45_000L, Calculator.amount("100000-10000÷2×11"))
        assertEquals(2L, Calculator.amount("1.2+0.8"))
        assertEquals(10L, Calculator.amount("10÷3×3"))
        assertEquals(500_000_000L, Calculator.amount("2000000000÷4"))
    }

    @Test fun boundariesAndFractionalDongAreRejectedWithoutRounding() {
        assertEquals(999_000_000L, Calculator.amount("999000000"))
        assertEquals(1L, Calculator.amount("1"))
        listOf("999000001", "999000000+1", "999000000.1").forEach { fails(it, AmountError.ABOVE_LIMIT) }
        listOf("0", "-1").forEach { fails(it, AmountError.OUT_OF_RANGE) }
        fails("5÷2", AmountError.FRACTIONAL)
        fails("0.1+0.2", AmountError.FRACTIONAL)
    }

    @Test fun divisionByZeroAndIncompleteInputAreReported() {
        fails("100÷0", AmountError.DIVISION_BY_ZERO)
        fails("100÷0.00", AmountError.DIVISION_BY_ZERO)
        fails("", AmountError.EMPTY)
        listOf("10+", "1..2", "abc", ".", "-").forEach { fails(it, AmountError.INCOMPLETE) }
    }

    @Test fun largeOperandsDoNotLoseSmallDifferences() {
        assertEquals(1L, Calculator.amount("99999999999999999999999999999999999-99999999999999999999999999999999998"))
    }

    @Test fun keypadCanCorrectOperatorsClearAndBackspace() {
        assertEquals("100×", Calculator.append("100+", "×"))
        assertEquals("10", Calculator.append("100", "⌫"))
        assertEquals("", Calculator.append("100", "C"))
        assertEquals("", Calculator.append("", "+"))
        assertEquals("-", Calculator.append("", "−"))
        assertEquals("0.", Calculator.append("", "."))
        assertEquals("1.2", Calculator.append("1.2", "."))
        assertEquals("100+0.", Calculator.append("100+", "."))
        assertEquals("-", Calculator.append("-", "−"))
        assertEquals("", Calculator.append("-", "+"))
        assertEquals("", Calculator.append("-", "×"))
        assertEquals("", Calculator.append("-", "÷"))
    }

    @Test fun inputAndResultsRespectExpressionBounds() {
        assertEquals(80, Calculator.append("1".repeat(79), "00").length)
        assertEquals(80, Calculator.append("1".repeat(78) + "+", ".").length)
        assertEquals(90_000L, Calculator.amount("50000+20000×2"))
        fails("1".repeat(81), AmountError.OUT_OF_RANGE)
    }

    @Test fun displayGroupsVndWithoutChangingTheCalculation() {
        assertEquals("15.000 + 2.500,5 × 2", Calculator.display("15000+2500.5×2"))
        assertEquals(20_001L, Calculator.amount("15000+2500.5×2"))
    }

    private fun fails(expression: String, reason: AmountError) {
        val error = assertThrows(AmountException::class.java) { Calculator.amount(expression) }
        assertEquals(expression, reason, error.reason)
    }
}
