package com.example.student_wallet.feature.transaction.statement

import com.example.student_wallet.core.domain.model.*
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.ZoneId
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Test

class StatementTest {
    private val categories = listOf(
        Category(1, "Nhà", "🏠", TransactionType.EXPENSE, 0),
        Category(2, "Lương", "💸", TransactionType.INCOME, 0),
    )
    private val zone = ZoneId.of("Asia/Ho_Chi_Minh")
    private fun parse(text: String) = readStatement(text.byteInputStream())
    private fun Statement.check(existing: List<Transaction> = emptyList()) =
        preview(mapping(categories), categories, existing, zone)

    @Test fun csvHandlesBomQuotedSeparatorsAndNewlines() {
        val file = parse("\uFEFFNgày,Số tiền,Mô tả\r\n29/02/2024,\"-72,000\",\"Sách, \"\"A\"\"\nB\"\r\n")
        val tx = file.check().single().transaction!!
        assertEquals("Sách, \"A\"\nB", tx.note)
        assertEquals(72000L, tx.amount)
        assertEquals(TransactionType.EXPENSE, tx.type)
    }

    @Test fun rejectsInvalidDayFractionOverflowAndZero() {
        val file = parse("Date;Amount\n31/2/2026;9\n1/3/2026;123.45\n1/3/2026;999000001\n1/3/2026;0")
        assertEquals(listOf(Issue.DATE, Issue.AMOUNT, Issue.AMOUNT, Issue.AMOUNT), file.check().map { it.issue })
    }

    @Test fun duplicateInsideFileAndAgainstLedgerIgnoresCaseAndTime() {
        val file = parse("date;amount;note\n2026-12-15;-500;Ăn\n15/12/2026;-500;ăn\n15/12/2026;500;ăn")
        val rows = file.check()
        assertEquals(listOf(null, Issue.DUPLICATE, null), rows.map { it.issue })
        val tx = rows.first().transaction!!
        val existing = tx.copy(timestampEpochMillis = tx.timestampEpochMillis + 3600000)
        assertEquals(2, file.check(listOf(existing)).count { it.issue == Issue.DUPLICATE })
        assertEquals(TransactionType.INCOME, rows.last().transaction!!.type)
    }

    @Test fun customMappingAndUnsignedDebit() {
        val file = parse("Memo\tDebit\tWhen\nNhà\t2.000.000\t1/1/2026")
        val map = file.mapping(categories)
        assertFalse(map.valid)
        assertFalse(map.copy(date = 1).valid)
        val tx = file.preview(map.copy(date = 2), categories, emptyList(), zone).single().transaction!!
        assertEquals(2000000L, tx.amount)
        assertEquals(TransactionType.EXPENSE, tx.type)
    }

    private fun workbook(sheet: String): Statement {
        val buffer = ByteArrayOutputStream()
        ZipOutputStream(buffer).use { zip ->
            zip.putNextEntry(ZipEntry("xl/worksheets/sheet1.xml"))
            zip.write(sheet.toByteArray())
            zip.putNextEntry(ZipEntry("xl/sharedStrings.xml"))
            zip.write("<sst><si><t>Amount</t></si><si><t>Ăn sáng</t></si></sst>".toByteArray())
        }
        return readStatement(buffer.toByteArray().inputStream())
    }

    @Test fun xlsxPreservesSparseColumnsAndExcelDates() {
        val file = workbook("""
            <worksheet><sheetData>
            <row><c r="A1" t="inlineStr"><is><t>Date</t></is></c>
            <c r="C1" t="s"><v>0</v></c><c r="D1" t="inlineStr"><is><t>Note</t></is></c></row>
            <row><c r="A2"><v>45292.5</v></c><c r="C2"><v>-25000.0</v></c>
            <c r="D2" t="s"><v>1</v></c></row>
            </sheetData></worksheet>
        """.trimIndent())
        val tx = file.check().single().transaction!!
        assertEquals(25000L, tx.amount)
        assertEquals("Ăn sáng", tx.note)
        assertEquals(LocalDate.of(2024, 1, 1).atStartOfDay(zone).toInstant().toEpochMilli(), tx.timestampEpochMillis)
    }

    @Test fun refusesMalformedOrOversizedInput() {
        assertThrows(IllegalArgumentException::class.java) { parse("Date,Amount\n\"missing end,5") }
        assertThrows(IllegalArgumentException::class.java) { parse("a,b\n" + "1,2\n".repeat(MAX_ROWS)) }
        assertThrows(IllegalArgumentException::class.java) { workbook("<!DOCTYPE worksheet><worksheet/>") }
    }
}
