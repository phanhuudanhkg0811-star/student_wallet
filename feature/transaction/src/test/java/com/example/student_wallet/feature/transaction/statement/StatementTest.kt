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

    @Test fun syntheticPreamblesAndTwoMoneyColumns() {
        for (bank in listOf("Vietcombank", "MB Bank", "Techcombank", "BIDV", "VietinBank",
            "ACB", "TPBank", "VPBank", "Agribank", "Sacombank")) {
            val file = parse("$bank\nSố dư đầu kỳ;200000\nNgày GD;Ghi nợ;Ghi có;Diễn giải\n" +
                "02/01/2027;50000;;Mua sách\n03/01/2027;0;70000;Lương\nSố dư cuối kỳ;220000")
            assertEquals(bank, file.bank)
            val rows = file.check()
            assertEquals(listOf(4, 5), rows.map { it.number })
            assertEquals(listOf(TransactionType.EXPENSE, TransactionType.INCOME), rows.map { it.transaction?.type })
            assertEquals(0L, file.balanceDelta(rows))
            assertEquals(-500L, file.copy(closing = 220500).balanceDelta(rows))
        }
    }

    @Test fun syntheticLayoutsHandleReorderedColumnsAndBankAliases() {
        val examples = listOf(
            "VCB\nNội dung;Ghi có;Ngày GD;Ghi nợ\nSách;;02.01.2027;25 000",
            "MB Bank\nDate,Description,Amount\n2027-01-02,Sách,\"-25,000.00\"",
            "TCB\nTransaction date\tMemo\tDebit\tCredit\n2027/01/02\tSách\t25000\t-",
            "BIDV\nNgày hạch toán;Số tiền;Diễn giải\n02/01/2027;(25.000) VND;Sách",
            "Vietin Bank\nSố tiền ghi nợ;Số tiền ghi có;Ngày GD;Ghi chú\n25000;0;02-01-2027;Sách",
            "ACB\nPosting Date;Withdrawal;Deposit;Remark\n02/01/2027;25000;;Sách",
            "TP Bank\nNgày giao dịch;Tiền vào;Tiền ra;Nội dung\n02/01/2027;;25.000;Sách",
            "VP Bank\nDate;Amount;Description\n2027-01-02T08:30;−25000;Sách",
            "Agribank\nNgày;Phát sinh nợ;Phát sinh có;Mô tả\n02/01/2027;25.000,00;;Sách",
            "Sacombank\nDetails;Transaction Amount;Txn Date\nSách;-25000;2027-01-02",
        )
        examples.forEach { csv ->
            val file = parse(csv)
            assertNotNull(csv, file.bank)
            val tx = file.check().single().transaction
            assertEquals(csv, 25000L, tx?.amount)
            assertEquals(csv, TransactionType.EXPENSE, tx?.type)
            assertEquals(csv, "Sách", tx?.note)
            assertEquals(csv, Issue.DUPLICATE, file.check(listOf(requireNotNull(tx))).single().issue)
        }
    }

    @Test fun balanceAndFeeColumnsAreNotTheTransactionAmount() {
        val file = parse("Ngày;Số tiền dư;Amount fee;Số tiền giao dịch\n02/01/2027;800000;2000;-50000")
        assertEquals(3, file.mapping(categories).amount)
        assertEquals(50000L, file.check().single().transaction?.amount)
    }

    @Test fun bilingualSplitColumnsIgnoreEmptyPaddingAndAccountNumber() {
        val file = parse("123456;Số dư đầu kỳ;200.000\nNgày GD;Số tiền ghi nợ / Debit;Số tiền ghi có / Credit;Diễn giải\n" +
            "02.01.2027 08:30;25\u00a0000 VND;;Sách;;\n2027/01/03;;50.000,00;Học bổng;\nSố dư cuối kỳ: 225.000")
        val rows = file.check()
        assertEquals(200000L, file.opening)
        assertEquals(listOf(25000L, 50000L), rows.map { it.transaction?.amount })
        assertEquals(0L, file.balanceDelta(rows))
        assertThrows(IllegalArgumentException::class.java) { parse("Date;Amount\n2027/01/03;50000;extra") }
    }

    @Test fun accountingNegativesRequireOneUnambiguousSign() {
        val file = parse("Date;Amount\n02.01.2027;(25.000) VND\n02.01.2027;(-25.000)\n02.01.2027;(25.50)\n02.01/2027;25000")
        val rows = file.check()
        assertEquals(TransactionType.EXPENSE, rows.first().transaction?.type)
        assertEquals(25000L, rows.first().transaction?.amount)
        assertEquals(listOf(null, Issue.AMOUNT, Issue.AMOUNT, Issue.DATE), rows.map { it.issue })
    }

    @Test fun separatorComesFromHeaderEvenWithCommasInAmounts() {
        val file = parse("VCB\nDate;Amount;Memo\n2027-01-01;1,000,000;one,two,three")
        assertEquals(1000000L, file.check().single().transaction?.amount)
    }

    @Test fun ambiguousAmountsDoNotBecomeTransfers() {
        val file = parse("Date,Debit,Credit,Description\n2027-01-01,4,2,BIDV\n2027-01-02,,0,MB Bank\n2027-01-03,x,3,ACB")
        assertNull(file.bank)
        assertTrue(file.check().all { it.issue == Issue.AMOUNT })
    }

    @Test fun transferAndCategoryHintsRemainReviewable() {
        val file = parse("Ngày,Số tiền,Nội dung\n2027-01-01,-25000,Cà phê")
        val available = categories + Category(3, "Ăn uống", "A", TransactionType.EXPENSE, 0)
        val keys = LedgerKeys(emptyList(), zone, false, setOf(TransferKey(LocalDate.of(2027,1,1), 25000, TransactionType.EXPENSE)))
        val row = file.preview(file.mapping(available).copy(suggest = true), available, keys, zone).single()
        assertTrue(row.transfer)
        assertEquals(Issue.DUPLICATE, row.issue)
        assertEquals(3L, row.transaction?.categoryId)
    }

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

    @Test fun rowCategoryOverrideMustExistAndMatchTransactionType() {
        val available = categories + Category(3, "Đồ ăn", "🍜", TransactionType.EXPENSE, 0)
        val file = parse("Date,Amount,Note\n2026-01-01,-12000,Lunch")
        val map = file.mapping(available)
        val default = file.preview(map, available, emptyList(), zone).single()
        val changed = file.preview(map, available, emptyList(), zone, mapOf(2 to 3)).single()
        val mismatch = file.preview(map, available, emptyList(), zone, mapOf(2 to 2)).single()

        assertEquals(1L, default.transaction?.categoryId)
        assertEquals(3L, changed.transaction?.categoryId)
        assertNull(changed.issue)
        assertEquals(Issue.CATEGORY, mismatch.issue)
        assertEquals(default.transaction, mismatch.transaction)
    }

    @Test fun duplicateIdentityDoesNotDependOnSelectedCategory() {
        val available = categories + Category(3, "Đồ ăn", "🍜", TransactionType.EXPENSE, 0)
        val file = parse("Date,Amount,Note\n2026-01-01,-12000,Lunch")
        val map = file.mapping(available)
        val existing = file.preview(map, available, emptyList(), zone).single().transaction!!

        val row = file.preview(map, available, listOf(existing), zone, mapOf(2 to 3)).single()

        assertEquals(3L, row.transaction?.categoryId)
        assertEquals(Issue.DUPLICATE, row.issue)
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

    @Test fun xlsxDetectsSplitColumnsWithSparseValuesAndBalances() {
        val file = workbook("""
            <worksheet><sheetData>
            <row><c r="A1" t="inlineStr"><is><t>VCB</t></is></c></row>
            <row><c r="A2" t="inlineStr"><is><t>Opening balance</t></is></c><c r="B2"><v>200000</v></c></row>
            <row><c r="A3" t="inlineStr"><is><t>Date</t></is></c><c r="B3" t="inlineStr"><is><t>Credit</t></is></c>
            <c r="C3" t="inlineStr"><is><t>Debit</t></is></c><c r="D3" t="inlineStr"><is><t>Note</t></is></c></row>
            <row><c r="A4"><v>45292</v></c><c r="C4"><v>25000</v></c><c r="D4" t="s"><v>1</v></c></row>
            <row><c r="A5"><v>45293</v></c><c r="B5"><v>70000</v></c></row>
            <row><c r="A6" t="inlineStr"><is><t>Closing balance</t></is></c><c r="B6"><v>245000</v></c></row>
            </sheetData></worksheet>
        """.trimIndent())
        assertEquals("Vietcombank", file.bank)
        val rows = file.check()
        assertEquals(listOf(TransactionType.EXPENSE, TransactionType.INCOME), rows.map { it.transaction?.type })
        assertEquals(0L, file.balanceDelta(rows))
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
        assertEquals(LocalDate.of(2024, 1, 1).atTime(12, 0).atZone(zone).toInstant().toEpochMilli(), tx.timestampEpochMillis)
    }

    @Test fun keepsSeparateTimesButSkipsReplays() {
        val file = parse("Date;Amount;Note\n12/12/2026 08:00;−15.000 đ;Cafe\n12/12/2026 18:00;-15.000,00;Cafe")
        val rows = file.check()
        assertTrue(rows.all { it.issue == null && it.transaction?.amount == 15000L })
        assertTrue(file.check(rows.map { it.transaction!! }).all { it.issue == Issue.DUPLICATE })
    }

    @Test fun rejectsInvalidTimesAndOversizedNotes() {
        assertEquals(Issue.DATE, parse("Date;Amount\n12/12/2026 26:10;100").check().single().issue)
        val long = parse("Date;Amount;Note\n12/12/2026;100;" + "a".repeat(501))
        assertEquals(Issue.NOTE, long.check().single().issue)
    }

    @Test fun personalReportPreservesExpenseAndSkipsTotals() {
        val file = parse("""
            Báo cáo tài chính cá nhân (Tất cả thời gian)
            Xuất lúc 10/12/2026 18:00 · Đơn vị: VND (đ)

            Thời gian,Loại,Danh mục,Phương thức,Số tiền,Ghi chú
            10/12/2026 10:20,Chi tiêu,Nhà,MoMo,−72.000 đ,-
            Số giao dịch,1
            Tổng chi,72.000 đ
        """.trimIndent())
        val tx = file.check().single().transaction!!
        assertEquals(72000L, tx.amount)
        assertEquals(PaymentMethod.MOMO, tx.paymentMethod)
        assertEquals("", tx.note)
        assertEquals(Issue.DUPLICATE, file.check(listOf(tx.copy(timestampEpochMillis = tx.timestampEpochMillis + 59000))).single().issue)
    }

    @Test fun personalUsdCsvImportsProtectedIncome() {
        checkProtectedPersonalCsvIncome("USD", "\$")
    }

    @Test fun personalEurCsvImportsProtectedIncome() {
        checkProtectedPersonalCsvIncome("EUR", "€")
    }

    private fun checkProtectedPersonalCsvIncome(currency: String, symbol: String) {
        val file = personalCsv(
            currency, symbol,
            "10/12/2026 10:20,Thu nhập,Lương,Chuyển khoản,\"'+${symbol}1,250\",-",
        )
        assertNull("$currency grouped income issue", file.check().single().issue)
        val tx = file.check().single().transaction!!
        assertEquals(1250L, tx.amount)
        assertEquals(TransactionType.INCOME, tx.type)
        assertEquals(PaymentMethod.BANK_TRANSFER, tx.paymentMethod)
        assertEquals(Issue.DUPLICATE, file.check(listOf(tx)).single().issue)

        val rows = personalCsv(
            currency, symbol,
            "10/12/2026 10:20,Thu nhập,Lương,Tiền mặt,'+${symbol}25,-",
            "10/12/2026 10:21,Chi tiêu,Nhà,MoMo,\"−${symbol}1,250\",-",
        ).check()
        assertEquals(listOf(null, null), rows.map { it.issue })
        assertEquals(25L, rows[0].transaction?.amount)
        assertEquals(TransactionType.INCOME, rows[0].transaction?.type)
        assertEquals(1250L, rows[1].transaction?.amount)
        assertEquals(TransactionType.EXPENSE, rows[1].transaction?.type)
    }

    @Test fun personalCsvRejectsInvalidProtectedAmounts() {
        for (amount in listOf("'+€1,250", "''+\$1,250", "'+\$1,250+1", "'+\$1,00", "'+\$0", "'+\$999,000,001")) {
            val row = personalCsv(
                "USD", "\$",
                "10/12/2026 10:20,Thu nhập,Lương,Chuyển khoản,\"$amount\",-",
            ).check().single()
            assertEquals(amount, Issue.AMOUNT, row.issue)
        }
    }

    @Test fun genericCsvRejectsProtectedAmounts() {
        val file = parse("Date,Amount\n10/12/2026,\"'+\$1,250\"\n10/12/2026,\"'+1,250\"")
        assertEquals(listOf(Issue.AMOUNT, Issue.AMOUNT), file.check().map { it.issue })
    }

    @Test fun personalCsvStillImportsUnescapedSignedIncome() {
        val row = personalCsv(
            "USD", "\$",
            "10/12/2026 10:20,Thu nhập,Lương,Chuyển khoản,\"+\$1,250\",'=1+1",
        ).check().single()
        assertNull(row.issue)
        assertEquals(1250L, row.transaction?.amount)
        assertEquals(TransactionType.INCOME, row.transaction?.type)
        assertEquals("'=1+1", row.transaction?.note)
    }

    private fun personalCsv(currency: String, symbol: String, vararg rows: String) = parse(
        "Báo cáo tài chính cá nhân (Tất cả thời gian)\n" +
            "Xuất lúc 10/12/2026 18:00 · Đơn vị: $currency ($symbol)\n\n" +
            "Thời gian,Loại,Danh mục,Phương thức,Số tiền,Ghi chú\n" +
            rows.joinToString("\n") +
            "\n\nSố giao dịch,${rows.size}\nTổng thu,\"${symbol}1,250\"",
    )

    @Test fun refusesMalformedOrOversizedInput() {
        assertThrows(IllegalArgumentException::class.java) { parse("Date,Amount\n\"missing end,5") }
        assertThrows(IllegalArgumentException::class.java) { parse("a,b\n" + "1,2\n".repeat(MAX_ROWS)) }
        assertThrows(IllegalArgumentException::class.java) { workbook("<!DOCTYPE worksheet><worksheet/>") }
    }

    @Test fun blankCsvThrowsIllegalArgumentException() {
        assertThrows(IllegalArgumentException::class.java) { parse("") }
        assertThrows(IllegalArgumentException::class.java) { parse("   \r\n\t\n  ") }
    }

    @Test fun rejectsLowercaseDoctypeAndEntityDeclarations() {
        assertThrows(IllegalArgumentException::class.java) { workbook("<!doctype worksheet><worksheet/>") }
        assertThrows(IllegalArgumentException::class.java) { workbook("<!ENTITY xxe 'boom'><worksheet/>") }
    }

    @Test fun rejectsMalformedSharedStringIndexAndNumericCells() {
        assertThrows(IllegalArgumentException::class.java) {
            workbook("<worksheet><sheetData><row><c r=\"A1\" t=\"s\"><v>99</v></c></row></sheetData></worksheet>")
        }
        assertThrows(IllegalArgumentException::class.java) {
            workbook("<worksheet><sheetData><row><c r=\"A1\" t=\"s\"><v>abc</v></c></row></sheetData></worksheet>")
        }
        assertThrows(IllegalArgumentException::class.java) {
            workbook("<worksheet><sheetData><row><c r=\"A1\" t=\"n\"><v>not-a-number</v></c></row></sheetData></worksheet>")
        }
    }

    @Test fun skipsLargeUnrelatedZipEntriesWithoutExhaustingXmlBudget() {
        val sheet = """
            <worksheet><sheetData>
            <row><c r="A1" t="inlineStr"><is><t>Date</t></is></c><c r="B1" t="s"><v>0</v></c></row>
            <row><c r="A2"><v>45292.5</v></c><c r="B2"><v>-25000</v></c></row>
            </sheetData></worksheet>
        """.trimIndent()
        val buffer = ByteArrayOutputStream()
        ZipOutputStream(buffer).use { zip ->
            zip.putNextEntry(ZipEntry("xl/media/logo.bin"))
            val chunk = ByteArray(64 * 1024)
            repeat(272) { zip.write(chunk) } // 17 MB uncompressed, well over the 16 MB XML budget
            zip.putNextEntry(ZipEntry("xl/worksheets/sheet1.xml"))
            zip.write(sheet.toByteArray())
            zip.putNextEntry(ZipEntry("xl/sharedStrings.xml"))
            zip.write("<sst><si><t>Amount</t><rPh><t>ignore</t></rPh></si></sst>".toByteArray())
        }
        val file = readStatement(buffer.toByteArray().inputStream())
        assertEquals(listOf("Date", "Amount"), file.headers)
        assertEquals(25000L, file.check().single().transaction?.amount)
    }

    @Test fun csvStartingWithPkHeaderIsNotMisclassifiedAsXlsx() {
        val file = parse("PK_ID,Date,Amount,Note\n1,2026-12-01,-50000,Coffee")
        assertFalse(file.excel)
        assertEquals("PK_ID", file.headers.first())
        assertEquals(1, file.rows.size)
    }
}
