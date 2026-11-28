package com.example.student_wallet.feature.assistant.di

import com.example.student_wallet.feature.assistant.data.AssistantPreferences
import com.example.student_wallet.feature.assistant.data.DataStoreAssistantPreferences
import com.example.student_wallet.feature.assistant.data.cloud.AssistantRemoteConfig
import com.example.student_wallet.feature.assistant.data.cloud.GeminiIntentProvider
import com.example.student_wallet.feature.assistant.data.rules.RuleBasedIntentParser
import com.example.student_wallet.feature.assistant.domain.IntentRouter
import com.example.student_wallet.feature.assistant.domain.QuotaPolicy
import com.example.student_wallet.feature.assistant.domain.answer.AnswerEngine
import com.example.student_wallet.feature.assistant.domain.answer.LocalAnswerEngine
import com.example.student_wallet.feature.assistant.ui.AssistantViewModel
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module
import java.time.ZoneId

val assistantModule = module {
    single<AssistantPreferences> { DataStoreAssistantPreferences(androidContext()) }
    single { AssistantRemoteConfig().also { it.refreshInBackground() } }
    single { IntentRouter(
            onDevice = RuleBasedIntentParser(),
            cloud = GeminiIntentProvider(
                modelNameProvider = { get<AssistantRemoteConfig>().modelName },
                isOnline = { isNetworkAvailable(androidContext()) },
            ),
            cloudEnabled = { get<AssistantRemoteConfig>().cloudEnabled },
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
            quotaPolicy = QuotaPolicy(maxPerDay = get<AssistantRemoteConfig>().dailyCap),
        )
    }
}

private fun isNetworkAvailable(context: Context): Boolean {
    val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
    val capabilities = manager.getNetworkCapabilities(manager.activeNetwork) ?: return false
    return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
}
