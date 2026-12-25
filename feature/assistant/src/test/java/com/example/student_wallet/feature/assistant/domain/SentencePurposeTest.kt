package com.example.student_wallet.feature.assistant.domain

import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.feature.assistant.data.rules.CategoryKeywordMatcher
import com.example.student_wallet.feature.assistant.data.rules.MoneyDirection
import com.example.student_wallet.feature.assistant.data.rules.VietnameseAmountParser
import org.junit.Assert.*
import org.junit.Test

class SentencePurposeTest {
    private val names = CategoryKeywordMatcher.STANDARD
    private fun check(expected: Purpose, vararg texts: String) {
        for (text in texts) assertEquals(text, expected, SentencePurpose(text, names).purpose)
    }

    @Test fun aPurchaseOrAShortNoteIsAnEntry() = check(Purpose.ENTRY, "phở 40k", "pho 40k", "mua bút 12k", "kẹo 10k", "quỹ lớp 50k", "hôm qua đổ xăng 70k", "ghi giúp mình 45k tiền in bài",
        "đi grab về 65k, trời mưa quá", "Trả nợ An 50k", "trả lại An 100k mượn tuần trước", "an toi 45k hom qua", "mua gì đó 30k")

    @Test fun plansAndSuppositionsAreNotEntries() {
        check(Purpose.PLANNED, "mai đóng học phí 5 triệu", "tuần sau mua giày 500k", "lát nữa mua sách 60k", "chắc phải sửa xe 300k", "định mua xe 20 triệu", "chưa trả tiền trọ 2 triệu")
        check(Purpose.SUPPOSED, "nếu mua áo 300k thì sao", "giả sử tốn 1 triệu", "lỡ hư xe tốn 1 triệu thì sao")
        // The same time words describe a payment that has already been made.
        check(Purpose.ENTRY, "đã đóng tiền trọ tháng sau 2 triệu")
    }

    @Test fun collectingClaimingAndConfirmingDiffer() {
        check(Purpose.COLLECTING, "nhắc An trả 70k", "An chưa trả mình 70k", "tạo qr 70k", "bảo An trả 70k", "xin lại An 70k", "muốn lấy 35k từ An bằng mã QR")
        check(Purpose.CLAIMED, "An bảo chuyển 70k rồi", "70k của An tới chưa", "An chuyển 70k rồi mà chưa thấy", "chưa nhận được 70k của An")
        check(Purpose.MAYBE_RECEIVED, "Thu 120k tiền cơm")
        check(Purpose.ENTRY, "Đã nhận 70k từ An", "thu tiền bán sách cũ 100k", "quét mã trả 50k tiền cơm")
    }

    @Test fun theOrderOfTheWordsDecidesWhoLends() {
        check(Purpose.LENT, "cho An mượn 100k", "mình cho An vay 100k", "An mượn mình 100k")
        check(Purpose.BORROWED, "mượn An 100k", "An cho mình mượn 100k", "mẹ cho mượn 2 triệu", "được An cho vay 400k", "hôm qua vay chị 2 triệu")
        check(Purpose.ENTRY, "mua vay 200k")
    }

    @Test fun questionsPricesAndSettingsAreNotEntries() {
        check(Purpose.LOOKUP, "có khoản nào trên 200k không", "tìm giao dịch 120k", "mở khoản 35k", "khoản 250k là gì")
        check(Purpose.ADVICE, "giày 350k có đáng không", "tiền nhà 2tr có cao quá không")
        check(Purpose.PRICE, "áo đó 300k mắc ghê", "trên mạng bán tai nghe 200k", "shop đang giảm còn 99k")
        check(Purpose.SETTING, "đặt hạn mức ăn uống 2 triệu")
        check(Purpose.SPLITTING, "còn 900k, chia đều mỗi ngày")
        check(Purpose.SHARED_BILL, "chia bill 300k cho 3 đứa", "tiền điện 600k chia ba")
    }

    /** Function words mark these; no verb in them is on any list. */
    @Test fun anythingElseWithAnAmountIsAskedAbout() = check(Purpose.UNCLEAR, "đang nhắm con laptop 14 triệu", "quán đó phở có 30k", "có lương là mua tai nghe 1tr2", "nghe nói vé lên 12k rồi",
        "ước có 5 triệu", "Vy mua túi 300k", "cầm 200k thì đi đâu được")

    @Test fun moneyThatCameAndWentInOneSentenceIsAskedAbout() {
        for (text in listOf("má cho 100k tiêu hết rồi", "được cho 50k mà ăn sáng hết rồi"))
            assertTrue(text, EntryGate.check(text, names, ConversationContext(), null) is Turn.Question)
    }

    @Test fun aBareFigureIsNeverAnEntry() = check(Purpose.UNCLEAR, "Ba triệu.", "Ba mươi hai nghìn đồng", "50k", "2tr5 nha", "khoảng 700 nghìn", "có sẵn 5tr", "mình đang có 5 triệu")

