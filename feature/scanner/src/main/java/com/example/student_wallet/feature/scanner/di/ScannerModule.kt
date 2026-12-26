package com.example.student_wallet.feature.scanner.di

import com.example.student_wallet.feature.scanner.notice.noticeModule
import com.example.student_wallet.feature.scanner.capture.captureModule
import com.example.student_wallet.feature.scanner.common.image.AndroidReceiptImageStore
import com.example.student_wallet.feature.scanner.common.image.ReceiptImageStore
import com.example.student_wallet.feature.scanner.debt.debtModule
import com.example.student_wallet.feature.scanner.library.libraryModule
import com.example.student_wallet.feature.scanner.qr.qrModule
import com.example.student_wallet.feature.scanner.receipt.receiptModule
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

/** Everything the scanner screens need; the app only has to load this module. */
val scannerModule = module {
    includes(captureModule, receiptModule, qrModule, debtModule, libraryModule, noticeModule)
    single<ReceiptImageStore> { AndroidReceiptImageStore(context = androidContext()) }
}
