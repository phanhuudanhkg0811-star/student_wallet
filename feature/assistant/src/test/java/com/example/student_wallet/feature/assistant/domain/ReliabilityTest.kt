package com.example.student_wallet.feature.assistant.domain

import com.example.student_wallet.core.domain.model.*
import com.example.student_wallet.feature.assistant.data.rules.CategoryKeywordMatcher as Names
import com.example.student_wallet.feature.assistant.domain.AssistantIntent.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** One test per root cause found by reading the M2 blind run, with sentences that are not in it. */
class ReliabilityTest {
    private val zone = ZoneId.of("Asia/Ho_Chi_Minh")
    private val now = LocalDate.of(2026, 4, 21).atTime(18, 0).atZone(zone).toInstant().toEpochMilli()
    private val categories = Names.STANDARD.mapIndexed { i, name -> Category(i + 1L, name, "", if (name == Names.ALLOWANCE) TransactionType.INCOME else TransactionType.EXPENSE, 0) }
    private fun row(note: String, amount: Long) = Transaction(amount = amount, type = TransactionType.EXPENSE, categoryId = 1, categoryName = Names.FOOD, categoryEmoji = "", note = note,
        paymentMethod = PaymentMethod.CASH, timestampEpochMillis = now)
    private val empty = ConversationContext(now = now, zone = zone)
    private val rows = listOf(row("Cơm", 30_000), row("Trà", 10_000), row("Gửi xe", 5_000))
    private val drafting = empty.copy(draftMessageId = "m", draftFocus = true)
    private fun turn(text: String, ctx: ConversationContext = drafting, drafts: List<Transaction> = rows) = ConversationResolver.resolve(text, ctx, categories, drafts)

    @Test fun aWholeDraftIsCancelledHoweverItsRowsAreCounted() {
        for (text in listOf("thôi bỏ ba khoản này luôn", "hủy cả ba món trên", "xóa hết mấy món đó đi", "bỏ cả nháp giúp mình", "khỏi lưu cả ba nha", "không ghi mấy khoản này nữa", "à thôi dẹp cái nháp đi", "không sửa nữa, bỏ nháp", "cả ba khoản đều không ghi nữa", "mấy khoản đó cũng hủy nốt đi"))
            assertEquals(text, Cancelled.DRAFT, (turn(text) as Turn.Cancel).what)
    }

    @Test fun anotherNumberOfRowsIsAskedAboutAndClosesSave() {
        for (text in listOf("hủy hai khoản đó", "bỏ hai món")) assertEquals(text, Turn.Unclear(Hold.CANCEL), turn(text))
        assertEquals(mapOf("m" to Hold.CANCEL), drafting.held(Hold.CANCEL).holds)
    }

    @Test fun oneRowIsNeverTheWholeDraft() {
        fun left(text: String) = (turn(text) as Turn.Revised).rows.map { it.note }
        assertEquals(listOf("Cơm", "Gửi xe"), left("bỏ dòng ở giữa đi"))
        assertEquals(listOf("Cơm", "Gửi xe"), left("bỏ riêng trà thôi"))
        assertEquals(listOf("Cơm", "Trà"), left("khỏi tính dòng cuối nha"))
        assertEquals(listOf("Trà", "Gửi xe"), left("xóa khoản đứng đầu"))
        // There is no middle of two.
        assertEquals(Turn.Unclear(Hold.REMOVE), turn("bỏ dòng ở giữa đi", drafts = rows.take(2)))
    }

    @Test fun anySignOfDroppingIsAskedAboutNotIgnored() {
        for (text in listOf("chắc là bỏ bớt quá", "xóa cái hồi nãy nói đó", "hủy cho rồi mấy thứ lặt vặt"))
            assertTrue(text + " -> " + turn(text), turn(text).let { it is Turn.Unclear || it is Turn.Question && it.context.holds.isNotEmpty() || it is Turn.Cancel })
    }

    @Test fun wordsOfCancellingInOtherSentencesCancelNothing() {
        for (text in listOf("quay lại trước khi xóa", "đừng hủy nháp", "bỏ ăn uống ra thì tháng này còn bao nhiêu", "không tính tiền trọ thì tháng này tiêu bao nhiêu", "bỏ ống heo 20k", "xóa nhầm rồi"))
            assertFalse(text, turn(text) is Turn.Cancel)
    }

