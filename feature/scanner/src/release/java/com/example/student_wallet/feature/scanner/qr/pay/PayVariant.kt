package com.example.student_wallet.feature.scanner.qr.pay

import androidx.compose.runtime.Composable
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

/** SePay stays off, so bank notifications only give hints and the user confirms every expense. */
internal val payVariantModule = module {
    single { PayConfig(vietQrEnabled = true, returnUrl = PayConfig.RETURN_URL) }
    single<BankLauncher> { vietQrLauncher(androidContext(), get()) }
    single<ExpenseEvidence> { BankEvidence(get(), get()) }
}

@Composable
internal fun BankDemoHost(onReturn: () -> Unit) = Unit
