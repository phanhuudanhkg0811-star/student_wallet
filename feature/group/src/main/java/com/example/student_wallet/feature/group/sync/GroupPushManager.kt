package com.example.student_wallet.feature.group.sync

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.student_wallet.feature.group.R
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import kotlin.coroutines.resume
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * In-process event bus triggered by [GroupSyncFirebaseMessagingService] whenever a Remote Push arrives
 * so an active Linked Groups screen refreshes immediately without manual pull-to-refresh.
 */
object GroupPushEventBus {
    private val _events = MutableSharedFlow<GroupPushEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<GroupPushEvent> = _events.asSharedFlow()

    fun emit(event: GroupPushEvent) {
        _events.tryEmit(event)
    }
}

/**
 * Manages Firebase Cloud Messaging (FCM) device token registration with the Student Wallet sync server
 * and displays high-priority Android notifications on channel [CHANNEL_ID].
 *
 * Safely degrades to a no-op when `google-services.json` is absent so offline/CI builds never crash.
 */
class GroupPushManager(
    private val context: Context,
    private val sessionStore: GroupSyncSessionStore,
    private val api: GroupSyncApiClient,
) {
    private val appContext = context.applicationContext

    fun isFirebaseConfigured(): Boolean = runCatching {
        FirebaseApp.getApps(appContext).isNotEmpty()
    }.getOrDefault(false)

    fun hasNotificationPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
    }

    /** Fetches current FCM token (if Firebase is configured) and registers it for the logged-in account. */
    suspend fun syncDevicePushToken() {
        val session = sessionStore.session.value
        val authToken = session.token ?: return
        if (!isFirebaseConfigured()) return

        val fcmToken = fetchCurrentFcmToken() ?: return
        runCatching {
            api.registerPushToken(
                serverUrl = session.serverUrl,
                token = authToken,
                fcmToken = fcmToken,
                deviceLabel = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
            )
            sessionStore.saveLastPushToken(fcmToken)
        }
    }

    /** Syncs a newly refreshed FCM token reported by [GroupSyncFirebaseMessagingService.onNewToken]. */
    suspend fun syncRefreshedToken(fcmToken: String) {
        val cleaned = fcmToken.trim()
        if (cleaned.isBlank()) return
        sessionStore.saveLastPushToken(cleaned)
        val session = sessionStore.session.value
        val authToken = session.token ?: return
        runCatching {
            api.registerPushToken(
                serverUrl = session.serverUrl,
                token = authToken,
                fcmToken = cleaned,
                deviceLabel = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
            )
        }
    }

    /** Removes the device FCM token on sign-out so the logged-out device stops receiving pushes. */
    suspend fun unregisterDevicePushToken() {
        val session = sessionStore.session.value
        val authToken = session.token ?: return
        val cached = sessionStore.getLastPushToken() ?: fetchCurrentFcmToken() ?: return
        runCatching {
            api.unregisterPushToken(
                serverUrl = session.serverUrl,
                token = authToken,
                fcmToken = cached,
            )
        }
    }

    fun showSystemNotification(
        title: String,
        body: String,
        groupId: Long,
    ) {
        if (!hasNotificationPermission()) return
        val manager = appContext.getSystemService(NotificationManager::class.java) ?: return
        ensureChannel(manager)
        if (!manager.areNotificationsEnabled()) return

        val launchIntent = appContext.packageManager
            .getLaunchIntentForPackage(appContext.packageName)
            ?.apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_LINKED_GROUP_ID, groupId)
            }

        val pendingIntent = launchIntent?.let {
            PendingIntent.getActivity(
                appContext,
                groupId.toInt(),
                it,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .apply { if (pendingIntent != null) setContentIntent(pendingIntent) }
            .build()

        val notificationId = ((groupId * 31L) + (System.currentTimeMillis() and 0xFFFF)).toInt()
        manager.notify(notificationId, notification)
    }

    private fun ensureChannel(manager: NotificationManager) {
        val existing = manager.getNotificationChannel(CHANNEL_ID)
        if (existing != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            appContext.getString(R.string.group_sync_push_channel_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = appContext.getString(R.string.group_sync_push_channel_desc)
        }
        manager.createNotificationChannel(channel)
    }

    private suspend fun fetchCurrentFcmToken(): String? {
        if (!isFirebaseConfigured()) return null
        return suspendCancellableCoroutine { cont ->
            runCatching {
                FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->
                    if (!cont.isActive) return@addOnCompleteListener
                    cont.resume(if (task.isSuccessful) task.result else null)
                }
            }.onFailure {
                if (cont.isActive) cont.resume(null)
            }
        }
    }

    companion object {
        const val CHANNEL_ID = "linked_group_push"
        const val EXTRA_LINKED_GROUP_ID = "extra_linked_group_id"
    }
}
