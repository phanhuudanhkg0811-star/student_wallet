package com.example.student_wallet.feature.scanner.receipt

import java.time.LocalDate
import java.util.Locale

/** Values read from a receipt; null means the value was not found. */
data class ParsedReceipt(
    val storeName: String? = null,
    val date: LocalDate? = null,
    val totalAmount: Long? = null,
    /** Top rows of the receipt that may describe the merchant. */
    val headerLines: List<String> = emptyList(),
    val totalRegion: ReceiptRegion? = null,
    val estimated: Boolean = false,
)

object ReceiptParser {

    private const val HEADER_ROWS = 8
    private const val NAME_ROWS = 5
    private const val MIN_NAME_LETTERS = 2
    private const val MAX_NAME_LENGTH = 60
    private const val LARGER_PRINT = 1.3

    private val contactLabels = listOf(
        "dia chi", "d c", "dc", "dt", "sdt", "dien thoai", "tel", "hotline", "phone", "fax",
        "mst", "ma so thue", "website", "www", "http", "email", "thanh pho", "tp hcm",
    )
    private val titleLabels = listOf(
        "hoa don", "phieu", "bill", "receipt", "invoice", "ngay", "date", "gio vao", "thu ngan",
        "nhan vien", "cashier", "ban so", "xin chao", "cam on", "kinh chao", "welcome",
    )

    // Matched with accents because the plain forms collide with common shop names.
    private val streetWords = Regex("""(?<!\p{L})(?:đường|phường|quận)(?!\p{L})""")
    private val districtNumber = Regex("""(?<!\p{L})(?:quận|quan|phường|q\.|p\.) ?\d""")
    private val spaces = Regex("""\s+""")

    fun parse(lines: List<RecognizedLine>, today: LocalDate): ParsedReceipt {
        val rows = ReceiptRows.group(lines)
        val header = rows.take(HEADER_ROWS)
            // Items start with the first price.
            .takeWhile { ReceiptTotalFinder.moneyValues(it.text).isEmpty() }
            .filterNot { isContact(it.text) }
        val total = ReceiptTotalFinder.find(rows)
        return ParsedReceipt(
            storeName = storeName(header),
            date = ReceiptDateParser.find(rows, today),
            totalAmount = total?.amount,
            estimated = total?.estimated == true,
            totalRegion = total?.let { rows[it.row].region() },
            headerLines = header.map { tidy(it.text) },
        )
    }

    private fun storeName(header: List<ReceiptRow>): String? {
        val titled = header.filterNot { ReceiptLabelKey(it.text).hasAny(titleLabels) }
            .filter { row -> row.text.count { it.isLetter() } >= MIN_NAME_LETTERS }
            .take(NAME_ROWS)
        val known = titled.firstOrNull { StoreCategoryMatcher.match(it.text) != null }
        val chosen = known ?: run {
            val plausible = titled.filter { looksLikeName(it.text) }
            val first = plausible.firstOrNull() ?: return null
            val largest = plausible.maxBy { it.height }
            if (largest.height >= first.height * LARGER_PRINT) largest else first
        }
        return tidy(chosen.text).take(MAX_NAME_LENGTH).trim().ifEmpty { null }
    }

    private fun looksLikeName(text: String): Boolean {
        val letters = text.count { it.isLetter() }
        val digits = text.count { it.isDigit() }
        return letters > digits * 2 && text.trim().firstOrNull()?.isDigit() == false
    }

    private fun isContact(text: String): Boolean {
        val lower = text.lowercase(Locale.ROOT)
        return ReceiptLabelKey(text).hasAny(contactLabels) ||
            streetWords.containsMatchIn(lower) ||
            districtNumber.containsMatchIn(lower)
    }

    private fun tidy(text: String): String =
        text.replace(spaces, " ").trim { !it.isLetterOrDigit() && it !in "()+" }
}
