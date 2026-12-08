package com.example.student_wallet.core.domain.payment.qr

/** Turns the payload into the final codeword sequence of a symbol. */
internal object QrCodewords {
    private const val BYTE_MODE = 0b0100
    private const val MODE_BITS = 4
    private const val TERMINATOR_BITS = 4
    private const val FIRST_PAD = 0xEC
    private const val SECOND_PAD = 0x11

    /** Smallest version able to hold [byteCount] bytes, or null if none can. */
    fun smallestVersion(byteCount: Int): Int? =
        (QrSpec.MIN_VERSION..QrSpec.MAX_VERSION).firstOrNull { byteCount <= maxByteCount(it) }

    fun maxByteCount(version: Int): Int =
        (QrSpec.dataCodewords(version) * 8 - MODE_BITS - QrSpec.byteCountBits(version)) / 8

    /** Mode indicator, character count, payload, terminator and padding. */
    fun dataCodewords(payload: ByteArray, version: Int): ByteArray {
        require(payload.size <= maxByteCount(version)) { "Payload exceeds version $version" }
        val result = ByteArray(QrSpec.dataCodewords(version))
        var length = 0

        fun append(value: Int, bitCount: Int) {
            for (shift in bitCount - 1 downTo 0) {
                if ((value ushr shift) and 1 != 0) {
                    val index = length / 8
                    result[index] = (result[index].toInt() or (0x80 ushr (length % 8))).toByte()
                }
                length++
            }
        }

        append(BYTE_MODE, MODE_BITS)
        append(payload.size, QrSpec.byteCountBits(version))
        for (byte in payload) append(byte.toInt() and 0xFF, 8)
        // The array starts zeroed, so the terminator and the bit padding only advance the length.
        length += minOf(TERMINATOR_BITS, result.size * 8 - length)

        val firstPadIndex = (length + 7) / 8
        for (index in firstPadIndex until result.size) {
            val pad = if ((index - firstPadIndex) % 2 == 0) FIRST_PAD else SECOND_PAD
            result[index] = pad.toByte()
        }
        return result
    }

    /**
     * Splits [data] into blocks, computes the error correction codewords of each block and
     * interleaves everything. When block lengths differ, the shorter blocks come first.
     */
    fun addErrorCorrection(data: ByteArray, version: Int): ByteArray {
        require(data.size == QrSpec.dataCodewords(version)) { "Wrong data length" }
        val blockCount = QrSpec.blockCount(version)
        val eccLength = QrSpec.eccCodewordsPerBlock(version)
        val shortLength = data.size / blockCount
        val shortBlockCount = blockCount - data.size % blockCount
        val generator = ReedSolomon.generator(eccLength)

        var offset = 0
        val dataBlocks = List(blockCount) { index ->
            val length = if (index < shortBlockCount) shortLength else shortLength + 1
            data.copyOfRange(offset, offset + length).also { offset += length }
        }
        val eccBlocks = dataBlocks.map { ReedSolomon.remainder(it, generator) }

        val result = ByteArray(QrSpec.rawCodewords(version))
        var position = 0
        for (column in 0..shortLength) {
            for (block in dataBlocks) {
                if (column < block.size) result[position++] = block[column]
            }
        }
        for (column in 0 until eccLength) {
            for (block in eccBlocks) result[position++] = block[column]
        }
        return result
    }
}
