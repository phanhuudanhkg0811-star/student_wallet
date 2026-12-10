package com.example.student_wallet.feature.transaction.di

import com.example.student_wallet.feature.transaction.TransactionViewModel
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val transactionModule = module {
    viewModel { TransactionViewModel(repository = get(), editor = get(), settings = get()) }
}
