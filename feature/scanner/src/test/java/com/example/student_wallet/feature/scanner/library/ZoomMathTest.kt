package com.example.student_wallet.feature.scanner.library

import org.junit.Assert.assertEquals
import org.junit.Test

class ZoomMathTest {

    private val square = Dimensions(1000f, 1000f)
    private val tall = Dimensions(500f, 1000f)

    @Test
    fun `rotation is normalised to a full turn`() {
        assertEquals(0, ZoomMath.normalizeRotation(360))
        assertEquals(90, ZoomMath.normalizeRotation(450))
        assertEquals(270, ZoomMath.normalizeRotation(-90))
    }

    @Test
    fun `upright picture is fitted without extra scaling`() {
        val fitted = ZoomMath.fit(Dimensions(2000f, 4000f), square, 0)

        assertEquals(1f, fitted.layerScale, DELTA)
        assertDimensions(500f, 1000f, fitted.content)
    }

    @Test
    fun `quarter turned picture is shrunk to stay inside the viewport`() {
        val viewport = Dimensions(1000f, 2000f)

        val fitted = ZoomMath.fit(Dimensions(1000f, 2000f), viewport, 90)

        assertEquals(0.5f, fitted.layerScale, DELTA)
        assertDimensions(1000f, 500f, fitted.content)
    }

    @Test
    fun `quarter turned picture is enlarged when the viewport has room`() {
        val viewport = Dimensions(1000f, 2000f)

        val fitted = ZoomMath.fit(Dimensions(2000f, 1000f), viewport, 270)

        assertEquals(2f, fitted.layerScale, DELTA)
        assertDimensions(1000f, 2000f, fitted.content)
    }

    @Test
    fun `half turn keeps the upright size`() {
        val fitted = ZoomMath.fit(Dimensions(2000f, 4000f), square, 180)

        assertEquals(1f, fitted.layerScale, DELTA)
        assertDimensions(500f, 1000f, fitted.content)
    }

    @Test
    fun `unknown picture size falls back to the viewport`() {
        val fitted = ZoomMath.fit(null, square, 90)

        assertEquals(1f, fitted.layerScale, DELTA)
        assertEquals(square, fitted.content)
    }

    @Test
    fun `scale is kept within its limits`() {
        assertEquals(1f, ZoomMath.clamp(ZoomState(scale = 0.2f), square, square).scale, DELTA)
        assertEquals(5f, ZoomMath.clamp(ZoomState(scale = 12f), square, square).scale, DELTA)
    }

    @Test
    fun `fitted picture cannot be dragged`() {
        val clamped = ZoomMath.clamp(ZoomState(1f, 300f, -300f), tall, square)

        assertZoom(1f, 0f, 0f, clamped)
    }

    @Test
    fun `pan stops at the picture edges`() {
        val clamped = ZoomMath.clamp(ZoomState(4f, 900f, -2000f), tall, square)

        assertZoom(4f, 500f, -1500f, clamped)
    }

    @Test
    fun `axis narrower than the viewport stays centred while zoomed`() {
        val clamped = ZoomMath.clamp(ZoomState(1.5f, 400f, 400f), tall, square)

        assertZoom(1.5f, 0f, 250f, clamped)
    }

    @Test
    fun `pinching keeps the point under the fingers in place`() {
        val zoomed = ZoomMath.transform(ZoomState(), 100f, 50f, 0f, 0f, 2f, square, square)

        assertZoom(2f, -100f, -50f, zoomed)
    }

    @Test
    fun `dragging moves the picture only up to its bounds`() {
        val start = ZoomState(scale = 2f)

        val moved = ZoomMath.transform(start, 0f, 0f, 120f, -80f, 1f, square, square)
        val overshot = ZoomMath.transform(start, 0f, 0f, 9000f, -9000f, 1f, square, square)

        assertZoom(2f, 120f, -80f, moved)
        assertZoom(2f, 500f, -500f, overshot)
    }

    @Test
    fun `zooming all the way out recentres the picture`() {
        val start = ZoomState(scale = 3f, offsetX = 800f, offsetY = -600f)

        val zoomedOut = ZoomMath.transform(start, 200f, 200f, 0f, 0f, 0.1f, square, square)

        assertZoom(1f, 0f, 0f, zoomedOut)
    }

    @Test
    fun `double tap zooms around the tapped point`() {
        val zoomed = ZoomMath.toggleZoom(ZoomState(), 100f, 0f, square, square)

        assertZoom(ZoomMath.DOUBLE_TAP_SCALE, -150f, 0f, zoomed)
    }

    @Test
    fun `double tap on a zoomed picture restores the fitted view`() {
        val restored = ZoomMath.toggleZoom(ZoomState(3f, 200f, 100f), 0f, 0f, square, square)

        assertZoom(1f, 0f, 0f, restored)
    }

    private fun assertDimensions(width: Float, height: Float, actual: Dimensions) {
        assertEquals(width, actual.width, DELTA)
        assertEquals(height, actual.height, DELTA)
    }

    private fun assertZoom(scale: Float, offsetX: Float, offsetY: Float, actual: ZoomState) {
        assertEquals(scale, actual.scale, DELTA)
        assertEquals(offsetX, actual.offsetX, DELTA)
        assertEquals(offsetY, actual.offsetY, DELTA)
    }

    private companion object {
        const val DELTA = 0.001f
    }
}