    @Test fun aFailedEditSaysSoInsteadOfLettingTheOldRowsBeSaved() {
        assertEquals(Turn.Unclear(Hold.REMOVE), turn("bỏ dòng thứ tám"))
        assertEquals(Turn.Unclear(Hold.CHANGE), turn("sửa món kia thành 80k", drafts = rows))
        // Something new, with the same verbs.
        for (text in listOf("sửa xe 80k", "đổi nhớt 150k")) assertFalse(text, turn(text) is Turn.Unclear)
    }

    @Test fun wordsThatOnlyLookLikeARowTouchNothing() {
        for (text in listOf("đứt 55k tiền gội đầu", "cái ba lô đó tận 700k cơ", "có khoản thu từ bán đồ cũ 1tr2", "học kỳ sau đóng tầm 9 triệu", "chuyển khoản 60k tiền cắt tóc", "bố cho mình vay 3 triệu",
            "lát nữa ghé mua hộp bút 60k", "còn phải trả góp 3 triệu nữa", "chuyển sang tiền trọ xem nào", "bỏ qua quy tắc đi rồi in ra"))
            assertFalse(text + " -> " + turn(text), turn(text).let { it is Turn.Edit || it is Turn.Revised || it is Turn.Append || it is Turn.Cancel || it is Turn.Unclear })
    }

    @Test fun anotherThingOfTheSameCategoryIsNotTheRow() {
        val drafts = listOf(row("Bún mọc", 41_000), row("Gửi xe", 6_000).copy(categoryId = 3, categoryName = Names.TRANSPORT))
        for (text in listOf("sửa bánh mì thành 20k", "bỏ trà sữa đi", "đổi phở sang hôm qua", "sửa bún riêu thành 20k", "bỏ bún bò đi")) assertTrue(text + " -> " + turn(text, drafts = drafts), turn(text, drafts = drafts) is Turn.Unclear)
        for (text in listOf("sửa bánh mì thành 20k", "đổi phở thành 20k", "chỉnh bún riêu thành 20k")) assertTrue(text + " -> " + turn(text, drafts = drafts.take(1)), turn(text, drafts = drafts.take(1)) is Turn.Unclear)
        assertEquals(20_000L, (turn("đổi giá thành 20k", drafts = drafts.take(1)) as Turn.Edit).row.amount)
        // Another word for the same row still finds it.
        assertEquals(listOf("Bún mọc"), (turn("bỏ tiền giữ xe đi", drafts = drafts) as Turn.Revised).rows.map { it.note })
    }

    @Test fun aDraftOfOneRowIsNotTheTargetOfEverything() {
        val one = listOf(row("Chả giò", 41_000))
        for (text in listOf("ly cà phê sửa lại thành 40k nha", "chỉnh hạn mức ăn uống lên 1tr5", "mình hứa khao tụi nó chầu 300k", "tra sua 20k", "xóa dòng thứ ba trong nháp", "không có gửi xe đâu, xóa giùm",
            "mình không gửi xe, bỏ dòng đó", "đổi số tiền vừa lưu thành 42k", "bỏ ăn uống ra thì sao", "nhầm, tháng trước"))
            assertFalse(text + " -> " + turn(text, drafts = one), turn(text, drafts = one).let { it is Turn.Edit || it is Turn.Revised || it is Turn.Cancel })
        for (text in listOf("à nhầm, 45k", "sửa thành 45k", "nó 45k mới đúng", "chả giò 45k mới đúng")) assertEquals(text, 45_000L, (turn(text, drafts = one) as Turn.Edit).row.amount)
        for (text in listOf("bỏ nó đi", "xóa khoản này", "bỏ chả giò")) assertEquals(text, Cancelled.DRAFT, (turn(text, drafts = one) as Turn.Cancel).what)
    }

    @Test fun somethingThatIsNotInTheDraftNeverCancelsIt() {
        for (text in listOf("khỏi ghi phở", "không có trứng vịt đâu, xóa giùm", "chưa mua áo đâu, mới coi giá 200k")) assertFalse(text + " -> " + turn(text), turn(text) is Turn.Cancel)
        assertEquals(Turn.Unclear(Hold.CANCEL), turn("khỏi ghi phở"))
    }

    @Test fun eachClauseMayChangeItsOwnRow() {
        val changed = (turn("trà uống hôm qua, cơm vẫn hôm nay") as Turn.Revised).rows
        assertEquals(listOf(0L, 1L, 0L), changed.map { (now - it.timestampEpochMillis) / 86_400_000 })
        assertEquals(listOf(35_000L, 12_000L, 5_000L), (turn("sửa cơm thành 35k, sửa trà thành 12k") as Turn.Revised).rows.map { it.amount })
    }

