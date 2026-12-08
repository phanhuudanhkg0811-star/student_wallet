package com.example.student_wallet.core.domain.payment.qr

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.max

class QrEncoderTest {

    @Test
    fun `chooses the smallest version that fits`() {
        assertEquals(21, QrEncoder.encode("").size)
        assertEquals(21, QrEncoder.encode("a".repeat(14)).size)
        assertEquals(25, QrEncoder.encode("a".repeat(15)).size)
        assertEquals(53, QrEncoder.encode("a".repeat(180)).size)
        assertEquals(57, QrEncoder.encode("a".repeat(181)).size)
        assertEquals(177, QrEncoder.encode("a".repeat(2331)).size)
    }

    @Test
    fun `capacity is counted in UTF-8 bytes`() {
        // Each of these letters takes three bytes.
        assertEquals(21, QrEncoder.encode("ệ".repeat(4)).size)
        assertEquals(25, QrEncoder.encode("ệ".repeat(5)).size)
    }

    @Test
    fun `rejects text that does not fit in version 40`() {
        assertThrows(IllegalArgumentException::class.java) {
            QrEncoder.encode("a".repeat(2332))
        }
        assertThrows(IllegalArgumentException::class.java) {
            QrEncoder.encode("ệ".repeat(778))
        }
    }

    @Test
    fun `finder patterns and separators sit in three corners`() {
        val matrix = QrEncoder.encode("finder")
        val last = matrix.size - 1

        for ((centerX, centerY) in listOf(3 to 3, last - 3 to 3, 3 to last - 3)) {
            for (dy in -4..4) {
                for (dx in -4..4) {
                    val x = centerX + dx
                    val y = centerY + dy
                    if (x !in 0..last || y !in 0..last) continue
                    val ring = max(abs(dx), abs(dy))
                    assertEquals("($x, $y)", ring != 2 && ring != 4, matrix.isDark(x, y))
                }
            }
        }
    }

    @Test
    fun `timing patterns and the dark module are present`() {
        for (length in listOf(5, 100, 500)) {
            val matrix = QrEncoder.encode("t".repeat(length))

            for (index in 8 until matrix.size - 8) {
                assertEquals(index % 2 == 0, matrix.isDark(index, 6))
                assertEquals(index % 2 == 0, matrix.isDark(6, index))
            }
            assertTrue(matrix.isDark(8, matrix.size - 8))
        }
    }

    @Test
    fun `alignment patterns of version 7`() {
        val matrix = QrEncoder.encode("a".repeat(110))
        assertEquals(45, matrix.size)

        val centers = listOf(22 to 6, 6 to 22, 22 to 22, 38 to 22, 22 to 38, 38 to 38)
        for ((centerX, centerY) in centers) {
            for (dy in -2..2) {
                for (dx in -2..2) {
                    val expected = max(abs(dx), abs(dy)) != 1
                    assertEquals(expected, matrix.isDark(centerX + dx, centerY + dy))
                }
            }
        }
    }

    @Test
    fun `both version information blocks of version 7 hold the table value`() {
        val matrix = QrEncoder.encode("a".repeat(110))
        val topRight = StringBuilder()
        val bottomLeft = StringBuilder()
        for (index in 17 downTo 0) {
            val long = matrix.size - 11 + index % 3
            val short = index / 3
            topRight.append(if (matrix.isDark(long, short)) '1' else '0')
            bottomLeft.append(if (matrix.isDark(short, long)) '1' else '0')
        }

        assertEquals("000111110010010100", topRight.toString())
        assertEquals("000111110010010100", bottomLeft.toString())
    }

    @Test
    fun `every forced mask is announced in both format copies`() {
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
        val payload = "mask check".encodeToByteArray()

        for (mask in 0..7) {
            val matrix = QrEncoder.encodeBytes(payload, mask)

            assertEquals(expected[mask], QrTestReader.formatAtTopLeft(matrix))
            assertEquals(expected[mask], QrTestReader.formatAtOtherCorners(matrix))
            assertArrayEquals(payload, QrTestReader.read(matrix))
        }
    }

    @Test
    fun `chosen mask has the lowest penalty`() {
        val payload = "penalty based choice".encodeToByteArray()
        val scores = (0..7).map { penaltyOf(QrEncoder.encodeBytes(payload, it)) }

        val chosen = QrEncoder.encodeBytes(payload)

        assertEquals(scores.min(), penaltyOf(chosen))
    }

    @Test
    fun `penalty of a blank grid`() {
        // 42 lines of 21 light modules score 19 each, 400 uniform 2x2 blocks score 3 each and
        // having no dark module at all is nine 5% steps beyond the allowed band.
        val expected = 42 * 19 + 400 * 3 + 9 * 10

        assertEquals(expected, QrPenalty.score(21, BooleanArray(21 * 21)))
    }

    @Test
    fun `every version reads back at its full capacity`() {
        for (version in 1..40) {
            val payload = ByteArray(QrCodewords.maxByteCount(version)) {
                (it * 31 + version).toByte()
            }

            val matrix = QrEncoder.encodeBytes(payload)

            assertEquals(17 + 4 * version, matrix.size)
            assertArrayEquals("version $version", payload, QrTestReader.read(matrix))
        }
    }

    @Test
    fun `Vietnamese text reads back as UTF-8`() {
        val text = "Chuyển khoản tiền trọ tháng 11 - Nguyễn Văn Đức"

        val bytes = QrTestReader.read(QrEncoder.encode(text))

        assertEquals(text, bytes.decodeToString())
    }

    @Test
    fun `modules outside the symbol are light`() {
        val matrix = QrEncoder.encode("edge")

        assertTrue(matrix.isDark(0, 0))
        assertFalse(matrix.isDark(-1, 0))
        assertFalse(matrix.isDark(0, -1))
        assertFalse(matrix.isDark(matrix.size, 0))
        assertFalse(matrix.isDark(0, matrix.size))
    }

    private fun penaltyOf(matrix: QrMatrix): Int {
        val size = matrix.size
        val modules = BooleanArray(size * size) { matrix.isDark(it % size, it / size) }
        return QrPenalty.score(size, modules)
    }
}
