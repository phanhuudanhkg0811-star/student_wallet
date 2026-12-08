package com.example.student_wallet.core.domain.payment.qr

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class QrCodewordsTest {

    @Test
    fun `single byte is framed, terminated and padded`() {
        val data = QrCodewords.dataCodewords("A".encodeToByteArray(), 1)

        // 0100 (byte mode) 00000001 (count) 01000001 ('A') 0000 (terminator), then pad bytes.
        val expected = intArrayOf(
            0x40, 0x14, 0x10, 0xEC, 0x11, 0xEC, 0x11, 0xEC,
            0x11, 0xEC, 0x11, 0xEC, 0x11, 0xEC, 0x11, 0xEC,
        )
        assertArrayEquals(ByteArray(expected.size) { expected[it].toByte() }, data)
    }

    @Test
    fun `character count takes sixteen bits from version 10`() {
        val data = QrCodewords.dataCodewords("A".encodeToByteArray(), 10)

        assertArrayEquals(
            byteArrayOf(0x40, 0x00, 0x14, 0x10, 0xEC.toByte(), 0x11),
            data.copyOf(6),
        )
    }

    @Test
    fun `full payload leaves only the terminator`() {
        val data = QrCodewords.dataCodewords(ByteArray(14) { 0xFF.toByte() }, 1)

        assertEquals(0x40.toByte(), data[0])
        assertEquals(0xEF.toByte(), data[1])
        assertEquals(0xF0.toByte(), data[15])
    }

    @Test
    fun `smallest version follows the capacity limits`() {
        assertEquals(1, QrCodewords.smallestVersion(0))
        assertEquals(1, QrCodewords.smallestVersion(14))
        assertEquals(2, QrCodewords.smallestVersion(15))
        assertEquals(9, QrCodewords.smallestVersion(180))
        assertEquals(10, QrCodewords.smallestVersion(181))
        assertEquals(40, QrCodewords.smallestVersion(2331))
        assertEquals(null, QrCodewords.smallestVersion(2332))
    }

    @Test
    fun `blocks of unequal length are interleaved`() {
        // Version 8-M: two blocks of 38 data codewords followed by two of 39, 22 ECC each.
        val data = ByteArray(154) { it.toByte() }

        val result = QrCodewords.addErrorCorrection(data, 8)

        assertEquals(242, result.size)
        val unsigned = result.map { it.toInt() and 0xFF }
        assertEquals(listOf(0, 38, 76, 115, 1, 39, 77, 116), unsigned.take(8))
        assertEquals(listOf(37, 75, 113, 152, 114, 153), unsigned.subList(148, 154))

        val generator = ReedSolomon.generator(22)
        val lastBlockEcc = ReedSolomon.remainder(data.copyOfRange(115, 154), generator)
        val interleaved = ByteArray(22) { result[154 + it * 4 + 3] }
        assertArrayEquals(lastBlockEcc, interleaved)
    }
}
