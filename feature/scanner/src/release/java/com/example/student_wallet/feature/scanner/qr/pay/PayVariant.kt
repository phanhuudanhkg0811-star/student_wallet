package com.example.student_wallet.feature.scanner.qr.pay

import androidx.compose.runtime.Composable
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

/** No outside service is connected yet, so the user copies the details into the bank app. */
internal val payVariantModule = module {
    single { PayConfig() }
    single<BankLauncher> { VietQrLauncher(get(), System::currentTimeMillis, browser(androidContext())) }
    single<ExpenseEvidence> { ExpenseEvidence.None }
}

@Composable
internal fun BankDemoHost(onReturn: () -> Unit) = Unit
