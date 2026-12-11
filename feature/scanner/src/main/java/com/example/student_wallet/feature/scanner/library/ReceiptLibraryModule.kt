package com.example.student_wallet.feature.scanner.library

import com.example.student_wallet.feature.scanner.debt.DebtStore
import kotlinx.coroutines.flow.map
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val libraryModule = module {
    viewModel {
        ReceiptLibraryViewModel(
            imageStore = get(),
            transactionRepository = get(),
            debtReceiptUsage = get<DebtStore>().data.map { data ->
                data.requests.mapNotNull { it.receiptPath }.groupingBy { it }.eachCount()
            },
        )
    }
}
