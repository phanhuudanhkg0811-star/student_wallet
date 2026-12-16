package com.example.student_wallet.feature.assistant.data.rules

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class VietnameseAmountParserTest {

    private val cases: List<Pair<String, Long?>> = listOf(
        "35k" to 35_000L,
        "35K" to 35_000L,
        "bún bò 35k" to 35_000L,
        "35 k" to 35_000L,
        "35 nghìn" to 35_000L,
        "35 ngàn" to 35_000L,
        "35 nghin" to 35_000L,
        "35 ngan" to 35_000L,
        "35ng" to 35_000L,
        "1tr" to 1_000_000L,
        "1 tr" to 1_000_000L,
        "1tr2" to 1_200_000L,
        "1tr250" to 1_250_000L,
        "2tr05" to 2_050_000L,
        "1.5 triệu" to 1_500_000L,
        "1,5tr" to 1_500_000L,
        "1.5 trieu" to 1_500_000L,
        "2 triệu rưỡi" to 2_500_000L,
        "2 trieu ruoi" to 2_500_000L,
        "1tr rưỡi" to 1_500_000L,
        "1 triệu 2" to 1_200_000L,
        "1 triệu 200k" to 1_200_000L,
        "1 củ" to 1_000_000L,
        "1 cu" to 1_000_000L,
        "3 củ rưỡi" to 3_500_000L,
        "2 lít" to 200_000L,
        "2 xị" to 200_000L,
        "trả nợ 3 lit" to 300_000L,
        "120.000đ" to 120_000L,
        "120,000 vnd" to 120_000L,
        "120.000 VNĐ" to 120_000L,
        "120000" to 120_000L,
        "1.250.000" to 1_250_000L,
        "50 đồng" to 50L,
        "50 dong" to 50L,
        "5 trăm" to 500L,
        "5 trăm nghìn" to 500_000L,
        "2k5" to 2_500L,
        "35.5k" to 35_500L,
        "nạp 4g 70k" to 70_000L,
        "đổ 2 lít xăng 50k" to 50_000L,
        "ăn 2 tô phở 70k" to 70_000L,
        "tiền trọ tháng 11 2tr5" to 2_500_000L,
        "3 ngày trước gửi xe 5k" to 5_000L,
        "Phở 40K hôm qua" to 40_000L,
        // no amount
        "ăn phở" to null,
        "3 ngày trước" to null,
        "mua 2 cuốn sách" to null,
        "top 3 danh mục" to null,
        "tháng 11" to null,
        "35" to null,
        "35kg gạo" to null,
        // out of range
        "0k" to null,
        "0" to null,
        "1000tr" to null,
        "999tr" to 999_000_000L,
    )

    @Test
    fun `parses all table cases`() {
        assertEquals(true, cases.size >= 40)
        val failures = cases.filter { (text, expected) -> VietnameseAmountParser.parse(text) != expected }
            .map { (text, expected) -> "'$text' expected $expected got ${VietnameseAmountParser.parse(text)}" }
        assertEquals(failures.joinToString("\n"), 0, failures.size)
    }

    @Test
    fun `match span covers only the amount`() {
        val text = "bún bò 35k hôm qua"
        val m = VietnameseAmountParser.find(text)
        assertNotNull(m)
        assertEquals("35k", text.substring(m!!.start, m.endExclusive))
    }

    @Test
    fun `span of multi word amount`() {
        val text = "mẹ gửi 2 triệu rưỡi nhé"
        val m = VietnameseAmountParser.find(text)!!
        assertEquals("2 triệu rưỡi", text.substring(m.start, m.endExclusive))
        assertEquals(2_500_000L, m.amount)
    }

    @Test
    fun `explicit money unit wins over slang liters`() {
        assertEquals(60_000L, VietnameseAmountParser.parse("đổ 1 lít xăng hết 60k"))
    }

    @Test
    fun `blank text has no amount`() {
        assertNull(VietnameseAmountParser.parse(""))
        assertNull(VietnameseAmountParser.parse("   "))
    }
}
