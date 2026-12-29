package com.example.student_wallet.core.account

import com.example.student_wallet.core.domain.payment.VietQrBuilder
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

data class BankProfile(
    val bankBin: String = "",
    val bankName: String = "",
    val accountNumber: String = "",
    val accountName: String = "",
) {
    val isConfigured: Boolean
        get() = VietQrBuilder.isValidBankBin(bankBin) && VietQrBuilder.isValidAccountNumber(accountNumber)
}

data class PersonalProfile(
    val phoneNumber: String = "",
    val schoolName: String = "",
    val studentId: String = "",
    val bio: String = "",
) {
    val hasAnyInfo: Boolean
        get() = phoneNumber.isNotBlank() || schoolName.isNotBlank() || studentId.isNotBlank() || bio.isNotBlank()
}

data class LinkedAccountUser(
    val id: Long,
    val email: String,
    val displayName: String,
    val bankProfile: BankProfile = BankProfile(),
    val personalProfile: PersonalProfile = PersonalProfile(),
    val authProvider: String = "local",
    val avatarUrl: String = "",
)

data class LinkedAccountSession(
    val serverUrl: String = DEFAULT_SERVER_URL,
    val token: String? = null,
    val user: LinkedAccountUser? = null,
) {
    val isLoggedIn: Boolean get() = !token.isNullOrBlank() && user != null

    companion object {
        const val DEFAULT_SERVER_URL = "http://10.0.2.2:3000"
    }
}

data class ServerAuthConfig(
    val googleOidcEnabled: Boolean = false,
    val googleWebClientId: String = "",
    val fcmEnabled: Boolean = false,
)

data class AccountAuthResponse(
    val token: String,
    val user: LinkedAccountUser,
)

data class AccountPushEvent(
    val groupId: Long,
    val eventType: String,
    val title: String,
    val body: String,
    val pushId: String = "",
    val receivedAt: Long = System.currentTimeMillis(),
)

data class AccountPushStatus(
    val fcmConfigured: Boolean = false,
    val registeredFcmDevices: Int = 0,
    val liveStreamsConnected: Int = 0,
)

data class AccountTestPushResult(
    val ok: Boolean,
    val detail: String,
    val deliveredTokens: Int = 0,
    val deliveredLiveStreams: Int = 0,
)

data class LinkedNotificationItem(
    val id: Long,
    val groupId: Long?,
    val eventType: String,
    val title: String,
    val body: String,
    val deliveryStatus: String,
    val createdAt: Long,
    val readAt: Long?,
) {
    val isUnread: Boolean get() = readAt == null
}

data class LinkedNotificationInbox(
    val notifications: List<LinkedNotificationItem> = emptyList(),
    val unreadCount: Int = 0,
    val nextCursor: String? = null,
)

/**
 * In-process event bus triggered by FCM Remote Push so open linked group screens auto-refresh immediately.
 */
object AccountPushEventBus {
    private const val MAX_SEEN_EVENT_IDS = 64
    private val _events = MutableSharedFlow<AccountPushEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<AccountPushEvent> = _events.asSharedFlow()
    private val seenEventIds = LinkedHashSet<String>()

    fun emit(event: AccountPushEvent) {
        val id = event.pushId.trim()
        if (id.isNotEmpty()) {
            synchronized(seenEventIds) {
                if (!seenEventIds.add(id)) return
                while (seenEventIds.size > MAX_SEEN_EVENT_IDS) {
                    val iterator = seenEventIds.iterator()
                    if (iterator.hasNext()) {
                        iterator.next()
                        iterator.remove()
                    }
                }
            }
        }
        _events.tryEmit(event)
    }

    internal fun clearSeenForTesting() {
        synchronized(seenEventIds) {
            seenEventIds.clear()
        }
    }
}
