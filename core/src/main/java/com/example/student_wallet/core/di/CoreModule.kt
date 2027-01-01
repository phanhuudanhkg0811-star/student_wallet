package com.example.student_wallet.core.di

import android.content.pm.ApplicationInfo
import androidx.room.Room
import com.example.student_wallet.core.account.AccountAuthApiClient
import com.example.student_wallet.core.account.AccountLivePushClient
import com.example.student_wallet.core.account.AccountPushManager
import com.example.student_wallet.core.account.AccountSessionStore
import com.example.student_wallet.core.data.repository.RoomBankTransactionWriter
import com.example.student_wallet.core.domain.repository.BankTransactionWriter
import com.example.student_wallet.core.data.repository.RoomBudgetRepository
import com.example.student_wallet.core.domain.repository.BudgetRepository
import com.example.student_wallet.core.domain.repository.SavingGoalRepository
import com.example.student_wallet.core.data.datastore.DataStoreLocalBankProfileRepository
import com.example.student_wallet.core.data.datastore.DataStoreSettingsRepository
import com.example.student_wallet.core.domain.repository.LocalBankProfileRepository
import com.example.student_wallet.core.data.export.AndroidReportExporter
import com.example.student_wallet.core.data.local.AppDatabase
import com.example.student_wallet.core.data.local.DatabaseSeedCallback
import com.example.student_wallet.core.data.local.MIGRATION_2_3
import com.example.student_wallet.core.data.local.MIGRATION_3_4
import com.example.student_wallet.core.data.local.MIGRATION_4_5
import com.example.student_wallet.core.data.local.MIGRATION_5_6
import com.example.student_wallet.core.data.local.MIGRATION_6_7
import com.example.student_wallet.core.data.repository.WalletRepository
import com.example.student_wallet.core.data.repository.OfflineGroupRepository
import com.example.student_wallet.core.data.repository.OfflineTransactionRepository
import com.example.student_wallet.core.domain.export.ReportExporter
import com.example.student_wallet.core.domain.repository.CategoryRepository
import com.example.student_wallet.core.domain.repository.GroupRepository
import com.example.student_wallet.core.domain.repository.SettingsRepository
import com.example.student_wallet.core.domain.repository.ReceiptLinks
import com.example.student_wallet.core.domain.repository.TransactionRepository
import com.example.student_wallet.core.domain.repository.TransactionEditor
import com.example.student_wallet.core.domain.repository.LedgerOperations
import com.example.student_wallet.core.domain.repository.NewBudgetWriter
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

val coreModule = module {
    single {
        Room.databaseBuilder(
            androidContext(),
            AppDatabase::class.java,
            "student_wallet.db",
        )
            .addMigrations(MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
            .addCallback(DatabaseSeedCallback())
            .build()
    }

    single { WalletRepository(get()) }
    single { RoomBudgetRepository(get()) }
    single<BankTransactionWriter> { RoomBankTransactionWriter(get(), get()) }
    single<NewBudgetWriter> { get<RoomBudgetRepository>() }
    single<LedgerOperations> { get<OfflineTransactionRepository>() }
    single<BudgetRepository> { get<RoomBudgetRepository>() }
    single<SavingGoalRepository> { get<RoomBudgetRepository>() }

    single {
        val db = get<AppDatabase>()
        OfflineTransactionRepository(
            transactionDao = db.transactionDao(),
            database = db,
            categoryDao = db.categoryDao(),
        )
    }
    single<TransactionRepository> { get<OfflineTransactionRepository>() }
    single<CategoryRepository> { get<OfflineTransactionRepository>() }
    single<ReceiptLinks> { get<OfflineTransactionRepository>() }
    single<TransactionEditor> { get<OfflineTransactionRepository>() }

    single<GroupRepository> {
        val db = get<AppDatabase>()
        OfflineGroupRepository(
            database = db,
            groupDao = db.groupDao(),
        )
    }

    single<SettingsRepository> {
        DataStoreSettingsRepository(context = androidContext())
    }

    single<LocalBankProfileRepository> {
        DataStoreLocalBankProfileRepository(context = androidContext())
    }

    single<ReportExporter> {
        AndroidReportExporter(context = androidContext())
    }

    single { AccountSessionStore(context = androidContext()) }
    single {
        AccountAuthApiClient(
            allowCleartext = (androidContext().applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0,
        )
    }
    single {
        AccountPushManager(
            context = androidContext(),
            sessionStore = get(),
            authApi = get(),
        )
    }
    single {
        AccountLivePushClient(
            sessionStore = get(),
            pushManager = get(),
            allowCleartext = (androidContext().applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0,
        )
    }
}
