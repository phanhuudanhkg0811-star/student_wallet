package com.example.student_wallet.core.account

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Single source of truth for the optional Linked Account session, personal profile, and VietQR bank profile.
 * Shared across Settings (`:feature:security`) and Linked Groups (`:feature:group`).
 */
class AccountSessionStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _session = MutableStateFlow(readFromPrefs())
    val session: StateFlow<LinkedAccountSession> = _session.asStateFlow()

    fun saveServerUrl(url: String) {
        val cleaned = normalizeServerUrl(url)
        prefs.edit().putString(KEY_SERVER_URL, cleaned).apply()
        _session.value = _session.value.copy(serverUrl = cleaned)
    }

    fun saveAuth(token: String, user: LinkedAccountUser) {
        prefs.edit()
            .putString(KEY_TOKEN, token)
            .putLong(KEY_USER_ID, user.id)
            .putString(KEY_EMAIL, user.email)
            .putString(KEY_DISPLAY_NAME, user.displayName)
            .putString(KEY_AUTH_PROVIDER, user.authProvider)
            .putString(KEY_AVATAR_URL, user.avatarUrl)
            .putString(KEY_PHONE_NUMBER, user.personalProfile.phoneNumber)
            .putString(KEY_SCHOOL_NAME, user.personalProfile.schoolName)
            .putString(KEY_STUDENT_ID, user.personalProfile.studentId)
            .putString(KEY_BIO, user.personalProfile.bio)
            .putString(KEY_BANK_BIN, user.bankProfile.bankBin)
            .putString(KEY_BANK_NAME, user.bankProfile.bankName)
            .putString(KEY_ACCOUNT_NUMBER, user.bankProfile.accountNumber)
            .putString(KEY_ACCOUNT_NAME, user.bankProfile.accountName)
            .apply()
        _session.value = _session.value.copy(token = token, user = user)
    }

    fun updateUser(user: LinkedAccountUser) {
        val currentToken = _session.value.token ?: return
        saveAuth(currentToken, user)
    }

    fun getLastPushToken(): String? = prefs.getString(KEY_FCM_TOKEN, null)?.takeIf { it.isNotBlank() }

    fun saveLastPushToken(fcmToken: String?) {
        prefs.edit().apply {
            if (fcmToken.isNullOrBlank()) remove(KEY_FCM_TOKEN) else putString(KEY_FCM_TOKEN, fcmToken)
        }.apply()
    }

    fun logout() {
        prefs.edit()
            .remove(KEY_TOKEN)
            .remove(KEY_USER_ID)
            .remove(KEY_EMAIL)
            .remove(KEY_DISPLAY_NAME)
            .remove(KEY_AUTH_PROVIDER)
            .remove(KEY_AVATAR_URL)
            .remove(KEY_PHONE_NUMBER)
            .remove(KEY_SCHOOL_NAME)
            .remove(KEY_STUDENT_ID)
            .remove(KEY_BIO)
            .remove(KEY_BANK_BIN)
            .remove(KEY_BANK_NAME)
            .remove(KEY_ACCOUNT_NUMBER)
            .remove(KEY_ACCOUNT_NAME)
            .remove(KEY_FCM_TOKEN)
            .apply()
        _session.value = _session.value.copy(token = null, user = null)
    }

    private fun readFromPrefs(): LinkedAccountSession {
        val serverUrl = prefs.getString(KEY_SERVER_URL, null)
            ?.takeIf { it.isNotBlank() }
            ?: LinkedAccountSession.DEFAULT_SERVER_URL
        val token = prefs.getString(KEY_TOKEN, null)?.takeIf { it.isNotBlank() }
        val userId = prefs.getLong(KEY_USER_ID, -1L)
        val email = prefs.getString(KEY_EMAIL, null)
        val displayName = prefs.getString(KEY_DISPLAY_NAME, null)
        val user = if (token != null && userId > 0L && !email.isNullOrBlank() && !displayName.isNullOrBlank()) {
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
        return LinkedAccountSession(serverUrl = serverUrl, token = token, user = user)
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
        private const val KEY_PHONE_NUMBER = "phone_number"
        private const val KEY_SCHOOL_NAME = "school_name"
        private const val KEY_STUDENT_ID = "student_id"
        private const val KEY_BIO = "bio"
        private const val KEY_BANK_BIN = "bank_bin"
        private const val KEY_BANK_NAME = "bank_name"
        private const val KEY_ACCOUNT_NUMBER = "account_number"
        private const val KEY_ACCOUNT_NAME = "account_name"
        private const val KEY_FCM_TOKEN = "fcm_token"

        fun normalizeServerUrl(raw: String): String {
            val trimmed = raw.trim().trimEnd('/')
            if (trimmed.isEmpty()) return LinkedAccountSession.DEFAULT_SERVER_URL
            return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
                trimmed
            } else {
                "http://$trimmed"
            }
        }
    }
}
