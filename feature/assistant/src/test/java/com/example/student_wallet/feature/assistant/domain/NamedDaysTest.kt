package com.example.student_wallet.feature.assistant.domain

import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.feature.assistant.data.rules.CategoryKeywordMatcher as Names
import com.example.student_wallet.feature.assistant.data.rules.FoldedText
import com.example.student_wallet.feature.assistant.domain.AssistantIntent.SpendingQuery
import com.example.student_wallet.feature.assistant.domain.answer.ReplyStatus
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NamedDaysTest {
    /** A Tuesday. */
    private val today = LocalDate.of(2026, 4, 21)
    private val zone = ZoneId.of("Asia/Ho_Chi_Minh")
    private val now = today.atTime(18, 0).atZone(zone).toInstant().toEpochMilli()
    private val names = with(Names) { listOf(FOOD, HOUSING, TRANSPORT, SHOPPING, ENTERTAINMENT, STUDY, ALLOWANCE) }
    private fun frame(text: String) = SemanticFrame(text, names, now, zone)
    private fun decide(text: String) = LedgerDecision.decide(frame(text))

    /** First and last day a sentence is about. */
    private fun days(text: String): Pair<LocalDate, LocalDate>? = frame(text).period?.toDateRange(now, zone)?.let { range ->
        fun at(millis: Long) = java.time.Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
        at(range.startInclusive) to at(range.endExclusive).minusDays(1)
    }
    private fun day(month: Int, day: Int) = LocalDate.of(2026, month, day).let { it to it }

    @Test fun aDayIsTheLastOneThatHasBeen() {
        for ((text, expected) in listOf(
            "hôm kia tiêu bao nhiêu" to day(4, 19), "thứ hai tiêu bao nhiêu" to day(4, 20), "thu hai tieu bao nhieu" to day(4, 20), "t2 tiêu bao nhiêu" to day(4, 20),
            "thứ ba tiêu bao nhiêu" to day(4, 21), "thứ tư tiêu bao nhiêu" to day(4, 15), "thứ 6 tuần trước tiêu bao nhiêu" to day(4, 17), "chủ nhật tiêu bao nhiêu" to day(4, 19),
            "thứ ba rồi tiêu bao nhiêu" to day(4, 14), "ngày 5 tiêu bao nhiêu" to day(4, 5), "ngày 25 tiêu bao nhiêu" to day(3, 25), "mùng 3 tiêu bao nhiêu" to day(4, 3),
            "ngày 5 tháng trước tiêu bao nhiêu" to day(3, 5), "ngày 25/3 tiêu bao nhiêu" to day(3, 25), "25/3 tiêu bao nhiêu" to day(3, 25), "ngày 2 tháng 4 tiêu bao nhiêu" to day(4, 2),
            "2 tháng 4 tiêu bao nhiêu" to day(4, 2), "thứ hai 13/4 tiêu bao nhiêu" to day(4, 13), "ăn uống ngày 21/4/2026 bao nhiêu" to day(4, 21), "tổng kết thứ hai" to day(4, 20))) {
            assertEquals(text, expected, days(text))
        }
        assertEquals(LocalDate.of(2025, 12, 30), days("30/12 tiêu bao nhiêu")?.first)
    }

    @Test fun severalDays() {
        for ((text, start, end) in listOf(
            Triple("cuối tuần rồi tiêu bao nhiêu", day(4, 18), day(4, 19)), Triple("cuối tuần trước tiêu bao nhiêu", day(4, 18), day(4, 19)),
            Triple("từ ngày 10 đến ngày 15 tiêu bao nhiêu", day(4, 10), day(4, 15)), Triple("từ 10/3 đến 15/3 tiêu bao nhiêu", day(3, 10), day(3, 15)),
            Triple("từ ngày 10 đến 15 tháng 3 tiêu bao nhiêu", day(3, 10), day(3, 15)), Triple("từ ngày 18 tới giờ tiêu bao nhiêu", day(4, 18), day(4, 21)),
            Triple("từ hôm qua tới giờ tiêu bao nhiêu", day(4, 20), day(4, 21)), Triple("mấy ngày nay tiêu bao nhiêu", day(4, 15), day(4, 21)),
            Triple("mấy bữa nay tiêu bao nhiêu", day(4, 15), day(4, 21)))) {
            assertEquals(text, start.first to end.first, days(text))
        }
    }

    /** The label is what the buttons under a reply send back. */
    @Test fun theNameOfADayReadsAsTheSameDay() {
        for (text in listOf("thứ hai", "chủ nhật", "cuối tuần rồi", "ngày 25", "từ ngày 10 đến ngày 15", "hôm kia")) {
            val period = requireNotNull(frame("$text tiêu bao nhiêu").period)
            assertEquals(text, days("$text tiêu bao nhiêu"), days("Chi tiêu ${period.label()}"))
        }
    }

    @Test fun otherNumbersAndOrdersAreNotDays() {
        for (text in listOf("khoản thứ hai", "nhiều thứ hai là gì", "tổng thu ba tháng", "mỗi ngày 2 bữa", "giảm 1/2 tiền ăn", "đến ngày 15", "ngày 2 ly cà phê", "thu nam nay"))
            assertTrue(text, NamedDays.find(FoldedText(text), today).isEmpty())
        assertEquals(listOf(Period.ThisMonth), frame("tháng 4 tiêu bao nhiêu").periods)
        assertEquals(listOf(Period.LastMonth), frame("tháng ba tiêu bao nhiêu").periods)
        assertEquals(15, frame("so với tháng trước đến ngày 15").throughDay)
    }

    @Test fun aDayStillToComeHasNoFigure() {
        for (text in listOf("ngày 30/4/2026 tiêu bao nhiêu", "chủ nhật này tiêu bao nhiêu", "ngày 31 tháng 2 tiêu bao nhiêu"))
            assertEquals(text, ReplyStatus.NO_DATA, (decide(text) as Turn.Reply).status)
    }

    @Test fun whetherAnythingCameIn() {
        assertEquals(Turn.Query(SpendingQuery(Period.Today, TransactionType.INCOME)), decide("hôm nay có thu gì không"))
        assertTrue(decide("báo cáo hôm nay") is Turn.Analysis)
        assertTrue(decide("thống kê ngày 5") is Turn.Analysis)
    }
}
