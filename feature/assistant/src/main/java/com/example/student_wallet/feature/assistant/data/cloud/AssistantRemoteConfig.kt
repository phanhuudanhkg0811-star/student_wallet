package com.example.student_wallet.feature.assistant.data.cloud

import com.example.student_wallet.feature.assistant.domain.CloudLimits
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import com.google.firebase.remoteconfig.remoteConfigSettings

/** What Remote Config may decide, after every value was checked. */
data class CloudSettings(
    val enabled: Boolean,
    val modelName: String = AssistantRemoteConfig.DEFAULT_MODEL,
    val limits: CloudLimits = CloudLimits(),
)

/**
 * Remote switches for the cloud assistant. They can only make the limits in [CloudLimits] stricter, never looser, and only pick
 * a model from the list below. Until the switches were read once, nobody knows whether the emergency switch is on, so the
 * assistant stays on the device. Consent, [com.example.student_wallet.feature.assistant.domain.CloudPayload] and the input guard have no switch.
 */
class AssistantRemoteConfig(
    private val remoteConfig: FirebaseRemoteConfig?,
) {

    init {
        remoteConfig?.setConfigSettingsAsync(
            remoteConfigSettings { minimumFetchIntervalInSeconds = FETCH_INTERVAL_SECONDS },
        )
    }

    /** Fire-and-forget; new values apply on the next read. Failures keep the previous or default values. */
    fun refreshInBackground() {
        remoteConfig?.fetchAndActivate()
    }

    /** Without Firebase there is nothing to call, so the assistant stays on the device. */
    val settings: CloudSettings
        get() {
            val config = remoteConfig ?: return CloudSettings(enabled = false)
            val fetched = config.info.fetchTimeMillis > 0
            // Firebase itself limits how often this reaches the network.
            if (!fetched) refreshInBackground()
            return read(fetched) { config.getString(it) }
        }

    companion object {
        const val DEFAULT_MODEL = "gemini-3.5-flash-lite"

        /** Small models that think as little as possible by default. Anything else could spend the budget in one request. */
        private val MODELS = setOf(DEFAULT_MODEL, "gemini-3.1-flash-lite")
        private const val FETCH_INTERVAL_SECONDS = 3600L

        /** [value] returns an empty text for a key that is not set, as Firebase does. */
        fun read(fetched: Boolean = true, value: (String) -> String): CloudSettings {
            /** A switch that cannot be read counts as the safe position; one that is not set does not count. */
            fun allows(key: String, open: String) = value(key).trim().let { it.isEmpty() || it.equals(open, true) }
            fun number(key: String, default: Int, allowed: IntRange) = value(key).trim().toDoubleOrNull()
                ?.takeIf(Double::isFinite)?.coerceIn(allowed.first.toDouble(), allowed.last.toDouble())?.toInt() ?: default
            val default = CloudLimits()
            return CloudSettings(
                // The names used before M3 still switch Gemini off, so updating the app never turns it back on.
                enabled = fetched && allows("ai_enabled", "true") && allows("ai_emergency_disabled", "false") && allows("assistant_cloud_enabled", "true"),
                modelName = listOf("ai_model", "assistant_model_name").map { value(it).trim() }.firstOrNull { it.isNotEmpty() }?.takeIf { it in MODELS } ?: DEFAULT_MODEL,
                limits = CloudLimits(
                    requestsPerDay = minOf(number("ai_daily_request_limit", default.requestsPerDay, 0..default.requestsPerDay), number("assistant_daily_cap", default.requestsPerDay, 0..default.requestsPerDay)),
                    tokensPerDay = number("ai_daily_token_budget", default.tokensPerDay, 0..default.tokensPerDay),
                    requestsPerMinute = number("ai_requests_per_minute", default.requestsPerMinute, 1..default.requestsPerMinute),
                    cooldownMillis = number("ai_cooldown_seconds", 5, 5..60) * 1_000L,
                    duplicateMillis = number("ai_duplicate_window_seconds", 30, 30..300) * 1_000L,
                    maxInputChars = number("ai_max_input_chars", default.maxInputChars, 100..500),
                    maxOutputTokens = number("ai_max_output_tokens", default.maxOutputTokens, 128..512),
                ),
            )
        }
    }
}
