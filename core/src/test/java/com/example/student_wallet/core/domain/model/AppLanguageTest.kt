package com.example.student_wallet.core.domain.model

import com.example.student_wallet.core.ui.locale.CategoryLocalizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class AppLanguageTest {

    @Test
    fun supportedLanguagesContainTenDistinctLanguages() {
        val supported = AppLanguage.supportedLanguages
        assertEquals(10, supported.size)
        assertEquals(10, supported.map { it.languageTag }.toSet().size)
        supported.forEach { lang ->
            assertTrue("Flag missing for $lang", lang.flag.isNotBlank())
            assertTrue("Native name missing for $lang", lang.nativeName.isNotBlank())
            assertTrue("Tag missing for $lang", lang.languageTag.isNotBlank())
        }
    }

    @Test
    fun fromStorageNameParsesKnownValuesAndFallsBackToSystem() {
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromStorageName(null))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromStorageName(""))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromStorageName("UNKNOWN_LANG"))
        AppLanguage.entries.forEach { lang ->
            assertEquals(lang, AppLanguage.fromStorageName(lang.name))
        }
    }

    @Test
    fun fromLocaleMapsAllTenLanguagesAndDefaultsUnknownToVietnamese() {
        assertEquals(AppLanguage.VI, AppLanguage.fromLocale(Locale.forLanguageTag("vi-VN")))
        assertEquals(AppLanguage.EN, AppLanguage.fromLocale(Locale.US))
        assertEquals(AppLanguage.JA, AppLanguage.fromLocale(Locale.JAPAN))
        assertEquals(AppLanguage.KO, AppLanguage.fromLocale(Locale.KOREA))
        assertEquals(AppLanguage.ZH_CN, AppLanguage.fromLocale(Locale.SIMPLIFIED_CHINESE))
        assertEquals(AppLanguage.TH, AppLanguage.fromLocale(Locale.forLanguageTag("th-TH")))
        assertEquals(AppLanguage.FR, AppLanguage.fromLocale(Locale.FRANCE))
        assertEquals(AppLanguage.DE, AppLanguage.fromLocale(Locale.GERMANY))
        assertEquals(AppLanguage.ES, AppLanguage.fromLocale(Locale.forLanguageTag("es-ES")))
        assertEquals(AppLanguage.PT, AppLanguage.fromLocale(Locale.forLanguageTag("pt-BR")))
        assertEquals(AppLanguage.VI, AppLanguage.fromLocale(Locale.forLanguageTag("sv-SE")))
    }

    @Test
    fun resolveAndToLocaleHonorExplicitSelectionOverSystem() {
        assertEquals(AppLanguage.JA, AppLanguage.resolve(AppLanguage.JA, Locale.US))
        assertEquals(AppLanguage.EN, AppLanguage.resolve(AppLanguage.SYSTEM, Locale.US))
        assertEquals("ja", AppLanguage.JA.toLocale(Locale.US).language)
        assertEquals("zh", AppLanguage.ZH_CN.toLocale(Locale.US).language)
    }

    @Test
    fun categoryLocalizerMapsDefaultCategoriesAndLeavesCustomUntouched() {
        listOf(
            "Ăn uống",
            "Tiền trọ & điện nước",
            "Di chuyển",
            "Đi chợ / Mua sắm",
            "Giải trí",
            "Học tập",
            "Trợ cấp / Lương",
        ).forEach { name ->
            assertNotNull("Expected string resource for $name", CategoryLocalizer.stringResFor(name))
        }
        assertNull(CategoryLocalizer.stringResFor("CLB Guitar"))
    }
}
