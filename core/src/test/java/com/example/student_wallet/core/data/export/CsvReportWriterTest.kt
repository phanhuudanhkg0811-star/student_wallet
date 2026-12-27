package com.example.student_wallet.core.data.export

import com.example.student_wallet.core.domain.export.ReportDocument
import com.example.student_wallet.core.domain.export.ReportSummaryRow
import com.example.student_wallet.core.domain.export.ReportTableSection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

class CsvReportWriterTest {

    @Test
    fun `write outputs UTF-8 BOM, escaped cells, and summary rows`() {
        val doc = ReportDocument(
            title = "Báo cáo chi tiêu",
            subtitle = "Tháng 11/2026",
            headers = listOf("Ngày", "Danh mục", "Ghi chú", "Số tiền"),
            rows = listOf(
                listOf("23/11/2026", "Ăn uống", "Cơm tấm, \"trà đá\"", "-45.000 đ"),
            ),
            summaryRows = listOf(
                ReportSummaryRow("Tổng chi", "45.000 đ"),
            ),
        )
        val out = ByteArrayOutputStream()

        CsvReportWriter.write(doc, out)

        val bytes = out.toByteArray()
        assertEquals(0xEF.toByte(), bytes[0])
        assertEquals(0xBB.toByte(), bytes[1])
        assertEquals(0xBF.toByte(), bytes[2])

        val text = String(bytes, 3, bytes.size - 3, StandardCharsets.UTF_8)
        assertTrue(text.contains("Báo cáo chi tiêu"))
        assertTrue(text.contains("\"Cơm tấm, \"\"trà đá\"\"\""))
        assertTrue(text.contains("Tổng chi,45.000 đ"))
    }

    @Test
    fun `write emits summary before multi-section tables without placeholder rows`() {
        val doc = ReportDocument(
            title = "Bảng tất toán nhóm",
            subtitle = "Đơn vị: VND",
            headers = emptyList(),
            rows = emptyList(),
            summaryRows = listOf(ReportSummaryRow("Tổng đã tất toán", "150.000 đ")),
            sections = listOf(
                ReportTableSection(
                    title = "Số dư thành viên",
                    headers = listOf("Thành viên", "Số dư"),
                    rows = listOf(listOf("An", "+150.000 đ")),
                ),
                ReportTableSection(
                    title = "Gợi ý tất toán tối ưu",
                    headers = listOf("Lượt", "Chuyển khoản", "Số tiền"),
                    rows = emptyList(),
                    emptyMessage = "Đã tất toán toàn bộ",
                ),
            ),
        )
        val out = ByteArrayOutputStream()

        CsvReportWriter.write(doc, out)

        val bytes = out.toByteArray()
        assertEquals(0xEF.toByte(), bytes[0])
        assertEquals(0xBB.toByte(), bytes[1])
        assertEquals(0xBF.toByte(), bytes[2])
        val text = String(bytes, 3, bytes.size - 3, StandardCharsets.UTF_8)
        assertTrue(text.indexOf("Tóm tắt") < text.indexOf("Số dư thành viên"))
        assertTrue(text.contains("Tổng đã tất toán,150.000 đ"))
        assertTrue(text.contains("Đã tất toán toàn bộ"))
        assertFalse(text.contains("---"))
    }

    @Test
    fun `escapeCell neutralizes spreadsheet formula injection while preserving signed numbers`() {
        assertEquals("'=SUM(A1:A2)", CsvReportWriter.escapeCell("=SUM(A1:A2)"))
        assertEquals("'+cmd|' /C calc'!A0", CsvReportWriter.escapeCell("+cmd|' /C calc'!A0"))
        assertEquals("\"'-@SUM(1,2)\"", CsvReportWriter.escapeCell("-@SUM(1,2)"))
        assertEquals("\"'@HYPERLINK(\"\"http://evil\"\")\"", CsvReportWriter.escapeCell("@HYPERLINK(\"http://evil\")"))
        assertEquals("'\t=1+1", CsvReportWriter.escapeCell("\t=1+1"))
        assertEquals("\"'\r=1+1\"", CsvReportWriter.escapeCell("\r=1+1"))

        assertEquals("-45.000 đ", CsvReportWriter.escapeCell("-45.000 đ"))
        assertEquals("+150.000 đ", CsvReportWriter.escapeCell("+150.000 đ"))
        assertEquals("\"-1,234.50 USD\"", CsvReportWriter.escapeCell("-1,234.50 USD"))

        // Leading whitespace / newline formula injection bypass checks
        assertEquals("' =SUM(A1)", CsvReportWriter.escapeCell(" =SUM(A1)"))
        assertEquals("'  +cmd|' /C calc'!A0", CsvReportWriter.escapeCell("  +cmd|' /C calc'!A0"))
        assertEquals("\"'\n=1+1\"", CsvReportWriter.escapeCell("\n=1+1"))
        assertEquals("'\tfoo", CsvReportWriter.escapeCell("\tfoo"))
        assertEquals("' -HYPERLINK(\"\"http://evil\"\")".replace("\"\"", "\"").let { "\"' -HYPERLINK(\"\"http://evil\"\")\"" }, CsvReportWriter.escapeCell(" -HYPERLINK(\"http://evil\")"))
        assertEquals(" -45.000 đ", CsvReportWriter.escapeCell(" -45.000 đ"))
    }
}
