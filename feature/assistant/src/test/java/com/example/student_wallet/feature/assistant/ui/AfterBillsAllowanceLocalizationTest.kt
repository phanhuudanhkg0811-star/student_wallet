package com.example.student_wallet.feature.assistant.ui

import com.example.student_wallet.core.domain.model.AppLanguage
import java.io.File
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies all 10 `strings_assistant.xml` resource files directly for ADR-009:
 * key completeness, format substitution, localized date range formatting, and
 * screen-reader reading order (adjusted figure strictly before base figure).
 */
class AfterBillsAllowanceLocalizationTest {

    private val localeDirs = mapOf(
        AppLanguage.VI to "values",
        AppLanguage.EN to "values-en",
        AppLanguage.DE to "values-de",
        AppLanguage.ES to "values-es",
        AppLanguage.FR to "values-fr",
        AppLanguage.JA to "values-ja",
        AppLanguage.KO to "values-ko",
        AppLanguage.PT to "values-pt",
        AppLanguage.TH to "values-th",
        AppLanguage.ZH_CN to "values-zh-rCN",
    )

    private val requiredKeys = listOf(
        "assistant_allowance_after_bills_dual",
        "assistant_allowance_after_bills_overcommitted",
        "assistant_allowance_after_bills_none_pending",
        "assistant_allowance_after_bills_none_pending_depleted",
        "assistant_allowance_after_bills_unavailable_with_period",
        "assistant_allowance_after_bills_unavailable",
        "assistant_allowance_after_bills_no_budget",
        "assistant_allowance_after_bills_today_included",
        "assistant_allowance_after_bills_error",
    )

    private fun resDir(): File {
        val candidates = listOf(
            File("src/main/res"),
            File("feature/assistant/src/main/res"),
        )
        return candidates.first { it.isDirectory }
    }

    private fun parseStrings(file: File): Map<String, String> {
        val text = file.readText(Charsets.UTF_8)
        val regex = Regex("""<string\s+name="([^"]+)"[^>]*>([\s\S]*?)</string>""")
        return regex.findAll(text).associate { match ->
            val value = match.groupValues[2]
                .replace("\\'", "'")
                .replace("\\\"", "\"")
                .replace("&amp;", "&")
            match.groupValues[1] to value
        }
    }

    @Test
    fun allTenLocaleResourceFilesFormatCleanlyAndKeepAdjustedFigureFirstInReadingOrder() {
        val root = resDir()
        val start = LocalDate.of(2026, 4, 11)
        val end = LocalDate.of(2026, 4, 30)

        for ((language, dirName) in localeDirs) {
            val file = File(root, "$dirName/strings_assistant.xml")
            assertTrue("Missing $file", file.isFile)
            val entries = parseStrings(file)
            val locale = language.toLocale()
            val period = LocalizedDateRangeFormatter.format(start, end, language)
            assertTrue("Blank date range for $language", period.isNotBlank())

            for (key in requiredKeys) {
                assertTrue("Missing $key in $dirName", entries.containsKey(key))
            }

            // Dual figure (CF-01): adjusted 100,000 MUST come before base 250,000 in screen-reader order.
            val dual = String.format(locale, entries.getValue("assistant_allowance_after_bills_dual"), period, "100.000 đ", "3.000.000 đ", "250.000 đ")
            val adjustedIdx = dual.indexOf("100.000 đ")
            val baseIdx = dual.indexOf("250.000 đ")
            assertTrue("$language dual missing adjusted: $dual", adjustedIdx >= 0)
            assertTrue("$language dual missing base: $dual", baseIdx >= 0)
            assertTrue("$language dual must place adjusted before base: $dual", adjustedIdx < baseIdx)
            assertTrue("$language dual missing committed total: $dual", "3.000.000 đ" in dual)
            assertTrue("$language dual missing period range: $dual", period in dual)

            // Overcommitted (CF-06): adjusted 0 MUST come before base 250,000 in screen-reader order.
            val over = String.format(locale, entries.getValue("assistant_allowance_after_bills_overcommitted"), period, "0 đ", "5.500.000 đ", "500.000 đ", "250.000 đ")
            assertTrue("$language overcommitted must place adjusted 0 before base: $over", over.indexOf("0 đ") in 0 until over.indexOf("250.000 đ"))
            assertTrue("$language overcommitted missing bills total: $over", "5.500.000 đ" in over)
            assertTrue("$language overcommitted missing shortfall: $over", "500.000 đ" in over)

            // Verified zero (CF-02/03): mentions figure ONCE (no duplicate figure).
            val nonePending = String.format(locale, entries.getValue("assistant_allowance_after_bills_none_pending"), period, "250.000 đ")
            assertEquals("$language none_pending should show base figure once: $nonePending", 1, Regex.escape("250.000 đ").toRegex().findAll(nonePending).count())

            // Unavailable (CF-07): preserves base figure.
            val unavailablePeriod = String.format(locale, entries.getValue("assistant_allowance_after_bills_unavailable_with_period"), period, "250.000 đ")
            assertTrue("$language unavailable_with_period missing base: $unavailablePeriod", "250.000 đ" in unavailablePeriod)
            val unavailablePlain = String.format(locale, entries.getValue("assistant_allowance_after_bills_unavailable"), "250.000 đ")
            assertTrue("$language unavailable missing base: $unavailablePlain", "250.000 đ" in unavailablePlain)

            // No usable budget (CF-04): contains NO digits / daily figures.
            val noBudget = entries.getValue("assistant_allowance_after_bills_no_budget")
            assertTrue("$language no_budget blank", noBudget.isNotBlank())
            assertFalse("$language no_budget must contain no figures: $noBudget", noBudget.any(Char::isDigit))

            // Today context-only sentence.
            val today = String.format(locale, entries.getValue("assistant_allowance_after_bills_today_included"), "40.000 đ")
            assertTrue("$language today_included missing amount: $today", "40.000 đ" in today)
        }
    }

    @Test
    fun dateRangeFormatterCoversSameMonthCrossMonthAndCrossYearAcrossAllTenLocales() {
        val ranges = listOf(
            LocalDate.of(2026, 4, 11) to LocalDate.of(2026, 4, 30),
            LocalDate.of(2026, 4, 20) to LocalDate.of(2026, 5, 19),
            LocalDate.of(2026, 12, 20) to LocalDate.of(2027, 1, 19),
        )
        for (language in AppLanguage.supportedLanguages) {
            for ((start, end) in ranges) {
                val formatted = LocalizedDateRangeFormatter.format(start, end, language)
                assertTrue("Empty range for $language ($start..$end)", formatted.isNotBlank())
            }
        }
        assertEquals("April 11–30", LocalizedDateRangeFormatter.format(LocalDate.of(2026, 4, 11), LocalDate.of(2026, 4, 30), AppLanguage.EN))
        assertEquals("11–30 tháng 4", LocalizedDateRangeFormatter.format(LocalDate.of(2026, 4, 11), LocalDate.of(2026, 4, 30), AppLanguage.VI))
    }
}
