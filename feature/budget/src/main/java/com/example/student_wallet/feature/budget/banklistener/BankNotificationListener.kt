package com.example.student_wallet.feature.budget.banklistener

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import java.io.IOException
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
                val body = extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras.getCharSequence(Notification.EXTRA_TEXT)
                val draft = body?.let { BankNotificationParser.parse(source, it.toString(), allowed, notification.key) }
                if (draft != null) inbox.add(BankInboxItem(draft, source, notification.postTime))
            } catch (_: IOException) {
                Log.w("BankNotificationListener", "Could not open local inbox")
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
