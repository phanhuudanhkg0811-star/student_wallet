package com.example.student_wallet.feature.budget.banklistener

import android.app.Activity
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import android.service.notification.NotificationListenerService
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Being allowed to read notifications does not mean Android is delivering them. After an update, or to save battery, some phones
 * drop the connection and never restore it, so it is checked every time the app is opened.
 */
internal object BankListenerConnection {
    val connected = MutableStateFlow(false)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var attempt: Job? = null

    fun start(app: Application) = app.registerActivityLifecycleCallbacks(
        object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) = ensure(app)
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        },
    )

    @Synchronized
    fun ensure(context: Context) {
        if (attempt?.isActive == true) return
        attempt = scope.launch {
            // Right after a start Android usually connects on its own.
            delay(FIRST_WAIT_MS)
            if (settled(context)) return@launch
            val listener = ComponentName(context, BankNotificationListener::class.java)
            NotificationListenerService.requestRebind(listener)
            delay(SECOND_WAIT_MS)
            if (settled(context)) return@launch
            // Switching the component off and on makes Android read its list of listeners again. The permission stays.
            val packages = context.packageManager
            withContext(NonCancellable) {
                try {
                    runCatching {
                        packages.setComponentEnabledSetting(listener, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
                    }
                } finally {
                    runCatching {
                        packages.setComponentEnabledSetting(listener, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
                    }
                }
            }
        }
    }

    private fun settled(context: Context) =
        connected.value || context.packageName !in NotificationManagerCompat.getEnabledListenerPackages(context)

    private const val FIRST_WAIT_MS = 1_500L
    private const val SECOND_WAIT_MS = 3_000L
}
