package com.example.student_wallet.core.account

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

class AccountApiException(
    val statusCode: Int,
    override val message: String,
) : IOException(message)

/**
 * Shared REST client for Account Authentication (Google OpenID Connect + Email),
 * Personal Profile, VietQR Payout Profile, and FCM Push Token management.
 */
class AccountAuthApiClient(
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

    suspend fun checkHealth(serverUrl: String): Boolean = withContext(ioDispatcher) {
        val obj = requestJson(serverUrl, "GET", "/health")
        obj.optString("status") == "ok"
    }

    suspend fun getAuthConfig(serverUrl: String): ServerAuthConfig = withContext(ioDispatcher) {
        val obj = requestJson(serverUrl, "GET", "/api/auth/config")
        parseAuthConfig(obj)
    }

    suspend fun loginWithGoogle(
        serverUrl: String,
        idToken: String,
    ): AccountAuthResponse = withContext(ioDispatcher) {
        val body = JSONObject().apply {
            put("idToken", idToken.trim())
        }
        val obj = requestJson(serverUrl, "POST", "/api/auth/google", body = body)
        AccountAuthResponse(
            token = obj.getString("token"),
            user = parseUser(obj.getJSONObject("user")),
        )
    }

    suspend fun register(
        serverUrl: String,
        email: String,
        password: String,
        displayName: String,
        personalProfile: PersonalProfile = PersonalProfile(),
        bankProfile: BankProfile = BankProfile(),
    ): AccountAuthResponse = withContext(ioDispatcher) {
        val body = JSONObject().apply {
            put("email", email.trim())
            put("password", password)
            put("displayName", displayName.trim())
            put("phoneNumber", personalProfile.phoneNumber.trim())
            put("schoolName", personalProfile.schoolName.trim())
            put("studentId", personalProfile.studentId.trim())
            put("bio", personalProfile.bio.trim())
            put("bankBin", bankProfile.bankBin.trim())
            put("bankName", bankProfile.bankName.trim())
            put("accountNumber", bankProfile.accountNumber.trim())
            put("accountName", bankProfile.accountName.trim())
        }
        val obj = requestJson(serverUrl, "POST", "/api/auth/register", body = body)
        AccountAuthResponse(
            token = obj.getString("token"),
            user = parseUser(obj.getJSONObject("user")),
        )
    }

    suspend fun login(
        serverUrl: String,
        email: String,
        password: String,
    ): AccountAuthResponse = withContext(ioDispatcher) {
        val body = JSONObject().apply {
            put("email", email.trim())
            put("password", password)
        }
        val obj = requestJson(serverUrl, "POST", "/api/auth/login", body = body)
        AccountAuthResponse(
            token = obj.getString("token"),
            user = parseUser(obj.getJSONObject("user")),
        )
    }

    suspend fun fetchMe(
        serverUrl: String,
        token: String,
    ): LinkedAccountUser = withContext(ioDispatcher) {
        val obj = requestJson(serverUrl, "GET", "/api/auth/me", token = token)
        parseUser(obj.getJSONObject("user"))
    }

    suspend fun updateProfile(
        serverUrl: String,
        token: String,
        displayName: String,
        personalProfile: PersonalProfile,
        bankProfile: BankProfile,
    ): LinkedAccountUser = withContext(ioDispatcher) {
        val body = JSONObject().apply {
            put("displayName", displayName.trim())
            put("phoneNumber", personalProfile.phoneNumber.trim())
            put("schoolName", personalProfile.schoolName.trim())
            put("studentId", personalProfile.studentId.trim())
            put("bio", personalProfile.bio.trim())
            put("bankBin", bankProfile.bankBin.trim())
            put("bankName", bankProfile.bankName.trim())
            put("accountNumber", bankProfile.accountNumber.trim())
            put("accountName", bankProfile.accountName.trim())
        }
        val obj = requestJson(serverUrl, "PUT", "/api/auth/me/profile", token = token, body = body)
        parseUser(obj.getJSONObject("user"))
    }

    suspend fun registerPushToken(
        serverUrl: String,
        token: String,
        fcmToken: String,
        deviceLabel: String = "",
    ) = withContext(ioDispatcher) {
        val body = JSONObject().apply {
            put("fcmToken", fcmToken.trim())
            put("platform", "android")
            put("deviceLabel", deviceLabel.trim())
        }
        requestJson(serverUrl, "POST", "/api/auth/me/push-token", token = token, body = body)
    }

    suspend fun unregisterPushToken(
        serverUrl: String,
        token: String,
        fcmToken: String,
    ) = withContext(ioDispatcher) {
        val body = JSONObject().apply {
            put("fcmToken", fcmToken.trim())
        }
        requestJson(serverUrl, "DELETE", "/api/auth/me/push-token", token = token, body = body)
    }

    suspend fun getPushStatus(
        serverUrl: String,
        token: String,
    ): AccountPushStatus = withContext(ioDispatcher) {
        val obj = requestJson(serverUrl, "GET", "/api/auth/me/push-status", token = token)
        AccountPushStatus(
            fcmConfigured = obj.optBoolean("fcmConfigured"),
            registeredFcmDevices = obj.optInt("registeredFcmDevices"),
            liveStreamsConnected = obj.optInt("liveStreamsConnected"),
        )
    }

    suspend fun sendTestPush(
        serverUrl: String,
        token: String,
    ): AccountTestPushResult = withContext(ioDispatcher) {
        val obj = requestJson(serverUrl, "POST", "/api/auth/me/test-push", token = token, body = JSONObject())
        val notice = obj.optJSONObject("pushNotice")
        AccountTestPushResult(
            ok = obj.optBoolean("ok"),
            detail = notice?.optString("detail").orEmpty().ifBlank { "Đã gửi yêu cầu thông báo thử." },
            deliveredTokens = notice?.optInt("deliveredTokens") ?: 0,
            deliveredLiveStreams = notice?.optInt("deliveredLiveStreams") ?: 0,
        )
    }

    private fun requestJson(
        serverUrl: String,
        method: String,
        path: String,
        token: String? = null,
        body: JSONObject? = null,
    ): JSONObject {
        val base = AccountSessionStore.normalizeServerUrl(serverUrl)
        val connection = (URL("$base$path").openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("Accept", "application/json")
            if (!token.isNullOrBlank()) {
                setRequestProperty("Authorization", "Bearer $token")
            }
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            }
        }
        try {
            if (body != null) {
                connection.outputStream.bufferedWriter(Charsets.UTF_8).use { writer ->
                    writer.write(body.toString())
                }
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val raw = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            val json = runCatching { JSONObject(raw) }.getOrNull()
            if (code !in 200..299) {
                val msg = json?.optString("error")?.takeIf { it.isNotBlank() }
                    ?: "Server error ($code)"
                throw AccountApiException(code, msg)
            }
            return json ?: JSONObject()
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val READ_TIMEOUT_MS = 15_000

        fun parseAuthConfig(obj: JSONObject): ServerAuthConfig = ServerAuthConfig(
            googleOidcEnabled = obj.optBoolean("googleOidcEnabled"),
            googleWebClientId = obj.optString("googleWebClientId"),
            fcmEnabled = obj.optBoolean("fcmEnabled"),
        )

        fun parseBankProfile(obj: JSONObject?): BankProfile {
            if (obj == null) return BankProfile()
            return BankProfile(
                bankBin = obj.optString("bankBin"),
                bankName = obj.optString("bankName"),
                accountNumber = obj.optString("accountNumber"),
                accountName = obj.optString("accountName"),
            )
        }

        fun parsePersonalProfile(obj: JSONObject?): PersonalProfile {
            if (obj == null) return PersonalProfile()
            return PersonalProfile(
                phoneNumber = obj.optString("phoneNumber"),
                schoolName = obj.optString("schoolName"),
                studentId = obj.optString("studentId"),
                bio = obj.optString("bio"),
            )
        }

        fun parseUser(obj: JSONObject): LinkedAccountUser = LinkedAccountUser(
            id = obj.getLong("id"),
            email = obj.getString("email"),
            displayName = obj.getString("displayName"),
            bankProfile = parseBankProfile(obj.optJSONObject("bankProfile")),
            personalProfile = parsePersonalProfile(obj.optJSONObject("personalProfile")),
            authProvider = obj.optString("authProvider", "local"),
            avatarUrl = obj.optString("avatarUrl"),
        )
    }
}
