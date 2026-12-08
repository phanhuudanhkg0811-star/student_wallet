package com.example.student_wallet.feature.scanner.qr

import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val qrModule = module {
    single<QrImageDecoder> { MlKitQrImageDecoder(context = androidContext()) }
    viewModel { QrScanViewModel(transactionRepository = get(), imageDecoder = get()) }
}
