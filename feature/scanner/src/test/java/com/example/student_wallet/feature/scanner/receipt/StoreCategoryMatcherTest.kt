package com.example.student_wallet.feature.scanner.receipt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StoreCategoryMatcherTest {

    private fun assertCategory(category: String, vararg names: String) {
        names.forEach { assertEquals(it, category, StoreCategoryMatcher.match(it)) }
    }

    @Test
    fun `shops and supermarkets`() {
        assertCategory(
            "Đi chợ / Mua sắm",
            "WinMart+ Lê Lợi", "Co.opmart Xa Lộ", "BÁCH HÓA XANH", "Bach Hoa Xanh",
            "Bách hoá xanh", "CIRCLE K", "GS25", "7-Eleven",
        )
    }

    @Test
    fun `food and drinks`() {
        assertCategory(
            "Ăn uống",
            "HIGHLANDS COFFEE", "Phúc Long", "KFC Nguyễn Trãi", "Quán cơm Cô Ba",
            "QUAN COM SINH VIEN", "Phở Hòa", "GrabFood", "beFood",
        )
    }

    @Test
    fun `other categories`() {
        assertCategory("Di chuyển", "Grab", "Be", "BE GROUP", "Petrolimex - Cửa hàng 12")
        assertCategory("Tiền trọ & điện nước", "Công ty Điện lực Thủ Đức", "Cấp nước Gia Định")
        assertCategory("Giải trí", "CGV Vincom", "Lotte Cinema")
        assertCategory("Học tập", "Fahasa", "Nhà sách Phương Nam")
    }

    @Test
    fun `short keywords only match whole words`() {
        listOf(
            "Quán Bé Na",
            "Shop Mẹ và Bé",
            "Be Beautiful Spa Center",
            "Grabowski Studio",
            "Seven Revn",
            "Phố Đi Bộ",
            "www.example.com",
            "",
        ).forEach { assertNull(it, StoreCategoryMatcher.match(it)) }
    }

    @Test
    fun `first matching text wins`() {
        assertEquals(
            "Học tập",
            StoreCategoryMatcher.matchFirst(listOf("Công ty ABC", "Nhà sách ABC", "Cafe")),
        )
    }
}
