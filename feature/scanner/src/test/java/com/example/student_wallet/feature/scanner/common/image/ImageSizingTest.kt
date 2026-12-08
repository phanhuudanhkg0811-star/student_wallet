package com.example.student_wallet.feature.scanner.common.image

import org.junit.Assert.assertEquals
import org.junit.Test

class ImageSizingTest {

    @Test
    fun `small pictures are not sub sampled or resized`() {
        assertEquals(1, ImageSizing.sampleSize(1200, 800, 2048))
        assertEquals(1200 to 800, ImageSizing.fitWithin(1200, 800, 2048))
    }

    @Test
    fun `sub sampling never goes below the target edge`() {
        assertEquals(1, ImageSizing.sampleSize(4000, 3000, 2048))
        assertEquals(2, ImageSizing.sampleSize(4096, 3072, 2048))
        assertEquals(4, ImageSizing.sampleSize(9000, 12000, 2048))
    }

    @Test
    fun `resizing keeps the aspect ratio`() {
        assertEquals(2048 to 1536, ImageSizing.fitWithin(4000, 3000, 2048))
        assertEquals(1536 to 2048, ImageSizing.fitWithin(3000, 4000, 2048))
    }

    @Test
    fun `very thin pictures keep at least one pixel`() {
        assertEquals(100 to 1, ImageSizing.fitWithin(100_000, 10, 100))
    }
}
