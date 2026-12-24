package com.example.student_wallet.feature.scanner.qr.pay

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import java.io.File
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

internal val payModule = module {
    includes(payVariantModule)
    single<PayStore> {
        val context = androidContext()
        DataStorePayStore(
            PreferenceDataStoreFactory.create { File(context.noBackupFilesDir, "bank_payments.preferences_pb") },
        )
    }
    single<ExpenseWriter> { RoomExpenseWriter(get()) }
    single { BankPayments(get(), get(), get(), get(), get(), get()) }
    single<PaymentDrafts> { get<BankPayments>() }
    viewModel { params -> PayViewModel(params.get(), get(), get(), get()) }
    viewModel { PayListViewModel(get()) }
}

/** Opens the address in the browser the user chose. */
internal fun browser(context: Context): (String) -> Boolean = { url ->
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}
