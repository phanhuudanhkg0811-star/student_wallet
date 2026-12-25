package com.example.student_wallet.feature.assistant.data.cloud

import com.example.student_wallet.feature.assistant.domain.CloudLimits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantRemoteConfigTest {
    private fun read(vararg values: Pair<String, String>) = AssistantRemoteConfig.read { values.toMap()[it].orEmpty() }

    @Test fun nothingFetchedMeansTheDefaultsInTheApp() {
        assertEquals(CloudSettings(enabled = true, modelName = "gemini-3.5-flash-lite", limits = CloudLimits(10, 20_000, 3, 5_000, 30_000, 500, 512)), read())
        assertFalse("without Firebase", AssistantRemoteConfig(null).settings.enabled)
    }

    @Test fun theConsoleCanTightenLimitsButNotOpenThem() {
        val open = read("ai_daily_request_limit" to "1000000", "ai_daily_token_budget" to "9e18", "ai_requests_per_minute" to "999", "ai_cooldown_seconds" to "0",
            "ai_duplicate_window_seconds" to "0", "ai_max_input_chars" to "100000", "ai_max_output_tokens" to "65536").limits
        assertEquals("exactly the limits in the app", CloudLimits(10, 20_000, 3, 5_000, 30_000, 500, 512), open)
        val tight = read("ai_daily_request_limit" to "0", "ai_daily_token_budget" to "5000", "ai_max_output_tokens" to "256").limits
        assertEquals(CloudLimits(requestsPerDay = 0, tokensPerDay = 5_000, maxOutputTokens = 256), tight)
    }

    @Test fun nothingIsCalledBeforeTheEmergencySwitchCouldBeRead() {
        assertFalse(AssistantRemoteConfig.read(fetched = false) { "" }.enabled)
        assertFalse(AssistantRemoteConfig.read(fetched = false) { if (it == "ai_enabled") "true" else "" }.enabled)
        assertTrue(AssistantRemoteConfig.read(fetched = true) { "" }.enabled)
    }

    @Test fun updatingTheAppDoesNotTurnGeminiBackOn() {
        assertFalse(read("assistant_cloud_enabled" to "false").enabled)
        assertFalse("the old switch still wins", read("assistant_cloud_enabled" to "false", "ai_enabled" to "true").enabled)
        assertTrue(read("assistant_cloud_enabled" to "true").enabled)
        assertEquals(3, read("assistant_daily_cap" to "3").limits.requestsPerDay)
        assertEquals("the stricter of the two", 2, read("assistant_daily_cap" to "8", "ai_daily_request_limit" to "2").limits.requestsPerDay)
        assertEquals(10, read("assistant_daily_cap" to "20").limits.requestsPerDay)
        assertEquals("gemini-3.1-flash-lite", read("assistant_model_name" to "gemini-3.1-flash-lite").modelName)
        assertEquals("gemini-3.5-flash-lite", read("assistant_model_name" to "gemini-3-pro-preview").modelName)
    }

    @Test fun nonsenseFallsBackToTheDefaults() {
        for (bad in listOf("abc", "NaN", "Infinity", "1,5", "{}", " ")) {
            assertEquals(bad, CloudLimits(), read("ai_daily_request_limit" to bad, "ai_daily_token_budget" to bad, "ai_cooldown_seconds" to bad).limits)
        }
        assertEquals(0, read("ai_daily_request_limit" to "-5").limits.requestsPerDay)
        assertEquals("gemini-3.5-flash-lite", read("ai_model" to "gemini-3-pro-preview").modelName)
        assertEquals("gemini-3.1-flash-lite", read("ai_model" to "gemini-3.1-flash-lite").modelName)
    }

    @Test fun aSwitchThatCannotBeReadIsOff() {
        for (off in listOf("false", "0", "maybe")) assertFalse(off, read("ai_enabled" to off).enabled)
        for (stop in listOf("true", "1", "maybe")) assertFalse(stop, read("ai_emergency_disabled" to stop).enabled)
        assertTrue(read("ai_enabled" to "TRUE", "ai_emergency_disabled" to "false").enabled)
    }
}
