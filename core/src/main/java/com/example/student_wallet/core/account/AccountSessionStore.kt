package com.example.student_wallet.core.account

import android.content.Context
import android.content.pm.ApplicationInfo
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

/**
 * Single source of truth for the optional Linked Account session, personal profile, and VietQR bank profile.
 * Shared across Settings (`:feature:security`) and Linked Groups (`:feature:group`).
 */
class AccountSessionStore(
    context: Context,
    private val cipher: AccountSecretCipher = AndroidKeystoreAccountCipher(),
    private val allowCleartext: Boolean =
        (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0,
) {

    fun interface SessionClearedListener {
        fun onSessionCleared()
    }

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val sessionLock = Any()
    private val _session = MutableStateFlow(readFromPrefs())
    val session: StateFlow<LinkedAccountSession> = _session.asStateFlow()
    private val sessionClearedListeners = CopyOnWriteArrayList<SessionClearedListener>()

    fun addSessionClearedListener(listener: SessionClearedListener) {
        sessionClearedListeners.addIfAbsent(listener)
    }

    private fun notifySessionCleared() {
        for (listener in sessionClearedListeners) {
            runCatching { listener.onSessionCleared() }
        }
    }

    fun saveServerUrl(url: String) {
        val cleaned = normalizeServerUrl(url, allowCleartext)
        val cleared = synchronized(sessionLock) {
            val current = _session.value
            val originChanged = !current.serverUrl.equals(cleaned, ignoreCase = true)
            val clearAuth = originChanged && current.token != null
            if (clearAuth) {
                prefs.edit().apply {
                    putString(KEY_SERVER_URL, cleaned)
                    remove(KEY_ENCRYPTED_SESSION)
                    remove(KEY_ENCRYPTED_FCM_TOKEN)
                    LEGACY_ALL_KEYS.forEach { remove(it) }
                }.apply()
                _session.value = current.copy(serverUrl = cleaned, token = null, user = null)
            } else {
                prefs.edit().putString(KEY_SERVER_URL, cleaned).apply()
                _session.value = current.copy(serverUrl = cleaned)
            }
            clearAuth
        }
        if (cleared) notifySessionCleared()
    }

    fun saveAuth(token: String, user: LinkedAccountUser) {
        val userChanged = synchronized(sessionLock) {
            val previousUserId = _session.value.user?.id
            persistAuthLocked(token, user)
            previousUserId != null && previousUserId != user.id
        }
        if (userChanged) notifySessionCleared()
    }

    fun updateUserIfCurrent(expectedSession: LinkedAccountSession, user: LinkedAccountUser): Boolean =
        synchronized(sessionLock) {
            val current = _session.value
            val token = current.token
            val expectedUserId = expectedSession.user?.id
            if (token.isNullOrBlank() || token != expectedSession.token ||
                current.serverUrl != expectedSession.serverUrl ||
                expectedUserId == null || current.user?.id != expectedUserId || user.id != expectedUserId
            ) {
                return@synchronized false
            }
            persistAuthLocked(token, user)
            true
        }

    private fun persistAuthLocked(token: String, user: LinkedAccountUser) {
        val encrypted = cipher.encrypt(encodeSessionJson(token, user))
        prefs.edit().apply {
            putString(KEY_ENCRYPTED_SESSION, encrypted)
            LEGACY_SESSION_KEYS.forEach { remove(it) }
        }.apply()
        _session.value = _session.value.copy(token = token, user = user)
    }

    fun getLastPushToken(): String? {
        val encrypted = prefs.getString(KEY_ENCRYPTED_FCM_TOKEN, null)?.takeIf { it.isNotBlank() }
            ?: return null
        val decrypted = cipher.decrypt(encrypted)
        if (decrypted == null) {
            prefs.edit().remove(KEY_ENCRYPTED_FCM_TOKEN).apply()
            return null
        }
        return decrypted.takeIf { it.isNotBlank() }
    }

    fun saveLastPushToken(fcmToken: String?) {
        prefs.edit().apply {
            remove(KEY_FCM_TOKEN)
            if (fcmToken.isNullOrBlank()) {
                remove(KEY_ENCRYPTED_FCM_TOKEN)
            } else {
                putString(KEY_ENCRYPTED_FCM_TOKEN, cipher.encrypt(fcmToken))
            }
        }.apply()
    }

    fun logout() {
        synchronized(sessionLock) {
            prefs.edit().apply {
                remove(KEY_ENCRYPTED_SESSION)
                remove(KEY_ENCRYPTED_FCM_TOKEN)
                LEGACY_ALL_KEYS.forEach { remove(it) }
            }.apply()
            _session.value = _session.value.copy(token = null, user = null)
        }
        notifySessionCleared()
    }

    private fun readFromPrefs(): LinkedAccountSession {
        migrateLegacyPlaintextIfNeeded()
        val serverUrl = prefs.getString(KEY_SERVER_URL, null)
            ?.takeIf { it.isNotBlank() }
            ?: LinkedAccountSession.DEFAULT_SERVER_URL
        val encrypted = prefs.getString(KEY_ENCRYPTED_SESSION, null)?.takeIf { it.isNotBlank() }
            ?: return LinkedAccountSession(serverUrl = serverUrl, token = null, user = null)
        val decrypted = cipher.decrypt(encrypted)
        val parsed = decrypted?.let { raw -> runCatching { decodeSessionJson(raw) }.getOrNull() }
        if (parsed == null) {
            prefs.edit().remove(KEY_ENCRYPTED_SESSION).apply()
            return LinkedAccountSession(serverUrl = serverUrl, token = null, user = null)
        }
        return LinkedAccountSession(serverUrl = serverUrl, token = parsed.first, user = parsed.second)
    }

    private fun migrateLegacyPlaintextIfNeeded() {
        val shouldMigrateSession = !prefs.contains(KEY_ENCRYPTED_SESSION) && prefs.contains(KEY_TOKEN)
        val legacyFcmToken = prefs.getString(KEY_FCM_TOKEN, null)?.takeIf { it.isNotBlank() }
        val shouldMigrateFcm = !prefs.contains(KEY_ENCRYPTED_FCM_TOKEN) && legacyFcmToken != null
        if (!shouldMigrateSession && !shouldMigrateFcm) return

        val editor = prefs.edit()
        if (shouldMigrateSession) {
            val token = prefs.getString(KEY_TOKEN, null)?.takeIf { it.isNotBlank() }
            if (token != null) {
                val userId = prefs.getLong(KEY_USER_ID, -1L)
                val email = prefs.getString(KEY_EMAIL, null)
                val displayName = prefs.getString(KEY_DISPLAY_NAME, null)
                val user = if (userId > 0L && !email.isNullOrBlank() && !displayName.isNullOrBlank()) {
                    LinkedAccountUser(
                        id = userId,
                        email = email,
                        displayName = displayName,
                        authProvider = prefs.getString(KEY_AUTH_PROVIDER, "local").orEmpty().ifBlank { "local" },
                        avatarUrl = prefs.getString(KEY_AVATAR_URL, "").orEmpty(),
                        personalProfile = PersonalProfile(
                            phoneNumber = prefs.getString(KEY_PHONE_NUMBER, "").orEmpty(),
                            schoolName = prefs.getString(KEY_SCHOOL_NAME, "").orEmpty(),
                            studentId = prefs.getString(KEY_STUDENT_ID, "").orEmpty(),
                            bio = prefs.getString(KEY_BIO, "").orEmpty(),
                        ),
                        bankProfile = BankProfile(
                            bankBin = prefs.getString(KEY_BANK_BIN, "").orEmpty(),
                            bankName = prefs.getString(KEY_BANK_NAME, "").orEmpty(),
                            accountNumber = prefs.getString(KEY_ACCOUNT_NUMBER, "").orEmpty(),
                            accountName = prefs.getString(KEY_ACCOUNT_NAME, "").orEmpty(),
                        ),
                    )
                } else {
                    null
                }
                editor.putString(KEY_ENCRYPTED_SESSION, cipher.encrypt(encodeSessionJson(token, user)))
            }
            LEGACY_ALL_KEYS.forEach { editor.remove(it) }
        }
        if (shouldMigrateFcm) {
            editor.putString(KEY_ENCRYPTED_FCM_TOKEN, cipher.encrypt(legacyFcmToken))
            editor.remove(KEY_FCM_TOKEN)
        }
        editor.apply()
    }

    private fun encodeSessionJson(token: String, user: LinkedAccountUser?): String = JSONObject().apply {
        put(JSON_TOKEN, token)
        if (user != null) {
            put(
                JSON_USER,
                JSONObject().apply {
                    put(JSON_USER_ID, user.id)
                    put(JSON_EMAIL, user.email)
                    put(JSON_DISPLAY_NAME, user.displayName)
                    put(JSON_AUTH_PROVIDER, user.authProvider)
                    put(JSON_AVATAR_URL, user.avatarUrl)
                    put(JSON_PHONE_NUMBER, user.personalProfile.phoneNumber)
                    put(JSON_SCHOOL_NAME, user.personalProfile.schoolName)
                    put(JSON_STUDENT_ID, user.personalProfile.studentId)
                    put(JSON_BIO, user.personalProfile.bio)
                    put(JSON_BANK_BIN, user.bankProfile.bankBin)
                    put(JSON_BANK_NAME, user.bankProfile.bankName)
                    put(JSON_ACCOUNT_NUMBER, user.bankProfile.accountNumber)
                    put(JSON_ACCOUNT_NAME, user.bankProfile.accountName)
                },
            )
        }
    }.toString()

    private fun decodeSessionJson(raw: String): Pair<String, LinkedAccountUser?>? {
        val obj = JSONObject(raw)
        val token = obj.optString(JSON_TOKEN).takeIf { it.isNotBlank() } ?: return null
        val userObj = obj.optJSONObject(JSON_USER)
        val user = if (userObj != null) {
            val userId = userObj.optLong(JSON_USER_ID, -1L)
            val email = userObj.optString(JSON_EMAIL)
            val displayName = userObj.optString(JSON_DISPLAY_NAME)
            if (userId > 0L && email.isNotBlank() && displayName.isNotBlank()) {
                LinkedAccountUser(
                    id = userId,
                    email = email,
                    displayName = displayName,
                    authProvider = userObj.optString(JSON_AUTH_PROVIDER, "local").ifBlank { "local" },
                    avatarUrl = userObj.optString(JSON_AVATAR_URL),
                    personalProfile = PersonalProfile(
                        phoneNumber = userObj.optString(JSON_PHONE_NUMBER),
                        schoolName = userObj.optString(JSON_SCHOOL_NAME),
                        studentId = userObj.optString(JSON_STUDENT_ID),
                        bio = userObj.optString(JSON_BIO),
                    ),
                    bankProfile = BankProfile(
                        bankBin = userObj.optString(JSON_BANK_BIN),
                        bankName = userObj.optString(JSON_BANK_NAME),
                        accountNumber = userObj.optString(JSON_ACCOUNT_NUMBER),
                        accountName = userObj.optString(JSON_ACCOUNT_NAME),
                    ),
                )
            } else {
                null
            }
        } else {
            null
        }
        return token to user
    }

    companion object {
        private const val PREFS_NAME = "student_wallet_group_sync"
        private const val KEY_SERVER_URL = "server_url"
        private const val KEY_ENCRYPTED_SESSION = "encrypted_session_v1"
        private const val KEY_ENCRYPTED_FCM_TOKEN = "encrypted_fcm_token_v1"

        private const val KEY_TOKEN = "auth_token"
        private const val KEY_USER_ID = "user_id"
        private const val KEY_EMAIL = "user_email"
        private const val KEY_DISPLAY_NAME = "display_name"
        private const val KEY_AUTH_PROVIDER = "auth_provider"
        private const val KEY_AVATAR_URL = "avatar_url"
        private const val KEY_PHONE_NUMBER = "phone_number"
        private const val KEY_SCHOOL_NAME = "school_name"
        private const val KEY_STUDENT_ID = "student_id"
        private const val KEY_BIO = "bio"
        private const val KEY_BANK_BIN = "bank_bin"
        private const val KEY_BANK_NAME = "bank_name"
        private const val KEY_ACCOUNT_NUMBER = "account_number"
        private const val KEY_ACCOUNT_NAME = "account_name"
        private const val KEY_FCM_TOKEN = "fcm_token"

        private const val JSON_TOKEN = "token"
        private const val JSON_USER = "user"
        private const val JSON_USER_ID = "id"
        private const val JSON_EMAIL = "email"
        private const val JSON_DISPLAY_NAME = "displayName"
        private const val JSON_AUTH_PROVIDER = "authProvider"
        private const val JSON_AVATAR_URL = "avatarUrl"
        private const val JSON_PHONE_NUMBER = "phoneNumber"
        private const val JSON_SCHOOL_NAME = "schoolName"
        private const val JSON_STUDENT_ID = "studentId"
        private const val JSON_BIO = "bio"
        private const val JSON_BANK_BIN = "bankBin"
        private const val JSON_BANK_NAME = "bankName"
        private const val JSON_ACCOUNT_NUMBER = "accountNumber"
        private const val JSON_ACCOUNT_NAME = "accountName"

        private val LEGACY_SESSION_KEYS = listOf(
            KEY_TOKEN,
            KEY_USER_ID,
            KEY_EMAIL,
            KEY_DISPLAY_NAME,
            KEY_AUTH_PROVIDER,
            KEY_AVATAR_URL,
            KEY_PHONE_NUMBER,
            KEY_SCHOOL_NAME,
            KEY_STUDENT_ID,
            KEY_BIO,
            KEY_BANK_BIN,
            KEY_BANK_NAME,
            KEY_ACCOUNT_NUMBER,
            KEY_ACCOUNT_NAME,
        )

        private val LEGACY_ALL_KEYS = LEGACY_SESSION_KEYS + KEY_FCM_TOKEN

        fun normalizeServerUrl(raw: String, allowCleartext: Boolean = false): String {
            val trimmed = raw.trim().trimEnd('/')
            if (trimmed.isEmpty()) return LinkedAccountSession.DEFAULT_SERVER_URL
            if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
                return trimmed
            }
            val useHttp = allowCleartext && isLocalOrLanHost(trimmed)
            return if (useHttp) "http://$trimmed" else "https://$trimmed"
        }

        fun requireAllowedServerUrl(raw: String, allowCleartext: Boolean): String {
            val normalized = normalizeServerUrl(raw, allowCleartext)
            val isHttps = normalized.startsWith("https://", ignoreCase = true)
            val isHttp = normalized.startsWith("http://", ignoreCase = true)
            require(isHttps || (allowCleartext && isHttp)) {
                "Kết nối máy chủ ở bản phát hành bắt buộc sử dụng HTTPS."
            }
            return normalized
        }

        private fun isLocalOrLanHost(hostPort: String): Boolean {
            val host = hostPort
                .substringBefore('/')
                .substringBefore('?')
                .substringBefore('#')
                .substringBefore(':')
                .lowercase()
            if (host == "localhost" || host == "127.0.0.1" || host == "10.0.2.2") return true
            val parts = host.split('.')
            if (parts.size != 4) return false
            val octets = parts.map { it.toIntOrNull() ?: return false }
            if (octets.any { it !in 0..255 }) return false
            return octets[0] == 10 ||
                (octets[0] == 192 && octets[1] == 168) ||
                (octets[0] == 172 && octets[1] in 16..31)
        }
    }
}
