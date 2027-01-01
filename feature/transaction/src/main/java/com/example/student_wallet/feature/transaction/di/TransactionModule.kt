package com.example.student_wallet.feature.transaction.di

import com.example.student_wallet.core.domain.backup.RecurringBackupPort
import com.example.student_wallet.core.domain.budget.RecurringCommitmentObserver
import com.example.student_wallet.feature.transaction.TransactionViewModel
import com.example.student_wallet.feature.transaction.recurring.RecurringBackupAdapter
import com.example.student_wallet.feature.transaction.recurring.RecurringCommitmentAdapter
import com.example.student_wallet.feature.transaction.recurring.RecurringStore
import com.example.student_wallet.feature.transaction.recurring.RecurringViewModel
import com.example.student_wallet.feature.transaction.recurring.WorkExpenseScheduler
import com.example.student_wallet.feature.transaction.recurring.expenseSchedules
import com.example.student_wallet.feature.transaction.search.RoomLedgerIndex
import com.example.student_wallet.feature.transaction.statement.ContentResolverStatementReader
import com.example.student_wallet.feature.transaction.statement.ImportViewModel
import com.example.student_wallet.feature.transaction.statement.RoomStatementImportStore
import com.example.student_wallet.feature.transaction.trends.MonthlyTrendsViewModel
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val transactionModule = module {
    viewModel { com.example.student_wallet.feature.transaction.wallet.WalletViewModel(get(), get(), get()) }
    viewModel {
        TransactionViewModel(repository = get(), editor = get(), settings = get(), index = RoomLedgerIndex(androidContext()))
    }
    single { RecurringStore(androidContext().expenseSchedules, get(), get(), WorkExpenseScheduler(androidContext())) }
    single<RecurringCommitmentObserver> { RecurringCommitmentAdapter(get<RecurringStore>()) }
    single<RecurringBackupPort> { RecurringBackupAdapter(get<RecurringStore>()) }
    viewModel { RecurringViewModel(get<RecurringStore>()) }
    viewModel {
        ImportViewModel(
            documentReader = ContentResolverStatementReader(androidContext().contentResolver),
            store = RoomStatementImportStore(get(), get(), androidContext().getSharedPreferences("statement_columns", 0)),
        )
    }
    viewModel { com.example.student_wallet.feature.transaction.ui.LedgerToolsViewModel(get(), get()) }
    viewModel { com.example.student_wallet.feature.transaction.trends.PlanningViewModel(get(), get(), get()) }
    viewModel { MonthlyTrendsViewModel(repository = get(), settings = get()) }
}
