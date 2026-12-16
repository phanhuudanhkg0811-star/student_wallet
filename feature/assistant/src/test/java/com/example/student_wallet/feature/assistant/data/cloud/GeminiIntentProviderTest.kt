package com.example.student_wallet.feature.assistant.data.cloud

import com.example.student_wallet.feature.assistant.domain.AssistantIntent
import com.example.student_wallet.feature.assistant.domain.IntentSource
import com.example.student_wallet.feature.assistant.domain.ParseContext
import com.example.student_wallet.feature.assistant.domain.ProviderResult
import com.example.student_wallet.feature.assistant.domain.UnavailableReason
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiIntentProviderTest {

    private val context = ParseContext(
        categoryNames = listOf("Ăn uống", "Mục chi riêng của mình"),
        nowEpochMillis = 0L,
    )

    private fun provider(
        online: Boolean = true,
        timeoutMillis: Long = 12_000,
        reserve: suspend (String) -> UnavailableReason? = { null },
        cooldown: suspend () -> Unit = {},
        call: GeminiCall,
    ) = GeminiIntentProvider(
        modelNameProvider = { "test-model" },
        isOnline = { online },
        reserveCloudCall = reserve,
        recordCloudRateLimit = cooldown,
        timeoutMillis = timeoutMillis,
        modelCall = call,
    )

    @Test
    fun `offline does not call the model`() = runTest {
        var calls = 0
        val result = provider(online = false, reserve = { error("Offline must skip the reservation") }) { _, _, _ ->
            calls++
            "{}"
        }.parse("x", context)
        assertEquals(ProviderResult.Unavailable(UnavailableReason.OFFLINE), result)
        assertEquals(0, calls)
    }

    @Test
    fun `sensitive input is rejected before connectivity and reservation`() = runTest {
        val cloud = GeminiIntentProvider(
            modelNameProvider = { error("Unexpected model configuration") },
            isOnline = { error("Unexpected connectivity check") },
            reserveCloudCall = { error("Unexpected reservation") },
            modelCall = { _, _, _ -> error("Unexpected model call") },
        )
        assertEquals(
            ProviderResult.Unavailable(UnavailableReason.SENSITIVE),
            cloud.parse("mã OTP 123456", context),
        )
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
        assertFalse(seenInstruction.contains("Mục chi riêng của mình"))
        assertTrue(seenInstruction.contains("1970-01-01"))
        assertTrue(seenInstruction.contains("Only classify"))
    }

    @Test
    fun `provider capacity error starts cooldown without retrying`() = runTest {
        var reservations = 0
        var cooldowns = 0
        var modelCalls = 0
        val cloud = provider(
            reserve = {
                reservations++
                null
            },
            cooldown = { cooldowns++ },
        ) { _, _, _ ->
            assertEquals(1, reservations)
            modelCalls++
            error("HTTP 429 RESOURCE_EXHAUSTED")
        }
        assertEquals(ProviderResult.Unavailable(UnavailableReason.RATE_LIMITED), cloud.parse("giúp", context))
        assertEquals(1, modelCalls)
        assertEquals(1, cooldowns)
    }

    @Test
    fun `other errors map to error`() = runTest {
        var reservations = 0
        val result = provider(reserve = {
            reservations++
            null
        }) { _, _, _ ->
            assertEquals(1, reservations)
            throw SecurityException("App Check token invalid")
        }.parse("trợ lý làm được gì?", context)
        assertEquals(ProviderResult.Unavailable(UnavailableReason.ERROR), result)
        assertEquals(1, reservations)
    }

    @Test
    fun `denied reservations and storage failures prevent model calls`() = runTest {
        val blockedReasons = listOf(
            UnavailableReason.QUOTA_EXCEEDED,
            UnavailableReason.RATE_LIMITED,
            UnavailableReason.NOT_CONSENTED,
        )
        for (reason in blockedReasons) {
            val result = provider(reserve = { reason }) { _, _, _ -> error("Unexpected model call") }
                .parse("trợ lý làm được gì?", context)
            assertEquals(ProviderResult.Unavailable(reason), result)
        }
        val storageFailure = provider(reserve = { error("quota write failed") }) { _, _, _ ->
            error("Unexpected model call")
        }.parse("trợ lý làm được gì?", context)
        assertEquals(ProviderResult.Unavailable(UnavailableReason.ERROR), storageFailure)
    }

    @Test
    fun `model config bounds output and uses structured JSON`() {
        val config = GeminiIntentProvider.generationConfigBuilder()
        assertEquals(1_024, config.maxOutputTokens)
        assertEquals("application/json", config.responseMimeType)
        assertTrue(config.responseSchema != null)
    }

    @Test
    fun `private category from model can't become an unfiltered query`() = runTest {
        val text = "tháng này chi cho mục chi riêng của mình bao nhiêu?"
        val result = provider { _, _, _ ->
            """{"intent":"SPENDING_QUERY","period":"THIS_MONTH","category":"Mục chi riêng của mình"}"""
        }.parse(text, context)
        assertEquals(
            ProviderResult.Success(AssistantIntent.Unknown(text), 0.85f, IntentSource.CLOUD),
            result,
        )
    }

    @Test
    fun `unparseable output maps to error`() = runTest {
        val result = provider { _, _, _ -> "garbage" }.parse("x", context)
        assertEquals(ProviderResult.Unavailable(UnavailableReason.ERROR), result)
    }

    @Test
    fun `timeout maps to error`() = runTest {
        var reservations = 0
        val result = provider(timeoutMillis = 100, reserve = {
            reservations++
            null
        }) { _, _, _ ->
            delay(10_000)
            "{}"
        }.parse("x", context)
        assertEquals(ProviderResult.Unavailable(UnavailableReason.ERROR), result)
        assertEquals(1, reservations)
    }
}
