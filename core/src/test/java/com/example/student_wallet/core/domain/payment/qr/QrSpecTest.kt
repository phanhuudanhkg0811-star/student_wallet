package com.example.student_wallet.core.domain.payment.qr

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/** Expected values are copied from the tables of ISO/IEC 18004. */
class QrSpecTest {

    @Test
    fun `format information matches the level M table`() {
        val expected = listOf(
            "101010000010010",
            "101000100100101",
            "101111001111100",
            "101101101001011",
            "100010111111001",
            "100000011001110",
            "100111110010111",
            "100101010100000",
        )

        val actual = (0..7).map { QrSpec.formatBits(it).toBinary(15) }

        assertEquals(expected, actual)
    }

    @Test
    fun `version information matches the table`() {
        assertEquals("000111110010010100", QrSpec.versionBits(7).toBinary(18))
        assertEquals("001000010110111100", QrSpec.versionBits(8).toBinary(18))
        assertEquals("001001101010011001", QrSpec.versionBits(9).toBinary(18))
        assertEquals("001010010011010011", QrSpec.versionBits(10).toBinary(18))
        assertEquals("010101011010000011", QrSpec.versionBits(21).toBinary(18))
        assertEquals("101000110001101001", QrSpec.versionBits(40).toBinary(18))
    }

    @Test
    fun `symbol size grows by four modules per version`() {
        assertEquals(21, QrSpec.size(1))
        assertEquals(25, QrSpec.size(2))
        assertEquals(57, QrSpec.size(10))
        assertEquals(177, QrSpec.size(40))
    }

    @Test
    fun `data codewords per version at level M`() {
        val expected = intArrayOf(
            16, 28, 44, 64, 86, 108, 124, 154, 182, 216,
            254, 290, 334, 365, 415, 453, 507, 563, 627, 669,
            714, 782, 860, 914, 1000, 1062, 1128, 1193, 1267, 1373,
            1455, 1541, 1631, 1725, 1812, 1914, 1992, 2102, 2216, 2334,
        )

        val actual = IntArray(40) { QrSpec.dataCodewords(it + 1) }

        assertArrayEquals(expected, actual)
    }

    @Test
    fun `byte mode capacity per version at level M`() {
        val expected = intArrayOf(
            14, 26, 42, 62, 84, 106, 122, 152, 180, 213,
            251, 287, 331, 362, 412, 450, 504, 560, 624, 666,
            711, 779, 857, 911, 997, 1059, 1125, 1190, 1264, 1370,
            1452, 1538, 1628, 1722, 1809, 1911, 1989, 2099, 2213, 2331,
        )

        val actual = IntArray(40) { QrCodewords.maxByteCount(it + 1) }

        assertArrayEquals(expected, actual)
    }

    @Test
    fun `total codewords at sample versions`() {
        assertEquals(26, QrSpec.rawCodewords(1))
        assertEquals(44, QrSpec.rawCodewords(2))
        assertEquals(196, QrSpec.rawCodewords(7))
        assertEquals(346, QrSpec.rawCodewords(10))
        assertEquals(1085, QrSpec.rawCodewords(20))
        assertEquals(3706, QrSpec.rawCodewords(40))
    }

    @Test
    fun `alignment pattern positions`() {
        assertPositions(1)
        assertPositions(2, 6, 18)
        assertPositions(6, 6, 34)
        assertPositions(7, 6, 22, 38)
        assertPositions(14, 6, 26, 46, 66)
        assertPositions(15, 6, 26, 48, 70)
        assertPositions(22, 6, 26, 50, 74, 98)
        assertPositions(32, 6, 34, 60, 86, 112, 138)
        assertPositions(36, 6, 24, 50, 76, 102, 128, 154)
        assertPositions(39, 6, 26, 54, 82, 110, 138, 166)
        assertPositions(40, 6, 30, 58, 86, 114, 142, 170)
    }

    private fun assertPositions(version: Int, vararg expected: Int) {
        assertArrayEquals("version $version", expected, QrSpec.alignmentPositions(version))
    }

    private fun Int.toBinary(width: Int): String = toString(2).padStart(width, '0')
}
