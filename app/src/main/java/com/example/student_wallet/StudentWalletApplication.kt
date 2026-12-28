package com.example.student_wallet

import android.app.Activity
import android.app.Application
import android.os.Bundle
import com.example.student_wallet.core.account.AccountLivePushClient
import com.example.student_wallet.core.di.coreModule
import com.example.student_wallet.feature.assistant.di.assistantModule
import com.example.student_wallet.feature.budget.BudgetAlertMonitor
import com.example.student_wallet.feature.budget.budgetModule
import com.example.student_wallet.feature.group.di.groupModule
import com.example.student_wallet.feature.group.sync.LinkedOutboxSessionCleaner
import com.example.student_wallet.feature.scanner.di.scannerModule
import com.example.student_wallet.feature.security.di.securityModule
import com.example.student_wallet.feature.security.lock.AppLockManager
import com.example.student_wallet.feature.security.widget.QuickAddWidgetActivity
import com.example.student_wallet.feature.transaction.di.transactionModule
import com.google.firebase.FirebaseApp
import org.koin.android.ext.android.inject
import org.koin.android.ext.koin.androidContext
import org.koin.android.ext.koin.androidLogger
import org.koin.core.context.startKoin

class StudentWalletApplication : Application() {

    private val budgetAlertMonitor: BudgetAlertMonitor by inject()
    private val appLockManager: AppLockManager by inject()
    private val livePushClient: AccountLivePushClient by inject()
    private val outboxSessionCleaner: LinkedOutboxSessionCleaner by inject()
    private var startedActivities = 0

    override fun onCreate() {
        super.onCreate()
        if (FirebaseApp.initializeApp(this) != null) {
            AppCheckInstaller.install()
        }
        startKoin {
            androidLogger()
            androidContext(this@StudentWalletApplication)
            modules(coreModule, securityModule, scannerModule, transactionModule, budgetModule, groupModule, assistantModule)
        }

        budgetAlertMonitor.start()
        livePushClient.start()
        outboxSessionCleaner.start()

        registerActivityLifecycleCallbacks(
            object : ActivityLifecycleCallbacks {
                override fun onActivityStarted(activity: Activity) {
                    if (activity is QuickAddWidgetActivity) return
                    if (startedActivities == 0) {
                        appLockManager.onAppForegrounded()
                        budgetAlertMonitor.checkNow()
                        livePushClient.setForeground(true)
                    }
                    startedActivities++
                }

                override fun onActivityStopped(activity: Activity) {
                    if (activity is QuickAddWidgetActivity) return
                    startedActivities = (startedActivities - 1).coerceAtLeast(0)
                    if (startedActivities == 0 && !activity.isChangingConfigurations) {
                        appLockManager.onAppBackgrounded()
                        livePushClient.setForeground(false)
                    }
                }

                override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
                override fun onActivityResumed(activity: Activity) = Unit
                override fun onActivityPaused(activity: Activity) = Unit
                override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
                override fun onActivityDestroyed(activity: Activity) = Unit
            },
        )
    }
}
