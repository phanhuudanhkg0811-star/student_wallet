package com.example.student_wallet.feature.group.sync

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.koin.core.context.GlobalContext

/**
 * Receives Firebase Cloud Messaging (FCM) Remote Push notifications for Linked Online Groups:
 * new members, shared expenses, incoming settlement proof to confirm, and confirmation/rejection updates.
 */
class GroupSyncFirebaseMessagingService : FirebaseMessagingService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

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

        resolvePushManager()?.showSystemNotification(
            title = title,
            body = body,
            groupId = groupId,
        )
        GroupPushEventBus.emit(
            GroupPushEvent(
                groupId = groupId,
                eventType = eventType,
                title = title,
                body = body,
            ),
        )
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun resolvePushManager(): GroupPushManager? = runCatching {
        GlobalContext.getOrNull()?.get<GroupPushManager>()
    }.getOrNull()
}
