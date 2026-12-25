package com.example.student_wallet.feature.assistant.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.example.student_wallet.feature.assistant.domain.CloudLimits
import com.example.student_wallet.feature.assistant.domain.CloudRequest
import com.example.student_wallet.feature.assistant.domain.QuotaState
import com.example.student_wallet.feature.assistant.domain.UnavailableReason
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class AssistantCloudQuotaTest {
    @Test
    fun `blocked attempts leave quota unchanged and normalized duplicates expire after thirty seconds`() = runTest {
        var now = Instant.parse("2026-11-28T12:00:00Z").toEpochMilli()
        val store = InMemoryPreferencesDataStore()
        val preferences = DataStoreAssistantPreferences(store) { now }
        assertEquals(UnavailableReason.NOT_CONSENTED, preferences.ask("Ăn uống"))
        assertEquals(QuotaState(), preferences.quotaState())
        preferences.setCloudConsent(true)

        assertNull(preferences.ask("  ĂN UỐNG  "))
        now += 4_999
        assertEquals(UnavailableReason.RATE_LIMITED, preferences.ask("tiền điện"))
        now++
        assertEquals(UnavailableReason.DUPLICATE, preferences.ask("ăn\t\u200Buống"))
        assertNull(preferences.ask("tiền điện"))
        assertEquals(QuotaState("2026-11-28", 2, 2_000), preferences.quotaState())
        val attempts = store.data.first()[stringSetPreferencesKey("cloud_attempts")].orEmpty()
        assertEquals(2, attempts.size)
        assertFalse(attempts.any { "ĂN UỐNG" in it || "tiền điện" in it })
        assertEquals(listOf(32, 32), attempts.map {
            java.util.Base64.getDecoder().decode(it.split(':')[1]).size
        })

        now += 24_999
        assertEquals(UnavailableReason.DUPLICATE, preferences.ask("ăn uống"))
        now++
        assertNull(preferences.ask("ăn uống"))
        assertEquals(3, preferences.quotaState().count)
    }

    @Test
    fun `latest cap and three per rolling minute are enforced across instances`() = runTest {
        var now = Instant.parse("2026-11-28T12:00:00Z").toEpochMilli()
        val store = InMemoryPreferencesDataStore()
        val first = DataStoreAssistantPreferences(store) { now }
        val second = DataStoreAssistantPreferences(store) { now }
        first.setCloudConsent(true)

        val concurrent = listOf(first, second).mapIndexed { index, preferences ->
            async { preferences.ask("câu $index") }
        }.awaitAll()
        assertEquals(1, concurrent.count { it == null })
        assertEquals(1, concurrent.count { it == UnavailableReason.RATE_LIMITED })
        repeat(2) {
            now += 5_000
            assertNull(second.ask("câu tiếp theo $it"))
        }
        now += 49_999
        assertEquals(UnavailableReason.RATE_LIMITED, first.ask("câu khác"))
        now++
        assertEquals(UnavailableReason.QUOTA_EXCEEDED, second.ask("câu khác", CloudLimits(requestsPerDay = 3)))
        assertEquals(3, second.quotaState().count)
        assertNull(first.ask("câu khác", CloudLimits(requestsPerDay = 4)))
    }

    @Test
    fun `Vietnamese midnight resets the day but keeps rate limits and provider cooldown`() = runTest {
        var now = Instant.parse("2026-11-28T16:59:57Z").toEpochMilli()
        val store = InMemoryPreferencesDataStore()
        val first = DataStoreAssistantPreferences(store) { now }
        val second = DataStoreAssistantPreferences(store) { now }
        first.setCloudConsent(true)
        first.saveQuotaState(QuotaState("2026-11-28", 9))
        assertNull(first.ask("câu đầu"))
        assertEquals(QuotaState("2026-11-28", 10, 1_000), first.quotaState())
        first.recordCloudRateLimit()

        now += 3_000
        assertEquals(UnavailableReason.RATE_LIMITED, second.ask("câu khác"))
        assertEquals(QuotaState("2026-11-28", 10, 1_000), second.quotaState())
        now += 56_999
        assertEquals(UnavailableReason.RATE_LIMITED, second.ask("câu khác"))
        now++
        assertNull(second.ask("câu khác"))
        assertEquals(QuotaState("2026-11-29", 1, 1_000), first.quotaState())
    }

    @Test
    fun `malformed quota history prevents a reservation`() = runTest {
        val store = InMemoryPreferencesDataStore()
        val preferences = DataStoreAssistantPreferences(store)
        preferences.setCloudConsent(true)
        store.edit { it[stringSetPreferencesKey("cloud_attempts")] = setOf("unusable") }

        val reservation = runCatching { preferences.ask("câu hỏi") }
        assertEquals(true, reservation.isFailure)
        assertEquals(QuotaState(), preferences.quotaState())
    }

    private suspend fun DataStoreAssistantPreferences.ask(text: String, limits: CloudLimits = CloudLimits()) =
        reserveCloudCall(CloudRequest(text, estimatedTokens = 1_000), limits)

    private class InMemoryPreferencesDataStore : DataStore<Preferences> {
        private val mutex = Mutex()
        private val state = MutableStateFlow(emptyPreferences())

        override val data: Flow<Preferences> = state

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            mutex.withLock {
                transform(state.value).also { state.value = it }
            }
    }
}
