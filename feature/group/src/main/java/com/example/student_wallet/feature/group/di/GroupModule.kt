package com.example.student_wallet.feature.group.di

import com.example.student_wallet.feature.group.GroupViewModel
import com.example.student_wallet.feature.group.sync.GroupPushManager
import com.example.student_wallet.feature.group.sync.GroupSyncApiClient
import com.example.student_wallet.feature.group.sync.GroupSyncSessionStore
import com.example.student_wallet.feature.group.sync.GroupSyncViewModel
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val groupModule = module {
    single { GroupSyncSessionStore(androidContext()) }
    single { GroupSyncApiClient() }
    single {
        GroupPushManager(
            context = androidContext(),
            sessionStore = get(),
            api = get(),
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
