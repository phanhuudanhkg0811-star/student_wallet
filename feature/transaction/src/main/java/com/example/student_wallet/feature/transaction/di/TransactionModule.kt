package com.example.student_wallet.feature.transaction.di

import com.example.student_wallet.feature.transaction.TransactionViewModel
import com.example.student_wallet.feature.transaction.search.RoomLedgerIndex
import com.example.student_wallet.feature.transaction.trends.MonthlyTrendsViewModel
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val transactionModule = module {
    viewModel {
        TransactionViewModel(repository = get(), editor = get(), settings = get(), index = RoomLedgerIndex(androidContext()))
    }
    viewModel { MonthlyTrendsViewModel(repository = get(), settings = get()) }
}
