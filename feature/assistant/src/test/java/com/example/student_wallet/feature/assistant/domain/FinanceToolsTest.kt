package com.example.student_wallet.feature.assistant.domain

import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.feature.assistant.data.rules.CategoryKeywordMatcher as Names
import com.example.student_wallet.feature.assistant.domain.answer.AnswerCard
import com.example.student_wallet.feature.assistant.domain.answer.AssistantAnswer
import com.example.student_wallet.feature.assistant.domain.answer.NextSteps
import com.example.student_wallet.feature.assistant.domain.answer.ReplyStatus
import org.junit.Assert.*
import org.junit.Test

class FinanceToolsTest {
    @Test fun netKeepsItsSign() {
        assertEquals(400_000L, FinanceTools.flow(1_000_000, 600_000).net)
        assertEquals(-460_000L, FinanceTools.flow(0, 460_000).net)
    }

    @Test fun everyoneOnTheHighestAmountLeads() {
        assertEquals(listOf("a", "c"), FinanceTools.leaders(listOf("a" to 5L, "b" to 3L, "c" to 5L)) { it.second }.map { it.first })
        assertTrue(FinanceTools.leaders(emptyList<Long>()) { it }.isEmpty())
        assertTrue(FinanceTools.leaders(listOf(0L, 0L)) { it }.isEmpty())
    }

    @Test fun changeWithoutHistoryHasNoPercentage() {
        assertNull(FinanceTools.Change(0, 600_000).percent)
        assertEquals(-50.0, FinanceTools.Change(200, 100).percent!!, 0.0)
        assertEquals(-100L, FinanceTools.Change(200, 100).delta)
    }

    @Test fun percentagesStayExactForLargeAmounts() {
        assertEquals(33L, FinanceTools.percentOf(111, 30))
        assertEquals(Long.MAX_VALUE, FinanceTools.percentOf(Long.MAX_VALUE, 100))
        assertEquals(0L, FinanceTools.percentOf(999, 0))
    }

    @Test fun aCutHasThreeDifferentFigures() {
        val cut = FinanceTools.cut(listOf(300_000L to 20, 50_000L to 100), 600_000)
        assertEquals(110_000L, cut.saved)
        assertEquals(240_000L, cut.left)
        assertEquals(490_000L, cut.wholeLeft)
    }

    @Test fun whatMayBeSpentIsTheLimitMinusWhatWasSpent() {
        assertEquals(400_000L, FinanceTools.Allowance(1_000_000, 600_000).left)
        assertFalse(FinanceTools.Allowance(600_000, 600_000).over)
        assertTrue(FinanceTools.Allowance(500_000, 600_000).over)
    }

    private fun row(id: Long, category: String, amount: Long) = Transaction(id = id, amount = amount, type = TransactionType.EXPENSE, categoryId = id, categoryName = category,
        categoryEmoji = "", note = category, paymentMethod = PaymentMethod.CASH, timestampEpochMillis = id)

    @Test fun theSentenceLeadsWithTheFigureAskedAboutAndTheCardHoldsIt() {
        val rows = listOf(row(1, Names.FOOD, 300_000), row(2, Names.HOUSING, 250_000), row(3, Names.TRANSPORT, 50_000))
        for ((question, figure) in listOf("giảm 20% ăn uống tháng này tiết kiệm được bao nhiêu" to 60_000L, "giảm 20% ăn uống tháng này thì ăn uống còn bao nhiêu" to 240_000L,
            "giảm 20% ăn uống tháng này thì tổng chi còn bao nhiêu" to 540_000L)) {
            val focus = SemanticFrame(question, Names.STANDARD).focus
            val answer = ScenarioMath.simulate(Turn.Scenario(listOf(Slice(Names.FOOD, percent = 20)), Period.ThisMonth, compare = false, cutting = true, focus = focus), rows, emptyList()) { "$it" }
            val figures = Regex("""\d+""").findAll(answer.text).map { it.value.toLong() }.toList()
            assertEquals(question, figure, figures.first())
            val card = (answer.cards.first() as AnswerCard.Analysis).rows.map { it.amount }
            assertTrue(question, card.containsAll(figures))
        }
    }

    @Test fun chipsNeverRepeatOrContradictTheAnswer() {
        val month = AssistantIntent.SpendingQuery(Period.ThisMonth)
        fun after(query: AssistantIntent, answer: AssistantAnswer = AssistantAnswer(""), comparing: Boolean = false) = NextSteps.after(query, answer, comparing).orEmpty()
        fun compared(now: Long, before: Long) = AssistantAnswer("", listOf(AnswerCard.Comparison("", now, "", before, (now - before) * 100.0 / before)))
        assertFalse("Vì sao tăng?" in after(month))
        assertTrue("Vì sao tăng?" in after(month, compared(600, 460), true))
        assertFalse("Vì sao tăng?" in after(month, compared(400, 460), true))
        assertTrue(after(month.copy(period = Period.LastMonth)).none { "tháng trước" in it })
        assertFalse("Nếu giảm 20%?" in after(month, AssistantAnswer("", status = ReplyStatus.NO_DATA)))
    }
}
