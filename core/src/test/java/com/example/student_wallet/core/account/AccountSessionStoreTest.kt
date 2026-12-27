package com.example.student_wallet.core.account

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountSessionStoreTest {

    private class FakeCipher : AccountSecretCipher {
        override fun encrypt(plaintext: String): String =
            "ENC:" + Base64.getEncoder().encodeToString(plaintext.toByteArray(Charsets.UTF_8))

        override fun decrypt(payload: String): String? {
            if (!payload.startsWith("ENC:")) return null
            return runCatching {
                String(Base64.getDecoder().decode(payload.removePrefix("ENC:")), Charsets.UTF_8)
            }.getOrNull()
        }
    }

    private class InMemorySharedPreferences : SharedPreferences {
        val data = mutableMapOf<String, Any?>()

        override fun getAll(): MutableMap<String, *> = data.toMutableMap()
        override fun getString(key: String?, defValue: String?): String? = data[key] as? String ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            data[key] as? MutableSet<String> ?: defValues
        override fun getInt(key: String?, defValue: Int): Int = data[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = data[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = data[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = data[key] as? Boolean ?: defValue
        override fun contains(key: String?): Boolean = data.containsKey(key)
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = mutableMapOf<String, Any?>()
            private val removals = mutableSetOf<String>()
            private var clearAll = false

            override fun putString(key: String?, value: String?) = apply { if (key != null) pending[key] = value }
            override fun putStringSet(key: String?, values: MutableSet<String>?) = apply { if (key != null) pending[key] = values }
            override fun putInt(key: String?, value: Int) = apply { if (key != null) pending[key] = value }
            override fun putLong(key: String?, value: Long) = apply { if (key != null) pending[key] = value }
            override fun putFloat(key: String?, value: Float) = apply { if (key != null) pending[key] = value }
            override fun putBoolean(key: String?, value: Boolean) = apply { if (key != null) pending[key] = value }
            override fun remove(key: String?) = apply { if (key != null) removals.add(key) }
            override fun clear() = apply { clearAll = true }
            override fun commit(): Boolean {
                apply()
                return true
            }
            override fun apply() {
                if (clearAll) data.clear()
                removals.forEach { data.remove(it) }
                pending.forEach { (k, v) -> if (v == null) data.remove(k) else data[k] = v }
            }
        }
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    }

    private fun fakeContext(prefs: SharedPreferences): Context = object : ContextWrapper(null) {
        override fun getApplicationContext(): Context = this
        override fun getApplicationInfo(): ApplicationInfo = ApplicationInfo()
        override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences = prefs
    }

    @Test
    fun saveAuth_encryptsAndReloadsAcrossInstances() {
        val prefs = InMemorySharedPreferences()
        val ctx = fakeContext(prefs)
        val cipher = FakeCipher()
        val user = LinkedAccountUser(id = 7L, email = "a@b.test", displayName = "An")

        val store1 = AccountSessionStore(ctx, cipher = cipher, allowCleartext = true)
        store1.saveAuth("secret-jwt", user)
        assertTrue(prefs.contains("encrypted_session_v1"))
        assertFalse(prefs.contains("auth_token"))
        assertTrue(prefs.getString("encrypted_session_v1", "")!!.startsWith("ENC:"))

        val store2 = AccountSessionStore(ctx, cipher = cipher, allowCleartext = true)
        assertEquals("secret-jwt", store2.session.value.token)
        assertEquals(7L, store2.session.value.user?.id)
        assertEquals("An", store2.session.value.user?.displayName)
    }

    @Test
    fun updateUserIfCurrent_persistsProfileForActiveSessionWithoutClearing() {
        val prefs = InMemorySharedPreferences()
        val ctx = fakeContext(prefs)
        val cipher = FakeCipher()
        val store = AccountSessionStore(ctx, cipher = cipher, allowCleartext = true)
        var clearedCalls = 0
        store.addSessionClearedListener { clearedCalls++ }
        val user = LinkedAccountUser(1L, "a@example.test", "Account A")
        store.saveServerUrl("https://example.test")
        store.saveAuth("token-a", user)
        val requestedSession = store.session.value
        val updatedUser = user.copy(
            displayName = "Updated A",
            personalProfile = PersonalProfile(schoolName = "Test School"),
            bankProfile = BankProfile(bankBin = "970436", accountNumber = "0123456789"),
        )

        assertTrue(store.updateUserIfCurrent(requestedSession, updatedUser))

        val expectedSession = requestedSession.copy(user = updatedUser)
        assertTrue(expectedSession == store.session.value)
        val reloaded = AccountSessionStore(ctx, cipher = cipher, allowCleartext = true)
        assertTrue(expectedSession == reloaded.session.value)
        assertEquals(0, clearedCalls)
    }

    @Test
    fun updateUserIfCurrent_rejectsStaleSessionsAndMismatchedUsersWithoutWritingOrClearing() {
        val prefs = InMemorySharedPreferences()
        val ctx = fakeContext(prefs)
        val cipher = FakeCipher()
        val store = AccountSessionStore(ctx, cipher = cipher, allowCleartext = true)
        var clearedCalls = 0
        store.addSessionClearedListener { clearedCalls++ }
        val userA = LinkedAccountUser(1L, "a@example.test", "Account A")
        val userB = LinkedAccountUser(2L, "b@example.test", "Account B")
        store.saveServerUrl("https://example.test")
        store.saveAuth("token-a", userA)
        val requestedSession = store.session.value
        val updatedUserA = userA.copy(displayName = "Updated A")

        fun assertRejected(reason: String, returnedUser: LinkedAccountUser, expectedClears: Int) {
            val activeSession = store.session.value
            val persistedBefore = prefs.all
            assertEquals(reason, expectedClears, clearedCalls)

            assertFalse(reason, store.updateUserIfCurrent(requestedSession, returnedUser))

            assertEquals(reason, expectedClears, clearedCalls)
            assertTrue(reason, activeSession == store.session.value)
            assertTrue(reason, persistedBefore == prefs.all)
            val reloaded = AccountSessionStore(ctx, cipher = cipher, allowCleartext = true)
            assertTrue(reason, activeSession == reloaded.session.value)
        }

        assertRejected("Mismatched returned user", userB, expectedClears = 0)

        store.saveAuth("rotated-token-a", userA)
        assertRejected("Rotated token with the same user ID", updatedUserA, expectedClears = 0)

        store.saveAuth("token-a", userB)
        assertRejected("Different current user ID", updatedUserA, expectedClears = 1)

        store.logout()
        assertRejected("Logged out", updatedUserA, expectedClears = 2)

        store.saveAuth("token-a", userA)
        store.saveServerUrl("https://other.example.test")
        store.saveAuth("token-a", userA)
        assertRejected("Changed origin with the same token and user ID", updatedUserA, expectedClears = 3)
    }

    @Test
    fun legacyPlaintext_migratesToEncryptedAndDeletesLegacyKeys() {
        val prefs = InMemorySharedPreferences()
        prefs.data["auth_token"] = "legacy-jwt"
        prefs.data["user_id"] = 9L
        prefs.data["user_email"] = "old@b.test"
        prefs.data["display_name"] = "Old User"
        prefs.data["fcm_token"] = "legacy-fcm"

        val store = AccountSessionStore(fakeContext(prefs), cipher = FakeCipher(), allowCleartext = true)
        assertEquals("legacy-jwt", store.session.value.token)
        assertEquals(9L, store.session.value.user?.id)
        assertEquals("legacy-fcm", store.getLastPushToken())
        assertFalse(prefs.contains("auth_token"))
        assertFalse(prefs.contains("fcm_token"))
        assertTrue(prefs.contains("encrypted_session_v1"))
        assertTrue(prefs.contains("encrypted_fcm_token_v1"))
    }

    @Test
    fun corruptCiphertext_clearsBrokenKeyWithoutCrashing() {
        val prefs = InMemorySharedPreferences()
        prefs.data["encrypted_session_v1"] = "CORRUPT_BLOB"
        prefs.data["encrypted_fcm_token_v1"] = "CORRUPT_FCM"

        val store = AccountSessionStore(fakeContext(prefs), cipher = FakeCipher(), allowCleartext = true)
        assertNull(store.session.value.token)
        assertNull(store.session.value.user)
        assertFalse(prefs.contains("encrypted_session_v1"))
        assertNull(store.getLastPushToken())
        assertFalse(prefs.contains("encrypted_fcm_token_v1"))
    }

    @Test
    fun saveLastPushToken_andLogout_roundTripAndWipe() {
        val prefs = InMemorySharedPreferences()
        val store = AccountSessionStore(fakeContext(prefs), cipher = FakeCipher(), allowCleartext = true)
        var clearedCalled = false
        store.addSessionClearedListener { clearedCalled = true }

        store.saveAuth("jwt-1", LinkedAccountUser(id = 1L, email = "u@t.test", displayName = "U"))
        store.saveLastPushToken("fcm-xyz")
        assertEquals("fcm-xyz", store.getLastPushToken())
        assertTrue(prefs.getString("encrypted_fcm_token_v1", "")!!.startsWith("ENC:"))

        store.logout()
        assertTrue(clearedCalled)
        assertNull(store.session.value.token)
        assertNull(store.getLastPushToken())
        assertNotNull(store.session.value.serverUrl)
    }
}
