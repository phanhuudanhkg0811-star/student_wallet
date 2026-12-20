package com.example.student_wallet.core.data.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfReportLayoutTest {

    @Test
    fun `computeBarFillRatios handles zero values and empty list safely`() {
        assertEquals(emptyList<Float>(), PdfReportWriter.computeBarFillRatios(emptyList()))
        assertEquals(listOf(0f, 0f), PdfReportWriter.computeBarFillRatios(listOf(0L, 0L)))
        val ratios = PdfReportWriter.computeBarFillRatios(listOf(500L, 250L, 0L))
        assertEquals(1f, ratios[0], 0.001f)
        assertEquals(0.5f, ratios[1], 0.001f)
        assertEquals(0f, ratios[2], 0.001f)
    }

    @Test
    fun `computeProportionalWidths sums to usableWidth and handles missing weights`() {
        val widths = PdfReportWriter.computeProportionalWidths(
            usableWidth = 500f,
            columnCount = 3,
            weights = listOf(2f, 1f, 2f),
        )
        assertEquals(200f, widths[0], 0.01f)
        assertEquals(100f, widths[1], 0.01f)
        assertEquals(200f, widths[2], 0.01f)

        val fallback = PdfReportWriter.computeProportionalWidths(
            usableWidth = 300f,
            columnCount = 3,
            weights = emptyList(),
        )
        assertEquals(100f, fallback[0], 0.01f)
        assertEquals(300f, fallback.sum(), 0.01f)
    }

    @Test
    fun `needsPageBreak detects overflow precisely`() {
        assertFalse(PdfReportWriter.needsPageBreak(currentY = 700f, blockHeight = 100f, maxY = 800f))
        assertTrue(PdfReportWriter.needsPageBreak(currentY = 701f, blockHeight = 100f, maxY = 800f))
    }
}
