package com.example.student_wallet.feature.scanner.receipt

import com.example.student_wallet.core.domain.payment.VietnameseText
import java.time.DateTimeException
import java.time.LocalDate
import java.util.Locale

internal object ReceiptDateParser {

    private const val MIN_YEAR = 2000

    private val dayFirst = Regex(
        """(?<!\d)(?<!\d[./\-])(\d{1,2}) ?([./\-]) ?(\d{1,2}) ?\2 ?(\d{4}|\d{2})(?!\d)(?![./\-]\d)""",
    )
    private val yearFirst = Regex(
        """(?<!\d)((?:19|20)\d{2})([./\-])(\d{1,2})\2(\d{1,2})(?!\d)""",
    )

    // Electronic invoices may print the English word between the Vietnamese one and the number.
    private val written = Regex(
        """ngay\D{0,12}?(\d{1,2})\D{0,12}?thang\D{0,12}?(\d{1,2})\D{0,12}?nam\D{0,12}?(\d{4})""",
    )
    private val writtenYear = Regex("""(?<!\p{L})[nN]\p{L}[mM]\W{0,3}(?:19|20)\d\d(?!\d)""")

    private val unrelatedLabels = listOf(
        "hsd", "han su dung", "het han", "den ngay", "den het", "ap dung", "khuyen mai",
        "valid", "expiry", "expired", "sinh nhat", "ngay sinh", "doi tra",
    )
    private val dateLabels = listOf("ngay", "date", "gio", "thoi gian")

    /** The purchase date, preferring rows that are labelled as a date. */
    fun find(rows: List<ReceiptRow>, today: LocalDate): LocalDate? {
        // One day of slack covers a cash register running slightly ahead.
        val latest = today.plusDays(1)
        val dated = rows.mapNotNull { row ->
            val key = ReceiptLabelKey(row.text)
            if (key.hasAny(unrelatedLabels)) return@mapNotNull null
            val date = datesIn(row.text)
                .firstOrNull { it.year >= MIN_YEAR && !it.isAfter(latest) }
                ?: return@mapNotNull null
            key.hasAny(dateLabels) to date
        }
        return (dated.firstOrNull { it.first } ?: dated.firstOrNull())?.second
    }

    /** Blanks out dates so that their parts are not read as money. */
    fun removeDates(text: String): String =
        text.replace(yearFirst, " ")
            .replace(dayFirst, " ")
            .replace(writtenYear, " ")

    private fun datesIn(text: String): List<LocalDate> {
        val plain = VietnameseText.removeDiacritics(text.lowercase(Locale.ROOT))
        val fromWords = written.findAll(plain).mapNotNull {
            val (day, month, year) = it.destructured
            dateOf(year.toInt(), month.toInt(), day.toInt())
        }
        val fromYearFirst = yearFirst.findAll(text).mapNotNull {
            val (year, _, month, day) = it.destructured
            dateOf(year.toInt(), month.toInt(), day.toInt())
        }
        val fromDayFirst = dayFirst.findAll(text).mapNotNull {
            val (day, _, month, year) = it.destructured
            val fullYear = if (year.length == 2) MIN_YEAR + year.toInt() else year.toInt()
            dateOf(fullYear, month.toInt(), day.toInt())
        }
        return (fromWords + fromYearFirst + fromDayFirst).toList()
    }

    private fun dateOf(year: Int, month: Int, day: Int): LocalDate? = try {
        LocalDate.of(year, month, day)
    } catch (e: DateTimeException) {
        null
    }
}
