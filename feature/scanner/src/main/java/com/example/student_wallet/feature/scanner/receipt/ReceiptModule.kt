package com.example.student_wallet.feature.scanner.receipt

import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val receiptModule = module {
    single<ReceiptTextRecognizer> { MlKitReceiptTextRecognizer() }
    viewModel { parameters ->
        ReceiptReviewViewModel(
            imagePath = parameters.get<String>(),
            transactionRepository = get(),
            imageStore = get(),
            textRecognizer = get(),
        )
    }
}
