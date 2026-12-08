package com.example.student_wallet.core.domain.payment.qr

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class ReedSolomonTest {

    @Test
    fun `multiplication reduces by the field polynomial`() {
        assertEquals(0, ReedSolomon.multiply(0, 0x53))
        assertEquals(0x53, ReedSolomon.multiply(1, 0x53))
        // x^7 * x = x^8, which is x^4 + x^3 + x^2 + 1 modulo 0x11D.
        assertEquals(0x1D, ReedSolomon.multiply(0x80, 2))
    }

    @Test
    fun `generator polynomial of degree 10 matches the published exponents`() {
        // Exponents of a = 2 for x^9 down to x^0, from the generator table of the specification.
        val exponents = intArrayOf(251, 67, 46, 61, 118, 70, 64, 94, 32, 45)
        val expected = IntArray(exponents.size) { powerOfTwo(exponents[it]) }

        assertArrayEquals(expected, ReedSolomon.generator(10))
    }

    @Test
    fun `HELLO WORLD 1-M codewords`() {
        val data = bytes(32, 91, 11, 120, 209, 114, 220, 77, 67, 64, 236, 17, 236, 17, 236, 17)

        val ecc = ReedSolomon.remainder(data, ReedSolomon.generator(10))

        assertArrayEquals(bytes(196, 35, 39, 119, 235, 215, 231, 226, 93, 23), ecc)
    }

    @Test
    fun `numeric example of the specification annex`() {
        val data = bytes(
            0x10, 0x20, 0x0C, 0x56, 0x61, 0x80, 0xEC, 0x11,
            0xEC, 0x11, 0xEC, 0x11, 0xEC, 0x11, 0xEC, 0x11,
        )

        val ecc = ReedSolomon.remainder(data, ReedSolomon.generator(10))

        assertArrayEquals(
            bytes(0xA5, 0x24, 0xD4, 0xC1, 0xED, 0x36, 0xC7, 0x87, 0x2C, 0x55),
            ecc,
        )
    }

    private fun powerOfTwo(exponent: Int): Int {
        var value = 1
        repeat(exponent) {
            value = value shl 1
            if (value > 0xFF) value = value xor 0x11D
        }
        return value
    }

    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }
}
