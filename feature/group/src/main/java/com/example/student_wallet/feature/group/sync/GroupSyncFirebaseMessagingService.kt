package com.example.student_wallet.feature.group.sync

import com.example.student_wallet.core.account.AccountPushEvent
import com.example.student_wallet.core.account.AccountPushEventBus
import com.example.student_wallet.core.account.AccountPushManager
import com.example.student_wallet.core.account.AccountSessionStore
import com.example.student_wallet.feature.group.R
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.core.context.GlobalContext

/**
 * Receives Firebase Cloud Messaging (FCM) Remote Push notifications for Linked Online Groups.
 */
class GroupSyncFirebaseMessagingService : FirebaseMessagingService() {

    @Deprecated("Overrides FirebaseMessagingService.onNewToken")
    override fun onNewToken(token: String) {
        super.onNewToken(token)
        val pushManager = resolvePushManager() ?: return
        runBlocking(Dispatchers.IO) {
            withTimeoutOrNull(TOKEN_SYNC_TIMEOUT_MS) {
                pushManager.syncRefreshedToken(token)
            }
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val event = presentGroupPush(
            isLoggedIn = resolveSessionStore()?.session?.value?.isLoggedIn == true,
            data = message.data,
            title = getString(R.string.group_sync_push_activity_title),
            body = getString(R.string.group_sync_push_activity_body),
            receivedAt = System.currentTimeMillis(),
        ) ?: return

        resolvePushManager()?.showSystemNotification(
            title = event.title,
            body = event.body,
            groupId = event.groupId,
            pushId = event.pushId,
            channelName = getString(R.string.group_sync_push_channel_name),
            channelDescription = getString(R.string.group_sync_push_channel_desc),
        )
        AccountPushEventBus.emit(event)
    }

    private fun resolvePushManager(): AccountPushManager? = runCatching {
        GlobalContext.getOrNull()?.get<AccountPushManager>()
    }.getOrNull()

    private fun resolveSessionStore(): AccountSessionStore? = runCatching {
        GlobalContext.getOrNull()?.get<AccountSessionStore>()
    }.getOrNull()

    private companion object {
        const val TOKEN_SYNC_TIMEOUT_MS = 10_000L
    }
}

internal fun presentGroupPush(
    isLoggedIn: Boolean,
    data: Map<String, String>,
    title: String,
    body: String,
    receivedAt: Long,
): AccountPushEvent? {
    if (!isLoggedIn) return null

    // A legacy payload may belong to a different account on this device.
    return AccountPushEvent(
        groupId = -1L,
        eventType = "GROUP_ACTIVITY",
        title = title,
        body = body,
        pushId = data["pushId"].orEmpty(),
        receivedAt = receivedAt,
    )
}
