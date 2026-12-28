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
