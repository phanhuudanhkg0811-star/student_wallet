package com.example.student_wallet.feature.assistant.di

import com.example.student_wallet.feature.assistant.data.AssistantPreferences
import com.example.student_wallet.feature.assistant.data.DataStoreAssistantPreferences
import com.example.student_wallet.feature.assistant.data.cloud.DisabledCloudProvider
import com.example.student_wallet.feature.assistant.data.rules.RuleBasedIntentParser
import com.example.student_wallet.feature.assistant.domain.IntentRouter
import com.example.student_wallet.feature.assistant.domain.answer.AnswerEngine
import com.example.student_wallet.feature.assistant.domain.answer.LocalAnswerEngine
import com.example.student_wallet.feature.assistant.ui.AssistantViewModel
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module
import java.time.ZoneId

val assistantModule = module {
    single<AssistantPreferences> { DataStoreAssistantPreferences(androidContext()) }
    single { IntentRouter(
            onDevice = RuleBasedIntentParser(),
            cloud = DisabledCloudProvider(),
            // Phase A: on-device only. Flip to true together with the Gemini provider.
            cloudEnabled = false,
        ) }
    single<AnswerEngine> { LocalAnswerEngine() }
    viewModel {
        AssistantViewModel(
            transactionRepository = get(),
            settingsRepository = get(),
            router = get(),
            answerEngine = get(),
            preferences = get(),
            clock = { System.currentTimeMillis() },
            zoneId = ZoneId.of("Asia/Ho_Chi_Minh"),
        )
    }
}
