package com.example.student_wallet.feature.scanner.debt

import com.example.student_wallet.core.domain.payment.PaymentCodeDirectory
import kotlinx.coroutines.flow.map
import com.example.student_wallet.feature.scanner.common.image.ReceiptDeletion
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

/** Needs the shared scanner module for the receipt picture store. */
val debtModule = module {
    single<DebtStore> { DataStoreDebtStore(context = androidContext()) }
    single { paymentServer(androidContext()) }
    single { ReceiptDeletion(get(), get(), get()) }
    single<PaymentCodeDirectory> {
        val store = get<DebtStore>()
        PaymentCodeDirectory {
            store.data.map { data -> data.requests.mapNotNullTo(mutableSetOf()) { it.paymentCode } }
        }
    }
    single { DebtPayments(get(), RoomDebtWallet(get()), get(), get()) }
    viewModel {
        val deletion = get<ReceiptDeletion>()
        DebtViewModel(
            store = get(),
            payments = get(),
            imageStore = get(),
            deleteOrphan = deletion::deleteOrphan,
        )
    }
}
