package com.example.student_wallet.feature.assistant.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.student_wallet.feature.assistant.domain.QuotaState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.Base64

private val Context.assistantDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "assistant_prefs",
)

/** A reply the user flagged as wrong; kept locally for later review. */
data class ReportedMessage(
    val id: String,
    val text: String,
    val timestampEpochMillis: Long,
)

interface AssistantPreferences {
    /** null until the user answers the cloud consent prompt. */
    val cloudConsent: Flow<Boolean?>

    suspend fun setCloudConsent(granted: Boolean)

    suspend fun quotaState(): QuotaState

    suspend fun saveQuotaState(state: QuotaState)

    /** Stores the report, keeping only the most recent [MAX_REPORTS]. */
    suspend fun addReport(report: ReportedMessage)

    suspend fun reports(): List<ReportedMessage>

    companion object {
        const val MAX_REPORTS = 50
    }
}

class DataStoreAssistantPreferences(
    private val context: Context,
) : AssistantPreferences {

    private val store get() = context.assistantDataStore

    override val cloudConsent: Flow<Boolean?> = context.assistantDataStore.data.map { it[KEY_CONSENT] }

    override suspend fun setCloudConsent(granted: Boolean) {
        store.edit { it[KEY_CONSENT] = granted }
    }

    override suspend fun quotaState(): QuotaState {
        val prefs = store.data.first()
        return QuotaState(
            dayKey = prefs[KEY_QUOTA_DAY] ?: "",
            count = prefs[KEY_QUOTA_COUNT] ?: 0,
        )
    }

    override suspend fun saveQuotaState(state: QuotaState) {
        store.edit {
            it[KEY_QUOTA_DAY] = state.dayKey
            it[KEY_QUOTA_COUNT] = state.count
        }
    }

    override suspend fun addReport(report: ReportedMessage) {
        store.edit { prefs ->
            val current = (prefs[KEY_REPORTS] ?: emptySet()).mapNotNull(ReportCodec::decode)
            val kept = (current.filterNot { it.id == report.id } + report)
                .sortedBy { it.timestampEpochMillis }
                .takeLast(AssistantPreferences.MAX_REPORTS)
            prefs[KEY_REPORTS] = kept.map(ReportCodec::encode).toSet()
        }
    }

    override suspend fun reports(): List<ReportedMessage> =
        (store.data.first()[KEY_REPORTS] ?: emptySet())
            .mapNotNull(ReportCodec::decode)
            .sortedBy { it.timestampEpochMillis }

    private companion object {
        val KEY_CONSENT = booleanPreferencesKey("cloud_consent")
        val KEY_QUOTA_DAY = stringPreferencesKey("quota_day")
        val KEY_QUOTA_COUNT = intPreferencesKey("quota_count")
        val KEY_REPORTS = stringSetPreferencesKey("reported_messages")
    }
}

/** "timestamp|base64(id)|base64(text)" so separators inside the text never break parsing. */
internal object ReportCodec {
    private val encoder = Base64.getEncoder()
    private val decoder = Base64.getDecoder()

    fun encode(report: ReportedMessage): String =
        listOf(
            report.timestampEpochMillis.toString(),
            encoder.encodeToString(report.id.toByteArray(Charsets.UTF_8)),
            encoder.encodeToString(report.text.toByteArray(Charsets.UTF_8)),
        ).joinToString("|")

    fun decode(raw: String): ReportedMessage? = runCatching {
        val parts = raw.split('|')
        require(parts.size == 3)
        ReportedMessage(
            id = String(decoder.decode(parts[1]), Charsets.UTF_8),
            text = String(decoder.decode(parts[2]), Charsets.UTF_8),
            timestampEpochMillis = parts[0].toLong(),
        )
    }.getOrNull()
}
