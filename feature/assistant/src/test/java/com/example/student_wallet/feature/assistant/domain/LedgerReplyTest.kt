package com.example.student_wallet.feature.assistant.domain

import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.repository.CategoryTotal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What Gemini may see, and which of its sentences may be shown. */
class LedgerReplyTest {
    private fun spent(name: String, amount: Long, count: Int = 1) = CategoryTotal("EXPENSE", name, amount, count)
    private fun earned(amount: Long) = CategoryTotal("INCOME", "Trợ cấp / Lương", amount, 1)
    private val totals = mapOf(
        "today" to listOf(spent("Ăn uống", 35_000), spent("Di chuyển", 20_000)),
        "yesterday" to listOf(spent("Giải trí", 150_000)),
        "week" to listOf(spent("Ăn uống", 35_000), spent("Di chuyển", 20_000), spent("Giải trí", 150_000)),
        "month" to listOf(earned(5_000_000), spent("Ăn uống", 735_000, 5), spent("Di chuyển", 20_000), spent("Giải trí", 150_000), spent("Nợ anh Tuấn", 300_000)),
        "last_month" to listOf(earned(5_000_000), spent("Ăn uống", 900_000), spent("Giải trí", 50_000)),
        "before" to listOf(earned(5_000_000), spent("Ăn uống", 800_000), spent("Giải trí", 50_000)),
    )
    private val brief = LedgerBrief.of(totals, BriefBudget(2_000_000, 795_000, 397_500), null, 0, 28, 30)
    private val noBudget = LedgerBrief.of(totals, null, null, 0, 28, 30)
    private val over = LedgerBrief.of(totals, BriefBudget(1_000_000, -205_000), null, 0, 28, 30)
    private fun read(text: String, from: LedgerBrief = brief) = LedgerReply.read(text, from, "nay ví tui sao") { MoneyFormatter.format(it) }?.text

    @Test fun onlyTotalsAreSent() {
        assertFalse("Tuấn" in brief.json)
        assertFalse("Nợ" in brief.json)
        assertTrue("own1" in brief.json)
        assertTrue(brief.json, "\"out\":1205" in brief.json && "\"left\":795" in brief.json)
        // Rounded, so the exact amounts stay on the device.
        assertFalse("735000" in brief.json || "35000" in brief.json)
    }

    @Test fun amountsAreFilledInByTheDevice() {
        for ((written, shown) in listOf(
            "Hôm nay bạn chi {today.out}, vẫn ổn." to "Hôm nay bạn chi 55.000 đ, vẫn ổn.",
            "Tháng này bạn đã chi {month.out} trên hạn mức {budget.limit}, còn {budget.left}." to "Tháng này bạn đã chi 1.205.000 đ trên hạn mức 2.000.000 đ, còn 795.000 đ.",
            "Tháng này bạn thu {month.in}, chi {month.out}." to "Tháng này bạn thu 5.000.000 đ, chi 1.205.000 đ.",
            "Tháng này ăn uống tốn nhiều nhất, {month.food}." to "Tháng này ăn uống tốn nhiều nhất, 735.000 đ.",
            "Tháng này {own1} hết {month.own1}." to "Tháng này Nợ anh Tuấn hết 300.000 đ.",
            "Bạn chưa vượt hạn mức, mới dùng {budget.used}." to "Bạn chưa vượt hạn mức, mới dùng 60%.",
            "Ăn uống tháng này giảm {change.food} so với cùng kỳ tháng trước." to "Ăn uống tháng này giảm 65.000 đ so với cùng kỳ tháng trước.",
            "Hôm nay bạn chi {today.out}, còn hôm qua là {yesterday.out}." to "Hôm nay bạn chi 55.000 đ, còn hôm qua là 150.000 đ.",
            "Bạn nên giảm bớt mấy khoản giải trí nhé." to "Bạn nên giảm bớt mấy khoản giải trí nhé.",
            "Tháng này còn {month.days_left} ngày, mỗi ngày bạn nên chi khoảng {budget.per_day}." to "Tháng này còn 2 ngày, mỗi ngày bạn nên chi khoảng 397.500 đ.",
            "Cùng kỳ tháng trước bạn chi {before.out}." to "Cùng kỳ tháng trước bạn chi 850.000 đ.",
            "Tháng trước bạn chi {before.out}." to "Tháng trước bạn chi 850.000 đ (tính cùng số ngày).",
        )) assertEquals(written, shown, read(written))
    }

    /** The days are added where the sentence leaves them out. */
    @Test fun aFigureNeverStandsWithoutItsDays() {
        assertEquals("Bạn chi 1.205.000 đ (tháng này) rồi đó.", read("Bạn chi {month.out} rồi đó."))
        assertEquals("Hôm nay bạn chi 55.000 đ. Phần lớn là ăn uống 35.000 đ.", read("Hôm nay bạn chi {today.out}. Phần lớn là ăn uống {today.food}."))
        assertEquals("Hôm nay bạn chi 55.000 đ. Tổng cộng đã chi 1.205.000 đ (tháng này).", read("Hôm nay bạn chi {today.out}. Tổng cộng đã chi {month.out}."))
    }

