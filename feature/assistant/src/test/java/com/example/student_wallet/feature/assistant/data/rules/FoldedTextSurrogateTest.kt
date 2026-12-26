package com.example.student_wallet.feature.assistant.data.rules

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class FoldedTextSurrogateTest {

    @Test
    fun `takeSafeChars keeps ASCII and Vietnamese diacritics within limit`() {
        assertEquals("", "abc".takeSafeChars(0))
        assertEquals("abc", "abc".takeSafeChars(10))
        assertEquals("phở", "phở bò".takeSafeChars(3))
    }

    @Test
    fun `takeSafeChars does not split emoji surrogate pair at boundary`() {
        val input = "a".repeat(9) + "🍜"
        val truncated = input.takeSafeChars(10)
        assertEquals("a".repeat(9), truncated)
        assertFalse(Character.isHighSurrogate(truncated.last()))
        assertEquals(input, input.takeSafeChars(11))
    }

    @Test
    fun `FoldedText originalRange preserves trailing variation selector`() {
        val text = FoldedText("cà phê ☕\uFE0F 35k")
        val hits = text.find("☕", strict = false)
        assertEquals(1, hits.size)
        assertEquals("☕\uFE0F", text.original.substring(hits.single()))
    }
}
