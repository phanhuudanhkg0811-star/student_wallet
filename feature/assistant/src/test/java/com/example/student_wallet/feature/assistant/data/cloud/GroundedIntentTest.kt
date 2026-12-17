package com.example.student_wallet.feature.assistant.data.cloud

import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.feature.assistant.domain.AssistantIntent
import com.example.student_wallet.feature.assistant.domain.Period
import com.example.student_wallet.feature.assistant.domain.AnalysisKind
import org.junit.Assert.assertEquals
import org.junit.Test

class GroundedIntentTest {
    private val categories = listOf("Ăn uống", "Di chuyển", "Mục riêng")

    private fun validate(intent: AssistantIntent, text: String) = GroundedIntent.validate(intent, text, categories)

    @Test
    fun cloudCanOnlyChooseReportsSupportedByTheCurrentQuestion() {
        val text = "Khoản chi nào khác lạ tháng này?"
        val expected = AssistantIntent.Report(AnalysisKind.UNUSUAL)
        val intent = IntentJsonMapper.map("""{"intent":"UNUSUAL"}""", text, categories)
        assertEquals(expected, validate(requireNotNull(intent), text))
        assertEquals(AssistantIntent.Unknown(text), validate(AssistantIntent.Report(AnalysisKind.FORECAST), text))
        assertEquals(AssistantIntent.Unknown(text), validate(expected.copy(period = Period.LastMonth), text))
        assertEquals(AssistantIntent.Unknown(text), IntentJsonMapper.map("""{"intent":"UNUSUAL","amount":80000}""", text, categories))
        val plan = "Sắp xếp chi tiêu tháng tới"
        assertEquals(AssistantIntent.PlanBudget, validate(AssistantIntent.PlanBudget, plan))
        assertEquals(AssistantIntent.Unknown(text), validate(AssistantIntent.PlanBudget, text))
    }

    @Test
    fun `draft needs one matching amount and independently verified fields`() {
        val text = "hôm qua mua bún bò 35k bằng MoMo"
        val draft = AssistantIntent.AddTransaction(
            amount = 35_000,
            categoryName = "Ăn uống",
            note = "bún bò",
            paymentMethod = PaymentMethod.MOMO,
            dayOffset = -1,
        )
        assertEquals(draft, validate(draft, text))
        listOf(
            draft.copy(amount = 75_000),
            draft.copy(type = TransactionType.INCOME),
            draft.copy(categoryName = "Di chuyển"),
            draft.copy(paymentMethod = PaymentMethod.BANK_TRANSFER),
            draft.copy(dayOffset = -2),
        ).forEach { assertEquals(AssistantIntent.Unknown(text), validate(it, text)) }

        val twoAmounts = "hôm qua mua bún bò 35k và vé xe 10000 bằng MoMo"
        assertEquals(AssistantIntent.Unknown(twoAmounts), validate(draft, twoAmounts))
        val vagueDate = "tuần trước mua bún bò 35k bằng MoMo"
        assertEquals(AssistantIntent.Unknown(vagueDate), validate(draft.copy(dayOffset = 0), vagueDate))
    }

    @Test
    fun `model cannot invent note text`() {
        val text = "mua bún bò 35k"
        val result = validate(AssistantIntent.AddTransaction(amount = 35_000, note = "hoàn thuế"), text)
        assertEquals(
            AssistantIntent.AddTransaction(amount = 35_000, categoryName = "Ăn uống", note = "Mua bún bò"),
            result,
        )
    }

    @Test
    fun `spending must preserve range direction and requested category`() {
        val text = "tháng trước ăn uống hết bao nhiêu?"
        val query = AssistantIntent.SpendingQuery(Period.LastMonth, categoryName = "Ăn uống")
        assertEquals(query, validate(query, text))
        listOf(
            query.copy(period = Period.ThisMonth),
            query.copy(type = TransactionType.INCOME),
            query.copy(categoryName = null),
            query.copy(categoryName = "Di chuyển"),
            AssistantIntent.TopCategories(Period.LastMonth),
            AssistantIntent.RecentTransactions(),
        ).forEach { assertEquals(AssistantIntent.Unknown(text), validate(it, text)) }

        val unknownCategory = "tháng trước chi cho đồ làm vườn bao nhiêu?"
        assertEquals(AssistantIntent.Unknown(unknownCategory), validate(query.copy(categoryName = null), unknownCategory))
    }

    @Test
    fun `cloud can classify a spending phrase with grounded period even when rules miss it`() {
        val text = "Kể từ đầu tháng, ví nhẹ đi bao nhiêu?"
        val query = AssistantIntent.SpendingQuery(Period.ThisMonth)
        assertEquals(query, validate(query, text))
        assertEquals(AssistantIntent.Unknown(text), validate(query.copy(period = Period.LastMonth), text))
    }

    @Test
    fun `dedicated query types need matching evidence and supported limit`() {
        val compare = "chi tiêu tháng này so với tháng trước"
        val top = "top 2 danh mục chi tiêu tháng này"
        val recent = "cho xem 2 giao dịch gần đây"
        assertEquals(
            AssistantIntent.ComparePeriods(Period.ThisMonth, Period.LastMonth),
            validate(AssistantIntent.ComparePeriods(Period.ThisMonth, Period.LastMonth), compare),
        )
        assertEquals(
            AssistantIntent.Unknown(compare),
            validate(AssistantIntent.ComparePeriods(Period.ThisMonth, Period.LastWeek), compare),
        )
        assertEquals(AssistantIntent.TopCategories(Period.ThisMonth, 2), validate(AssistantIntent.TopCategories(Period.ThisMonth, 2), top))
        assertEquals(AssistantIntent.Unknown(top), validate(AssistantIntent.TopCategories(Period.ThisMonth, 3), top))
        assertEquals(AssistantIntent.RecentTransactions(2), validate(AssistantIntent.RecentTransactions(2), recent))
        assertEquals(AssistantIntent.Unknown(recent), validate(AssistantIntent.RecentTransactions(5), recent))
    }
}
