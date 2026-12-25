package com.example.student_wallet.feature.assistant.data.rules

import com.example.student_wallet.core.domain.model.TransactionType
import org.junit.Assert.*
import org.junit.Test

class EntryTextTest {
    private fun entry(raw: String) = requireNotNull(RuleBasedIntentParser().transactionFields(raw, CategoryKeywordMatcher.STANDARD)) { raw }

    @Test fun onlyWhatWasBoughtReachesTheNote() {
        for ((typed, note) in listOf(
            "ghi giúp mình bữa sáng bún bò 27k" to "Bữa sáng bún bò",
            "Đổi đề tài, ghi mới cơm gà 32 nghìn cho tui" to "Cơm gà",
            "tạo nháp bún bò 46k hôm nay nha" to "Bún bò",
            "trà sữa 17k giúp tui với" to "Trà sữa",
            "vậy ghi bún bò 42 nghìn đồng cho hôm nay" to "Bún bò",
            "gio ghi tien xang 55 nghin" to "Tien xang",
            "ăn trưa cơm tấm 35k, ghi chi nha" to "Ăn trưa cơm tấm",
            "giày 350k có đáng không" to "Giày",
        )) assertEquals(typed, note, entry(typed).note)
    }

    @Test fun meaningfulWordsStay() {
        for ((typed, note) in listOf("mua giáo trình môn toán 120k" to "Mua giáo trình môn toán", "trả tiền nước cho Phúc 80k" to "Trả tiền nước cho Phúc",
            "mua sách 80k cho lớp nhóm" to "Mua sách cho lớp nhóm", "mẹ chuyển cho mình 2tr" to "Mẹ chuyển cho mình", "cho cậu bé bán vé số 100k" to "Cho cậu bé bán vé số", "đi grab 40k" to "Đi grab", "đôi tất 20k" to "Đôi tất"))
            assertEquals(typed, note, entry(typed).note)
    }

    @Test fun askingTheAppIsNotReceivingMoney() {
        for (typed in listOf("Nay uống cà phê hết 22k, tạo nháp cho tôi", "cà phê 22k, ghi cho mình", "ăn phở 40k soạn nháp giúp tui"))
            assertEquals(typed, TransactionType.EXPENSE, entry(typed).type)
        for (typed in listOf("mẹ cho mình 200k", "An trả tui 50k", "chị Hai chuyển cho mình 1 triệu")) assertEquals(typed, TransactionType.INCOME, entry(typed).type)
    }

    @Test fun theCurrencyBelongsToThePrice() {
        for (typed in listOf("cơm trưa 38 nghìn đồng", "cơm trưa ba mươi tám nghìn đồng")) {
            val hit = VietnameseAmountParser.findAllAmounts(typed).single()
            assertEquals(typed, 38_000L to typed.length, hit.amount to hit.endExclusive)
        }
        assertEquals("ăn với 2 người ".length + "30 nghìn".length, VietnameseAmountParser.findAllAmounts("ăn với 2 người 30 nghìn đồng nghiệp trả").single().endExclusive)
    }
}
