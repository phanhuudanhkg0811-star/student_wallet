package com.example.student_wallet.core.domain.model

import java.util.Locale

/**
 * Supported display languages for Student Wallet.
 * [SYSTEM] follows the device locale when supported, otherwise falls back to [VI].
 */
enum class AppLanguage(
    val languageTag: String,
    val flag: String,
    val nativeName: String,
    val englishName: String,
) {
    SYSTEM(
        languageTag = "",
        flag = "🌐",
        nativeName = "",
        englishName = "System default",
    ),
    VI(
        languageTag = "vi",
        flag = "🇻🇳",
        nativeName = "Tiếng Việt",
        englishName = "Vietnamese",
    ),
    EN(
        languageTag = "en",
        flag = "🇬🇧",
        nativeName = "English",
        englishName = "English",
    ),
    JA(
        languageTag = "ja",
        flag = "🇯🇵",
        nativeName = "日本語",
        englishName = "Japanese",
    ),
    KO(
        languageTag = "ko",
        flag = "🇰🇷",
        nativeName = "한국어",
        englishName = "Korean",
    ),
    ZH_CN(
        languageTag = "zh-CN",
        flag = "🇨🇳",
        nativeName = "中文 (简体)",
        englishName = "Chinese (Simplified)",
    ),
    TH(
        languageTag = "th",
        flag = "🇹🇭",
        nativeName = "ภาษาไทย",
        englishName = "Thai",
    ),
    FR(
        languageTag = "fr",
        flag = "🇫🇷",
        nativeName = "Français",
        englishName = "French",
    ),
    DE(
        languageTag = "de",
        flag = "🇩🇪",
        nativeName = "Deutsch",
        englishName = "German",
    ),
    ES(
        languageTag = "es",
        flag = "🇪🇸",
        nativeName = "Español",
        englishName = "Spanish",
    ),
    PT(
        languageTag = "pt",
        flag = "🇧🇷",
        nativeName = "Português",
        englishName = "Portuguese",
    ),
    ;

    fun toLocale(systemLocale: Locale = Locale.getDefault()): Locale {
        val effective = resolve(this, systemLocale)
        return Locale.forLanguageTag(effective.languageTag)
    }

    companion object {
        val supportedLanguages: List<AppLanguage> = listOf(
            VI,
            EN,
            JA,
            KO,
            ZH_CN,
            TH,
            FR,
            DE,
            ES,
            PT,
        )

        fun fromStorageName(raw: String?): AppLanguage {
            if (raw.isNullOrBlank()) return SYSTEM
            return runCatching { valueOf(raw) }.getOrDefault(SYSTEM)
        }

        fun fromLocale(locale: Locale): AppLanguage {
            val lang = locale.language.lowercase(Locale.ROOT)
            return when (lang) {
                "vi" -> VI
                "en" -> EN
                "ja" -> JA
                "ko" -> KO
                "zh" -> ZH_CN
                "th" -> TH
                "fr" -> FR
                "de" -> DE
                "es" -> ES
                "pt" -> PT
                else -> VI
            }
        }

        fun resolve(selected: AppLanguage, systemLocale: Locale = Locale.getDefault()): AppLanguage =
            if (selected == SYSTEM) fromLocale(systemLocale) else selected
    }
}
