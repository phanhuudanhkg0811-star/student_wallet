package com.example.student_wallet.feature.assistant.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringSetPreferencesKey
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
        assertEquals(UnavailableReason.NOT_CONSENTED, preferences.reserveCloudCall("Ăn uống", 20))
        assertEquals(QuotaState(), preferences.quotaState())
        preferences.setCloudConsent(true)

        assertNull(preferences.reserveCloudCall("  ĂN UỐNG  ", 20))
        now += 2_999
        assertEquals(UnavailableReason.RATE_LIMITED, preferences.reserveCloudCall("tiền điện", 20))
        now++
        assertEquals(UnavailableReason.RATE_LIMITED, preferences.reserveCloudCall("ăn\t\u200Buống", 20))
        assertNull(preferences.reserveCloudCall("tiền điện", 20))
        assertEquals(QuotaState("2026-11-28", 2), preferences.quotaState())
        val attempts = store.data.first()[stringSetPreferencesKey("cloud_attempts")].orEmpty()
        assertEquals(2, attempts.size)
        assertFalse(attempts.any { "ĂN UỐNG" in it || "tiền điện" in it })
        assertEquals(listOf(32, 32), attempts.map {
            java.util.Base64.getDecoder().decode(it.substringAfter(':')).size
        })

        now += 26_999
        assertEquals(UnavailableReason.RATE_LIMITED, preferences.reserveCloudCall("ăn uống", 20))
        now++
        assertNull(preferences.reserveCloudCall("ăn uống", 20))
        assertEquals(3, preferences.quotaState().count)
    }

    @Test
    fun `latest cap and five per rolling minute are enforced across instances`() = runTest {
        var now = Instant.parse("2026-11-28T12:00:00Z").toEpochMilli()
        val store = InMemoryPreferencesDataStore()
        val first = DataStoreAssistantPreferences(store) { now }
        val second = DataStoreAssistantPreferences(store) { now }
        first.setCloudConsent(true)

        val concurrent = listOf(first, second).mapIndexed { index, preferences ->
            async { preferences.reserveCloudCall("câu $index", 20) }
        }.awaitAll()
        assertEquals(1, concurrent.count { it == null })
        assertEquals(1, concurrent.count { it == UnavailableReason.RATE_LIMITED })
        repeat(4) {
            now += 3_000
            assertNull(second.reserveCloudCall("câu tiếp theo $it", 20))
        }
        now += 47_999
        assertEquals(UnavailableReason.RATE_LIMITED, first.reserveCloudCall("câu khác", 20))
        now++
        assertEquals(UnavailableReason.QUOTA_EXCEEDED, second.reserveCloudCall("câu khác", 5))
        assertEquals(5, second.quotaState().count)
        assertNull(first.reserveCloudCall("câu khác", 6))
    }

    @Test
    fun `Vietnamese midnight resets the day but keeps rate limits and provider cooldown`() = runTest {
        var now = Instant.parse("2026-11-28T16:59:57Z").toEpochMilli()
        val store = InMemoryPreferencesDataStore()
        val first = DataStoreAssistantPreferences(store) { now }
        val second = DataStoreAssistantPreferences(store) { now }
        first.setCloudConsent(true)
        first.saveQuotaState(QuotaState("2026-11-28", 19))
        assertNull(first.reserveCloudCall("câu đầu", 20))
        assertEquals(QuotaState("2026-11-28", 20), first.quotaState())
        first.recordCloudRateLimit()

        now += 3_000
        assertEquals(UnavailableReason.RATE_LIMITED, second.reserveCloudCall("câu khác", 20))
        assertEquals(QuotaState("2026-11-28", 20), second.quotaState())
        now += 56_999
        assertEquals(UnavailableReason.RATE_LIMITED, second.reserveCloudCall("câu khác", 20))
        now++
        assertNull(second.reserveCloudCall("câu khác", 20))
        assertEquals(QuotaState("2026-11-29", 1), first.quotaState())
    }

    @Test
    fun `malformed quota history prevents a reservation`() = runTest {
        val store = InMemoryPreferencesDataStore()
        val preferences = DataStoreAssistantPreferences(store)
        preferences.setCloudConsent(true)
        store.edit { it[stringSetPreferencesKey("cloud_attempts")] = setOf("unusable") }

        val reservation = runCatching { preferences.reserveCloudCall("câu hỏi", 20) }
        assertEquals(true, reservation.isFailure)
        assertEquals(QuotaState(), preferences.quotaState())
    }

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
