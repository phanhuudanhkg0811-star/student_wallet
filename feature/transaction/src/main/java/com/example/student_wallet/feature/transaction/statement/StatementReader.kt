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

internal data class Statement(val headers: List<String>, val rows: List<List<String>>, val excel: Boolean, val reportCurrency: String? = null,
    val bank: String? = null, val headerIndex: Int = 0, val opening: Long? = null, val closing: Long? = null)

internal fun readStatement(input: InputStream): Statement {
    val bytes = input.bounded(5 * MB)
    val excel = bytes.size >= 4 &&
        bytes[0] == 0x50.toByte() &&
        bytes[1] == 0x4B.toByte() &&
        bytes[2] == 0x03.toByte() &&
        bytes[3] == 0x04.toByte()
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
    return bankStatement(table, excel)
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
    val lines = text.lineSequence().filter { it.isNotBlank() }.take(40).toList()
    val delimiters = listOf(',', ';', '\t')
    val separator = lines.firstNotNullOfOrNull { line ->
        if (line.length > 8192) null else delimiters.firstOrNull { delimiter ->
            delimiter in line && line.split(delimiter).map { it.trim().trim('"') }.isBankHeader()
        }
    } ?: delimiters.maxBy { delimiter -> lines.firstOrNull()?.count { it == delimiter } ?: 0 }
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
                    require(rows.size <= MAX_ROWS + 48)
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
    val needed = setOf("xl/sharedStrings.xml", "xl/worksheets/sheet1.xml", "xl/workbook.xml")
    val parts = mutableMapOf<String, ByteArray>()
    ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
        var entries = 0
        while (true) {
            val entry = zip.nextEntry ?: break
            require(++entries <= 512)
            val normalizedName = entry.name.replace('\\', '/').trimStart('/')
            if (normalizedName in needed) {
                val content = zip.bounded(remaining)
                remaining -= content.size
                parts[normalizedName] = content
            } else {
                zip.closeEntry()
            }
        }
    }
    val handler = SheetHandler()
    for (name in listOf("xl/workbook.xml", "xl/sharedStrings.xml", "xl/worksheets/sheet1.xml")) {
        val xml = parts[name] ?: continue
        val source = xml.decodeToString(throwOnInvalidSequence = true)
        require(
            '\u0000' !in source &&
                !source.contains("<!DOCTYPE", ignoreCase = true) &&
                !source.contains("<!ENTITY", ignoreCase = true),
        )
        val parser = SAXParserFactory.newInstance().apply {
            isNamespaceAware = true
            isXIncludeAware = false
            runCatching { setFeature(javax.xml.XMLConstants.FEATURE_SECURE_PROCESSING, true) }
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            runCatching { setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
        }.newSAXParser()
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
    private var inPhonetic = false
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
            "rPh" -> inPhonetic = true
            "v", "t" -> reading = !inPhonetic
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
            "rPh" -> inPhonetic = false
            "v", "t" -> reading = false
            "si" -> { require(strings.size < 100000); strings.add(value.toString().trim()) }
            "c" -> {
                val raw = value.toString().trim()
                val cell = when (type) {
                    "s" -> {
                        val idx = raw.toIntOrNull() ?: throw IllegalArgumentException("Invalid shared string index")
                        strings.getOrNull(idx) ?: throw IllegalArgumentException("Shared string index out of bounds")
                    }
                    null, "n" -> if (raw.isEmpty()) "" else {
                        val number = (raw.toBigDecimalOrNull() ?: throw IllegalArgumentException("Invalid numeric cell"))
                            .stripTrailingZeros()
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
                require(rows.size <= MAX_ROWS + 48)
            }
        }
    }
}
