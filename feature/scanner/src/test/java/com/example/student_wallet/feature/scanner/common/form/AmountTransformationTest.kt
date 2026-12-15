package com.example.student_wallet.feature.scanner.common.form

import androidx.compose.ui.text.AnnotatedString
import org.junit.Assert.assertEquals
import org.junit.Test

class AmountTransformationTest {
    @Test
    fun `digit positions survive grouping and cursor movement`() {
        val digits = "123456789012"
        for (length in 0..digits.length) {
            val raw = digits.take(length)
            val result = AmountTransformation.filter(AnnotatedString(raw))
            val offsets = result.offsetMapping
            assertEquals(raw, result.text.text.filter { it.isDigit() })
            for (i in 0..length) {
                assertEquals(i, offsets.transformedToOriginal(offsets.originalToTransformed(i)))
            }
            for (i in 0..result.text.length) {
                assertEquals(result.text.text.take(i).count { it.isDigit() }, offsets.transformedToOriginal(i))
            }
        }
        assertEquals("68.000 đ", AmountTransformation.filter(AnnotatedString("68000")).text.text)
    }

    @Test
    fun `pasted and partially edited amounts keep their original cursor positions`() {
        for (raw in listOf("68.000,00", "68.", "68.000 đ")) {
            val result = AmountTransformation.filter(AnnotatedString(raw))
            assertEquals(raw, result.text.text)
            for (i in 0..raw.length) {
                assertEquals(i, result.offsetMapping.originalToTransformed(i))
                assertEquals(i, result.offsetMapping.transformedToOriginal(i))
            }
        }
    }
}
