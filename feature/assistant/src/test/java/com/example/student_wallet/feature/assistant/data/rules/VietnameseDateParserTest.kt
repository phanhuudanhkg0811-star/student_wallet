package com.example.student_wallet.feature.assistant.data.rules

import com.example.student_wallet.feature.assistant.domain.Period
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VietnameseDateParserTest {

    @Test
    fun `day offsets with and without diacritics`() {
        val cases = listOf(
            "hôm nay ăn phở 30k" to 0,
            "hom nay" to 0,
            "sáng nay cafe 25k" to 0,
            "hôm qua đổ xăng" to -1,
            "hom qua" to -1,
            "hqua mua sách" to -1,
            "tối qua ăn ốc" to -1,
            "hôm kia" to -2,
            "hom kia" to -2,
            "3 ngày trước" to -3,
            "10 ngay truoc gui xe" to -10,
        )
        cases.forEach { (text, expected) -> assertEquals(text, expected, VietnameseDateParser.dayOffset(text)) }
    }

    @Test
    fun `no day offset`() {
        assertNull(VietnameseDateParser.dayOffset("bún bò 35k"))
        assertNull(VietnameseDateParser.dayOffset("đi qua cầu"))
    }

    @Test
    fun `day offset span`() {
        val text = "ăn bún hôm qua 30k"
        val m = VietnameseDateParser.findDayOffset(text)!!
        assertEquals("hôm qua", text.substring(m.start, m.endExclusive))
    }

    @Test
    fun `nay alone means today unless the word before says otherwise`() {
        for (text in listOf("ví nay", "bún nay 30k", "chi tiêu nay", "nay ví sao", "tong ket vi nay", "tieu nay bao nhieu"))
            assertEquals(text, Period.Today, VietnameseDateParser.period(text))
        for (text in listOf("ví này", "từ trước tới nay", "xưa nay", "lâu nay", "năm nay", "dạo nay", "nay mai", "hồi nãy", "cai nay 30k", "khoan chi nay", "trả Nay 50k"))
            assertNull(text, VietnameseDateParser.period(text))
        assertEquals(Period.ThisMonth, VietnameseDateParser.period("tháng nay"))
        assertEquals(Period.ThisMonth, VietnameseDateParser.period("từ đầu tháng tới nay"))
        assertEquals(0, VietnameseDateParser.dayOffset("bún nay 30k"))
    }

    @Test
    fun `periods`() {
        val cases = listOf(
            "hôm nay tiêu bao nhiêu" to Period.Today,
            "hom qua" to Period.Yesterday,
            "tuần này" to Period.ThisWeek,
            "tuan nay" to Period.ThisWeek,
            "tuần trước" to Period.LastWeek,
            "tuan truoc" to Period.LastWeek,
            "tháng này" to Period.ThisMonth,
            "thang nay" to Period.ThisMonth,
            "tháng trước" to Period.LastMonth,
            "thang roi" to Period.LastMonth,
            "7 ngày qua" to Period.LastNDays(7),
            "7 ngày gần đây" to Period.LastNDays(7),
            "trong 30 ngay gan day" to Period.LastNDays(30),
            "tuần qua" to Period.LastNDays(7),
        )
        cases.forEach { (text, expected) -> assertEquals(text, expected, VietnameseDateParser.period(text)) }
    }

    @Test
    fun `two periods in reading order`() {
        val periods = VietnameseDateParser.findPeriods("tháng này so với tháng trước").map { it.period }
        assertEquals(listOf(Period.ThisMonth, Period.LastMonth), periods)
    }

    @Test
    fun `no period`() {
        assertNull(VietnameseDateParser.period("bao nhiêu tiền"))
    }

    @Test
    fun `ranges up to now and southern short forms`() {
        for (text in listOf("từ đầu tháng tới nay", "từ đầu tháng tới giờ", "trong tháng mình chi gì", "tu dau thang")) assertEquals(text, Period.ThisMonth, VietnameseDateParser.period(text))
        assertEquals(Period.LastMonth, VietnameseDateParser.period("từ đầu tháng trước"))
        assertEquals(Period.Today, VietnameseDateParser.period("tối nay ăn gì"))
        assertNull(VietnameseDateParser.period("10 ngày tới"))
        assertEquals(-1, VietnameseDateParser.dayOffset("qua tui ăn pizza 80k"))
        assertNull(VietnameseDateParser.dayOffset("qua cầu 10k"))
    }
}
