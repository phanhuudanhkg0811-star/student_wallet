package com.example.student_wallet.feature.group.sync

import com.example.student_wallet.core.account.AccountPushEvent
import com.example.student_wallet.core.account.AccountPushEventBus
import com.example.student_wallet.core.account.AccountPushManager
import com.example.student_wallet.feature.group.R
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.koin.core.context.GlobalContext

/**
 * Receives Firebase Cloud Messaging (FCM) Remote Push notifications for Linked Online Groups.
 */
class GroupSyncFirebaseMessagingService : FirebaseMessagingService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Deprecated("Overrides FirebaseMessagingService.onNewToken")
    override fun onNewToken(token: String) {
        super.onNewToken(token)
        val pushManager = resolvePushManager() ?: return
        serviceScope.launch {
            pushManager.syncRefreshedToken(token)
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val data = message.data
        val title = message.notification?.title
            ?: data["title"]
            ?: "Student Wallet"
        val body = message.notification?.body
            ?: data["body"]
            ?: return
        val groupId = data["groupId"]?.toLongOrNull() ?: -1L
        val eventType = data["eventType"].orEmpty()
        val pushId = data["pushId"].orEmpty()

        resolvePushManager()?.showSystemNotification(
            title = title,
            body = body,
            groupId = groupId,
            pushId = pushId,
            channelName = getString(R.string.group_sync_push_channel_name),
            channelDescription = getString(R.string.group_sync_push_channel_desc),
        )
        AccountPushEventBus.emit(
            AccountPushEvent(
                groupId = groupId,
                eventType = eventType,
                title = title,
                body = body,
                pushId = pushId,
            ),
        )
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun resolvePushManager(): AccountPushManager? = runCatching {
        GlobalContext.getOrNull()?.get<AccountPushManager>()
    }.getOrNull()
}
