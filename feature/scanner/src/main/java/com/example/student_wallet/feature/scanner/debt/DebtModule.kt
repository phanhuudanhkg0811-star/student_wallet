package com.example.student_wallet.feature.scanner.debt

import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

/** Needs the shared scanner module for the receipt picture store. */
val debtModule = module {
    single<DebtStore> { DataStoreDebtStore(context = androidContext()) }
    viewModel { DebtViewModel(store = get(), imageStore = get()) }
}
