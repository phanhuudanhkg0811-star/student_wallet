package com.example.student_wallet.feature.assistant.data.rules

import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.feature.assistant.domain.AssistantIntent
import com.example.student_wallet.feature.assistant.domain.IntentSource
import com.example.student_wallet.feature.assistant.domain.ParseContext
import com.example.student_wallet.feature.assistant.domain.Period
import com.example.student_wallet.feature.assistant.domain.ProviderResult
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RuleBasedIntentParserTest {

    private val seeded = listOf(
        "Ăn uống", "Tiền trọ & điện nước", "Di chuyển", "Đi chợ / Mua sắm", "Giải trí", "Học tập", "Trợ cấp / Lương",
    )
    private val parser = RuleBasedIntentParser()

    private fun parse(text: String) = parser.parseText(text, seeded)

    private fun add(text: String) = parse(text).intent as AssistantIntent.AddTransaction

    @Test
    fun `suspend parse returns on-device success`() = runTest {
        val result = parser.parse("bún bò 35k", ParseContext(seeded, nowEpochMillis = 0L))
        assertTrue(result is ProviderResult.Success)
        assertEquals(IntentSource.ON_DEVICE, (result as ProviderResult.Success).source)
        assertEquals(IntentSource.ON_DEVICE, parser.source)
    }

    @Test
    fun `simple expense`() {
        val r = parse("bún bò 35k")
        val intent = r.intent as AssistantIntent.AddTransaction
        assertEquals(35_000L, intent.amount)
        assertEquals(TransactionType.EXPENSE, intent.type)
        assertEquals("Ăn uống", intent.categoryName)
        assertEquals("Bún bò", intent.note)
        assertEquals(PaymentMethod.CASH, intent.paymentMethod)
        assertEquals(0, intent.dayOffset)
        assertTrue(r.confidence >= 0.9f)
    }

    @Test
    fun `income with date`() {
        val intent = add("nhận lương 3tr hôm qua")
        assertEquals(3_000_000L, intent.amount)
        assertEquals(TransactionType.INCOME, intent.type)
        assertEquals("Trợ cấp / Lương", intent.categoryName)
        assertEquals(-1, intent.dayOffset)
        assertEquals("Nhận lương", intent.note)
    }

    @Test
    fun rideToPartTimeWorkIsTransportSpendingWhileWagesAreIncome() {
        val beRide = add("đặt be đi làm thêm 25k")
        assertEquals(TransactionType.EXPENSE, beRide.type)
        assertEquals("Di chuyển", beRide.categoryName)
        assertEquals(25_000L, beRide.amount)

        val grabRide = add("đi Grab đến chỗ làm thêm 30k")
        assertEquals(TransactionType.EXPENSE, grabRide.type)
        assertEquals("Di chuyển", grabRide.categoryName)
        assertEquals(30_000L, grabRide.amount)

        val wages = add("nhận lương làm thêm 2tr")
        assertEquals(TransactionType.INCOME, wages.type)
        assertEquals("Trợ cấp / Lương", wages.categoryName)
        assertEquals(2_000_000L, wages.amount)
    }

    @Test
    fun `payment methods`() {
        assertEquals(PaymentMethod.MOMO, add("trà sữa 45k momo").paymentMethod)
        assertEquals(PaymentMethod.BANK_TRANSFER, add("tiền trọ 2tr5 ck").paymentMethod)
        assertEquals(PaymentMethod.BANK_TRANSFER, add("học phí 7tr chuyển khoản").paymentMethod)
        assertEquals(PaymentMethod.BANK_TRANSFER, add("netflix 70k thẻ").paymentMethod)
        assertEquals(PaymentMethod.CASH, add("nạp thẻ điện thoại 50k").paymentMethod)
    }

    @Test
    fun `note drops payment and filler words`() {
        assertEquals("Trà sữa", add("trà sữa 45k momo").note)
        assertEquals("Ăn phở", add("ăn phở hết 40k").note)
        assertEquals("Cafe", add("cafe 30k trả bằng momo").note)
    }

    @Test
    fun `amount only gives empty note`() {
        val intent = add("hôm qua 50k momo")
        assertEquals("", intent.note)
        assertEquals(-1, intent.dayOffset)
        assertEquals(PaymentMethod.MOMO, intent.paymentMethod)
    }

    @Test
    fun `amount without category has medium confidence`() {
        val r = parse("đám cưới bạn 500k")
        assertEquals(null, (r.intent as AssistantIntent.AddTransaction).categoryName)
        assertEquals(0.6f, r.confidence, 0.05f)
    }

    @Test
    fun `spending query defaults to this month`() {
        val r = parse("tiêu bao nhiêu rồi")
        assertEquals(AssistantIntent.SpendingQuery(Period.ThisMonth, assumedPeriod = true), r.intent)
    }

    @Test
    fun `spending query with period and category`() {
        val r = parse("tuần này ăn uống hết bao nhiêu")
        assertEquals(AssistantIntent.SpendingQuery(Period.ThisWeek, TransactionType.EXPENSE, "Ăn uống"), r.intent)
        assertTrue(r.confidence >= 0.9f)
    }

    @Test
    fun `income query`() {
        assertEquals(
            AssistantIntent.SpendingQuery(Period.ThisMonth, TransactionType.INCOME),
            parse("tháng này nhận được bao nhiêu").intent,
        )
    }

    @Test
    fun `top categories`() {
        assertEquals(AssistantIntent.TopCategories(Period.ThisMonth), parse("tháng này tiêu nhiều nhất vào gì").intent)
        assertEquals(AssistantIntent.TopCategories(Period.LastMonth, 5), parse("top 5 danh mục tháng trước").intent)
    }

    @Test
    fun `compare periods`() {
        assertEquals(
            AssistantIntent.ComparePeriods(Period.ThisMonth, Period.LastMonth),
            parse("tháng này so với tháng trước").intent,
        )
        assertEquals(
            AssistantIntent.ComparePeriods(Period.ThisWeek, Period.LastWeek),
            parse("so sánh chi tiêu tuần này").intent,
        )
        assertEquals(
            AssistantIntent.ComparePeriods(Period.ThisMonth, Period.LastMonth),
            parse("so sanh voi truoc").intent,
        )
    }

    @Test
    fun `recent transactions`() {
        assertEquals(AssistantIntent.RecentTransactions(), parse("mấy giao dịch gần đây").intent)
        assertEquals(AssistantIntent.RecentTransactions(10), parse("xem 10 giao dịch mới nhất").intent)
        assertEquals(
            AssistantIntent.SpendingQuery(Period.LastNDays(7)),
            parse("7 ngày gần đây tiêu bao nhiêu").intent,
        )
    }

    @Test
    fun `help`() {
        listOf("giúp", "help", "bạn làm được gì", "hướng dẫn", "lam duoc gi").forEach {
            assertEquals(it, AssistantIntent.Help, parse(it).intent)
        }
    }

    @Test
    fun `unknown has low confidence`() {
        val r = parse("trời hôm nay đẹp quá")
        assertEquals(AssistantIntent.Unknown("trời hôm nay đẹp quá"), r.intent)
        assertTrue(r.confidence <= 0.3f)
        assertTrue(parse("").intent is AssistantIntent.Unknown)
    }

    @Test
    fun `who pays decides between income and expense`() {
        for (text in listOf("Công ty vừa trả lương cho mình 5 triệu đồng", "Huy trả tui 120k", "quán trả lương 3 triệu", "Lan chuyển lại mình 50k", "Ghi thu 5.000.000đ tiền lương"))
            assertEquals(text, TransactionType.INCOME, add(text).type)
        for (text in listOf("trả lương cho nhân viên 5 triệu", "Mình trả An 50k", "trả tiền cơm 40k", "gửi mẹ 1tr", "gửi tiền về cho mẹ 1 triệu", "hôm qua trả 90k tiền điện"))
            assertEquals(text, TransactionType.EXPENSE, add(text).type)
    }

    @Test
    fun `advice or a bare question mark is not confidently a total`() {
        for (text in listOf("Mình nên chi cho nhóm nào trước, xem sổ giúp", "Tiền ra có đang đổi hướng không?")) assertTrue(text, parse(text).confidence < 0.75f)
    }
}