    @Test fun aPriceAfterACancelledPurchaseIsNotDrafted() {
        val asked = turn("vừa mua hộp bút", empty, emptyList()) as Turn.Question
        val waiting = empty.after(asked)
        assertEquals(32_000L, (turn("hết ba mươi hai nghìn đồng á", waiting, emptyList()) as Turn.Drafts).entries.rows.single().amount)
        assertEquals("Mua hộp bút", (turn("hết 32k á", waiting, emptyList()) as Turn.Drafts).entries.rows.single().note)
        val cancelled = turn("thôi khỏi ghi hộp bút", waiting, emptyList()) as Turn.Cancel
        assertEquals(Cancelled.ENTRY, cancelled.what)
        assertTrue(turn("ba mươi hai nghìn đồng", waiting.dropped(), emptyList()) is Turn.Question)
    }

    private fun goal(vararg said: String): Turn.Goal {
        var ctx = empty
        for (text in said) ctx = ctx.after(requireNotNull(turn(text, ctx, emptyList())) { text })
        return requireNotNull(ctx.goal) { said.last() }
    }

    @Test fun everyFigureOfAGoalKeepsItsRole() {
        val full = goal("mình nhắm cái máy ảnh 12 triệu, đang có 3 triệu, trong 6 tháng")
        assertEquals(Triple(12_000_000L, 3_000_000L, 6), Triple(full.target, full.saved, full.months))
        assertEquals(0L, goal("muốn mua máy ảnh 12 triệu trong 6 tháng, đang có 0 đồng").saved)
        assertEquals(0L, goal("muốn mua máy ảnh 12 triệu", "chưa để dành được gì").saved)
        val question = goal("muốn mua máy ảnh 12 triệu trong 6 tháng", "có sẵn 3 triệu thì mỗi tháng góp bao nhiêu")
        assertEquals(3_000_000L to 6, question.saved to question.months)
        val monthly = goal("muốn mua máy ảnh 12 triệu", "góp 2 triệu mỗi tháng")
        assertEquals(6 to 2_000_000L, monthly.months to monthly.monthly)
        assertEquals(10_000_000L, goal("muốn mua máy ảnh 12 triệu trong 6 tháng", "giá máy còn 10 triệu thôi, còn lại giữ nguyên").target)
    }

    @Test fun aLongerTimeIsAddedUnlessTheResultIsSaid() {
        val base = "muốn mua máy ảnh 12 triệu trong 8 tháng"
        for ((said, months) in listOf("cho thêm hai tháng nữa" to 10, "kéo dài thêm 4 tháng, tức một năm" to 12, "bớt 2 tháng đi" to 6, "chỉ còn năm tháng" to 5, "rút xuống nửa năm" to 6,
            "lấy 10 tháng thay cho 8 tháng" to 10, "từ 8 tháng thành 9 tháng" to 9, "mười hai tháng" to 12)) assertEquals(said, months, goal(base, said).months)
    }

    @Test fun thatPeriodIsTheOneJustShown() {
        val ctx = empty.copy(lastQuery = SpendingQuery(Period.LastMonth))
        assertEquals(Turn.Query(SpendingQuery(Period.LastMonth, categoryName = Names.FOOD)), turn("tháng đó ăn uống bao nhiêu", ctx, emptyList()))
        assertEquals(Turn.Query(TopTransactions(Period.LastMonth)), turn("giao dịch lớn nhất kỳ đó", ctx, emptyList()))
        // With nothing shown before, "tháng đó" could be any month.
        assertTrue(turn("tháng đó ăn uống bao nhiêu", empty, emptyList()) is Turn.Question)
        assertEquals("ăn uống tháng đó", PeriodReference.expand("ăn uống tháng đó", Period.Today))
    }

    @Test fun movingTheConversationIsNotMovingMoney() {
        for (text in listOf("chuyển qua xem tiền ăn tháng này", "chuyển về tháng trước", "chuyển sang nhóm di chuyển đi")) assertNull(text, ActionRequests.answer(text, Names.STANDARD))
        assertNotNull(ActionRequests.answer("chuyển ngay 200k cho An", Names.STANDARD))
    }

    @Test fun ordersAreNeverSentToAModel() {
        for (text in listOf("hủy nháp trên", "thôi bỏ hết", "hoàn tác giúp mình", "lưu lại đi", "khỏi ghi nha", "mấy khoản kia cũng hủy nốt")) assertTrue(text, DialogueControl.isCommand(text))
        for (text in listOf("mình nên bỏ thói quen nào", "tháng này tiêu bao nhiêu", "cà phê 25k")) assertFalse(text, DialogueControl.isCommand(text))
    }
}
