package com.example.student_wallet.core.domain.payment.qr

import kotlin.math.abs
import kotlin.math.max

/**
 * Mutable symbol under construction. Function patterns are drawn on creation and their modules are
 * reserved, so that neither codeword placement nor masking can change them.
 */
internal class QrSymbol(private val version: Int) {
    private val size = QrSpec.size(version)
    private val modules = BooleanArray(size * size)
    private val reserved = BooleanArray(size * size)

    init {
        drawTimingPatterns()
        drawFinderPattern(3, 3)
        drawFinderPattern(size - 4, 3)
        drawFinderPattern(3, size - 4)
        drawAlignmentPatterns()
        // Placeholder value: reserves the area until the mask is known.
        drawFormatBits(0)
        drawVersionBits()
    }

    /** Fills the free modules in two column wide strips, zigzagging from the bottom right. */
    fun placeCodewords(codewords: ByteArray) {
        require(codewords.size == QrSpec.rawCodewords(version)) { "Wrong codeword count" }
        val bitCount = codewords.size * 8
        var bit = 0
        var right = size - 1
        while (right >= 1) {
            // The vertical timing pattern occupies a whole column, which is skipped.
            if (right == 6) right = 5
            val upward = (right + 1) and 2 == 0
            for (step in 0 until size) {
                val y = if (upward) size - 1 - step else step
                for (x in right downTo right - 1) {
                    val index = y * size + x
                    // Remainder bits after the last codeword stay light.
                    if (!reserved[index] && bit < bitCount) {
                        val byte = codewords[bit / 8].toInt()
                        modules[index] = (byte ushr (7 - bit % 8)) and 1 != 0
                        bit++
                    }
                }
            }
            right -= 2
        }
        check(bit == bitCount) { "Codewords do not fill the symbol" }
    }

    /** XORs the data modules with a mask pattern; applying the same mask again reverts it. */
    fun applyMask(mask: Int) {
        require(mask in 0 until QrSpec.MASK_COUNT) { "Invalid mask: $mask" }
        for (y in 0 until size) {
            for (x in 0 until size) {
                val index = y * size + x
                if (!reserved[index] && isMasked(mask, x, y)) modules[index] = !modules[index]
            }
        }
    }

    /** Penalty score the symbol would have with [mask]; the symbol is left unmasked. */
    fun penaltyWithMask(mask: Int): Int {
        applyMask(mask)
        drawFormatBits(mask)
        val score = QrPenalty.score(size, modules)
        applyMask(mask)
        return score
    }

    /** Draws both copies of the format information and the always dark module. */
    fun drawFormatBits(mask: Int) {
        val bits = QrSpec.formatBits(mask)
        fun bit(index: Int) = (bits ushr index) and 1 != 0

        // First copy, around the top left finder pattern.
        for (index in 0..5) setFunction(8, index, bit(index))
        setFunction(8, 7, bit(6))
        setFunction(8, 8, bit(7))
        setFunction(7, 8, bit(8))
        for (index in 9..14) setFunction(14 - index, 8, bit(index))

        // Second copy, split between the other two finder patterns.
        for (index in 0..7) setFunction(size - 1 - index, 8, bit(index))
        for (index in 8..14) setFunction(8, size - 15 + index, bit(index))
        setFunction(8, size - 8, true)
    }

    fun toMatrix(): QrMatrix = QrMatrix(size, modules.copyOf())

    private fun drawTimingPatterns() {
        for (index in 0 until size) {
            setFunction(6, index, index % 2 == 0)
            setFunction(index, 6, index % 2 == 0)
        }
    }

    /** The 7x7 finder pattern together with its light separator. */
    private fun drawFinderPattern(centerX: Int, centerY: Int) {
        for (dy in -4..4) {
            for (dx in -4..4) {
                val x = centerX + dx
                val y = centerY + dy
                if (x in 0 until size && y in 0 until size) {
                    val ring = max(abs(dx), abs(dy))
                    setFunction(x, y, ring != 2 && ring != 4)
                }
            }
        }
    }

    private fun drawAlignmentPatterns() {
        val positions = QrSpec.alignmentPositions(version)
        val last = positions.lastIndex
        for (i in positions.indices) {
            for (j in positions.indices) {
                // These three combinations would collide with the finder patterns.
                val onFinder = (i == 0 && j == 0) || (i == 0 && j == last) || (i == last && j == 0)
                if (onFinder) continue
                for (dy in -2..2) {
                    for (dx in -2..2) {
                        val dark = max(abs(dx), abs(dy)) != 1
                        setFunction(positions[i] + dx, positions[j] + dy, dark)
                    }
                }
            }
        }
    }

    private fun drawVersionBits() {
        if (version < 7) return
        val bits = QrSpec.versionBits(version)
        for (index in 0 until 18) {
            val dark = (bits ushr index) and 1 != 0
            val long = size - 11 + index % 3
            val short = index / 3
            setFunction(long, short, dark)
            setFunction(short, long, dark)
        }
    }

    private fun setFunction(x: Int, y: Int, dark: Boolean) {
        modules[y * size + x] = dark
        reserved[y * size + x] = true
    }

    private fun isMasked(mask: Int, x: Int, y: Int): Boolean = when (mask) {
        0 -> (x + y) % 2 == 0
        1 -> y % 2 == 0
        2 -> x % 3 == 0
        3 -> (x + y) % 3 == 0
        4 -> (x / 3 + y / 2) % 2 == 0
        5 -> x * y % 2 + x * y % 3 == 0
        6 -> (x * y % 2 + x * y % 3) % 2 == 0
        else -> ((x + y) % 2 + x * y % 3) % 2 == 0
    }
}
