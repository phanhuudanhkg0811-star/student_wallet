package com.example.student_wallet.core.data.export

import com.example.student_wallet.core.domain.export.ReportDocument
import com.example.student_wallet.core.domain.export.ReportSummaryRow
import com.example.student_wallet.core.domain.export.ReportTableSection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipInputStream

class XlsxReportWriterTest {

    @Test
    fun `columnName converts zero-based indexes to Excel letters`() {
        assertEquals("A", XlsxReportWriter.columnName(0))
        assertEquals("Z", XlsxReportWriter.columnName(25))
        assertEquals("AA", XlsxReportWriter.columnName(26))
    }

    @Test
    fun `write produces valid OOXML zip entries with XML-escaped Vietnamese text`() {
        val doc = ReportDocument(
            title = "Chi tiêu <Tháng 11>",
            subtitle = "SV HCMUS & Bạn bè",
            headers = listOf("Danh mục", "Số tiền"),
            rows = listOf(listOf("Ăn uống", "45.000 đ")),
            summaryRows = listOf(ReportSummaryRow("Tổng", "45.000 đ")),
        )
        val out = ByteArrayOutputStream()

        XlsxReportWriter.write(doc, out)

        val entries = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                entries[entry.name] = String(zip.readBytes(), StandardCharsets.UTF_8)
                entry = zip.nextEntry
            }
        }

        assertTrue(entries.containsKey("[Content_Types].xml"))
        assertTrue(entries.containsKey("_rels/.rels"))
        assertTrue(entries.containsKey("xl/workbook.xml"))
        assertTrue(entries.containsKey("xl/_rels/workbook.xml.rels"))
        assertTrue(entries.containsKey("xl/styles.xml"))
        val sheetXml = entries.getValue("xl/worksheets/sheet1.xml")
        assertTrue(sheetXml.contains("Chi tiêu &lt;Tháng 11&gt;"))
        assertTrue(sheetXml.contains("SV HCMUS &amp; Bạn bè"))
        assertTrue(sheetXml.contains("Ăn uống"))
    }

    @Test
    fun `write emits multi-section wrapped bordered OOXML with right-aligned numeric styles`() {
        val longNote = "Ghi chú chi tiêu siêu dài để kiểm tra tự động xuống dòng và chiều cao hàng động trong Excel OOXML."
        val doc = ReportDocument(
            title = "Bảng tất toán nhóm",
            subtitle = "Xuất ngoại tuyến",
            headers = emptyList(),
            rows = emptyList(),
            summaryRows = listOf(ReportSummaryRow("Tổng đã tất toán", "150.000 đ")),
            sections = listOf(
                ReportTableSection(
                    title = "Chi tiết các khoản chi hiệu lực",
                    headers = listOf("Ngày", "Tiêu đề & Ghi chú", "Số tiền"),
                    rows = listOf(listOf("19/12/2026", "Ăn tối\n$longNote", "300.000 đ")),
                    numericColumns = setOf(2),
                ),
            ),
        )
        val out = ByteArrayOutputStream()

        XlsxReportWriter.write(doc, out)

        val entries = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                entries[entry.name] = String(zip.readBytes(), StandardCharsets.UTF_8)
                entry = zip.nextEntry
            }
        }

        val stylesXml = entries.getValue("xl/styles.xml")
        assertTrue(stylesXml.contains("""wrapText="1""""))
        assertTrue(stylesXml.contains("""horizontal="right""""))
        assertTrue(stylesXml.contains("""style="thin""""))

        val sheetXml = entries.getValue("xl/worksheets/sheet1.xml")
        assertTrue(sheetXml.contains("""customHeight="1""""))
        assertTrue(sheetXml.contains("""width="58""""))
        assertTrue(sheetXml.contains("""s="${XlsxReportWriter.STYLE_BODY_NUMERIC}""""))
        assertTrue(sheetXml.indexOf("Tóm tắt") < sheetXml.indexOf("Chi tiết các khoản chi hiệu lực"))
    }

    @Test
    fun `escapeXml strips invalid XML 1_0 chars and unpaired surrogates while keeping valid emoji`() {
        val raw = "a\uD83Db\uDE00c\uFFFD\uFFFE\uFFFF\u0007d🍜e<>&\"'f\t\n\r"
        val escaped = XlsxReportWriter.escapeXml(raw)
        assertEquals("abc\uFFFDd🍜e&lt;&gt;&amp;&quot;&apos;f\t\n\r", escaped)
    }
}
