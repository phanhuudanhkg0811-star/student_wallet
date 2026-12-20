package com.example.student_wallet.feature.group.sync

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Persists the optional Online Linked Groups session (server URL, JWT, user & VietQR profile). */
class GroupSyncSessionStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _session = MutableStateFlow(readFromPrefs())
    val session: StateFlow<LinkedSession> = _session.asStateFlow()

    fun saveServerUrl(url: String) {
        val cleaned = normalizeServerUrl(url)
        prefs.edit().putString(KEY_SERVER_URL, cleaned).apply()
        _session.value = _session.value.copy(serverUrl = cleaned)
    }

    fun saveAuth(token: String, user: LinkedUser) {
        prefs.edit()
            .putString(KEY_TOKEN, token)
            .putLong(KEY_USER_ID, user.id)
            .putString(KEY_EMAIL, user.email)
            .putString(KEY_DISPLAY_NAME, user.displayName)
            .putString(KEY_AUTH_PROVIDER, user.authProvider)
            .putString(KEY_AVATAR_URL, user.avatarUrl)
            .putString(KEY_BANK_BIN, user.bankProfile.bankBin)
            .putString(KEY_BANK_NAME, user.bankProfile.bankName)
            .putString(KEY_ACCOUNT_NUMBER, user.bankProfile.accountNumber)
            .putString(KEY_ACCOUNT_NAME, user.bankProfile.accountName)
            .apply()
        _session.value = _session.value.copy(token = token, user = user)
    }

    fun getLastPushToken(): String? = prefs.getString(KEY_FCM_TOKEN, null)?.takeIf { it.isNotBlank() }

    fun saveLastPushToken(fcmToken: String?) {
        prefs.edit().apply {
            if (fcmToken.isNullOrBlank()) remove(KEY_FCM_TOKEN) else putString(KEY_FCM_TOKEN, fcmToken)
        }.apply()
    }

    fun updateUser(user: LinkedUser) {
        val currentToken = _session.value.token ?: return
        saveAuth(currentToken, user)
    }

    fun logout() {
        prefs.edit()
            .remove(KEY_TOKEN)
            .remove(KEY_USER_ID)
            .remove(KEY_EMAIL)
            .remove(KEY_DISPLAY_NAME)
            .remove(KEY_AUTH_PROVIDER)
            .remove(KEY_AVATAR_URL)
            .remove(KEY_BANK_BIN)
            .remove(KEY_BANK_NAME)
            .remove(KEY_ACCOUNT_NUMBER)
            .remove(KEY_ACCOUNT_NAME)
            .remove(KEY_FCM_TOKEN)
            .apply()
        _session.value = _session.value.copy(token = null, user = null)
    }

    private fun readFromPrefs(): LinkedSession {
        val serverUrl = prefs.getString(KEY_SERVER_URL, null)
            ?.takeIf { it.isNotBlank() }
            ?: LinkedSession.DEFAULT_SERVER_URL
        val token = prefs.getString(KEY_TOKEN, null)?.takeIf { it.isNotBlank() }
        val userId = prefs.getLong(KEY_USER_ID, -1L)
        val email = prefs.getString(KEY_EMAIL, null)
        val displayName = prefs.getString(KEY_DISPLAY_NAME, null)
        val user = if (token != null && userId > 0L && !email.isNullOrBlank() && !displayName.isNullOrBlank()) {
            LinkedUser(
                id = userId,
                email = email,
                displayName = displayName,
                authProvider = prefs.getString(KEY_AUTH_PROVIDER, "local").orEmpty().ifBlank { "local" },
                avatarUrl = prefs.getString(KEY_AVATAR_URL, "").orEmpty(),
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
        return LinkedSession(serverUrl = serverUrl, token = token, user = user)
    }

    companion object {
        private const val PREFS_NAME = "student_wallet_group_sync"
        private const val KEY_SERVER_URL = "server_url"
        private const val KEY_TOKEN = "auth_token"
        private const val KEY_USER_ID = "user_id"
        private const val KEY_EMAIL = "user_email"
        private const val KEY_DISPLAY_NAME = "display_name"
        private const val KEY_AUTH_PROVIDER = "auth_provider"
        private const val KEY_AVATAR_URL = "avatar_url"
        private const val KEY_BANK_BIN = "bank_bin"
        private const val KEY_BANK_NAME = "bank_name"
        private const val KEY_ACCOUNT_NUMBER = "account_number"
        private const val KEY_ACCOUNT_NAME = "account_name"
        private const val KEY_FCM_TOKEN = "fcm_token"

        fun normalizeServerUrl(raw: String): String {
            val trimmed = raw.trim().trimEnd('/')
            if (trimmed.isEmpty()) return LinkedSession.DEFAULT_SERVER_URL
            return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
                trimmed
            } else {
                "http://$trimmed"
            }
        }
    }
}
