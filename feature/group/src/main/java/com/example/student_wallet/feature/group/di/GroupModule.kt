package com.example.student_wallet.feature.group.di

import com.example.student_wallet.feature.group.GroupViewModel
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val groupModule = module {
    viewModel {
        GroupViewModel(
            groupRepository = get(),
            settingsRepository = get(),
            reportExporter = get(),
        )
    }
}
