package com.example.student_wallet.feature.transaction.statement

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler

internal const val MAX_ROWS = 5001 // includes header
private const val MAX_COLUMNS = 64
private const val MB = 1024 * 1024

internal data class Statement(val headers: List<String>, val rows: List<List<String>>, val excel: Boolean, val reportCurrency: String? = null)

internal fun readStatement(input: InputStream): Statement {
    val bytes = input.bounded(5 * MB)
    val excel = bytes.take(2) == listOf(80.toByte(), 75.toByte())
    val table = if (excel) workbook(bytes) else csv(bytes.decodeToString(throwOnInvalidSequence = true).removePrefix("\uFEFF"))
    // Only strip metadata when both the report signature and all column names match.
    if (table.firstOrNull()?.singleOrNull()?.startsWith("Báo cáo tài chính cá nhân (") == true) {
        val headers = listOf("Thời gian", "Loại", "Danh mục", "Phương thức", "Số tiền", "Ghi chú")
        require(table.getOrNull(2) == headers)
        val currency = table[1].single().substringAfter("Đơn vị: ").substringBefore(' ')
        require(currency in setOf("VND", "USD", "EUR"))
        val rows = table.drop(3).takeWhile { it.firstOrNull() != "Số giao dịch" }
        require(rows.size in 1 until MAX_ROWS && rows.all { it.size == headers.size })
        return Statement(headers, rows, excel, currency)
    }
    require(table.size in 2..MAX_ROWS && table.first().size >= 2)
    val headers = table.first()
    require(table.all { it.size <= headers.size })
    return Statement(headers, table.drop(1), excel)
}

private fun InputStream.bounded(limit: Int): ByteArray {
    val result = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val count = read(buffer)
        if (count < 0) return result.toByteArray()
        require(result.size() + count <= limit)
        result.write(buffer, 0, count)
    }
}

private fun csv(text: String): List<List<String>> {
    val header = text.lineSequence().first { it.isNotBlank() }
    val separator = listOf(',', ';', '\t').maxBy { delimiter -> header.count { it == delimiter } }
    val rows = mutableListOf<List<String>>()
    var row = mutableListOf<String>()
    val field = StringBuilder()
    var quoted = false
    var closed = false
    var i = 0
    while (i <= text.length) {
        val c = text.getOrNull(i++) ?: '\n'
        when {
            quoted && c == '"' && text.getOrNull(i) == '"' -> { field.append('"'); i++ }
            quoted && c == '"' -> { quoted = false; closed = true }
            quoted -> field.append(c)
            c == separator || c == '\n' || c == '\r' -> {
                require(row.size < MAX_COLUMNS)
                row.add(field.toString().trim())
                field.clear()
                closed = false
                if (c != separator) {
                    if (row.any { it.isNotEmpty() }) rows.add(row)
                    require(rows.size <= MAX_ROWS + 6)
                    row = mutableListOf()
                }
            }
            closed -> require(c.isWhitespace())
            c == '"' -> { require(field.isBlank()); quoted = true }
            else -> field.append(c)
        }
        require(field.length <= 4096)
    }
    require(!quoted)
    return rows
}

// Read the first standard worksheet only. Do not extract archive paths or evaluate formulas.
private fun workbook(bytes: ByteArray): List<List<String>> {
    var remaining = 16 * MB
    val parts = mutableMapOf<String, ByteArray>()
    ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
        var entries = 0
        while (true) {
            val entry = zip.nextEntry ?: break
            require(++entries <= 512)
            val content = zip.bounded(remaining)
            remaining -= content.size
            if (entry.name in setOf("xl/sharedStrings.xml", "xl/worksheets/sheet1.xml", "xl/workbook.xml")) {
                parts[entry.name] = content
            }
        }
    }
    val handler = SheetHandler()
    for (name in listOf("xl/workbook.xml", "xl/sharedStrings.xml", "xl/worksheets/sheet1.xml")) {
        val xml = parts[name] ?: continue
        val source = xml.decodeToString(throwOnInvalidSequence = true)
        require('\u0000' !in source && "<!DOCTYPE" !in source)
        val parser = SAXParserFactory.newInstance().apply { isNamespaceAware = true }.newSAXParser()
        parser.parse(org.xml.sax.InputSource(source.reader()), handler)
    }
    return handler.rows
}

private class SheetHandler : DefaultHandler() {
    val rows = mutableListOf<List<String>>()
    private val strings = mutableListOf<String>()
    private var row = mutableListOf<String>()
    private var type: String? = null
    private var reading = false
    private val value = StringBuilder()
    private var total = 0

    override fun startElement(uri: String, localName: String, qName: String, attrs: Attributes) {
        when (localName) {
            "workbookPr" -> require(attrs.getValue("date1904") !in listOf("1", "true"))
            "row" -> row = mutableListOf()
            "si" -> value.clear()
            "c" -> {
                val ref = attrs.getValue("r")?.takeWhile { it in 'A'..'Z' }
                if (!ref.isNullOrEmpty()) {
                    require(ref.length <= 2)
                    val col = ref.fold(0) { n, ch -> n * 26 + (ch - 'A') + 1 }
                    require(col in (row.size + 1)..MAX_COLUMNS)
                    while (row.size < col - 1) row.add("")
                }
                require(row.size < MAX_COLUMNS)
                type = attrs.getValue("t")
                value.clear()
            }
            "v", "t" -> reading = true
        }
    }

    override fun characters(ch: CharArray, start: Int, length: Int) {
        if (reading) {
            require(value.length + length <= 4096)
            value.append(ch, start, length)
        }
    }

    override fun endElement(uri: String, localName: String, qName: String) {
        when (localName) {
            "v", "t" -> reading = false
            "si" -> { require(strings.size < 100000); strings.add(value.toString().trim()) }
            "c" -> {
                val raw = value.toString().trim()
                val cell = when (type) {
                    "s" -> strings[raw.toInt()]
                    null, "n" -> if (raw.isEmpty()) "" else {
                        val number = raw.toBigDecimal().stripTrailingZeros()
                        require(number.scale() in -32..32)
                        // Keep Excel numeric fractions distinct from grouped text amounts.
                        val plain = number.toPlainString()
                        if (number.scale() == 3) plain + "0" else plain
                    }
                    else -> raw
                }
                total += cell.length
                require(total <= 5 * MB)
                row.add(cell)
            }
            "row" -> {
                if (row.any { it.isNotEmpty() }) rows.add(row)
                require(rows.size <= MAX_ROWS + 6)
            }
        }
    }
}
