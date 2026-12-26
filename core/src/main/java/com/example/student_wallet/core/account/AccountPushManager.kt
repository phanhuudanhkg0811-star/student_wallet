package com.example.student_wallet.core.account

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
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Shared Remote Push notification manager supporting both:
 * - Firebase Cloud Messaging (FCM) for background/killed device wake-up
 * - Live SSE Push Stream for instant real-time notifications even before Firebase keys are configured
 *
 * Deduplicates notifications by `pushId` so devices never receive duplicate alerts.
 */
internal class PushIdDeduplicator(private val maxSize: Int = 64) {
    private val seenIds = LinkedHashSet<String>()

    fun markIfNew(pushId: String): Boolean {
        val trimmed = pushId.trim()
        if (trimmed.isEmpty()) return true
        synchronized(seenIds) {
            if (!seenIds.add(trimmed)) return false
            while (seenIds.size > maxSize) {
                val iterator = seenIds.iterator()
                if (iterator.hasNext()) {
                    iterator.next()
                    iterator.remove()
                }
            }
            return true
        }
    }
}

class AccountPushManager(
    context: Context,
    private val sessionStore: AccountSessionStore,
    private val authApi: AccountAuthApiClient,
) {
    private val appContext = context.applicationContext
    private val deduplicator = PushIdDeduplicator(MAX_SEEN_PUSH_IDS)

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

    fun hasRegisteredFcmToken(): Boolean = !sessionStore.getLastPushToken().isNullOrBlank()

    suspend fun syncDevicePushToken(): Boolean {
        val session = sessionStore.session.value
        val authToken = session.token ?: return false
        if (!isFirebaseConfigured()) return false

        val fcmToken = fetchCurrentFcmToken() ?: return false
        return runCatching {
            authApi.registerPushToken(
                serverUrl = session.serverUrl,
                token = authToken,
                fcmToken = fcmToken,
                deviceLabel = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
            )
            sessionStore.saveLastPushToken(fcmToken)
            true
        }.getOrDefault(false)
    }

    suspend fun syncRefreshedToken(fcmToken: String) {
        val cleaned = fcmToken.trim()
        if (cleaned.isBlank()) return
        sessionStore.saveLastPushToken(cleaned)
        val session = sessionStore.session.value
        val authToken = session.token ?: return
        runCatching {
            authApi.registerPushToken(
                serverUrl = session.serverUrl,
                token = authToken,
                fcmToken = cleaned,
                deviceLabel = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
            )
        }
    }

    suspend fun unregisterDevicePushToken() {
        val session = sessionStore.session.value
        val authToken = session.token ?: return
        val cached = sessionStore.getLastPushToken() ?: fetchCurrentFcmToken() ?: return
        runCatching {
            authApi.unregisterPushToken(
                serverUrl = session.serverUrl,
                token = authToken,
                fcmToken = cached,
            )
        }
    }

    /**
     * Marks [pushId] as seen and returns true if this push has NOT been handled yet.
     */
    fun markPushIfNew(pushId: String): Boolean = deduplicator.markIfNew(pushId)

    fun showSystemNotification(
        title: String,
        body: String,
        groupId: Long,
        pushId: String = "",
        channelName: String = DEFAULT_CHANNEL_NAME,
        channelDescription: String = DEFAULT_CHANNEL_DESC,
    ): Boolean {
        if (!sessionStore.session.value.isLoggedIn) return false
        if (!markPushIfNew(pushId)) return false
        if (!hasNotificationPermission()) return false
        val manager = appContext.getSystemService(NotificationManager::class.java) ?: return false
        ensureChannel(manager, channelName, channelDescription)
        if (!manager.areNotificationsEnabled()) return false

        val launchIntent = appContext.packageManager
            .getLaunchIntentForPackage(appContext.packageName)
            ?.apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_LINKED_GROUP_ID, groupId)
                putExtra(EXTRA_OPEN_LINKED_TAB, true)
            }

        val pendingIntent = launchIntent?.let {
            PendingIntent.getActivity(
                appContext,
                (groupId.toInt() shl 4) xor (pushId.hashCode() and 0xF),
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
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setAutoCancel(true)
            .apply { if (pendingIntent != null) setContentIntent(pendingIntent) }
            .build()

        val notificationId = if (pushId.isNotBlank()) {
            pushId.hashCode()
        } else {
            ((groupId * 31L) + (System.currentTimeMillis() and 0xFFFF)).toInt()
        }
        manager.notify(notificationId, notification)
        return true
    }

    private fun ensureChannel(
        manager: NotificationManager,
        channelName: String,
        channelDescription: String,
    ) {
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            channelName,
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = channelDescription
            enableVibration(true)
        }
        manager.createNotificationChannel(channel)
    }

    private suspend fun fetchCurrentFcmToken(): String? {
        if (!isFirebaseConfigured()) return null
        return suspendCancellableCoroutine { cont ->
            runCatching {
                @Suppress("DEPRECATION")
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
        const val EXTRA_OPEN_LINKED_TAB = "extra_open_linked_tab"
        private const val MAX_SEEN_PUSH_IDS = 64
        private const val DEFAULT_CHANNEL_NAME = "Linked Groups & Settlements"
        private const val DEFAULT_CHANNEL_DESC = "Remote Push alerts for linked groups, expenses, and receipt verifications."
    }
}
