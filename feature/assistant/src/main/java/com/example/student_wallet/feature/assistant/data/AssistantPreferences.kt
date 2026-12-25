package com.example.student_wallet.feature.assistant.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.student_wallet.feature.assistant.data.rules.FoldedText
import com.example.student_wallet.feature.assistant.domain.CloudBudget
import com.example.student_wallet.feature.assistant.domain.CloudCallAttempt
import com.example.student_wallet.feature.assistant.domain.CloudCallReservation
import com.example.student_wallet.feature.assistant.domain.CloudLimits
import com.example.student_wallet.feature.assistant.domain.CloudRequest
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
    /** null until the user answers the consent prompt, and again when what is sent has changed since they agreed. */
    val cloudConsent: Flow<Boolean?>

    suspend fun setCloudConsent(granted: Boolean)

    suspend fun quotaState(): QuotaState

    suspend fun saveQuotaState(state: QuotaState)

    /** Null when one request has been reserved. Reads consent and updates every limit in one write. */
    suspend fun reserveCloudCall(request: CloudRequest, limits: CloudLimits): UnavailableReason? = UnavailableReason.ERROR

    /** Replaces the reservation of [request] with the tokens Gemini reported. A request that is never settled keeps its reservation. */
    suspend fun settleCloudCall(request: CloudRequest, actualTokens: Long) = Unit

    /** Sizes of the last few requests Gemini reported, oldest first. */
    suspend fun recentCloudTokens(): List<Int> = emptyList()

    suspend fun recordCloudRateLimit() = Unit

    /** Stores the report, keeping only the most recent [MAX_REPORTS]. */
    suspend fun addReport(report: ReportedMessage)

    suspend fun reports(): List<ReportedMessage>

    companion object {
        const val MAX_REPORTS = 50

        /**
         * Raise this only when more or different data is sent to Gemini, so that everyone who agreed is asked again.
         * 2: what the question is about as codes, and at most a few common words, instead of the sentence as typed.
         * 3: also a built-in product name, what to keep or avoid, and up to twelve common words.
         * 4: the sentence itself when nothing in it looks personal, with labels in place of figures, and the topic of the last advice.
         */
        const val CONSENT_VERSION = 4
    }
}

