package com.example.student_wallet.core.ui.locale

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import com.example.student_wallet.core.R
import com.example.student_wallet.core.data.locale.AppLocaleManager
import com.example.student_wallet.core.data.locale.AppLocaleRuntime
import com.example.student_wallet.core.domain.model.AppLanguage
import java.util.Locale

val LocalAppLanguage = staticCompositionLocalOf { AppLanguage.VI }
val LocalAppLocale = staticCompositionLocalOf { Locale.forLanguageTag("vi") }

@Composable
fun localizedLanguageName(language: AppLanguage): String = when (language) {
    AppLanguage.SYSTEM -> stringResource(R.string.core_lang_system)
    AppLanguage.VI -> stringResource(R.string.core_lang_vi)
    AppLanguage.EN -> stringResource(R.string.core_lang_en)
    AppLanguage.JA -> stringResource(R.string.core_lang_ja)
    AppLanguage.KO -> stringResource(R.string.core_lang_ko)
    AppLanguage.ZH_CN -> stringResource(R.string.core_lang_zh_cn)
    AppLanguage.TH -> stringResource(R.string.core_lang_th)
    AppLanguage.FR -> stringResource(R.string.core_lang_fr)
    AppLanguage.DE -> stringResource(R.string.core_lang_de)
    AppLanguage.ES -> stringResource(R.string.core_lang_es)
    AppLanguage.PT -> stringResource(R.string.core_lang_pt)
}

/**
 * Provides localized [LocalResources], [LocalConfiguration], [LocalContext], [LocalAppLanguage],
 * and [LocalAppLocale] so changing [language] updates all Compose string resources instantly
 * without recreating the Activity or breaking [androidx.fragment.app.FragmentActivity] lookup.
 */
@Composable
fun ProvideAppLanguage(
    language: AppLanguage,
    content: @Composable () -> Unit,
) {
    val baseContext = LocalContext.current
    val baseConfiguration = LocalConfiguration.current
    val systemLocale = remember(baseConfiguration) { AppLocaleManager.systemLocale() }
    val effectiveLanguage = remember(language, systemLocale) {
        AppLanguage.resolve(language, systemLocale)
    }
    val resolvedLocale = remember(effectiveLanguage, systemLocale) {
        effectiveLanguage.toLocale(systemLocale)
    }
    val localizedConfig = remember(baseConfiguration, resolvedLocale) {
        AppLocaleManager.buildLocalizedConfiguration(baseConfiguration, resolvedLocale)
    }
    val localizedContext = remember(baseContext, effectiveLanguage, baseConfiguration) {
        AppLocaleManager.wrapContext(baseContext, effectiveLanguage)
    }

    SideEffect {
        AppLocaleRuntime.currentLanguage = effectiveLanguage
        Locale.setDefault(resolvedLocale)
    }

    CompositionLocalProvider(
        LocalAppLanguage provides effectiveLanguage,
        LocalAppLocale provides resolvedLocale,
        LocalConfiguration provides localizedConfig,
        LocalResources provides localizedContext.resources,
        LocalContext provides localizedContext,
        content = content,
    )
}
