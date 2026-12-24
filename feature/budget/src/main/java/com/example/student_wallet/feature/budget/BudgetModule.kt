package com.example.student_wallet.feature.budget

import com.example.student_wallet.core.domain.payment.PaymentNoticeInbox
import com.example.student_wallet.feature.budget.banklistener.BankInbox
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val budgetModule = module {
    single<PaymentNoticeInbox> { BankInbox(androidContext()) }
    viewModelOf(::BudgetViewModel)
    single { BudgetAlertMonitor(androidContext(), get(), get()) }
}
