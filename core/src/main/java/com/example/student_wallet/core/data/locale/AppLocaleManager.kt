package com.example.student_wallet.core.data.locale

import android.content.Context
import android.content.ContextWrapper
import android.content.res.AssetManager
import android.content.res.Configuration
import android.content.res.Resources
import android.os.LocaleList
import com.example.student_wallet.core.domain.model.AppLanguage
import java.util.Locale

/**
 * Runtime snapshot of the effective display language.
 * Defaults to [AppLanguage.VI] in JVM tests where Android Application/Activity lifecycle does not run.
 */
object AppLocaleRuntime {
    @Volatile
    var currentLanguage: AppLanguage = AppLanguage.VI
}

/**
 * Synchronously persists and applies the user's selected [AppLanguage] to Android [Context] instances
 * while preserving the underlying [ContextWrapper] chain (important for FragmentActivity / BiometricPrompt).
 */
object AppLocaleManager {
    private const val PREFS_NAME = "student_wallet_locale"
    private const val KEY_LANGUAGE = "app_language"

    fun saveLanguage(context: Context, language: AppLanguage) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LANGUAGE, language.name)
            .apply()
        val effective = AppLanguage.resolve(language, systemLocale())
        AppLocaleRuntime.currentLanguage = effective
        Locale.setDefault(effective.toLocale(systemLocale()))
    }

    fun readSavedLanguage(context: Context): AppLanguage {
        val raw = runCatching {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_LANGUAGE, null)
        }.getOrNull()
        return AppLanguage.fromStorageName(raw)
    }

    fun systemLocale(): Locale {
        val sysLocales = runCatching { Resources.getSystem().configuration.locales }.getOrNull()
        return if (sysLocales != null && !sysLocales.isEmpty) {
            sysLocales.get(0)
        } else {
            Locale.getDefault()
        }
    }

    fun resolveLocale(language: AppLanguage, systemLocale: Locale = systemLocale()): Locale =
        language.toLocale(systemLocale)

    fun buildLocalizedConfiguration(baseConfig: Configuration, locale: Locale): Configuration =
        Configuration(baseConfig).apply {
            setLocale(locale)
            setLocales(LocaleList(locale))
            setLayoutDirection(locale)
        }

    fun wrapContext(
        base: Context,
        language: AppLanguage = readSavedLanguage(base),
    ): Context {
        val sysLocale = systemLocale()
        val effective = AppLanguage.resolve(language, sysLocale)
        val locale = effective.toLocale(sysLocale)
        AppLocaleRuntime.currentLanguage = effective
        Locale.setDefault(locale)
        val localizedConfig = buildLocalizedConfiguration(base.resources.configuration, locale)
        val configContext = base.createConfigurationContext(localizedConfig)
        return LocalizedContextWrapper(
            base = base,
            localizedResources = configContext.resources,
            localizedAssets = configContext.assets,
        )
    }
}

private class LocalizedContextWrapper(
    base: Context,
    private val localizedResources: Resources,
    private val localizedAssets: AssetManager,
) : ContextWrapper(base) {

    override fun getResources(): Resources = localizedResources

    override fun getAssets(): AssetManager = localizedAssets
}
