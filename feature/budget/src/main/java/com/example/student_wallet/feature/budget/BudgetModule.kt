package com.example.student_wallet.feature.budget

import android.app.Application
import com.example.student_wallet.core.domain.payment.PaymentNoticeInbox
import com.example.student_wallet.feature.budget.banklistener.BankInbox
import com.example.student_wallet.feature.budget.banklistener.BankListenerConnection
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val budgetModule = module {
    single<PaymentNoticeInbox>(createdAtStart = true) {
        (androidContext().applicationContext as? Application)?.let(BankListenerConnection::start)
        BankInbox(androidContext())
    }
    viewModel { BudgetViewModel(get(), get(), get(), get()) }
    single { BudgetAlertMonitor(androidContext(), get(), get()) }
}
