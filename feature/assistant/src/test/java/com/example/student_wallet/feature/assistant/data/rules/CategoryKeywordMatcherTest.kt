package com.example.student_wallet.feature.assistant.data.rules

import com.example.student_wallet.core.domain.model.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CategoryKeywordMatcherTest {
    @Test
    fun `dishes that look like common words count when typed with their marks`() {
        val food = listOf(CategoryKeywordMatcher.FOOD)
        for (text in listOf("chè 12k", "ăn cháo 20k", "đi nhậu 300k", "lẩu 150k")) assertEquals(text, CategoryKeywordMatcher.FOOD, CategoryKeywordMatcher.match(text, food))
        assertNull(CategoryKeywordMatcher.match("hai nhóm bằng nhau", food))
    }


    private val seeded = listOf(
        "Ăn uống", "Tiền trọ & điện nước", "Di chuyển", "Đi chợ / Mua sắm", "Giải trí", "Học tập", "Trợ cấp / Lương",
    )

    private fun match(text: String, type: TransactionType? = null) = CategoryKeywordMatcher.match(text, seeded, type)

    @Test
    fun `food keywords`() {
        listOf("bún bò 35k", "pho 40k", "cơm tấm", "ca phe sua da", "cafe", "trà sữa", "an trua", "bánh mì",
            "nuoc mia 10k", "highlands")
            .forEach { assertEquals(it, "Ăn uống", match(it)) }
    }

    @Test
    fun `transport keywords`() {
        listOf("grab đi học", "đổ xăng", "xe buyt", "gửi xe", "taxi ra sân bay", "đặt be về nhà")
            .forEach { assertEquals(it, "Di chuyển", match(it)) }
    }

    @Test
    fun `housing keywords`() {
        listOf("tiền trọ", "tien nha", "đóng tiền điện", "tien nuoc", "wifi", "internet")
            .forEach { assertEquals(it, "Tiền trọ & điện nước", match(it)) }
    }

    @Test
    fun `shopping keywords`() {
        listOf("siêu thị", "đi chợ", "winmart", "bach hoa xanh", "shopee", "mua quần áo", "mua rau ở chợ")
            .forEach { assertEquals(it, "Đi chợ / Mua sắm", match(it)) }
    }

    @Test
    fun `entertainment and study keywords`() {
        listOf("xem phim", "nap game", "karaoke", "netflix", "du lich da lat")
            .forEach { assertEquals(it, "Giải trí", match(it)) }
        listOf("mua sách", "hoc phi", "khóa học ielts", "photo tài liệu", "in tai lieu")
            .forEach { assertEquals(it, "Học tập", match(it)) }
    }

    @Test
    fun `income keywords`() {
        listOf("nhận lương", "luong part time", "trợ cấp", "mẹ gửi", "ba gửi tiền", "học bổng", "tiền thưởng")
            .forEach { assertEquals(it, "Trợ cấp / Lương", match(it)) }
    }

    @Test
    fun `longest keyword wins`() {
        assertEquals("Ăn uống", match("grabfood gà rán"))
        assertEquals("Đi chợ / Mua sắm", match("mua ốp điện thoại"))
        assertEquals("Đi chợ / Mua sắm", match("shopee mua kem đánh răng"))
    }

    @Test
    fun `strict keywords need diacritics`() {
        assertNull(match("cho bạn mượn"))
        assertEquals("Đi chợ / Mua sắm", match("ra chợ"))
    }

    @Test
    fun `direct category mention`() {
        assertEquals("Giải trí", match("tiền giải trí tháng này"))
        assertEquals("Học tập", match("hoc tap"))
        assertEquals("Quỹ đen", CategoryKeywordMatcher.match("bỏ vào quỹ đen", seeded + "Quỹ đen"))
    }

    @Test
    fun `only names in the list are returned`() {
        assertNull(CategoryKeywordMatcher.match("bún bò", listOf("Di chuyển")))
        assertEquals("ăn uống", CategoryKeywordMatcher.match("bun bo", listOf("ăn uống")))
    }

    @Test
    fun `type filter skips other kind`() {
        assertNull(match("bán sách cũ", TransactionType.INCOME))
        assertEquals("Học tập", match("bán sách cũ", TransactionType.EXPENSE))
    }

    @Test
    fun `nothing matches`() {
        assertNull(match("đám cưới bạn"))
    }

    @Test
    fun `similar spelling and compound words are not keywords`() {
        for (text in listOf("ngân sách tháng này", "ngan sach thang nay", "danh sách khoản chi", "cái gì tốn kém nhất", "bịa số liệu")) assertNull(text, match(text))
        assertEquals("Học tập", match("mua sách"))
        assertEquals("Ăn uống", match("mua kem"))
        assertEquals("Ăn uống", match("ca phe"))
    }
}
