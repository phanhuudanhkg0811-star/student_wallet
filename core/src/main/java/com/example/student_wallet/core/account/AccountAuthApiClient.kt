package com.example.student_wallet.core.account

import com.example.student_wallet.core.network.WalletHttpClient
import com.example.student_wallet.core.network.WalletHttpException
import java.io.IOException
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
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
    private val allowCleartext: Boolean = false,
) {

    private val httpClient = WalletHttpClient(allowCleartext = allowCleartext)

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

    suspend fun getNotifications(
        serverUrl: String,
        token: String,
        limit: Int = 30,
        cursor: String? = null,
    ): LinkedNotificationInbox = withContext(ioDispatcher) {
        val clamped = limit.coerceIn(1, 50)
        val trimmedCursor = cursor?.trim()?.takeIf { it.isNotEmpty() }
        val path = buildString {
            append("/api/auth/me/notifications?limit=")
            append(clamped)
            if (trimmedCursor != null) {
                append("&cursor=")
                append(URLEncoder.encode(trimmedCursor, StandardCharsets.UTF_8.name()))
            }
        }
        val obj = requestJson(serverUrl, "GET", path, token = token)
        val arr = obj.optJSONArray("notifications")
        val items = buildList {
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val row = arr.optJSONObject(i) ?: continue
                    add(
                        LinkedNotificationItem(
                            id = row.getLong("id"),
                            groupId = if (row.isNull("groupId")) null else row.optLong("groupId"),
                            eventType = row.optString("eventType"),
                            title = row.optString("title"),
                            body = row.optString("body"),
                            deliveryStatus = row.optString("deliveryStatus"),
                            createdAt = row.optLong("createdAt"),
                            readAt = if (row.isNull("readAt")) null else row.optLong("readAt"),
                        ),
                    )
                }
            }
        }
        val nextCursor = if (!obj.has("nextCursor") || obj.isNull("nextCursor")) {
            null
        } else {
            obj.optString("nextCursor").trim().takeIf { it.isNotEmpty() }
        }
        LinkedNotificationInbox(
            notifications = items,
            unreadCount = obj.optInt("unreadCount"),
            nextCursor = nextCursor,
        )
    }

    suspend fun markNotificationsRead(
        serverUrl: String,
        token: String,
        notificationIds: List<Long>? = null,
    ): Int = withContext(ioDispatcher) {
        if (notificationIds != null && notificationIds.isEmpty()) return@withContext 0
        val body = JSONObject().apply {
            if (notificationIds != null) {
                put("notificationIds", org.json.JSONArray(notificationIds))
            }
        }
        val obj = requestJson(serverUrl, "POST", "/api/auth/me/notifications/read", token = token, body = body)
        obj.optInt("unreadCount")
    }

    private fun requestJson(
        serverUrl: String,
        method: String,
        path: String,
        token: String? = null,
        body: JSONObject? = null,
    ): JSONObject = try {
        httpClient.requestJson(serverUrl, method, path, token, body)
    } catch (e: WalletHttpException) {
        throw AccountApiException(e.statusCode, e.message ?: "Server error")
    }

    companion object {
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
