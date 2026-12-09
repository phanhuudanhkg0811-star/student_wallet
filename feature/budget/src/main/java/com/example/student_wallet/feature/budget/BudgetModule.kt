package com.example.student_wallet.feature.budget

import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val budgetModule = module {
    viewModelOf(::BudgetViewModel)
    single { BudgetAlertMonitor(androidContext(), get(), get()) }
}
