package com.example.student_wallet.feature.assistant.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.student_wallet.feature.assistant.domain.CloudCallAttempt
import com.example.student_wallet.feature.assistant.domain.CloudCallReservation
import com.example.student_wallet.feature.assistant.domain.QuotaPolicy
import com.example.student_wallet.feature.assistant.domain.QuotaState
import com.example.student_wallet.feature.assistant.domain.UnavailableReason
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.security.MessageDigest
import java.text.Normalizer
import java.util.Base64
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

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

    suspend fun tokensToday(): Long? = null
    suspend fun recordTokens(count: Long) {}

    suspend fun quotaState(): QuotaState

    suspend fun saveQuotaState(state: QuotaState)

    /** Null when one attempt has been reserved. Reads consent and updates quota together. */
    suspend fun reserveCloudCall(text: String, dailyCap: Int): UnavailableReason? = UnavailableReason.ERROR

    suspend fun recordCloudRateLimit() = Unit

    /** Stores the report, keeping only the most recent [MAX_REPORTS]. */
    suspend fun addReport(report: ReportedMessage)

    suspend fun reports(): List<ReportedMessage>

    companion object {
        const val MAX_REPORTS = 50
    }
}

class DataStoreAssistantPreferences internal constructor(
    private val store: DataStore<Preferences>,
    private val clock: () -> Long = System::currentTimeMillis,
) : AssistantPreferences {

    constructor(context: Context) : this(context.assistantDataStore)

    private val inMemoryBackoffUntil = AtomicLong()

    override val cloudConsent: Flow<Boolean?> = store.data.map { it[KEY_CONSENT] }

    override suspend fun setCloudConsent(granted: Boolean) {
        store.edit { it[KEY_CONSENT] = granted }
    }

    override suspend fun quotaState(): QuotaState = readQuota(store.data.first())

    override suspend fun tokensToday(): Long? {
        val prefs = store.data.first()
        return prefs[KEY_TOKEN_TOTAL]?.takeIf { prefs[KEY_TOKEN_DAY] == QuotaPolicy(clock = clock).todayKey() }
    }

    override suspend fun recordTokens(count: Long) {
        if (count <= 0) return
        store.edit { prefs ->
            val today = QuotaPolicy(clock = clock).todayKey()
            val prior = prefs[KEY_TOKEN_TOTAL]?.takeIf { prefs[KEY_TOKEN_DAY] == today } ?: 0L
            prefs[KEY_TOKEN_TOTAL] = prior + count
            prefs[KEY_TOKEN_DAY] = today
        }
    }

    override suspend fun saveQuotaState(state: QuotaState) {
        store.edit {
            it[KEY_QUOTA_DAY] = state.dayKey
            it[KEY_QUOTA_COUNT] = state.count
        }
    }

    override suspend fun reserveCloudCall(text: String, dailyCap: Int): UnavailableReason? {
        val requestHash = requestHash(text)
        var blocked: UnavailableReason? = UnavailableReason.ERROR
        store.edit { prefs ->
            if (prefs[KEY_CONSENT] != true) {
                blocked = UnavailableReason.NOT_CONSENTED
                return@edit
            }
            val now = clock()
            val backoffUntil = maxOf(prefs[KEY_CLOUD_BACKOFF_UNTIL] ?: 0L, inMemoryBackoffUntil.get())
            if (now < backoffUntil) {
                blocked = UnavailableReason.RATE_LIMITED
                return@edit
            }
            val policy = QuotaPolicy(maxPerDay = dailyCap, clock = { now })
            val attempts = prefs[KEY_CLOUD_ATTEMPTS].orEmpty().map { entry ->
                val (time, hash) = entry.split(':', limit = 2)
                require(SHA_256_BASE64.matches(hash))
                CloudCallAttempt(time.toLong(), hash)
            }
            when (val reservation = policy.reserve(readQuota(prefs), attempts, requestHash)) {
                is CloudCallReservation.Blocked -> blocked = reservation.reason
                is CloudCallReservation.Allowed -> {
                    prefs[KEY_QUOTA_DAY] = reservation.quota.dayKey
                    prefs[KEY_QUOTA_COUNT] = reservation.quota.count
                    prefs[KEY_CLOUD_ATTEMPTS] = reservation.recentAttempts.map {
                        "${it.atEpochMillis}:${it.requestHash}"
                    }.toSet()
                    blocked = null
                }
            }
        }
        return blocked
    }

    override suspend fun recordCloudRateLimit() {
        val until = clock() + CLOUD_BACKOFF_MILLIS
        val deadline = inMemoryBackoffUntil.updateAndGet { maxOf(it, until) }
        store.edit { prefs ->
            prefs[KEY_CLOUD_BACKOFF_UNTIL] = maxOf(prefs[KEY_CLOUD_BACKOFF_UNTIL] ?: 0L, deadline)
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

    private fun readQuota(prefs: Preferences): QuotaState = QuotaState(
        dayKey = prefs[KEY_QUOTA_DAY] ?: "",
        count = prefs[KEY_QUOTA_COUNT] ?: 0,
    )

    private fun requestHash(text: String): String {
        val normalized = Normalizer.normalize(text, Normalizer.Form.NFKC)
            .lowercase(Locale.ROOT)
            .replace(INVISIBLE, "")
            .replace(WHITESPACE, " ")
            .trim()
        val digest = MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray(Charsets.UTF_8))
        return Base64.getEncoder().encodeToString(digest)
    }

    private companion object {
        const val CLOUD_BACKOFF_MILLIS = 60_000L
        val INVISIBLE = Regex("[\\p{Cf}]")
        val WHITESPACE = Regex("[\\p{Z}\\s]+")
        val SHA_256_BASE64 = Regex("[A-Za-z0-9+/]{43}=")
        val KEY_CONSENT = booleanPreferencesKey("cloud_consent")
        val KEY_TOKEN_DAY = stringPreferencesKey("token_day")
        val KEY_TOKEN_TOTAL = longPreferencesKey("token_total")
        val KEY_QUOTA_DAY = stringPreferencesKey("quota_day")
        val KEY_QUOTA_COUNT = intPreferencesKey("quota_count")
        val KEY_CLOUD_ATTEMPTS = stringSetPreferencesKey("cloud_attempts")
        val KEY_CLOUD_BACKOFF_UNTIL = longPreferencesKey("cloud_backoff_until")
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
