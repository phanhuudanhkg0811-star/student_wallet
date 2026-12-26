package com.example.student_wallet.feature.transaction.entry

import com.example.student_wallet.core.domain.model.AmountPolicy
import java.math.BigInteger

enum class AmountError { EMPTY, INCOMPLETE, DIVISION_BY_ZERO, FRACTIONAL, ABOVE_LIMIT, OUT_OF_RANGE }

class AmountException(val reason: AmountError) : IllegalArgumentException(reason.name)

/** Exact rational arithmetic with normal operator precedence and no implicit rounding of VND. */
object FinancialCalculator {
    const val MAX_AMOUNT = AmountPolicy.MAX_AMOUNT
    const val MAX_EXPRESSION_LENGTH = 80

    private fun parse(expression: String): Fraction {
        if (expression.isBlank()) throw AmountException(AmountError.EMPTY)
        if (expression.length > MAX_EXPRESSION_LENGTH) throw AmountException(AmountError.OUT_OF_RANGE)
        return Parser(expression.replace('×', '*').replace('÷', '/')).parse()
    }

    fun amount(expression: String): Long {
        val value = parse(expression)
        if (value.top.signum() <= 0) throw AmountException(AmountError.OUT_OF_RANGE)
        if (value.top > value.bottom * BigInteger.valueOf(MAX_AMOUNT)) {
            throw AmountException(AmountError.ABOVE_LIMIT)
        }
        val (whole, remainder) = value.top.divideAndRemainder(value.bottom)
        if (remainder != BigInteger.ZERO) throw AmountException(AmountError.FRACTIONAL)
        return whole.longValueExact()
    }

    /** Presentation only: storage and parsing continue to use the original expression. */
    fun display(expression: String): String = Regex("[0-9]+(?:\\.[0-9]*)?").replace(expression) { token ->
        val parts = token.value.split('.', limit = 2)
        val integer = parts[0].reversed().chunked(3).joinToString(".").reversed()
        integer + if (parts.size == 2) ",${parts[1]}" else ""
    }.replace("+", " + ").replace("-", " − ").replace("×", " × ").replace("÷", " ÷ ")

    fun append(expression: String, key: String): String {
        if (key == "C") return ""
        if (key == "⌫") return expression.dropLast(1)
        if (expression.length >= MAX_EXPRESSION_LENGTH) return expression
        if (key in listOf("+", "−", "×", "÷")) {
            val operator = if (key == "−") "-" else key
            if (expression.isEmpty()) return if (operator == "-") "-" else expression
            if (expression == "-") return if (operator == "-") "-" else ""
            return if (expression.last() in "+-×÷") expression.dropLast(1) + operator else expression + operator
        }
        if (key == ".") {
            val operand = expression.takeLastWhile { it !in "+-×÷" }
            if ('.' in operand) return expression
            return (expression + if (operand.isEmpty()) "0." else ".").take(MAX_EXPRESSION_LENGTH)
        }
        if (key.isNotEmpty() && key.all { it in '0'..'9' }) {
            return (expression + key).take(MAX_EXPRESSION_LENGTH)
        }
        return expression
    }

    private class Parser(private val text: String) {
        private var cursor = 0

        fun parse(): Fraction {
            val value = sum()
            if (cursor != text.length) throw AmountException(AmountError.INCOMPLETE)
            return value
        }

        private fun sum(): Fraction {
            var value = product()
            while (cursor < text.length && text[cursor] in "+-") {
                val operator = text[cursor++]
                val next = product()
                value = if (operator == '+') value + next else value - next
            }
            return value
        }

        private fun product(): Fraction {
            var value = number()
            while (cursor < text.length && text[cursor] in "*/") {
                val operator = text[cursor++]
                val next = number()
                if (operator == '/' && next.top == BigInteger.ZERO) {
                    throw AmountException(AmountError.DIVISION_BY_ZERO)
                }
                value = if (operator == '*') value * next else value / next
            }
            return value
        }

        private fun number(): Fraction {
            val start = cursor
            if (cursor < text.length && text[cursor] in "+-") cursor++
            while (cursor < text.length && (text[cursor] in '0'..'9' || text[cursor] == '.')) cursor++
            val decimal = text.substring(start, cursor).toBigDecimalOrNull()
                ?: throw AmountException(AmountError.INCOMPLETE)
            return Fraction.of(decimal.unscaledValue(), BigInteger.TEN.pow(decimal.scale()))
        }
    }

    private data class Fraction(val top: BigInteger, val bottom: BigInteger) {
        operator fun plus(other: Fraction) = of(top * other.bottom + other.top * bottom, bottom * other.bottom)
        operator fun minus(other: Fraction) = of(top * other.bottom - other.top * bottom, bottom * other.bottom)
        operator fun times(other: Fraction) = of(top * other.top, bottom * other.bottom)
        operator fun div(other: Fraction) = of(top * other.bottom, bottom * other.top)
        companion object {
            fun of(top: BigInteger, bottom: BigInteger): Fraction {
                val divisor = top.gcd(bottom) * BigInteger.valueOf(bottom.signum().toLong())
                return Fraction(top / divisor, bottom / divisor)
            }
        }
    }
}
