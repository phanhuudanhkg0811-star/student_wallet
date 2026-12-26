package com.example.student_wallet.core.data.export

import com.example.student_wallet.core.domain.export.ReportDocument
import java.io.BufferedWriter
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * Pure-Kotlin OOXML `.xlsx` writer backed by [ZipOutputStream] so no heavyweight JVM Excel
 * libraries (e.g. Apache POI) are needed in the Android APK.
 */
object XlsxReportWriter {

    private const val MIN_COL_WIDTH = 12
    private const val MAX_COL_WIDTH = 58
    private const val BASE_ROW_HEIGHT = 20.0
    private const val LINE_HEIGHT_PT = 16.0
    private const val ROW_VERTICAL_PAD_PT = 8.0

    fun write(document: ReportDocument, outputStream: OutputStream) {
        val zip = ZipOutputStream(outputStream, StandardCharsets.UTF_8)
        zip.writeTextEntry("[Content_Types].xml", CONTENT_TYPES_XML)
        zip.writeTextEntry("_rels/.rels", ROOT_RELS_XML)
        zip.writeTextEntry("xl/workbook.xml", WORKBOOK_XML)
        zip.writeTextEntry("xl/_rels/workbook.xml.rels", WORKBOOK_RELS_XML)
        zip.writeTextEntry("xl/styles.xml", STYLES_XML)
        zip.putNextEntry(ZipEntry("xl/worksheets/sheet1.xml"))
        val writer = BufferedWriter(OutputStreamWriter(zip, StandardCharsets.UTF_8))
        writeSheetXml(document, writer)
        writer.flush()
        zip.closeEntry()
        // finish() finalizes the ZIP central directory without closing the caller's SAF stream.
        zip.finish()
        zip.flush()
    }

    internal fun columnName(zeroBasedIndex: Int): String {
        require(zeroBasedIndex >= 0) { "Column index must be non-negative: $zeroBasedIndex" }
        val builder = StringBuilder()
        var current = zeroBasedIndex
        while (current >= 0) {
            val remainder = current % 26
            builder.append(('A'.code + remainder).toChar())
            current = (current / 26) - 1
        }
        return builder.reverse().toString()
    }

