package com.example.student_wallet.core.data.export

import com.example.student_wallet.core.domain.export.ReportDocument
import java.io.BufferedWriter
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets

/** Writes a [ReportDocument] as RFC 4180 CSV with UTF-8 BOM for desktop Excel compatibility. */
object CsvReportWriter {

    private const val CRLF = "\r\n"
    private val SAFE_SIGNED_NUMBER = Regex("""^[+-]\d[\d.,\s]*(?:[đ₫%]|\s?(?:VND|USD|EUR|JPY|KRW|THB|CNY))?$""")

    fun write(document: ReportDocument, outputStream: OutputStream) {
        // UTF-8 BOM ensures Microsoft Excel on Windows detects Vietnamese UTF-8 automatically.
        outputStream.write(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()))
        val writer = BufferedWriter(OutputStreamWriter(outputStream, StandardCharsets.UTF_8))

        writer.appendRow(listOf(document.title))
        if (document.subtitle.isNotBlank()) {
            writer.appendRow(listOf(document.subtitle))
        }
        writer.append(CRLF)

        if (document.sections.isNotEmpty()) {
            if (document.summaryRows.isNotEmpty()) {
                writer.appendRow(listOf("Tóm tắt"))
                document.summaryRows.forEach { summary ->
                    writer.appendRow(listOf(summary.label, summary.value))
                }
                writer.append(CRLF)
            }

            document.sections.forEachIndexed { index, section ->
                writer.appendRow(listOf(section.title))
                if (section.headers.isNotEmpty()) {
                    writer.appendRow(section.headers)
                }
                if (section.rows.isNotEmpty()) {
                    section.rows.forEach { row ->
                        writer.appendRow(row)
                    }
                } else if (!section.emptyMessage.isNullOrBlank()) {
                    writer.appendRow(listOf(section.emptyMessage))
                }
                if (index < document.sections.lastIndex) {
                    writer.append(CRLF)
                }
            }
        } else {
            if (document.headers.isNotEmpty()) {
                writer.appendRow(document.headers)
            }
            document.rows.forEach { row ->
                writer.appendRow(row)
            }

            if (document.summaryRows.isNotEmpty()) {
                writer.append(CRLF)
                document.summaryRows.forEach { summary ->
                    writer.appendRow(listOf(summary.label, summary.value))
                }
            }
        }
        writer.flush()
    }

    internal fun sanitizeFormulaCell(raw: String): String {
        if (raw.isEmpty()) return raw
        val first = raw[0]
        val trimmed = raw.trim()
        val firstNonWs = raw.trimStart().firstOrNull()
        val leadingControl = first == '\t' || first == '\r' || first == '\n'
        val formulaTrigger = firstNonWs == '=' || firstNonWs == '@' ||
            ((firstNonWs == '+' || firstNonWs == '-') && !SAFE_SIGNED_NUMBER.matches(trimmed))
        return if (leadingControl || formulaTrigger) "'$raw" else raw
    }

    internal fun escapeCell(raw: String): String {
        val safe = sanitizeFormulaCell(raw)
        val needsQuotes = safe.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        if (!needsQuotes) return safe
        val escaped = safe.replace("\"", "\"\"")
        return "\"$escaped\""
    }

    private fun BufferedWriter.appendRow(cells: List<String>) {
        append(cells.joinToString(separator = ",") { escapeCell(it) })
        append(CRLF)
    }
}
