package com.example.student_wallet.feature.scanner.receipt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class ReceiptParserTest {
    @Test
    fun `locates labelled total even if another row has the same value`() {
        val receipt = ReceiptParser.parse(
            listOf(
                RecognizedLine("Ca phe 68.000", 5, 5, 95, 15, 100, 200),
                RecognizedLine("TONG TIEN", 5, 80, 45, 90, 100, 200),
                RecognizedLine("68.000", 60, 80, 95, 90, 100, 200),
                RecognizedLine("Tien khach dua 100.000", 5, 110, 95, 120, 100, 200),
            ),
            java.time.LocalDate.of(2026, 12, 15),
        )
        assertEquals(false, receipt.estimated)
        assertEquals(68_000L, receipt.totalAmount)
        assertEquals(ReceiptRegion(.05f, .4f, .95f, .45f), receipt.totalRegion)
    }

    @Test
    fun `keeps the amount row following a label and ignores missing dimensions`() {
        val lines = listOf(
            RecognizedLine("TOTAL", 5, 5, 65, 15, 100, 200),
            RecognizedLine("68.000", 40, 60, 90, 70, 100, 200),
        )
        val day = java.time.LocalDate.of(2026, 12, 15)
        assertEquals(ReceiptRegion(.4f, .3f, .9f, .35f), ReceiptParser.parse(lines, day).totalRegion)
        assertEquals(null, ReceiptParser.parse(lines.map { it.copy(imageWidth = 0) }, day).totalRegion)
    }


    private val today = LocalDate.of(2026, 11, 28)

    /** One printed row per entry; "|" separates blocks that sit side by side. */
    private fun lines(vararg rows: String): List<RecognizedLine> =
        rows.flatMapIndexed { row, text ->
            text.split('|').mapIndexed { column, part ->
                val left = column * 400
                val top = row * 50 + column * 4
                RecognizedLine(part, left, top, left + 300, top + 30)
            }
        }

    private fun parse(vararg rows: String) = ReceiptParser.parse(lines(*rows), today)

    private fun total(vararg rows: String) = parse(*rows).totalAmount

    @Test
    fun `supermarket receipt with cash and change`() {
        val receipt = parse(
            "WinMart+ Nguyễn Trãi",
            "ĐC: 123 Nguyễn Trãi, Quận 5",
            "Hotline: 1900 6513",
            "PHIẾU THANH TOÁN",
            "Ngày: 25/11/2026 18:42",
            "Số HĐ: 000123456",
            "Mì Hảo Hảo|5 x 4.500|22.500",
            "Sữa tươi Vinamilk|4 x 41.000|164.000",
            "Tổng cộng:|186.500",
            "Tiền khách đưa:|500.000",
            "Tiền thừa:|313.500",
        )

        assertEquals("WinMart+ Nguyễn Trãi", receipt.storeName)
        assertEquals(LocalDate.of(2026, 11, 25), receipt.date)
        assertEquals(186_500L, receipt.totalAmount)
    }

    @Test
    fun `coffee shop receipt printed without accents`() {
        val receipt = parse(
            "HIGHLANDS COFFEE",
            "123 Le Loi, Q.1",
            "Date: 05-11-2026",
            "Phin Sua Da|1|39,000",
            "Tra Sen Vang|1|55,000",
            "Subtotal|94,000",
            "VAT 8%|7,520",
            "TOTAL|101,520 VND",
            "Cash|200,000",
            "Change|98,480",
        )

        assertEquals("HIGHLANDS COFFEE", receipt.storeName)
        assertEquals(LocalDate.of(2026, 11, 5), receipt.date)
        assertEquals(101_520L, receipt.totalAmount)
    }

    @Test
    fun `payable amount after a discount wins over the earlier total`() {
        val receipt = parse(
            "NHÀ SÁCH FAHASA",
            "MST: 0304132047",
            "Ngày 5 tháng 11 năm 2026",
            "Tên hàng|SL|Đơn giá|Thành tiền",
            "Giáo trình|1|250.000|250.000",
            "Tổng tiền:|250.000đ",
            "Giảm giá:|25.000đ",
            "Thanh toán:|225.000đ",
        )

        assertEquals("NHÀ SÁCH FAHASA", receipt.storeName)
        assertEquals(LocalDate.of(2026, 11, 5), receipt.date)
        assertEquals(225_000L, receipt.totalAmount)
    }

    @Test
    fun `amount printed below its label`() {
        assertEquals(
            75_000L,
            total("Quán Cơm Cô Ba", "Cơm sườn|45.000", "Nước|30.000", "TỔNG CỘNG", "75.000 đ"),
        )
    }

    @Test
    fun `label and amount in separate blocks with a slight tilt are one row`() {
        val receipt = ReceiptParser.parse(
            listOf(
                RecognizedLine("Cơm tấm", 0, 100, 200, 130),
                RecognizedLine("45.000", 500, 108, 600, 138),
                RecognizedLine("Tổng cộng", 0, 150, 200, 180),
                RecognizedLine("45.000", 500, 161, 600, 191),
                RecognizedLine("Tiền khách đưa", 0, 200, 250, 230),
                RecognizedLine("50.000", 500, 210, 600, 240),
            ),
            today,
        )

        assertEquals(45_000L, receipt.totalAmount)
    }

    @Test
    fun `labels survive recognition mistakes`() {
        assertEquals(120_000L, total("Bánh|90.000", "T0ng c0ng|120.000", "Ghi chú|500.000"))
        assertEquals(120_000L, total("Tông cộnq|120.000", "Ghi chú|500.000"))
        assertEquals(120_000L, total("TỔNGCỘNG 120.000", "Ghi chú|500.000"))
        assertEquals(120_000L, total("Thanh toan|12O.OOO", "Ghi chú|500.000"))
    }

    @Test
    fun `money formats`() {
        listOf(
            "186.500",
            "186,500",
            "186 500",
            "186.500đ",
            "186,500.00 VND",
            "186.500,00 VNĐ",
            "186500",
            "VND186,500",
        ).forEach { printed ->
            assertEquals(printed, 186_500L, total("Tổng tiền: $printed"))
        }
        assertEquals(1_250_000L, total("Tổng thanh toán|1.250.000"))
    }

    @Test
    fun `tax included total is accepted`() {
        assertEquals(
            108_000L,
            total(
                "Cộng tiền hàng|100.000",
                "Thuế GTGT 8%|8.000",
                "Tổng cộng (đã bao gồm VAT)|108.000",
            ),
        )
    }

    @Test
    fun `item amounts do not replace a total`() {
        assertEquals(
            60_000L,
            total("Thành tiền: 20.000", "Thành tiền: 40.000", "Tổng cộng|60.000"),
        )
        assertEquals(40_000L, total("Thành tiền: 40.000", "Tiền khách đưa|100.000"))
    }

    @Test
    fun `fallback takes the largest amount that is not excluded`() {
        assertEquals(true, ReceiptParser.parse(
            listOf(RecognizedLine("Gao 55.000", 5, 5, 95, 15, 100, 200)), LocalDate.of(2026, 12, 15),
        ).estimated)
        assertEquals(
            55_000L,
            total(
                "Tạp hóa Minh Anh",
                "ĐT: 0901 234 567",
                "0908.765.432",
                "Mã GD: 98765432",
                "05/11/2026",
                "Gạo|55.000",
                "Muối|8.000",
                "Tiền khách đưa",
                "100.000",
                "Tiền thừa|37.000",
            ),
        )
    }

    @Test
    fun `numbers that are not money give no total`() {
        assertNull(
            total(
                "Cửa hàng ABC",
                "Hotline 1900 1234",
                "SĐT 028 3822 1234",
                "Ngày 5 tháng 11 năm 2026",
                "Số HD: HD123400",
                "Bàn 12  Giờ 14:30",
            ),
        )
        assertNull(ReceiptParser.parse(emptyList(), today).totalAmount)
    }

    @Test
    fun `supported date formats`() {
        val expected = LocalDate.of(2026, 11, 5)
        listOf(
            "05/11/2026",
            "5-11-2026",
            "05.11.26",
            "2026-11-05",
            "Ngày 5 tháng 11 năm 2026",
            "Ngày (day) 05 tháng (month) 11 năm (year) 2026",
        ).forEach { printed ->
            assertEquals(printed, expected, parse(printed).date)
        }
    }

    @Test
    fun `impossible and future dates are ignored`() {
        assertNull(parse("31/02/2026").date)
        assertNull(parse("12/13/2026").date)
        assertNull(parse("05/11/2036").date)
        assertNull(parse("15/12/2026").date)
        assertNull(parse("HSD: 01/11/2026").date)
        assertEquals(
            LocalDate.of(2026, 11, 20),
            parse("Ưu đãi áp dụng đến 25/11/2026", "Ngày bán: 20/11/2026").date,
        )
    }

    @Test
    fun `store name skips titles and addresses`() {
        val receipt = parse(
            "HÓA ĐƠN BÁN HÀNG",
            "Tiệm tạp hóa Út Mười",
            "45 đường Số 7, phường Linh Trung",
            "Kẹo|12.000",
        )

        assertEquals("Tiệm tạp hóa Út Mười", receipt.storeName)
    }

    @Test
    fun `store name is missing when the header has none`() {
        assertNull(parse("HÓA ĐƠN", "Kẹo|12.000").storeName)
    }

    @Test
    fun `rows keep stacked lines apart and order columns`() {
        val rows = ReceiptRows.group(
            listOf(
                RecognizedLine("186.500", 500, 12, 600, 42),
                RecognizedLine("Tổng cộng", 0, 10, 200, 40),
                RecognizedLine("Cảm ơn", 0, 38, 200, 68),
            ),
        )

        assertEquals(listOf("Tổng cộng   186.500", "Cảm ơn"), rows.map { it.text })
    }
}