class DataStoreAssistantPreferences internal constructor(
    private val store: DataStore<Preferences>,
    private val clock: () -> Long = System::currentTimeMillis,
) : AssistantPreferences {

    constructor(context: Context) : this(context.assistantDataStore)

    private val inMemoryBackoffUntil = AtomicLong()

    override val cloudConsent: Flow<Boolean?> = store.data.map(::consent)

    /** Saying no holds for every version; saying yes only for the version that was shown. */
    private fun consent(prefs: Preferences): Boolean? =
        prefs[KEY_CONSENT]?.takeIf { granted -> !granted || prefs[KEY_CONSENT_VERSION] == AssistantPreferences.CONSENT_VERSION }

    override suspend fun setCloudConsent(granted: Boolean) {
        store.edit {
            it[KEY_CONSENT] = granted
            it[KEY_CONSENT_VERSION] = AssistantPreferences.CONSENT_VERSION
        }
    }

    override suspend fun quotaState(): QuotaState = readQuota(store.data.first())

    override suspend fun saveQuotaState(state: QuotaState) {
        store.edit { writeQuota(it, state) }
    }

    override suspend fun reserveCloudCall(request: CloudRequest, limits: CloudLimits): UnavailableReason? {
        val requestHash = requestHash(request.question)
        var blocked: UnavailableReason? = UnavailableReason.ERROR
        store.edit { prefs ->
            if (consent(prefs) != true) {
                blocked = UnavailableReason.NOT_CONSENTED
                return@edit
            }
            val now = clock()
            // No pause is longer than this, so a later time only means the clock was moved back.
            val backoffUntil = maxOf(prefs[KEY_CLOUD_BACKOFF_UNTIL] ?: 0L, inMemoryBackoffUntil.get()).coerceAtMost(now + CLOUD_BACKOFF_MILLIS)
            if (now < backoffUntil) {
                prefs[KEY_CLOUD_BACKOFF_UNTIL] = backoffUntil
                inMemoryBackoffUntil.set(backoffUntil)
                blocked = UnavailableReason.RATE_LIMITED
                return@edit
            }
            val reservation = QuotaPolicy(limits, clock = { now }).let { policy ->
                policy.reserve(readQuota(prefs), readAttempts(prefs), requestHash, policy.expectedTokens(request.estimatedTokens, readRecentTokens(prefs)), request.id)
            }
            writeQuota(prefs, reservation.quota)
            writeAttempts(prefs, reservation.recentAttempts)
            blocked = (reservation as? CloudCallReservation.Blocked)?.reason
        }
        return blocked
    }

    override suspend fun settleCloudCall(request: CloudRequest, actualTokens: Long) {
        store.edit { prefs ->
            val (quota, attempts) = QuotaPolicy(clock = clock).settle(readQuota(prefs), readAttempts(prefs), request.id, actualTokens) ?: return@edit
            writeQuota(prefs, quota)
            writeAttempts(prefs, attempts)
            prefs[KEY_RECENT_TOKENS] = (readRecentTokens(prefs) + actualTokens.coerceIn(0, Int.MAX_VALUE.toLong()).toInt()).takeLast(KEPT_READINGS).joinToString(",")
        }
    }

    override suspend fun recentCloudTokens(): List<Int> = readRecentTokens(store.data.first())

    internal suspend fun cloudBudget(limits: CloudLimits): CloudBudget {
        val prefs = store.data.first()
        return QuotaPolicy(limits, clock = clock).budget(readQuota(prefs), readAttempts(prefs), readRecentTokens(prefs))
    }

    private fun readRecentTokens(prefs: Preferences): List<Int> = prefs[KEY_RECENT_TOKENS].orEmpty().split(',').mapNotNull(String::toIntOrNull)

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
        tokens = prefs[KEY_TOKEN_TOTAL]?.takeIf { prefs[KEY_TOKEN_DAY] == prefs[KEY_QUOTA_DAY] } ?: 0L,
    )

    private fun writeQuota(prefs: MutablePreferences, state: QuotaState) {
        prefs[KEY_QUOTA_DAY] = state.dayKey
        prefs[KEY_QUOTA_COUNT] = state.count
        prefs[KEY_TOKEN_DAY] = state.dayKey
        prefs[KEY_TOKEN_TOTAL] = state.tokens
    }

    /** "time:hash:tokens:id:settled". Anything unreadable throws, so a damaged history never hands out a request. */
    private fun readAttempts(prefs: Preferences): List<CloudCallAttempt> = prefs[KEY_CLOUD_ATTEMPTS].orEmpty().map { entry ->
        val parts = entry.split(':')
        require(parts.size in 2..5 && SHA_256_BASE64.matches(parts[1]))
        // Entries of an earlier version have no id and can no longer be settled.
        CloudCallAttempt(parts[0].toLong(), parts[1], parts.getOrNull(2)?.toInt() ?: 0, parts.getOrNull(3).orEmpty(), parts.getOrNull(4) != "0")
    }

    private fun writeAttempts(prefs: MutablePreferences, attempts: List<CloudCallAttempt>) {
        prefs[KEY_CLOUD_ATTEMPTS] = attempts.map { "${it.atEpochMillis}:${it.requestHash}:${it.tokens}:${it.id}:${if (it.settled) 1 else 0}" }.toSet()
    }

    /**
     * The same question typed with other capitals, spaces, punctuation, emoji, stretched letters or without marks is still
     * the same question. Digits stay as they are, because "giảm 10%" and "giảm 20%" are two questions.
     */
    private fun requestHash(text: String): String {
        val normalized = FoldedText.fold(Normalizer.normalize(text, Normalizer.Form.NFKC).lowercase(Locale.ROOT))
            .replace(INVISIBLE, "")
            .replace(THOUSANDS_SEPARATOR, "")
            .replace(NOT_A_WORD, " ")
            .replace(STRETCHED_LETTER, "$1")
            .trim()
        val digest = MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray(Charsets.UTF_8))
        return Base64.getEncoder().encodeToString(digest)
    }

    private companion object {
        const val CLOUD_BACKOFF_MILLIS = 60_000L
        const val KEPT_READINGS = 5
        val INVISIBLE = Regex("[\\p{Cf}]")
        val THOUSANDS_SEPARATOR = Regex("(?<=\\d)[.,](?=\\d{3})")
        val NOT_A_WORD = Regex("[^\\p{L}\\d%]+")
        val STRETCHED_LETTER = Regex("(\\p{L})\\1{2,}")
        val SHA_256_BASE64 = Regex("[A-Za-z0-9+/]{43}=")
        val KEY_CONSENT = booleanPreferencesKey("cloud_consent")
        val KEY_CONSENT_VERSION = intPreferencesKey("cloud_consent_version")
        val KEY_TOKEN_DAY = stringPreferencesKey("token_day")
        val KEY_TOKEN_TOTAL = longPreferencesKey("token_total")
        val KEY_QUOTA_DAY = stringPreferencesKey("quota_day")
        val KEY_QUOTA_COUNT = intPreferencesKey("quota_count")
        val KEY_CLOUD_ATTEMPTS = stringSetPreferencesKey("cloud_attempts")
        val KEY_CLOUD_BACKOFF_UNTIL = longPreferencesKey("cloud_backoff_until")
        val KEY_RECENT_TOKENS = stringPreferencesKey("cloud_recent_tokens")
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