    @Test fun changingOrFindingARecordIsNotANewOne() {
        check(Purpose.EDITING, "sửa khoản 30k thành 35k", "xóa giao dịch 80k hôm qua", "đổi giao dịch 50k sang ăn uống")
        check(Purpose.LOOKUP, "kiếm lại giúp cái hóa đơn 120k", "cho xem giao dịch 95k tuần rồi")
        // The same verbs buy things.
        check(Purpose.ENTRY, "sửa xe 80k", "đổi nhớt xe 150k", "đi xem phim 90k")
    }

    @Test fun promisesAndDatesAheadAreNotEntries() {
        check(Purpose.PLANNED, "thứ sáu tới lãnh lương 3 triệu", "mẹ nói sẽ gửi 1 triệu", "cô chủ mới báo cuối tuần sẽ trả lương 2 triệu", "mùng 5 trả tiền trọ 2 triệu", "ngày 15 đóng học phí 5 triệu")
        check(Purpose.ENTRY, "ngày 5 đã trả tiền trọ 2 triệu", "thứ sáu tuần rồi đóng tiền điện 300k", "thứ sáu tối ăn lẩu 200k")
    }

    @Test fun repayingDependsOnWhetherItHappened() {
        check(Purpose.BORROWED, "tạm mượn Hà 150k, thứ hai trả", "Bạn cho mình mượn 300k tới thứ hai trả")
        check(Purpose.ENTRY, "đã trả Hà 150k mượn mua sách", "Nam mượn 200k trả mình rồi")
    }

    @Test fun aDateTheAppCannotReadIsAskedAboutInsteadOfSentAway() {
        val entry = AssistantIntent.AddTransaction(amount = 85_000, type = TransactionType.EXPENSE, categoryName = null, note = "áo")
        assertTrue((EntryGate.check("mua áo 85k hôm chủ nhật", names, ConversationContext(), entry) as Turn.Question).text.contains("chưa soạn"))
        assertNull(EntryGate.check("mua áo 85k hôm qua", names, ConversationContext(), entry))
    }

    @Test fun everyRefusalOffersToRecordAndDraftsNothing() {
        val entry = AssistantIntent.AddTransaction(350_000, TransactionType.EXPENSE)
        val reply = EntryGate.check("giày 350k có đáng không", names, ConversationContext(), entry) as Turn.Question
        assertTrue(EntryGate.AS_EXPENSE in reply.options)
        assertEquals(entry, reply.context.pendingEntry)
        for (text in listOf("nhắc An trả 70k", "An bảo chuyển 70k rồi", "mượn An 100k", "chia bill 300k cho 3 đứa", "còn 900k, chia đều mỗi ngày"))
            assertTrue(text, EntryGate.check(text, names, ConversationContext(), entry) is Turn.Question)
        assertNull(EntryGate.check("phở 40k", names, ConversationContext(), entry))
    }

    @Test fun directionFollowsGiverAndReceiver() {
        fun direction(text: String) = MoneyDirection.of(text, names)
        for (text in listOf("An trả mình 50k", "mẹ gửi 2tr", "ba mới gửi 2tr", "được trả công 300k", "khách ck 450k tiền hàng", "An trả lại 100k", "em được bác mừng 1tr5"))
            assertEquals(text, TransactionType.INCOME, direction(text).type)
        for (text in listOf("trả An 50k", "mình trả An 50k", "gửi mẹ 1tr", "cho em gái 200k", "hôm qua gửi ba 2tr"))
            assertEquals(text, TransactionType.EXPENSE, direction(text).type)
        assertTrue(direction("An trả 50k").unclear)
        assertTrue(direction("ứng trước 1 triệu").unclear)
    }

    @Test fun slangUnitsCountThingsUnlessAPriceFits() {
        for (text in listOf("mua một củ sạc", "hai củ khoai", "3 chai nước", "đổ 3 lít xăng", "thay 2 lốp xe", "mua 3 cành đào", "một xị rượu", "vừa mua một củ sâm", "2 lớp học vẽ", "3 đồng nghiệp", "phòng 1205", "5000 bước"))
            assertNull(text, VietnameseAmountParser.parse(text))
        for ((text, amount) in listOf("cọc phòng 2 củ" to 2_000_000L, "giày 2 củ rưỡi" to 2_500_000L, "dép 3 lít" to 300_000L, "mất 1 củ sửa máy" to 1_000_000L, "hết 2 xị" to 200_000L,
            "vé 150 cành" to 150_000L, "nón ba trăm rưỡi ngàn" to 350_000L, "mua 2 đồng hồ 500k" to 500_000L, "2 củ sạc 300k" to 300_000L, "3 lít xăng 70k" to 70_000L))
            assertEquals(text, amount, VietnameseAmountParser.parse(text))
    }
}