    @Test fun aRightAmountUnderAWrongNameIsNotShown() {
        for (text in listOf(
            "Hôm nay bạn chi {month.out}.", "Tháng này bạn chi {today.out}.", "Tháng trước bạn chi {month.out}.", "Cùng kỳ tháng trước bạn chi {last_month.out}.", // other days
            "Tháng này bạn chi {month.in}.", "Tháng này bạn thu {month.out}.", // the other side
            "Tháng này ăn uống hết {month.fun}.", "Tháng này đi lại hết {month.food}.", "Tháng này ăn uống hết {month.out}.", "Tháng này bạn chi {month.out} cho ăn uống.", // another category
            "Hôm nay bạn chi 55.000 đ.", "Hôm nay bạn chi năm chục nghìn.", "Bạn đã tiêu gần một nửa.", "Hôm nay bạn chi {today.coffee}.", "Hôm nay bạn chi {balance}.", // figures of its own
            "Ăn uống tháng này tăng so với tháng trước.", "Giải trí tháng này giảm rồi, tốt lắm.", "Tháng này bạn chi ít hơn tháng trước.", // the other direction
            "Bạn đã vượt hạn mức tháng này.", "Bạn đang lố rồi đó.",
            "Bạn lãng phí quá.", "Bạn thử vay thêm nhé.", "Xem thêm ở https://a.vn nhé bạn.", "You spent {today.out} today.",
        )) assertNull(text, read(text))
    }

    @Test fun overTheLimitIsReadFromTheLedger() {
        assertEquals("Bạn đã vượt hạn mức 205.000 đ.", read("Bạn đã vượt hạn mức {budget.over}.", over))
        assertNull(read("Bạn chưa vượt hạn mức đâu.", over))
        // Without a limit only more spent than earned can be called too much.
        assertEquals("Tháng này bạn chưa chi vượt thu nhập.", read("Tháng này bạn chưa chi vượt thu nhập.", noBudget))
        assertNull(read("Tháng này bạn chi vượt thu nhập rồi.", noBudget))
        val unsure = "Bạn chưa đặt hạn mức nên mình chưa nói được là lố hay chưa."
        assertEquals(unsure, read(unsure, noBudget))
        assertNull(read("Bạn chưa đặt hạn mức mà đã lố rồi.", noBudget))
    }

    /** Gemini did this for real: "cuối tuần rồi" came back as this week. */
    @Test fun aReplyAboutOtherDaysIsNotShown() {
        val weekend = Period.Days(7, 6, "cuối tuần từ 21/11 đến 22/11")
        val about = LedgerBrief.of(totals + ("asked" to listOf(spent("Ăn uống", 240_000))), null, weekend, 0, 28, 30)
        assertTrue(about.json, "\"about\":\"asked\"" in about.json)
        assertNull(read("Tuần này bạn đã chi {week.out}.", about))
        assertEquals("Bạn đã chi 240.000 đ (cuối tuần từ 21/11 đến 22/11).", read("Bạn đã chi {asked.out}.", about))
        // Word for word what Gemini wrote, with the days copied from the question.
        assertEquals("Cuối tuần từ 21/11 đến 22/11 bạn đã xài 240.000 đ, chủ yếu là tiền ăn với 240.000 đ. Cố lên bạn nhé!",
            read("Cuối tuần từ 21/11 đến 22/11 bạn đã xài {asked.out}, chủ yếu là tiền ăn với {asked.food}. Cố lên bạn nhé!", about))
        assertNull(read("Ngày 5/11 bạn đã xài {asked.out}.", about))
        assertNull(read("Hôm đó bạn không có ghi chép nào.", about))
        val quiet = LedgerBrief.of(totals + ("asked" to emptyList()), null, weekend, 0, 28, 30)
        assertEquals("Hôm đó bạn không có ghi chép nào.", read("Hôm đó bạn không có ghi chép nào.", quiet))
        assertNull(read("Hôm nay bạn chưa ghi khoản chi nào.", quiet))
        val today = LedgerBrief.of(totals, null, Period.Today, 0, 28, 30)
        assertNull(read("Tháng này bạn đã chi {month.out}.", today))
        assertEquals("Hôm nay bạn chi 55.000 đ, cả tháng này 1.205.000 đ.", read("Hôm nay bạn chi {today.out}, cả tháng này {month.out}.", today))
    }

    @Test fun whatIsLeftOfTheMonth() {
        assertEquals("Tháng này bạn còn 3.795.000 đ.", read("Tháng này bạn còn {month.left}.", noBudget))
        assertEquals("Tháng trước tính đến cùng ngày bạn chi 850.000 đ.", read("Tháng trước tính đến cùng ngày bạn chi {before.out}."))
    }

    @Test fun nothingToCompareWithMeansNoComparison() {
        val first = LedgerBrief.of(totals - "before" - "last_month" + mapOf("before" to emptyList(), "last_month" to emptyList()), null, null, 0, 28, 30)
        assertNull(read("Tháng này bạn chi nhiều hơn tháng trước.", first))
        assertFalse("change" in first.json)
    }
}
