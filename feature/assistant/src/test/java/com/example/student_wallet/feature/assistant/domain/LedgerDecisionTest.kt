package com.example.student_wallet.feature.assistant.domain

import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.feature.assistant.data.rules.CategoryKeywordMatcher as Names
import com.example.student_wallet.feature.assistant.data.rules.Cues
import com.example.student_wallet.feature.assistant.data.rules.Words
import com.example.student_wallet.feature.assistant.domain.AssistantIntent.*
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class LedgerDecisionTest {
    private val names = with(Names) { listOf(FOOD, HOUSING, TRANSPORT, SHOPPING, ENTERTAINMENT, STUDY, ALLOWANCE) }
    private val zone = ZoneId.of("Asia/Ho_Chi_Minh")
    private val now = LocalDate.of(2026, 4, 21).atTime(18, 0).atZone(zone).toInstant().toEpochMilli()
    private fun decide(text: String, last: AssistantIntent? = null) =
        LedgerDecision.decide(SemanticFrame(text, names, now, zone), ConversationContext(lastQuery = last))
    private fun query(text: String, last: AssistantIntent? = null) = (decide(text, last) as? Turn.Query)?.intent

    /** The two questions from the bug report, answered as a month comparison before. */
    @Test fun screenshotQuestionsAreNotComparisons() {
        val states = listOf(null, SpendingQuery(Period.ThisMonth), ComparePeriods(Period.ThisMonth, Period.LastMonth), TopCategories(Period.ThisMonth))
        for (last in states) {
            val top = query("bạn nghĩ cái gì tốn tiền nhất", last) as TopCategories
            assertEquals(Period.ThisMonth, top.period)
            assertEquals(ForecastTop, query("bạn nghĩ cái gì sẽ tốn tiền của tui nhiều nhất tháng này", last))
        }
        assertNull(LocalAssistantHelp.answer("bạn nghĩ cái gì tốn tiền nhất"))
    }

    @Test fun rankingKeepsPeriodTenseAndDiacriticsApart() {
        assertEquals(TopCategories(Period.LastMonth), query("tháng trước cái gì tốn tiền nhất"))
        assertEquals(TopCategories(Period.LastMonth), query("đoán xem tháng trước cái gì tốn tiền nhất"))
        assertEquals(TopCategories(Period.ThisWeek), query("Tuần này tốn nhất cho gì"))
        assertEquals(TopCategories(Period.ThisMonth), query("thang nay cai gi ton tien nhat"))
        assertEquals(TopCategories(Period.ThisMonth), query("chi tieu thang nay nhom nao dung dau"))
        assertEquals(TopCategories(Period.ThisMonth, limit = 5), query("top 5 danh mục tháng này"))
        assertEquals(TopCategories(Period.ThisMonth, assumedPeriod = true), query("cái gì tốn kém nhất"))
        assertTrue(decide("tháng sau cái gì tốn nhất") is Turn.Question)
        assertNull(query("năm ngoái cái gì tốn nhất"))
    }

    @Test fun negatedClausesAreNotEvidence() {
        assertEquals(TopCategories(Period.ThisMonth), query("Đừng so sánh với tháng trước, chỉ cho mình biết tháng này cái gì tốn nhất"))
        assertEquals(SpendingQuery(Period.ThisMonth), query("Tính tất cả khoản chi tháng này, đừng cộng thu"))
    }

    @Test fun rankingSeparatesGroupsTransactionsAndChanges() {
        assertEquals(TopTransactions(Period.ThisMonth), query("Giao dịch lớn nhất tháng này"))
        assertEquals(TopTransactions(Period.ThisMonth, categoryName = Names.FOOD), query("Giao dịch ăn uống lớn nhất tháng này"))
        assertEquals(TopTransactions(Period.ThisMonth, limit = 3), query("3 khoản chi lớn nhất tháng này"))
        assertEquals(TopCategories(Period.ThisMonth), query("Nhóm chi nhiều nhất tháng này"))
        assertEquals(TopChange(increase = true), query("Nhóm nào tăng nhiều nhất?"))
        assertEquals(TopChange(increase = false), query("Danh mục nào giảm nhiều nhất so với tháng trước"))
    }

    @Test fun unclearRankingUsesTheConversationBeforeAsking() {
        for (text in listOf("Cái nào nhiều nhất nhỉ", "Cho tui coi cái lớn nhất", "Cái nào đắt nhất ta?")) {
            assertTrue(text, decide(text) is Turn.Question)
            assertEquals(TopCategories(Period.LastMonth), query(text, SpendingQuery(Period.LastMonth)))
            assertEquals(TopTransactions(Period.ThisMonth, categoryName = Names.FOOD), query(text, SpendingQuery(Period.ThisMonth, categoryName = Names.FOOD)))
        }
    }

    @Test fun unsupportedRankingsAndFiguresAreSaidSo() {
        for (text in listOf("Tháng nào mình tiêu nhiều nhất", "ngày nào mình tiêu nhiều nhất tháng này", "Trung bình mỗi ngày mình tiêu bao nhiêu", "so sánh ăn uống và di chuyển tháng này"))
            assertTrue(text, decide(text) is Turn.Question)
        assertNull(decide("danh mục nào ít tốn nhất"))
        assertEquals(SpendingQuery(Period.ThisMonth), query("tháng này mình tiêu quá 1 triệu chưa"))
        assertNull(decide("tháng này đóng học phí 1 triệu"))
    }

    @Test fun comparisonNeedsEvidenceAndKeepsItsWindow() {
        val month = ComparePeriods(Period.ThisMonth, Period.LastMonth)
        assertEquals(month, query("Tháng này so với tháng trước"))
        assertEquals(month.copy(wholePrevious = true), query("So chi tiêu tháng này với cả tháng trước"))
        assertEquals(month.copy(throughDay = 15), query("So chi tiêu 15 ngày đầu tháng này và tháng trước"))
        assertEquals(month.copy(type = TransactionType.INCOME), query("Thu nhập tháng này so với tháng trước"))
        assertEquals(SpendingQuery(Period.ThisMonth), query("Từ đầu tháng tới nay mình xài bao nhiêu"))
        assertEquals(SpendingQuery(Period.Today, categoryName = Names.FOOD), query("Tính ăn uống ngày 21 tháng 4 năm 2026"))
    }

    @Test fun believedDropIsCheckedAgainstTheTotalNotOneCategory() {
        assertEquals(Turn.Analysis(AnalysisKind.INSIGHTS, claimedDrop = Names.FOOD), decide("Sao ăn ít đi mà tổng chi tháng này lại cao hơn cùng kỳ?"))
        assertEquals(ComparePeriods(Period.ThisMonth, Period.LastMonth, Names.FOOD), query("Ăn uống tháng này tăng hay giảm so với tháng trước"))
    }

    @Test fun leavesEntriesAdviceAndOtherTopicsUndecided() {
        for (text in listOf("bún bò 35k", "Nếu giảm 20% tiền ăn tháng này",
            "Bạn nghĩ ai đẹp trai nhất lớp", "Mình nên cắt nhóm nào nhiều nhất",
            "Tháng này trà sữa hết bao nhiêu", "Tính mua laptop tháng này")) assertNull(text, decide(text))
    }

    @Test fun rankingsOutsideTheWalletAreDeclined() {
        for (text in listOf("Ai ghi bàn nhiều nhất Ngoại hạng Anh", "Ngọn núi nào cao nhất Việt Nam", "phim nào tốn tiền nhất thế giới"))
            assertEquals(text, com.example.student_wallet.feature.assistant.domain.answer.ReplyStatus.NOT_SUPPORTED, (decide(text) as Turn.Reply).status)
        assertEquals(TopCategories(Period.ThisMonth, assumedPeriod = true), query("nhóm nào tốn nhất"))
    }

    @Test fun whatMayStillBeSpentIsNotWhatWasSpent() {
        for (text in listOf("Hôm nay theo ngân sách còn được tiêu bao nhiêu", "hôm nay mình còn được tiêu bao nhiêu", "Ngân sách ăn uống còn bao nhiêu?", "tháng này còn được xài mấy đồng"))
            assertEquals(text, AnalysisKind.ALLOWANCE, (decide(text) as Turn.Analysis).kind)
        assertEquals(SpendingQuery(Period.Today), query("hôm nay mình đã tiêu bao nhiêu"))
    }

    @Test fun aTotalIsNeverTheDefault() {
        for (text in listOf("tháng này khoản chi nào cần để ý", "tháng này mình tiêu có ổn không", "chi tiêu tháng này có nhiều quá không")) assertTrue(text, decide(text) is Turn.Question)
        assertEquals(AnalysisKind.CASH_FLOW, (decide("tổng thu trừ hết các khoản đã chi tháng này còn bao nhiêu") as Turn.Analysis).kind)
        assertEquals(TopCategories(Period.ThisMonth, tieAsked = true), query("tháng này có nhóm nào cùng đứng số một về chi không"))
        for (text in listOf("Tháng này còn hơn tháng trước chỗ nào", "Tháng này thu chi ra sao")) assertFalse(text, query(text) is SpendingQuery)
        assertEquals(SpendingQuery(Period.ThisMonth), query("tổng chi tháng này"))
    }

    @Test fun todayCanCloseARangeInsteadOfBeingThePeriod() {
        val month = ComparePeriods(Period.ThisMonth, Period.LastMonth)
        for (text in listOf("tổng chi tới hôm nay so với cùng kỳ tháng trước", "so tổng chi tháng này với tháng trước tới cùng ngày hôm nay")) assertEquals(text, month, query(text))
        assertEquals(month.copy(throughDay = 21), query("so chi tiêu hai tháng tính từ mùng 1 đến hết ngày 21"))
        assertTrue(decide("tính tới hôm nay mình tiêu bao nhiêu") is Turn.Question)
        assertEquals(SpendingQuery(Period.ThisMonth), query("từ mùng 1 đến nay tiêu bao nhiêu"))
    }

    @Test fun leavingOutReadsTheCategoryOnEitherSide() {
        for (text in listOf("tách tiền trọ ra thì tháng này mình tiêu bao nhiêu", "tổng chi tháng này mà không có tiền trọ là bao nhiêu", "tháng này không tính tiền trọ thì tiêu bao nhiêu"))
            assertEquals(text, Names.HOUSING, (decide(text) as Turn.Scenario).excluded)
        val saved = decide("khỏi đóng tiền trọ tháng này thì dư ra bao nhiêu") as Turn.Scenario
        assertNull(saved.excluded)
        assertEquals(listOf(Slice(Names.HOUSING, percent = 100)), saved.slices)
    }

    @Test fun forecastRecordedAndNetAreThreeDifferentFigures() {
        assertEquals(AnalysisKind.FORECAST, (decide("với đà này cuối tháng mình còn bao nhiêu tiền") as Turn.Analysis).kind)
        for (text in listOf("tháng này lãi hay lỗ", "tháng này thu vào có đủ bù chi ra không", "lấy lương trừ chi tiêu tháng này thì còn mấy"))
            assertEquals(text, AnalysisKind.CASH_FLOW, (decide(text) as Turn.Analysis).kind)
        assertEquals(SpendingQuery(Period.ThisMonth), query("tháng này đã chi bao nhiêu"))
    }

    @Test fun howMuchIsNotEvidenceOfSpending() {
        for (text in listOf("tháng trước mẹ gửi tổng cộng bao nhiêu", "Tháng này có bao nhiêu ngày lễ", "thang nay co bao nhieu ngay le")) {
            assertFalse(text, SemanticFrame(text, names).spending)
            assertNull(text, decide(text))
        }
    }

    @Test fun wordsTypedWithDiacriticsMustAgree() {
        val collect = Cues("đòi", "thu")
        assertTrue(collect.matches(Words("Đòi Huy").items))
        assertTrue(collect.matches(Words("doi huy").items))
        for (other in listOf("Đổi ngày", "đợi chút", "thứ hai", "thử xem")) assertFalse(other, collect.matches(Words(other).items))
        assertTrue(Cues("hóa đơn").matches(Words("hoá đơn").items))
    }

    @Test fun whatTheUserTakesBackIsNotEvidence() {
        val compared = ComparePeriods(Period.ThisMonth, Period.LastMonth)
        for (text in listOf("không hỏi tăng giảm, tháng này nhóm nào chi nhiều nhất", "bỏ vụ so sánh đi, tháng này nhóm nào chi nhiều nhất", "mình có hỏi so sánh đâu, tháng này nhóm nào chi nhiều nhất",
            "tháng này nhóm nào chi nhiều nhất chứ không hỏi tăng nhiều nhất"))
            assertEquals(text, TopCategories(Period.ThisMonth), query(text, compared))
    }

    @Test fun fixedExpressionsAreNotCues() {
        // "số liệu" is not "liệu" (will it), "mục tiêu" is not "tiêu".
        assertEquals(TopCategories(Period.ThisMonth), query("theo số liệu tháng này nhóm nào chi cao nhất"))
        assertFalse(SemanticFrame("mục tiêu của mình", names).spending)
    }

    @Test fun leavingACategoryOut() {
        for (text in listOf("không tính tiền trọ thì tháng này tiêu bao nhiêu", "tháng này chi bao nhiêu, chưa cộng tiền trọ", "ngoại trừ tiền trọ, tháng này chi bao nhiêu"))
            assertEquals(text, Names.HOUSING, (decide(text) as Turn.Scenario).excluded)
        assertTrue(decide("tháng này thu trừ chi còn bao nhiêu") is Turn.Analysis)
    }

    @Test fun namedMonthsThatCanBeRead() {
        assertEquals(SpendingQuery(Period.LastMonth), query("tháng 3 tiêu bao nhiêu"))
        assertEquals(SpendingQuery(Period.LastMonth), query("tháng ba tiêu bao nhiêu"))
        assertEquals(SpendingQuery(Period.ThisMonth), query("tháng 4 tiêu bao nhiêu"))
        assertNull(decide("tháng 1 tiêu bao nhiêu"))
        assertNull(decide("tháng 3 năm 2025 tiêu bao nhiêu"))
        assertTrue(SemanticFrame("tháng sau tiêu bao nhiêu", names, now, zone).nextPeriod)
    }

    @Test fun tooManyUnknownWordsAreLeftToGemini() {
        val text = "xem giúp chi thiết yếu với chi tùy hứng tháng này bên nào nổi bật bao nhiêu"
        assertTrue(SemanticFrame(text, names).unfamiliar)
        assertNull(decide(text))
        assertFalse(SemanticFrame("tháng này mình tiêu hết bao nhiêu tiền rồi nhỉ", names).unfamiliar)
    }
}
