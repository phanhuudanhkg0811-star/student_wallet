package com.example.student_wallet.feature.scanner.qr.pay

import androidx.compose.runtime.Composable
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

/** VietQR.io and SePay stay off, so the user copies the details and notifications only give hints. */
internal val payVariantModule = module {
    single { PayConfig() }
    single<BankLauncher> { VietQrLauncher(get(), System::currentTimeMillis, browser(androidContext())) }
    single<ExpenseEvidence> { BankEvidence(get(), get()) }
}

@Composable
internal fun BankDemoHost(onReturn: () -> Unit) = Unit