    internal fun escapeXml(raw: String): String {
        val out = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val ch = raw[i]
            if (Character.isHighSurrogate(ch)) {
                if (i + 1 < raw.length && Character.isLowSurrogate(raw[i + 1])) {
                    out.append(ch)
                    out.append(raw[i + 1])
                    i += 2
                    continue
                }
                // Drop unpaired high surrogate (illegal in XML 1.0).
                i++
                continue
            }
            if (Character.isLowSurrogate(ch)) {
                // Drop unpaired low surrogate (illegal in XML 1.0).
                i++
                continue
            }
            when (ch) {
                '&' -> out.append("&amp;")
                '<' -> out.append("&lt;")
                '>' -> out.append("&gt;")
                '"' -> out.append("&quot;")
                '\'' -> out.append("&apos;")
                else -> {
                    // Strip XML 1.0 disallowed control characters and non-characters (0xFFFE, 0xFFFF).
                    val code = ch.code
                    val validControl = ch == '\t' || ch == '\n' || ch == '\r'
                    val isNonChar = code == 0xFFFE || code == 0xFFFF
                    if ((code >= 0x20 || validControl) && !isNonChar) {
                        out.append(ch)
                    }
                }
            }
            i++
        }
        return out.toString()
    }

    private fun computeColumnWidths(document: ReportDocument): IntArray {
        val columnCount = if (document.sections.isNotEmpty()) {
            max(
                document.sections.maxOfOrNull { section ->
                    max(section.headers.size, section.rows.maxOfOrNull { it.size } ?: 0)
                } ?: 2,
                2,
            )
        } else {
            max(
                document.headers.size,
                max(document.rows.maxOfOrNull { it.size } ?: 0, 2),
            )
        }

        return IntArray(columnCount) { colIdx ->
            var maxLen = 0
            fun consider(text: String?) {
                if (text.isNullOrEmpty()) return
                val longestLine = text.split('\n').maxOfOrNull { it.length } ?: text.length
                if (longestLine > maxLen) maxLen = longestLine
            }

            if (document.sections.isNotEmpty()) {
                document.sections.forEach { section ->
                    consider(section.headers.getOrNull(colIdx))
                    section.rows.forEach { row -> consider(row.getOrNull(colIdx)) }
                }
            } else {
                consider(document.headers.getOrNull(colIdx))
                document.rows.forEach { row -> consider(row.getOrNull(colIdx)) }
            }

            if (colIdx == 0) {
                document.summaryRows.forEach { consider(it.label) }
            } else if (colIdx == 1) {
                document.summaryRows.forEach { consider(it.value) }
            }

            min(MAX_COL_WIDTH, max(MIN_COL_WIDTH, maxLen + 4))
        }
    }

    private fun computeRowHeight(cells: List<StyledCell>, colWidths: IntArray, minHeight: Double = BASE_ROW_HEIGHT): Double {
        var maxLines = 1
        cells.forEachIndexed { colIdx, cell ->
            if (cell.value.isEmpty()) return@forEachIndexed
            val colWidth = colWidths.getOrElse(colIdx) { MIN_COL_WIDTH }.coerceAtLeast(8)
            val lines = cell.value.split('\n').sumOf { part ->
                if (part.isEmpty()) 1 else max(1, ceil(part.length.toDouble() / colWidth.toDouble()).toInt())
            }
            if (lines > maxLines) maxLines = lines
        }
        return max(minHeight, maxLines * LINE_HEIGHT_PT + ROW_VERTICAL_PAD_PT)
    }

    private fun writeSheetXml(document: ReportDocument, sb: Appendable) {
        val colWidths = computeColumnWidths(document)

        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append(
            """<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""",
        )
        sb.append("<cols>")
        colWidths.forEachIndexed { idx, width ->
            val colNumber = idx + 1
            sb.append("""<col min="$colNumber" max="$colNumber" width="$width" customWidth="1"/>""")
        }
        sb.append("</cols>")
        sb.append("<sheetData>")

        var rowNumber = 1
        sb.appendRow(
            rowNumber++,
            listOf(StyledCell(document.title, styleIndex = STYLE_TITLE)),
            colWidths,
            minHeight = 26.0,
        )
        if (document.subtitle.isNotBlank()) {
            sb.appendRow(
                rowNumber++,
                listOf(StyledCell(document.subtitle, styleIndex = STYLE_SUBTITLE)),
                colWidths,
                minHeight = 20.0,
            )
        }
        rowNumber++ // visual spacing row before content

        if (document.sections.isNotEmpty()) {
            if (document.summaryRows.isNotEmpty()) {
                sb.appendRow(
                    rowNumber++,
                    listOf(StyledCell("Tóm tắt", styleIndex = STYLE_SECTION_TITLE)),
                    colWidths,
                    minHeight = 22.0,
                )
                document.summaryRows.forEach { summary ->
                    sb.appendRow(
                        rowNumber++,
                        listOf(
                            StyledCell(summary.label, styleIndex = STYLE_SUMMARY_LABEL),
                            StyledCell(summary.value, styleIndex = STYLE_SUMMARY_VALUE),
                        ),
                        colWidths,
                    )
                }
                rowNumber++
            }

            document.sections.forEachIndexed { sectionIndex, section ->
                sb.appendRow(
                    rowNumber++,
                    listOf(StyledCell(section.title, styleIndex = STYLE_SECTION_TITLE)),
                    colWidths,
                    minHeight = 22.0,
                )
                if (section.headers.isNotEmpty()) {
                    sb.appendRow(
                        rowNumber++,
                        section.headers.map { StyledCell(it, styleIndex = STYLE_HEADER) },
                        colWidths,
                        minHeight = 22.0,
                    )
                }
                if (section.rows.isNotEmpty()) {
                    section.rows.forEachIndexed { rowIdx, row ->
                        val isZebra = rowIdx % 2 == 1
                        sb.appendRow(
                            rowNumber++,
                            row.mapIndexed { colIdx, value ->
                                val isNumeric = colIdx in section.numericColumns
                                val style = when {
                                    isZebra && isNumeric -> STYLE_ZEBRA_NUMERIC
                                    isZebra -> STYLE_ZEBRA_TEXT
                                    isNumeric -> STYLE_BODY_NUMERIC
                                    else -> STYLE_BODY_TEXT
                                }
                                StyledCell(value, styleIndex = style)
                            },
                            colWidths,
                        )
                    }
                } else if (!section.emptyMessage.isNullOrBlank()) {
                    sb.appendRow(
                        rowNumber++,
                        listOf(StyledCell(section.emptyMessage, styleIndex = STYLE_BODY_TEXT)),
                        colWidths,
                    )
                }
                if (sectionIndex < document.sections.lastIndex) {
                    rowNumber++
                }
            }
        } else {
            if (document.headers.isNotEmpty()) {
                sb.appendRow(
                    rowNumber++,
                    document.headers.map { StyledCell(it, styleIndex = STYLE_HEADER) },
                    colWidths,
                    minHeight = 22.0,
                )
            }
            document.rows.forEachIndexed { idx, row ->
                val style = if (idx % 2 == 1) STYLE_ZEBRA_TEXT else STYLE_BODY_TEXT
                sb.appendRow(
                    rowNumber++,
                    row.map { StyledCell(it, styleIndex = style) },
                    colWidths,
                )
            }
            if (document.summaryRows.isNotEmpty()) {
                rowNumber++
                document.summaryRows.forEach { summary ->
                    sb.appendRow(
                        rowNumber++,
                        listOf(
                            StyledCell(summary.label, styleIndex = STYLE_SUMMARY_LABEL),
                            StyledCell(summary.value, styleIndex = STYLE_SUMMARY_VALUE),
                        ),
                        colWidths,
                    )
                }
            }
        }

        sb.append("</sheetData></worksheet>")
    }

    private fun Appendable.appendRow(
        rowNumber: Int,
        cells: List<StyledCell>,
        colWidths: IntArray,
        minHeight: Double = BASE_ROW_HEIGHT,
    ) {
        val height = computeRowHeight(cells, colWidths, minHeight)
        val heightStr = String.format(Locale.US, "%.1f", height)
        append("""<row r="$rowNumber" ht="$heightStr" customHeight="1">""")
        cells.forEachIndexed { colIndex, cell ->
            val ref = "${columnName(colIndex)}$rowNumber"
            append("""<c r="$ref" t="inlineStr" s="${cell.styleIndex}">""")
            append("""<is><t xml:space="preserve">${escapeXml(cell.value)}</t></is>""")
            append("</c>")
        }
        append("</row>")
    }

    private fun ZipOutputStream.writeTextEntry(path: String, content: String) {
        putNextEntry(ZipEntry(path))
        write(content.toByteArray(StandardCharsets.UTF_8))
        closeEntry()
    }

    private data class StyledCell(
        val value: String,
        val styleIndex: Int,
    )

    internal const val STYLE_BODY_TEXT = 0
    internal const val STYLE_SUMMARY_LABEL = 1
    internal const val STYLE_HEADER = 2
    internal const val STYLE_TITLE = 3
    internal const val STYLE_SUBTITLE = 4
    internal const val STYLE_SECTION_TITLE = 5
    internal const val STYLE_BODY_NUMERIC = 6
    internal const val STYLE_ZEBRA_TEXT = 7
    internal const val STYLE_ZEBRA_NUMERIC = 8
    internal const val STYLE_SUMMARY_VALUE = 9

    private const val CONTENT_TYPES_XML =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
            """<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""" +
            """<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""" +
            """<Default Extension="xml" ContentType="application/xml"/>""" +
            """<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>""" +
            """<Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""" +
            """<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>""" +
            """</Types>"""

    private const val ROOT_RELS_XML =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
            """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
            """<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>""" +
            """</Relationships>"""

    private const val WORKBOOK_XML =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
            """<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" """ +
            """xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">""" +
            """<sheets><sheet name="Report" sheetId="1" r:id="rId1"/></sheets>""" +
            """</workbook>"""

    private const val WORKBOOK_RELS_XML =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
            """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
            """<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>""" +
            """<Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>""" +
            """</Relationships>"""

    // OOXML requires fillId 0 = none and fillId 1 = gray125 before custom solid fills.
    private const val STYLES_XML =
        """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
            """<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""" +
            """<fonts count="4">""" +
            """<font><sz val="11"/><name val="Calibri"/></font>""" +
            """<font><b/><sz val="11"/><name val="Calibri"/></font>""" +
            """<font><b/><sz val="14"/><color rgb="FF006C51"/><name val="Calibri"/></font>""" +
            """<font><b/><sz val="11"/><color rgb="FF006C51"/><name val="Calibri"/></font>""" +
            """</fonts>""" +
            """<fills count="5">""" +
            """<fill><patternFill patternType="none"/></fill>""" +
            """<fill><patternFill patternType="gray125"/></fill>""" +
            """<fill><patternFill patternType="solid"><fgColor rgb="FFE0F2EC"/><bgColor indexed="64"/></patternFill></fill>""" +
            """<fill><patternFill patternType="solid"><fgColor rgb="FFF5FBF7"/><bgColor indexed="64"/></patternFill></fill>""" +
            """<fill><patternFill patternType="solid"><fgColor rgb="FFEDF7F3"/><bgColor indexed="64"/></patternFill></fill>""" +
            """</fills>""" +
            """<borders count="2">""" +
            """<border><left/><right/><top/><bottom/><diagonal/></border>""" +
            """<border>""" +
            """<left style="thin"><color rgb="FFD5E0DA"/></left>""" +
            """<right style="thin"><color rgb="FFD5E0DA"/></right>""" +
            """<top style="thin"><color rgb="FFD5E0DA"/></top>""" +
            """<bottom style="thin"><color rgb="FFD5E0DA"/></bottom>""" +
            """<diagonal/>""" +
            """</border>""" +
            """</borders>""" +
            """<cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>""" +
            """<cellXfs count="10">""" +
            """<xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0" applyBorder="1" applyAlignment="1"><alignment wrapText="1" vertical="top"/></xf>""" +
            """<xf numFmtId="0" fontId="1" fillId="0" borderId="1" xfId="0" applyFont="1" applyBorder="1" applyAlignment="1"><alignment wrapText="1" vertical="top"/></xf>""" +
            """<xf numFmtId="0" fontId="1" fillId="2" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment wrapText="1" vertical="center"/></xf>""" +
            """<xf numFmtId="0" fontId="2" fillId="0" borderId="0" xfId="0" applyFont="1" applyAlignment="1"><alignment wrapText="1" vertical="center"/></xf>""" +
            """<xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0" applyAlignment="1"><alignment wrapText="1" vertical="center"/></xf>""" +
            """<xf numFmtId="0" fontId="3" fillId="4" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment wrapText="1" vertical="center"/></xf>""" +
            """<xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0" applyBorder="1" applyAlignment="1"><alignment horizontal="right" wrapText="1" vertical="top"/></xf>""" +
            """<xf numFmtId="0" fontId="0" fillId="3" borderId="1" xfId="0" applyFill="1" applyBorder="1" applyAlignment="1"><alignment wrapText="1" vertical="top"/></xf>""" +
            """<xf numFmtId="0" fontId="0" fillId="3" borderId="1" xfId="0" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" wrapText="1" vertical="top"/></xf>""" +
            """<xf numFmtId="0" fontId="1" fillId="0" borderId="1" xfId="0" applyFont="1" applyBorder="1" applyAlignment="1"><alignment horizontal="right" wrapText="1" vertical="top"/></xf>""" +
            """</cellXfs>""" +
            """</styleSheet>"""
}
