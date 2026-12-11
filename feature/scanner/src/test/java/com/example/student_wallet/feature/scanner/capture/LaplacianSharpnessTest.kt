package com.example.student_wallet.feature.scanner.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

class LaplacianSharpnessTest {

    private val size = 64

    @Test
    fun flatImageHasNoSharpness() {
        assertEquals(0.0, measure { _, _ -> 128 }, 0.0)
    }

    @Test
    fun smoothGradientHasNoSharpness() {
        assertEquals(0.0, measure { x, y -> x + 2 * y }, 0.0)
    }

    @Test
    fun sharpCheckerboardScoresHigherThanBlurredOne() {
        val sharp = measure(pixel = ::checker)
        val blurred = measure { x, y -> boxBlur(x, y) }

        assertTrue(blurred > 0.0)
        assertTrue("sharp=$sharp blurred=$blurred", sharp > blurred * 2)
    }

    @Test
    fun valuesAreReadAsUnsigned() {
        // A step from 127 to 128 is tiny, but huge if the bytes were treated as signed.
        val result = measure { x, _ -> if (x < size / 2) 127 else 128 }

        assertTrue("result=$result", result < 1.0)
    }

    @Test
    fun rowAndPixelStridesAreRespected() {
        val tight = plane(rowStride = size, pixelStride = 1, pixel = ::checker)
        val rowStride = size * 2 + 17
        val padded = plane(rowStride = rowStride, pixelStride = 2, pixel = ::checker)

        val expected = LaplacianSharpness.variance(tight, size, size, rowStride = size)
        val actual = LaplacianSharpness.variance(padded, size, size, rowStride, pixelStride = 2)

        assertTrue(expected > 0.0)
        assertEquals(expected, actual, 1e-9)
    }

    @Test
    fun lastRowMayBeShorterThanTheRowStride() {
        val rowStride = size + 32
        val full = plane(rowStride = rowStride, pixelStride = 1, pixel = ::checker)
        full.limit((size - 1) * rowStride + size)

        assertTrue(LaplacianSharpness.variance(full, size, size, rowStride) > 0.0)
    }

    @Test
    fun detailOutsideTheCentreCropIsIgnored() {
        val result = measure { x, y ->
            if (x in 8 until 56 && y in 8 until 56) 100 else checker(x, y)
        }

        assertEquals(0.0, result, 0.0)
    }

    @Test
    fun bufferPositionIsNotMoved() {
        val buffer = plane(rowStride = size, pixelStride = 1, pixel = ::checker)

        LaplacianSharpness.variance(buffer, size, size, rowStride = size)

        assertEquals(0, buffer.position())
    }

    @Test
    fun tooSmallOrTruncatedPlanesScoreZero() {
        val buffer = plane(rowStride = size, pixelStride = 1, pixel = ::checker)

        assertEquals(0.0, LaplacianSharpness.variance(buffer, 2, 2, rowStride = size), 0.0)
        assertEquals(0.0, LaplacianSharpness.variance(buffer, size, size + 1, rowStride = size), 0.0)
    }

    private fun measure(pixel: (Int, Int) -> Int): Double = LaplacianSharpness.variance(
        luma = plane(rowStride = size, pixelStride = 1, pixel = pixel),
        width = size,
        height = size,
        rowStride = size,
    )

    private fun checker(x: Int, y: Int): Int = if ((x / 4 + y / 4) % 2 == 0) 30 else 220

    private fun boxBlur(x: Int, y: Int): Int {
        var sum = 0
        for (dy in -2..2) {
            for (dx in -2..2) {
                sum += checker((x + dx).coerceAtLeast(0), (y + dy).coerceAtLeast(0))
            }
        }
        return sum / 25
    }

    /** Bytes that are not pixels are filled with noise so that reading them changes the result. */
    private fun plane(rowStride: Int, pixelStride: Int, pixel: (Int, Int) -> Int): ByteBuffer {
        val bytes = ByteArray(rowStride * size) { (it * 73 % 251).toByte() }
        for (y in 0 until size) {
            for (x in 0 until size) {
                bytes[y * rowStride + x * pixelStride] = pixel(x, y).toByte()
            }
        }
        return ByteBuffer.wrap(bytes)
    }
}
