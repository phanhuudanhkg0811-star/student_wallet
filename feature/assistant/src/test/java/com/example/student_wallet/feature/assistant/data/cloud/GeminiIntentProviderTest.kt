package com.example.student_wallet.feature.assistant.data.cloud

import com.example.student_wallet.feature.assistant.domain.AssistantIntent
import com.example.student_wallet.feature.assistant.domain.IntentSource
import com.example.student_wallet.feature.assistant.domain.ParseContext
import com.example.student_wallet.feature.assistant.domain.ProviderResult
import com.example.student_wallet.feature.assistant.domain.UnavailableReason
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiIntentProviderTest {

    private val context = ParseContext(categoryNames = listOf("Ăn uống"), nowEpochMillis = 0L)

    private fun provider(
        online: Boolean = true,
        timeoutMillis: Long = 12_000,
        call: GeminiCall,
    ) = GeminiIntentProvider(
        modelNameProvider = { "test-model" },
        isOnline = { online },
        timeoutMillis = timeoutMillis,
        modelCall = call,
    )

    @Test
    fun `offline does not call the model`() = runTest {
        var calls = 0
        val result = provider(online = false) { _, _, _ ->
            calls++
            "{}"
        }.parse("x", context)
        assertEquals(ProviderResult.Unavailable(UnavailableReason.OFFLINE), result)
        assertEquals(0, calls)
    }

    @Test
    fun `success maps json to cloud intent`() = runTest {
        var seenModel = ""
        var seenInstruction = ""
        val result = provider { model, instruction, _ ->
            seenModel = model
            seenInstruction = instruction
            """{"intent":"HELP"}"""
        }.parse("giúp", context)
        assertEquals(ProviderResult.Success(AssistantIntent.Help, 0.85f, IntentSource.CLOUD), result)
        assertEquals("test-model", seenModel)
        assertTrue(seenInstruction.contains("\"Ăn uống\""))
        assertTrue(seenInstruction.contains("1970-01-01"))
        assertTrue(seenInstruction.contains("Only classify"))
    }

    @Test
    fun `quota errors map to quota exceeded`() = runTest {
        val result = provider { _, _, _ -> error("HTTP 429 RESOURCE_EXHAUSTED") }.parse("x", context)
        assertEquals(ProviderResult.Unavailable(UnavailableReason.QUOTA_EXCEEDED), result)
    }

    @Test
    fun `other errors map to error`() = runTest {
        val result = provider { _, _, _ -> throw SecurityException("App Check token invalid") }.parse("x", context)
        assertEquals(ProviderResult.Unavailable(UnavailableReason.ERROR), result)
    }

    @Test
    fun `unparseable output maps to error`() = runTest {
        val result = provider { _, _, _ -> "garbage" }.parse("x", context)
        assertEquals(ProviderResult.Unavailable(UnavailableReason.ERROR), result)
    }

    @Test
    fun `timeout maps to error`() = runTest {
        val result = provider(timeoutMillis = 100) { _, _, _ ->
            delay(10_000)
            "{}"
        }.parse("x", context)
        assertEquals(ProviderResult.Unavailable(UnavailableReason.ERROR), result)
    }
}
