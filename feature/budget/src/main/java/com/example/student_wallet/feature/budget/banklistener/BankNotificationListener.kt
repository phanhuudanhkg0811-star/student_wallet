package com.example.student_wallet.feature.budget.banklistener

import android.app.Notification
import android.content.ComponentName
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

class BankNotificationListener : NotificationListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inbox by lazy { BankInbox(this) }

    /** Also reads what is still in the status bar, because it may have arrived while the phone kept this service off. */
    override fun onListenerConnected() {
        BankListenerConnection.connected.value = true
        val waiting = try {
            activeNotifications.orEmpty().sortedBy { it.postTime }
        } catch (_: SecurityException) {
            // Disconnected again in the meantime.
            emptyList()
        }
        scope.launch { waiting.forEach { read(it) } }
    }

    override fun onListenerDisconnected() {
        BankListenerConnection.connected.value = false
        requestRebind(ComponentName(this, BankNotificationListener::class.java))
    }

    override fun onNotificationPosted(notification: StatusBarNotification) {
        scope.launch { read(notification) }
    }

    private suspend fun read(notification: StatusBarNotification) {
        val source = notification.packageName
        if (source == packageName || notification.isOngoing) return
        try {
            val allowed = inbox.enabled.first()
            if (source !in allowed) return
            val extras = notification.notification.extras
            val title = extras?.getCharSequence(Notification.EXTRA_TITLE)
            val body = extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)
                ?: extras?.getCharSequence(Notification.EXTRA_TEXT)
            val draft = body?.toString()
                ?.let { BankNotificationParser.parse(source, it, allowed, notification.key) }
                ?: BankNotificationParser.combineNotificationText(title, body)
                    ?.let { BankNotificationParser.parse(source, it, allowed, notification.key) }
            if (draft != null) inbox.add(BankInboxItem(draft, source, notification.postTime))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Log.w("BankNotificationListener", "Could not process notification")
        }
    }

    override fun onDestroy() {
        BankListenerConnection.connected.value = false
        scope.cancel()
        super.onDestroy()
    }
}
