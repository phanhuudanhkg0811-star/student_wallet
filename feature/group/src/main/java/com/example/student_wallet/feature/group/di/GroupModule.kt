package com.example.student_wallet.feature.group.di

import android.content.pm.ApplicationInfo
import com.example.student_wallet.feature.group.GroupViewModel
import com.example.student_wallet.feature.group.sync.GroupSyncApiClient
import com.example.student_wallet.feature.group.sync.GroupSyncViewModel
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val groupModule = module {
    single {
        GroupSyncApiClient(
            allowCleartext = (androidContext().applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0,
        )
    }
    viewModel {
        GroupViewModel(
            groupRepository = get(),
            settingsRepository = get(),
            reportExporter = get(),
        )
    }
    viewModel {
        GroupSyncViewModel(
            sessionStore = get(),
            api = get(),
            pushManager = get(),
            settingsRepository = get(),
        )
    }
}
