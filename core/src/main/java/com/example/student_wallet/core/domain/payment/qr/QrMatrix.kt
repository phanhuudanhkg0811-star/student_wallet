package com.example.student_wallet.core.domain.payment.qr

/**
 * Immutable module grid of a QR symbol, without the quiet zone. The origin is the top left corner.
 */
class QrMatrix internal constructor(
    val size: Int,
    private val modules: BooleanArray,
) {
    /** Coordinates outside the symbol are light, like the surrounding quiet zone. */
    fun isDark(x: Int, y: Int): Boolean =
        x in 0 until size && y in 0 until size && modules[y * size + x]
}
