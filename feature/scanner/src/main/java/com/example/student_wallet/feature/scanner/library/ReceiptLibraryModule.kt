package com.example.student_wallet.feature.scanner.library

import com.example.student_wallet.feature.scanner.common.image.ReceiptDeletion
import com.example.student_wallet.feature.scanner.debt.DebtStore
import kotlinx.coroutines.flow.map
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val libraryModule = module {
    viewModel {
        ReceiptLibraryViewModel(
            imageStore = get(),
            transactionRepository = get(),
            deleteReceipt = get<ReceiptDeletion>()::deleteEverywhere,
            debtReceiptUsage = get<DebtStore>().data.map { data ->
                data.requests.mapNotNull { request ->
                    request.receiptPath?.let { path ->
                        path to RepaymentReceipt(
                            name = request.debtorName,
                            note = request.content,
                            amount = request.amount,
                            paidAt = request.paidAtEpochMillis,
                        )
                    }
                }.groupBy({ it.first }, { it.second })
            },
        )
    }
}
