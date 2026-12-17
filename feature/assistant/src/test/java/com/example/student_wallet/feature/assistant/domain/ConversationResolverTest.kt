package com.example.student_wallet.feature.assistant.domain

import com.example.student_wallet.core.domain.model.*
import com.example.student_wallet.feature.assistant.data.rules.CategoryKeywordMatcher as Names
import com.example.student_wallet.feature.assistant.data.rules.RuleBasedIntentParser
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class ConversationResolverTest {
    private val zone = ZoneId.of("Asia/Ho_Chi_Minh")
    private val today = LocalDate.of(2026, 12, 17)
    private val categories = listOf(Names.FOOD, Names.SHOPPING, Names.TRANSPORT, Names.ALLOWANCE).mapIndexed { i, name ->
        Category(i + 1L, name, "", if (i == 3) TransactionType.INCOME else TransactionType.EXPENSE, 0)
    }
    private val names = categories.map { it.name }
    private fun turn(text: String, ctx: ConversationContext = ConversationContext(), rows: List<Transaction> = emptyList()) =
        ConversationResolver.resolve(text, ctx, categories, rows)

    private fun row(name: String, amount: Long, id: Long = 1, date: LocalDate = today) = Transaction(
        amount = amount, type = TransactionType.EXPENSE, categoryId = id, categoryName = names[id.toInt() - 1],
        categoryEmoji = "", note = name, paymentMethod = PaymentMethod.CASH,
        timestampEpochMillis = date.atStartOfDay(zone).toInstant().toEpochMilli(),
    )

    @Test fun singleEntriesDoNotTriggerEditOrPlanning() {
        val parser = RuleBasedIntentParser()
        for ((input, expected) in listOf("trà sữa 35k" to Names.FOOD, "sửa xe 65k" to Names.TRANSPORT,
            "mua tủ lạnh 10tr" to Names.SHOPPING, "buffet 100k" to Names.FOOD)) {
            assertNull(input, turn(input, rows = listOf(row("cơm", 32000))))
            val result = parser.parseText(input, names)
            assertEquals(input, expected, (result.intent as AssistantIntent.AddTransaction).categoryName)
            assertTrue(result.confidence >= IntentRouter.DEFAULT_THRESHOLD)
        }
    }

    @Test fun verifyMultiEntryMatrix() {
        val amounts = mapOf("10tr" to 10_000_000L, "1tr2" to 1_200_000L, "2,5 triệu" to 2_500_000L, "350.000đ" to 350_000L)
        val meals = listOf("buffet", "sushi", "trà sữa", "bún bò", "cà phê")
        val dates = mapOf("" to 0, "hôm qua " to -1, "hom kia " to -2, "hôm nay " to 0)
        for ((price, value) in amounts) for (meal in meals) for ((day, offset) in dates) {
            for (separator in listOf(", ", " và ", "; ", " + ", "\n")) {
                val input = "${day}mua tủ lạnh $price$separator$meal 100k"
                val rows = (turn(input) as? Turn.Drafts)?.entries?.rows
                assertEquals(input, listOf(value, 100000L), rows?.map { it.amount })
                assertEquals(input, listOf(Names.SHOPPING, Names.FOOD), rows?.map { it.categoryName })
                assertEquals(input, listOf(offset, offset), rows?.map { it.dayOffset })
            }
        }
    }

    @Test fun mixedEntriesKeepExplicitDateAndDirection() {
        val rows = (turn("hôm qua nhận lương 3tr, hôm nay buffet 100k") as Turn.Drafts).entries.rows
        assertEquals(listOf(-1, 0), rows.map { it.dayOffset })
        assertEquals(listOf(TransactionType.INCOME, TransactionType.EXPENSE), rows.map { it.type })
    }

    @Test fun totalsChangeAndAmbiguity() {
        fun total(text: String) = (turn(text) as Turn.Drafts).entries.rows.single().amount
        assertEquals(60000L, total("mua 2 ly trà sữa mỗi ly 30k"))
        assertEquals(85000L, total("buffet 100k giảm còn 85k"))
        assertEquals(35000L, total("đưa 100k ăn phở 35k thối 65k"))
        for (input in listOf("ăn 30k và 40k", "đưa 100k ăn phở 35k thối 15k", "phở 40k giảm còn 60k")) {
            assertTrue(input, turn(input) is Turn.Question)
        }
    }

    @Test fun completeMissingAmountAndCorrectNamedDraft() {
        val ask = turn("Hôm qua mua laptop") as Turn.Question
        val laptop = (turn("15 triệu", ask.context) as Turn.Drafts).entries.rows.single()
        assertEquals(-1, laptop.dayOffset)
        assertEquals(15000000L, laptop.amount)
        val edit = turn("Sửa buffet thành 150k", rows = listOf(row("Tủ lạnh", 10000000, 2), row("Buffet", 100000))) as Turn.Edit
        assertEquals(1, edit.index)
        assertEquals(150000L, edit.row.amount)
        val transfer = turn("Chuyển khoản, mà sửa lại 14tr5 nhé", rows = listOf(row("Laptop", 15000000, 2))) as Turn.Edit
        assertEquals(PaymentMethod.BANK_TRANSFER, transfer.row.paymentMethod)
        assertEquals(14500000L, transfer.row.amount)
    }

    @Test fun followUpPreservesCategoryAndClarifiesNet() {
        val query = AssistantIntent.SpendingQuery(Period.ThisMonth, categoryName = Names.FOOD)
        val follow = turn("Còn tháng trước thì sao?", ConversationContext(lastQuery = query)) as Turn.Query
        assertEquals(query.copy(period = Period.LastMonth), follow.intent)
        assertTrue(turn("Ví nhẹ đi bao nhiêu?") is Turn.Question)
        assertEquals(Turn.Query(AssistantIntent.SpendingQuery(Period.ThisMonth)), turn("Tổng chi kể từ đầu tháng, ví nhẹ đi bao nhiêu?"))
        assertNull(LocalAssistantHelp.answer("Thu trừ chi tháng này"))
        assertEquals(Turn.Analysis(AnalysisKind.CASH_FLOW), turn("Thu trừ chi tháng này"))
    }

    @Test fun multiTurnPlanningAndCancellation() {
        val start = turn("Lập kế hoạch chi tiêu hàng tháng dựa trên lịch sử") as Turn.Question
        val second = turn("6tr", start.context) as Turn.Question
        assertEquals(Turn.Plan(6000000, 1000000), turn("1tr", second.context))
        assertEquals(Turn.Plan(6000000, 0), turn("0", second.context))
        assertEquals(Turn.Plan(6000000, 1000000), turn("Lập kế hoạch thu nhập 6tr, tiết kiệm 1tr"))
        assertNull(turn("buffet 100k", second.context))
        assertEquals(ConversationContext(), (turn("Hủy", second.context) as Turn.Question).context)
        assertTrue(turn("7tr", second.context) is Turn.Question)
    }

    @Test fun planUsesCompletedMonthsOnlyAndConservesEveryDong() {
        val recurring = (1L..3L).map { row("buffet", 100000, 1, today.minusMonths(it)) }
        val history = recurring + row("Laptop", 200000, 2, today.minusMonths(1)) + row("Tủ lạnh", 10000000, 2)
        val preview = BudgetPlanner.propose(today, zone, history, categories, 6000001, 1000000)
        assertEquals(LocalDate.of(2027,1,1), preview.plan.start)
        assertEquals(setOf(1L), preview.recurring)
        assertEquals(3, preview.historyMonths)
        assertEquals(listOf(2500001L, 2500000L, 0L), preview.limits.map { it.amount })
        val empty = BudgetPlanner.propose(today, zone, emptyList(), categories, 4000000, 1000000)
        assertEquals(0, empty.historyMonths)
        assertEquals(listOf(1000000L, 1000000L, 1000000L), empty.limits.map { it.amount })
    }

    @Test fun evenSplitKeepsRemainderAndWorksForSmallAmounts() {
        val amounts = BudgetPlanner.splitEvenly(5_000_000L, 6)
        assertEquals(5_000_000L, amounts.sum())
        assertEquals(1L, amounts.max() - amounts.min())
        assertEquals(listOf(1L, 0L, 0L), BudgetPlanner.splitEvenly(1, 3))
    }

    @Test fun forecastSeparatesOneOffPurchaseAndRoundsOnlyOnce() {
        val forecast = FinancialInsightEngine.project(listOf(10_000_000L, 150_000L, 78_000L), 14)
        assertEquals(20_456_000L, forecast.additional)
        assertEquals(456_000L, forecast.excludingLargest)
        assertNull(FinancialInsightEngine.project(listOf(35000L, 35000L), 14).excludingLargest)
    }

    @Test fun compoundAmountsAndFollowUpsStayGrounded() {
        val draft = turn("Tủ lạnh 1 triệu 200k, buffet 100k") as Turn.Drafts
        assertEquals(listOf(1_200_000L, 100_000L), draft.entries.rows.map { it.amount })
        val previous = AssistantIntent.SpendingQuery(Period.LastWeek, categoryName = Names.FOOD)
        val next = turn("Còn di chuyển thì sao?", ConversationContext(previous)) as Turn.Query
        assertEquals(previous.copy(categoryName = Names.TRANSPORT), next.intent)
        assertNull(turn("Lập kế hoạch du lịch"))
        assertNull(turn("Dự báo kết quả bóng đá"))
    }

    @Test fun outlierThresholdRequiresEightSamples() {
        assertNull(FinancialInsightEngine.upperFence(List(7) { 100L }))
        assertEquals(100.0, FinancialInsightEngine.upperFence(List(8) { 100L })!!, 0.0)
    }
}
