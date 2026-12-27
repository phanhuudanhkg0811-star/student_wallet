package com.example.student_wallet.feature.group.di

import android.content.pm.ApplicationInfo
import com.example.student_wallet.feature.group.GroupViewModel
import com.example.student_wallet.feature.group.sync.GroupSyncApiClient
import com.example.student_wallet.feature.group.sync.GroupSyncViewModel
import com.example.student_wallet.feature.group.sync.LinkedOutboxDrainWorker
import com.example.student_wallet.feature.group.sync.LinkedOutboxSessionCleaner
import com.example.student_wallet.feature.group.sync.LinkedOutboxStore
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
    single { LinkedOutboxStore(androidContext()) }
    single { LinkedOutboxSessionCleaner(androidContext(), get(), get()) }
    viewModel {
        val appContext = androidContext()
        GroupSyncViewModel(
            sessionStore = get(),
            api = get(),
            pushManager = get(),
            settingsRepository = get(),
            outboxStore = get(),
            scheduleOutboxDrain = { LinkedOutboxDrainWorker.enqueue(appContext) },
            cancelOutboxDrain = { LinkedOutboxDrainWorker.cancel(appContext) },
            authApi = get(),
        )
    }
}
