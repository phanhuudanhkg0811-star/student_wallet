package com.example.student_wallet.feature.assistant.di

import android.content.Context
import com.example.student_wallet.feature.assistant.domain.FinancialInsightEngine
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.example.student_wallet.feature.assistant.data.AssistantPreferences
import com.example.student_wallet.feature.assistant.data.DataStoreAssistantPreferences
import com.example.student_wallet.feature.assistant.data.cloud.AssistantRemoteConfig
import com.example.student_wallet.feature.assistant.data.cloud.GeminiIntentProvider
import com.example.student_wallet.feature.assistant.data.rules.RuleBasedIntentParser
import com.example.student_wallet.feature.assistant.domain.IntentRouter
import com.example.student_wallet.feature.assistant.domain.answer.AnswerEngine
import com.example.student_wallet.feature.assistant.domain.answer.LocalAnswerEngine
import com.example.student_wallet.feature.assistant.ui.AndroidAllowanceStrings
import com.example.student_wallet.feature.assistant.ui.AssistantViewModel
import com.google.firebase.FirebaseApp
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module
import java.time.ZoneId

val assistantModule = module {
    single<AssistantPreferences> { DataStoreAssistantPreferences(androidContext()) }
    single {
        val firebaseApp = FirebaseApp.getApps(androidContext())
            .firstOrNull { it.name == FirebaseApp.DEFAULT_APP_NAME }
        val remoteConfig = firebaseApp?.let { FirebaseRemoteConfig.getInstance(it) }
        AssistantRemoteConfig(remoteConfig).also { it.refreshInBackground() }
    }
    single {
        val preferences = get<AssistantPreferences>()
        val remoteConfig = get<AssistantRemoteConfig>()
        IntentRouter(
            onDevice = RuleBasedIntentParser(),
            cloud = GeminiIntentProvider(
                modelNameProvider = { remoteConfig.settings.modelName },
                isOnline = { isNetworkAvailable(androidContext()) },
                reserveCloudCall = { preferences.reserveCloudCall(it, remoteConfig.settings.limits) },
                settleCloudCall = preferences::settleCloudCall,
                recordCloudRateLimit = preferences::recordCloudRateLimit,
                limits = { remoteConfig.settings.limits },
            ),
            cloudEnabled = { remoteConfig.settings.enabled },
        )
    }
    single { FinancialInsightEngine(get(), get(), get(), get()) }
    single<AnswerEngine> { LocalAnswerEngine() }
    viewModel {
        AssistantViewModel(
            transactionRepository = get(),
            transactionEditor = get(),
            ledger = get(),
            insights = get(),
            settingsRepository = get(),
            router = get(),
            answerEngine = get(),
            preferences = get(),
            clock = { System.currentTimeMillis() },
            zoneId = ZoneId.systemDefault(),
            limits = { get<AssistantRemoteConfig>().settings.limits },
            cloudConfigured = { get<AssistantRemoteConfig>().settings.enabled },
            online = { isNetworkAvailable(androidContext()) },
            allowanceStrings = AndroidAllowanceStrings(androidContext()),
        )
    }
}

private fun isNetworkAvailable(context: Context): Boolean {
    val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
    val capabilities = manager.getNetworkCapabilities(manager.activeNetwork) ?: return false
    return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
}
