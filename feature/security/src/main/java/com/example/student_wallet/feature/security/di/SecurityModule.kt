package com.example.student_wallet.feature.security.di

import android.os.SystemClock
import com.example.student_wallet.feature.security.SecurityViewModel
import com.example.student_wallet.feature.security.audit.AuditJournalViewModel
import com.example.student_wallet.feature.security.backup.AndroidWalletBackupManager
import com.example.student_wallet.feature.security.backup.WalletBackupCoordinator
import com.example.student_wallet.feature.security.crypto.KeystoreSecretProtector
import com.example.student_wallet.feature.security.crypto.PinHasher
import com.example.student_wallet.feature.security.crypto.SecretProtector
import com.example.student_wallet.feature.security.data.DataStoreSecurityLockStore
import com.example.student_wallet.feature.security.data.SecurityLockStore
import com.example.student_wallet.feature.security.lock.AppLockManager
import com.example.student_wallet.feature.security.ui.AccountSettingsViewModel
import com.example.student_wallet.feature.security.ui.CategoryColorsViewModel
import com.example.student_wallet.feature.security.widget.QuickAddWidgetViewModel
import com.example.student_wallet.feature.security.widget.WalletWidgetAutoSync
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val securityModule = module {
    single { PinHasher() }
    single<SecretProtector> { KeystoreSecretProtector() }
    single<SecurityLockStore> { DataStoreSecurityLockStore(context = androidContext()) }
    single<WalletBackupCoordinator> {
        AndroidWalletBackupManager(
            context = androidContext(),
            appDatabase = get(),
            settingsRepository = get(),
            recurringBackupPort = get(),
        )
    }
    single {
        WalletWidgetAutoSync(
            context = androidContext(),
            transactionRepository = get(),
            settingsRepository = get(),
            budgetRepository = get(),
            savingGoalRepository = get(),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
        )
    }
    single {
        get<WalletWidgetAutoSync>().start()
        AppLockManager(
            lockStore = get(),
            pinHasher = get(),
            secretProtector = get(),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
            elapsedRealtimeMillis = { SystemClock.elapsedRealtime() },
        )
    }

    viewModel {
        SecurityViewModel(
            settingsRepository = get(),
            transactionRepository = get(),
            reportExporter = get(),
            appLockManager = get(),
            backupCoordinator = get(),
            budgetRepository = get(),
            savingGoalRepository = get(),
        )
    }
    viewModel {
        AccountSettingsViewModel(
            sessionStore = get(),
            authApi = get(),
            pushManager = get(),
            livePushClient = get(),
            localBankProfileRepository = get(),
        )
    }
    viewModelOf(::CategoryColorsViewModel)
    viewModelOf(::QuickAddWidgetViewModel)
    viewModel {
        AuditJournalViewModel(
            transactionRepository = get(),
            settingsRepository = get(),
        )
    }
}
