package com.example.student_wallet.feature.scanner.capture

import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val captureModule = module {
    viewModel { CaptureViewModel(imageStore = get()) }
}
