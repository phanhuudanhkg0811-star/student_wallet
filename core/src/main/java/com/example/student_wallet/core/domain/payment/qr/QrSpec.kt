package com.example.student_wallet.core.domain.payment.qr

/** Version dependent constants and formulas of the specification, for error correction level M. */
internal object QrSpec {
    const val MIN_VERSION = 1
    const val MAX_VERSION = 40
    const val MASK_COUNT = 8

    private const val LEVEL_M_FORMAT_BITS = 0b00
    private const val FORMAT_GENERATOR = 0x537
    private const val FORMAT_XOR_MASK = 0x5412
    private const val VERSION_GENERATOR = 0x1F25

    // Both tables are indexed by version; index 0 is unused.
    private val ECC_CODEWORDS_PER_BLOCK = intArrayOf(
        0, 10, 16, 26, 18, 24, 16, 18, 22, 22, 26,
        30, 22, 22, 24, 24, 28, 28, 26, 26, 26,
        26, 28, 28, 28, 28, 28, 28, 28, 28, 28,
        28, 28, 28, 28, 28, 28, 28, 28, 28, 28,
    )
    private val BLOCK_COUNT = intArrayOf(
        0, 1, 1, 1, 2, 2, 4, 4, 4, 5, 5,
        5, 8, 9, 9, 10, 10, 11, 13, 14, 16,
        17, 17, 18, 20, 21, 23, 25, 26, 28, 29,
        31, 33, 35, 37, 38, 40, 43, 45, 47, 49,
    )

    fun size(version: Int): Int = version * 4 + 17

    /** Modules left for codewords (including remainder bits) once function patterns are taken. */
    fun rawDataModules(version: Int): Int {
        var result = (16 * version + 128) * version + 64
        if (version >= 2) {
            val alignCount = version / 7 + 2
            result -= (25 * alignCount - 10) * alignCount - 55
            if (version >= 7) result -= 36
        }
        return result
    }

    fun rawCodewords(version: Int): Int = rawDataModules(version) / 8

    fun eccCodewordsPerBlock(version: Int): Int = ECC_CODEWORDS_PER_BLOCK[version]

    fun blockCount(version: Int): Int = BLOCK_COUNT[version]

    fun dataCodewords(version: Int): Int =
        rawCodewords(version) - eccCodewordsPerBlock(version) * blockCount(version)

    /** Width of the character count field of a byte mode segment. */
    fun byteCountBits(version: Int): Int = if (version <= 9) 8 else 16

    /** Centre coordinates of the alignment patterns, identical for both axes. */
    fun alignmentPositions(version: Int): IntArray {
        if (version == 1) return IntArray(0)
        val count = version / 7 + 2
        val step = (version * 8 + count * 3 + 5) / (count * 4 - 4) * 2
        val last = size(version) - 7
        return IntArray(count) { index ->
            if (index == 0) 6 else last - (count - 1 - index) * step
        }
    }

    /** The 15 bit format information: BCH(15,5) code word with the fixed XOR mask applied. */
    fun formatBits(mask: Int): Int {
        val data = (LEVEL_M_FORMAT_BITS shl 3) or mask
        var remainder = data
        repeat(10) {
            remainder = (remainder shl 1) xor ((remainder ushr 9) * FORMAT_GENERATOR)
        }
        return ((data shl 10) or remainder) xor FORMAT_XOR_MASK
    }

    /** The 18 bit version information: BCH(18,6) code word, only drawn from version 7 on. */
    fun versionBits(version: Int): Int {
        var remainder = version
        repeat(12) {
            remainder = (remainder shl 1) xor ((remainder ushr 11) * VERSION_GENERATOR)
        }
        return (version shl 12) or remainder
    }
}
