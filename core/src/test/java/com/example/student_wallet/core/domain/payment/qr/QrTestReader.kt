package com.example.student_wallet.core.domain.payment.qr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import kotlin.math.abs

/**
 * Reads an undamaged symbol back, following the reading order of the specification. It shares only
 * the tables of [QrSpec] with the encoder, which are verified against published values separately.
 */
internal object QrTestReader {

    /** The format information next to the top left finder pattern, most significant bit first. */
    fun formatAtTopLeft(matrix: QrMatrix): String {
        val coordinates = listOf(
            0 to 8, 1 to 8, 2 to 8, 3 to 8, 4 to 8, 5 to 8, 7 to 8, 8 to 8,
            8 to 7, 8 to 5, 8 to 4, 8 to 3, 8 to 2, 8 to 1, 8 to 0,
        )
        return coordinates.bits(matrix)
    }

    /** The second copy, split between the bottom left and top right finder patterns. */
    fun formatAtOtherCorners(matrix: QrMatrix): String {
        val size = matrix.size
        val coordinates = (1..7).map { 8 to size - it } + (8 downTo 1).map { size - it to 8 }
        return coordinates.bits(matrix)
    }

    fun read(matrix: QrMatrix): ByteArray {
        val version = (matrix.size - 17) / 4
        val format = formatAtTopLeft(matrix)
        assertEquals(format, formatAtOtherCorners(matrix))
        val mask = (0..7).single { QrSpec.formatBits(it) == format.toInt(2) }

        val codewords = readCodewords(matrix, version, mask)
        return parseByteSegment(deinterleave(codewords, version), version)
    }

    private fun readCodewords(matrix: QrMatrix, version: Int, mask: Int): IntArray {
        val size = matrix.size
        val result = IntArray(QrSpec.rawCodewords(version))
        var bit = 0
        var upward = true
        val columns = (size - 1 downTo 8 step 2).toList() + listOf(5, 3, 1)
        for (right in columns) {
            val rows = if (upward) (size - 1 downTo 0) else (0 until size)
            for (row in rows) {
                for (column in listOf(right, right - 1)) {
                    if (isFunctionModule(version, column, row)) continue
                    if (bit < result.size * 8) {
                        val dark = matrix.isDark(column, row) != isMasked(mask, row, column)
                        if (dark) result[bit / 8] = result[bit / 8] or (0x80 shr (bit % 8))
                    }
                    bit++
                }
            }
            upward = !upward
        }
        assertEquals(QrSpec.rawDataModules(version), bit)
        return result
    }

    private fun isFunctionModule(version: Int, x: Int, y: Int): Boolean {
        val size = QrSpec.size(version)
        val finderOrFormat = (x < 9 && y < 9) || (x >= size - 8 && y < 9) ||
            (x < 9 && y >= size - 8)
        val timing = x == 6 || y == 6
        val versionArea = version >= 7 &&
            ((x >= size - 11 && y < 6) || (y >= size - 11 && x < 6))
        val centers = QrSpec.alignmentPositions(version)
        val alignment = centers.any { cx ->
            centers.any { cy ->
                val onFinder = (cx == 6 && cy == 6) ||
                    (cx == 6 && cy == size - 7) ||
                    (cx == size - 7 && cy == 6)
                !onFinder && abs(x - cx) <= 2 && abs(y - cy) <= 2
            }
        }
        return finderOrFormat || timing || versionArea || alignment
    }

    /** Mask conditions as tabulated in the specification, with i the row and j the column. */
    private fun isMasked(mask: Int, i: Int, j: Int): Boolean = when (mask) {
        0 -> (i + j) % 2 == 0
        1 -> i % 2 == 0
        2 -> j % 3 == 0
        3 -> (i + j) % 3 == 0
        4 -> (i / 2 + j / 3) % 2 == 0
        5 -> (i * j) % 2 + (i * j) % 3 == 0
        6 -> ((i * j) % 2 + (i * j) % 3) % 2 == 0
        else -> ((i + j) % 2 + (i * j) % 3) % 2 == 0
    }

    private fun deinterleave(codewords: IntArray, version: Int): IntArray {
        val blockCount = QrSpec.blockCount(version)
        val eccLength = QrSpec.eccCodewordsPerBlock(version)
        val dataLength = QrSpec.dataCodewords(version)
        val longBlocks = dataLength % blockCount
        val lengths = List(blockCount) { index ->
            dataLength / blockCount + if (index >= blockCount - longBlocks) 1 else 0
        }
        val blocks = List(blockCount) { mutableListOf<Int>() }
        var position = 0
        for (column in 0..dataLength / blockCount) {
            for (block in 0 until blockCount) {
                if (column < lengths[block]) blocks[block].add(codewords[position++])
            }
        }
        repeat(eccLength) {
            for (block in 0 until blockCount) blocks[block].add(codewords[position++])
        }
        assertEquals(codewords.size, position)
        blocks.forEach { assertValidBlock(it, eccLength) }
        return blocks.flatMap { it.dropLast(eccLength) }.toIntArray()
    }

    /** A valid code word, seen as a polynomial, vanishes at a^0 up to a^(eccLength - 1). */
    private fun assertValidBlock(block: List<Int>, eccLength: Int) {
        var root = 1
        repeat(eccLength) {
            val syndrome = block.fold(0) { sum, value -> ReedSolomon.multiply(sum, root) xor value }
            assertTrue("Reed-Solomon syndrome is not zero", syndrome == 0)
            root = ReedSolomon.multiply(root, 2)
        }
    }

    private fun parseByteSegment(data: IntArray, version: Int): ByteArray {
        var position = 0
        fun take(bitCount: Int): Int {
            var value = 0
            repeat(bitCount) {
                value = (value shl 1) or ((data[position / 8] shr (7 - position % 8)) and 1)
                position++
            }
            return value
        }
        assertEquals("byte mode indicator", 4, take(4))
        val count = take(if (version <= 9) 8 else 16)
        return ByteArray(count) { take(8).toByte() }
    }

    private fun List<Pair<Int, Int>>.bits(matrix: QrMatrix): String =
        joinToString("") { (x, y) -> if (matrix.isDark(x, y)) "1" else "0" }
}
