package com.example.student_wallet.feature.assistant.data.cloud

import com.google.firebase.Firebase
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import com.google.firebase.remoteconfig.remoteConfig
import com.google.firebase.remoteconfig.remoteConfigSettings

/** Remote switches for the cloud assistant. Defaults live in code so the app works before the first fetch. */
class AssistantRemoteConfig(
    private val remoteConfig: FirebaseRemoteConfig = Firebase.remoteConfig,
) {

    init {
        remoteConfig.setConfigSettingsAsync(
            remoteConfigSettings { minimumFetchIntervalInSeconds = FETCH_INTERVAL_SECONDS },
        )
        remoteConfig.setDefaultsAsync(
            mapOf(
                KEY_CLOUD_ENABLED to DEFAULT_CLOUD_ENABLED,
                KEY_MODEL_NAME to DEFAULT_MODEL_NAME,
                KEY_DAILY_CAP to DEFAULT_DAILY_CAP,
            ),
        )
    }

    /** Fire-and-forget; new values apply on the next read. Failures keep the previous or default values. */
    fun refreshInBackground() {
        remoteConfig.fetchAndActivate()
    }

    val cloudEnabled: Boolean
        get() = remoteConfig.getBoolean(KEY_CLOUD_ENABLED)

    val modelName: String
        get() = remoteConfig.getString(KEY_MODEL_NAME).ifBlank { DEFAULT_MODEL_NAME }

    val dailyCap: Int
        get() = remoteConfig.getLong(KEY_DAILY_CAP).toInt().takeIf { it > 0 } ?: DEFAULT_DAILY_CAP

    companion object {
        const val KEY_CLOUD_ENABLED = "assistant_cloud_enabled"
        const val KEY_MODEL_NAME = "assistant_model_name"
        const val KEY_DAILY_CAP = "assistant_daily_cap"

        const val DEFAULT_CLOUD_ENABLED = true
        const val DEFAULT_MODEL_NAME = "gemini-3.5-flash-lite"
        const val DEFAULT_DAILY_CAP = 20
        const val FETCH_INTERVAL_SECONDS = 3600L
    }
}
