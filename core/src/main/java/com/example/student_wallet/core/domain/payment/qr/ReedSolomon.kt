package com.example.student_wallet.core.domain.payment.qr

/** Reed-Solomon error correction over GF(256) with the reducing polynomial 0x11D. */
internal object ReedSolomon {
    private const val FIELD_POLYNOMIAL = 0x11D

    fun multiply(x: Int, y: Int): Int {
        var product = 0
        for (bit in 7 downTo 0) {
            product = (product shl 1) xor ((product ushr 7) * FIELD_POLYNOMIAL)
            product = product xor (((y ushr bit) and 1) * x)
        }
        return product
    }

    /**
     * Generator polynomial (x - a^0)(x - a^1)...(x - a^(degree-1)) with a = 2, as coefficients
     * from the highest power down. The leading coefficient is always 1 and is not stored.
     */
    fun generator(degree: Int): IntArray {
        require(degree in 1..255) { "Invalid degree: $degree" }
        val result = IntArray(degree)
        result[degree - 1] = 1
        var root = 1
        repeat(degree) {
            for (index in 0 until degree) {
                result[index] = multiply(result[index], root)
                if (index + 1 < degree) result[index] = result[index] xor result[index + 1]
            }
            root = multiply(root, 2)
        }
        return result
    }

    /** Error correction codewords: the remainder of [data] divided by the [generator]. */
    fun remainder(data: ByteArray, generator: IntArray): ByteArray {
        val result = IntArray(generator.size)
        for (byte in data) {
            val factor = (byte.toInt() and 0xFF) xor result[0]
            result.copyInto(result, destinationOffset = 0, startIndex = 1)
            result[result.lastIndex] = 0
            for (index in result.indices) {
                result[index] = result[index] xor multiply(generator[index], factor)
            }
        }
        return ByteArray(result.size) { result[it].toByte() }
    }
}
