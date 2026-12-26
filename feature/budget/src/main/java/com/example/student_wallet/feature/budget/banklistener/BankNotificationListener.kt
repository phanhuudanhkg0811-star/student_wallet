package com.example.student_wallet.feature.budget.banklistener

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

class BankNotificationListener : NotificationListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inbox by lazy { BankInbox(this) }

    override fun onNotificationPosted(notification: StatusBarNotification) {
        val source = notification.packageName
        if (source == packageName || notification.isOngoing) return
        scope.launch {
            try {
                val allowed = inbox.enabled.first()
                if (source !in allowed) return@launch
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
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
