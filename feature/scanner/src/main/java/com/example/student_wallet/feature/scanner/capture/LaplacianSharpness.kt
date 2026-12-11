package com.example.student_wallet.feature.scanner.capture

import java.nio.ByteBuffer

/** Focus measure of a luminance plane: the variance of its 4-neighbour Laplacian. */
object LaplacianSharpness {

    private const val DEFAULT_CROP_FRACTION = 0.6f

    // Odd on purpose: an even step can lock onto one phase of a fine repeating pattern.
    private const val DEFAULT_SAMPLE_STEP = 3

    /**
     * Reads [luma] with absolute indices starting at its position, so the buffer is not consumed.
     *
     * Only the centre [cropFraction] of each side is measured, at every [sampleStep]th pixel. The
     * Laplacian itself always uses the directly adjacent pixels, so sub-sampling does not hide
     * fine detail.
     *
     * @return 0 for a flat picture, and also when the plane is too small or shorter than its
     * declared geometry.
     */
    fun variance(
        luma: ByteBuffer,
        width: Int,
        height: Int,
        rowStride: Int,
        pixelStride: Int = 1,
        cropFraction: Float = DEFAULT_CROP_FRACTION,
        sampleStep: Int = DEFAULT_SAMPLE_STEP,
    ): Double {
        if (width < 3 || height < 3 || rowStride <= 0 || pixelStride <= 0) return 0.0
        val base = luma.position()
        val lastIndex = base + (height - 1).toLong() * rowStride + (width - 1).toLong() * pixelStride
        if (lastIndex >= luma.limit()) return 0.0

        val fraction = cropFraction.coerceIn(0f, 1f)
        val cropWidth = (width * fraction).toInt()
        val cropHeight = (height * fraction).toInt()
        val left = (width - cropWidth) / 2
        val top = (height - cropHeight) / 2
        // The outermost pixels have no complete neighbourhood.
        val startX = maxOf(left, 1)
        val endX = minOf(left + cropWidth, width - 1)
        val startY = maxOf(top, 1)
        val endY = minOf(top + cropHeight, height - 1)
        val step = maxOf(sampleStep, 1)

        var count = 0L
        var sum = 0L
        var sumOfSquares = 0L
        var y = startY
        while (y < endY) {
            val row = base + y * rowStride
            var x = startX
            while (x < endX) {
                val index = row + x * pixelStride
                val laplacian = luma.valueAt(index - pixelStride) +
                    luma.valueAt(index + pixelStride) +
                    luma.valueAt(index - rowStride) +
                    luma.valueAt(index + rowStride) -
                    4 * luma.valueAt(index)
                sum += laplacian
                sumOfSquares += laplacian.toLong() * laplacian
                count++
                x += step
            }
            y += step
        }
        if (count == 0L) return 0.0
        val mean = sum.toDouble() / count
        return (sumOfSquares.toDouble() / count - mean * mean).coerceAtLeast(0.0)
    }

    private fun ByteBuffer.valueAt(index: Int): Int = get(index).toInt() and 0xFF
}
