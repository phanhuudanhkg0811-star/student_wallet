package com.example.student_wallet.feature.assistant.domain

import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalAssistantHelpTest {
    @Test
    fun answersCommonQuestionsLocally() {
        val samples = mapOf(
            "Xin chào bạn!" to "Chào bạn",
            "Cam on nhe!" to "Không có gì",
            "Tạm biệt!" to "Hẹn gặp lại",
            "Bạn làm được gì?" to "ghi thu chi",
            "Dữ liệu hiện tại xử lý được gì?" to "giao dịch gần đây",
            "Câu hỏi mẫu" to "35k",
            "Dữ liệu của tôi có bị gửi đi không?" to "Nếu bạn đồng ý",
            "Ghi khoản chi như thế nào?" to "bản nháp",
            "Cách sửa giao dịch" to "tab Giao dịch",
            "Quét QR ở đâu?" to "Quét hóa đơn & QR",
            "Chào, dùng giọng nói như thế nào?" to "nút micrô",
            "Cách hỏi ngân sách" to "khoản còn lại",
            "Tháng 9 năm 2020 tôi đã chi bao nhiêu?" to "tab Giao dịch",
            "Chi tiêu năm nay theo tháng" to "tab Giao dịch",
        )
        assertNull(LocalAssistantHelp.answer("Hôm qua ăn 35k và 40k"))
        for ((sample, expected) in samples) {
            assertTrue(sample, LocalAssistantHelp.answer(sample)?.contains(expected) == true)
        }
    }

    @Test
    fun directsUnsupportedBalanceAndSavingsQuestionsToAppScreens() {
        val samples = mapOf(
            "Ví mình còn bao nhiêu tiền?" to "tab Ví",
            "Tháng này mình còn bao nhiêu tiền?" to "tab Ví",
            "Số dư tài khoản là bao nhiêu?" to "tab Ví",
            "Ngân sách ăn uống còn bao nhiêu?" to "mục Ngân sách",
            "Có vượt hạn mức ngân sách chưa?" to "mục Ngân sách",
            "Mục tiêu tiết kiệm của mình được bao nhiêu rồi?" to "Ngân sách → Tiết kiệm",
        )
        for ((sample, expected) in samples) {
            assertTrue(sample, LocalAssistantHelp.answer(sample)?.contains(expected) == true)
        }
    }

    @Test
    fun leavesSpendingMealsAndUnrelatedQuestionsToTheirOwnFlow() {
        val samples = listOf(
            "Chào bạn, tháng này ăn uống hết bao nhiêu?",
            "Cảm ơn, hôm nay mình đã chi bao nhiêu?",
            "Chào bạn! Ăn trưa 35k",
            "Tháng này chi cho ăn uống 35k",
            "Hôm nay ăn gì?",
            "Gợi ý món dưới 35k",
            "Giá vàng hôm nay bao nhiêu?",
        )
        for (sample in samples) assertNull(sample, LocalAssistantHelp.answer(sample))
    }
}
