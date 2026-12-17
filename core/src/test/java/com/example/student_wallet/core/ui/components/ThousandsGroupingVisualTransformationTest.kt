package com.example.student_wallet.core.ui.components

import androidx.compose.ui.text.AnnotatedString
import com.example.student_wallet.core.domain.model.CurrencyOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThousandsGroupingVisualTransformationTest {

    @Test
    fun filter_formatsVndWithDotsAndUsdEurWithCommas() {
        val vnd = ThousandsGroupingVisualTransformation(CurrencyOption.VND)
        val usd = ThousandsGroupingVisualTransformation(CurrencyOption.USD)
        val eur = ThousandsGroupingVisualTransformation(CurrencyOption.EUR)

        assertEquals("1.000", vnd.filter(AnnotatedString("1000")).text.text)
        assertEquals("100.000", vnd.filter(AnnotatedString("100000")).text.text)
        assertEquals("1.000.000", vnd.filter(AnnotatedString("1000000")).text.text)
        assertEquals("999.000.000", vnd.filter(AnnotatedString("999000000")).text.text)

        assertEquals("1,000,000", usd.filter(AnnotatedString("1000000")).text.text)
        assertEquals("1,000,000", eur.filter(AnnotatedString("1000000")).text.text)
    }

    @Test
    fun filter_fallsBackToIdentityOnShortOrNonDigitInputs() {
        val vnd = ThousandsGroupingVisualTransformation(CurrencyOption.VND)

        listOf("", "1", "12", "123", "100+200", "1.000").forEach { raw ->
            val result = vnd.filter(AnnotatedString(raw))
            assertEquals(raw, result.text.text)
            for (i in 0..raw.length) {
                assertEquals(i, result.offsetMapping.originalToTransformed(i))
                assertEquals(i, result.offsetMapping.transformedToOriginal(i))
            }
        }
    }

    @Test
    fun offsetMapping_satisfiesBoundsMonotonicityAndSeparatorAdjacency() {
        val vnd = ThousandsGroupingVisualTransformation(CurrencyOption.VND)
        val raw = "123456789"
        val transformed = vnd.filter(AnnotatedString(raw))
        assertEquals("123.456.789", transformed.text.text)

        val mapping = transformed.offsetMapping
        val maxTransformed = transformed.text.text.length

        // Bounds & Monotonicity for originalToTransformed
        var prevOrigToTrans = -1
        for (i in 0..raw.length) {
            val mapped = mapping.originalToTransformed(i)
            assertTrue("origToTrans($i)=$mapped out of bounds", mapped in 0..maxTransformed)
            assertTrue("origToTrans not monotonic at $i", mapped >= prevOrigToTrans)
            prevOrigToTrans = mapped
        }

        // Bounds & Monotonicity for transformedToOriginal
        var prevTransToOrig = -1
        for (i in 0..maxTransformed) {
            val mapped = mapping.transformedToOriginal(i)
            assertTrue("transToOrig($i)=$mapped out of bounds", mapped in 0..raw.length)
            assertTrue("transToOrig not monotonic at $i", mapped >= prevTransToOrig)
            prevTransToOrig = mapped
        }

        // Separator adjacency on "123.456.789":
        // index 3 is '.', index 4 is '4'; both map to raw index 3 (between '3' and '4')
        assertEquals(3, mapping.transformedToOriginal(3))
        assertEquals(3, mapping.transformedToOriginal(4))
        assertEquals(4, mapping.originalToTransformed(3))
        assertEquals(maxTransformed, mapping.originalToTransformed(raw.length))
        assertEquals(raw.length, mapping.transformedToOriginal(maxTransformed))

        // Out-of-range offsets clamp safely
        assertEquals(0, mapping.originalToTransformed(-5))
        assertEquals(maxTransformed, mapping.originalToTransformed(99))
        assertEquals(0, mapping.transformedToOriginal(-5))
        assertEquals(raw.length, mapping.transformedToOriginal(99))
    }
}
