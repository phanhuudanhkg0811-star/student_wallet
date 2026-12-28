package com.example.student_wallet.feature.assistant.domain

import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.feature.assistant.domain.answer.AnswerCard
import com.example.student_wallet.feature.assistant.domain.answer.AssistantAnswer
import com.example.student_wallet.feature.assistant.domain.answer.LocalAnswerEngine
import com.example.student_wallet.feature.assistant.domain.answer.ReplyStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

class LocalAnswerEngineTest {

    private val zone: ZoneId = ZoneId.of("Asia/Ho_Chi_Minh")
    private val engine = LocalAnswerEngine()

    // Wednesday 25 Nov 2026, 10:30 local.
    private val now = at(2026, 11, 25, 10, 30)

    private val formatMoney: (Long) -> String = { String.format(Locale.US, "%,d", it).replace(',', '.') + " đ" }

    private val food = Category(id = 1, name = "Ăn uống", emoji = "🍜", type = TransactionType.EXPENSE, colorHex = 0)
    private val transport = Category(id = 2, name = "Di chuyển", emoji = "🛵", type = TransactionType.EXPENSE, colorHex = 0)
    private val study = Category(id = 3, name = "Học tập", emoji = "📚", type = TransactionType.EXPENSE, colorHex = 0)
    private val salary = Category(id = 10, name = "Lương", emoji = "💰", type = TransactionType.INCOME, colorHex = 0)
    private val categories = listOf(food, transport, study, salary)

    private fun at(year: Int, month: Int, day: Int, hour: Int = 12, minute: Int = 0): Long =
        LocalDateTime.of(year, month, day, hour, minute).atZone(zone).toInstant().toEpochMilli()

    private var nextId = 1L

    private fun tx(
        amount: Long,
        category: Category,
        timestamp: Long,
        deleted: Boolean = false,
    ) = Transaction(
        id = nextId++,
        amount = amount,
        type = category.type,
        categoryId = category.id,
        categoryName = category.name,
        categoryEmoji = category.emoji,
        note = "",
        paymentMethod = PaymentMethod.CASH,
        timestampEpochMillis = timestamp,
        isDeleted = deleted,
    )

    private fun ask(
        intent: AssistantIntent,
        transactions: List<Transaction>,
        cats: List<Category> = categories,
    ): AssistantAnswer = engine.answer(intent, transactions, cats, now, zone, formatMoney)

    private val sample by lazy {
        listOf(
            tx(50_000, food, at(2026, 11, 3)),
            tx(30_000, food, at(2026, 11, 20)),
            tx(20_000, transport, at(2026, 11, 21)),
            tx(100_000, study, at(2026, 11, 22)),
            tx(999_000, food, at(2026, 11, 24), deleted = true),
            tx(3_000_000, salary, at(2026, 11, 5)),
            tx(40_000, food, at(2026, 10, 15)),
            tx(60_000, transport, at(2026, 10, 16)),
        )
    }

    @Test
    fun `spending query by category sums only that category and ignores deleted`() {
        val answer = ask(
            AssistantIntent.SpendingQuery(Period.ThisMonth, categoryName = "an uong"),
            sample,
        )
        assertEquals("Tháng này bạn đã chi 80.000 đ cho Ăn uống (2 giao dịch).", answer.text)
        assertEquals(1, answer.cards.size)
        val summary = answer.cards.single() as AnswerCard.Summary
        assertEquals(80_000L, summary.amount)
        assertEquals("Ăn uống", summary.category)
        assertEquals("Tháng này", summary.period)
        assertEquals(2, summary.transactionCount)
    }

    @Test
    fun `spending query without category adds breakdown and excludes income`() {
        val answer = ask(AssistantIntent.SpendingQuery(Period.ThisMonth), sample)
        assertEquals("Tháng này bạn đã chi 200.000 đ (4 giao dịch).", answer.text)
        val summary = answer.cards[0] as AnswerCard.Summary
        assertEquals(200_000L, summary.amount)
        val breakdown = answer.cards[1] as AnswerCard.CategoryBreakdown
        assertEquals(listOf("Học tập", "Ăn uống", "Di chuyển"), breakdown.items.map { it.name })
        assertEquals(0.5f, breakdown.items[0].ratio, 0.0001f)
    }

    @Test
    fun `breakdown is capped at five categories`() {
        val many = (1..7).map { i ->
            val cat = Category(id = 100L + i, name = "Mục $i", emoji = "•", type = TransactionType.EXPENSE, colorHex = 0)
            tx(i * 1_000L, cat, at(2026, 11, 10))
        }
        val answer = ask(AssistantIntent.SpendingQuery(Period.ThisMonth), many)
        val breakdown = answer.cards[1] as AnswerCard.CategoryBreakdown
        assertEquals(5, breakdown.items.size)
        assertEquals("Mục 7", breakdown.items.first().name)
    }

    @Test
    fun `income query says thu and excludes expenses`() {
        val answer = ask(AssistantIntent.SpendingQuery(Period.ThisMonth, type = TransactionType.INCOME), sample)
        assertEquals("Tháng này bạn đã thu 3.000.000 đ (1 giao dịch).", answer.text)
        assertEquals(3_000_000L, (answer.cards[0] as AnswerCard.Summary).amount)
    }

    @Test
    fun `spending query with no data offers to record the first expense`() {
        val answer = ask(AssistantIntent.SpendingQuery(Period.Today, categoryName = "Ăn uống"), sample)
        assertEquals("Hôm nay bạn chưa ghi khoản ăn uống nào.", answer.text)
        assertEquals(AnswerCard.RecordFirstExpense("Ăn uống"), answer.cards.single())

        val empty = ask(AssistantIntent.SpendingQuery(Period.ThisMonth), emptyList())
        assertEquals(AnswerCard.RecordFirstExpense(null), empty.cards.single())

        val historical = ask(AssistantIntent.SpendingQuery(Period.LastMonth), emptyList())
        assertTrue(historical.cards.isEmpty())
    }

    @Test
    fun `top categories names the biggest one with ratios and emoji`() {
        val answer = ask(AssistantIntent.TopCategories(Period.ThisMonth, limit = 2), sample)
        assertTrue(answer.text, answer.text.contains("Học tập"))
        assertTrue(answer.text, answer.text.contains("100.000 đ"))
        assertTrue(answer.text, answer.text.contains("50,0%"))
        val breakdown = answer.cards.single() as AnswerCard.CategoryBreakdown
        assertEquals(2, breakdown.items.size)
        assertEquals("📚", breakdown.items[0].emoji)
        assertEquals("Ăn uống", breakdown.items[1].name)
        assertEquals(0.4f, breakdown.items[1].ratio, 0.0001f)
    }

    @Test
    fun `top categories falls back to transaction emoji for unknown category`() {
        val orphan = tx(10_000, food, at(2026, 11, 10)).copy(categoryId = 77, categoryName = "Cà phê", categoryEmoji = "☕")
        val answer = ask(AssistantIntent.TopCategories(Period.ThisMonth), listOf(orphan))
        val item = (answer.cards.single() as AnswerCard.CategoryBreakdown).items.single()
        assertEquals("☕", item.emoji)
        assertEquals(1f, item.ratio, 0.0001f)
    }

    @Test
    fun `top categories with empty period has no cards`() {
        val answer = ask(AssistantIntent.TopCategories(Period.Yesterday), sample)
        assertEquals("Hôm qua bạn chưa có khoản chi nào.", answer.text)
        assertTrue(answer.cards.isEmpty())
    }

    @Test
    fun `compare periods reports increase with one decimal percent`() {
        val answer = ask(AssistantIntent.ComparePeriods(Period.ThisMonth, Period.LastMonth), sample)
        assertEquals(
            "Tháng này bạn chi 200.000 đ, tăng 100.000 đ (100,0%) so với tháng trước (100.000 đ). Tính cùng 25 ngày đầu tháng.",
            answer.text,
        )
        val card = answer.cards.single() as AnswerCard.Comparison
        assertEquals(200_000L, card.currentAmount)
        assertEquals(100_000L, card.previousAmount)
        assertEquals(100.0, card.deltaPercent!!, 0.0001)
    }

    @Test
    fun `compare periods reports decrease`() {
        val data = listOf(
            tx(30_000, food, at(2026, 11, 10)),
            tx(40_000, food, at(2026, 10, 10)),
        )
        val answer = ask(AssistantIntent.ComparePeriods(Period.ThisMonth, Period.LastMonth, "Ăn uống"), data)
        assertTrue(answer.text, answer.text.contains("giảm 10.000 đ (25,0%)"))
        assertEquals(-25.0, (answer.cards.single() as AnswerCard.Comparison).deltaPercent!!, 0.0001)
    }

    @Test
    fun `compare with zero previous has null delta and says no previous data`() {
        val data = listOf(tx(30_000, food, at(2026, 11, 10)))
        val answer = ask(AssistantIntent.ComparePeriods(Period.ThisMonth, Period.LastMonth), data)
        val card = answer.cards.single() as AnswerCard.Comparison
        assertNull(card.deltaPercent)
        assertEquals(0L, card.previousAmount)
        assertTrue(answer.text, answer.text.contains("Tháng trước chưa có dữ liệu"))
    }

    @Test
    fun `recent transactions are latest non deleted sorted desc`() {
        val answer = ask(AssistantIntent.RecentTransactions(limit = 3), sample)
        val list = answer.cards.single() as AnswerCard.TransactionList
        assertEquals(listOf(100_000L, 20_000L, 30_000L), list.items.map { it.amount })
        assertTrue(list.items.none { it.isDeleted })
    }

    @Test
    fun `recent transactions with no data has no cards`() {
        val answer = ask(AssistantIntent.RecentTransactions(), emptyList())
        assertTrue(answer.cards.isEmpty())
    }

    @Test
    fun `add transaction drafts with matched category and shifted day`() {
        val answer = ask(
            AssistantIntent.AddTransaction(
                amount = 35_000,
                categoryName = "AN UONG",
                note = "bún bò",
                paymentMethod = PaymentMethod.MOMO,
                dayOffset = -1,
            ),
            emptyList(),
        )
        assertEquals("Mình đã soạn sẵn giao dịch, bạn kiểm tra rồi bấm Lưu nhé.", answer.text)
        val draft = (answer.cards.single() as AnswerCard.DraftTransaction).draft
        assertEquals(0L, draft.id)
        assertEquals(35_000L, draft.amount)
        assertEquals(TransactionType.EXPENSE, draft.type)
        assertEquals(1L, draft.categoryId)
        assertEquals("Ăn uống", draft.categoryName)
        assertEquals("🍜", draft.categoryEmoji)
        assertEquals("bún bò", draft.note)
        assertEquals(PaymentMethod.MOMO, draft.paymentMethod)
        assertEquals(at(2026, 11, 24, 10, 30), draft.timestampEpochMillis)
    }

    @Test
    fun `add transaction leaves unknown missing and wrong type categories blank`() {
        for (categoryName in listOf("Thưởng", null, "Ăn uống")) {
            val answer = ask(
                AssistantIntent.AddTransaction(
                    amount = 3_000_000,
                    type = TransactionType.INCOME,
                    categoryName = categoryName,
                    note = "Làm thêm",
                ),
                emptyList(),
            )
            val draft = (answer.cards.single() as AnswerCard.DraftTransaction).draft
            assertEquals(0L, draft.categoryId)
            assertEquals("", draft.categoryName)
            assertEquals("", draft.categoryEmoji)
            assertEquals("Làm thêm", draft.note)
            assertEquals(now, draft.timestampEpochMillis)
        }
    }

    @Test
    fun `add transaction leaves category and note blank when no category of that type exists`() {
        val answer = ask(
            AssistantIntent.AddTransaction(amount = 500_000, type = TransactionType.INCOME),
            emptyList(),
            cats = listOf(food),
        )
        val draft = (answer.cards.single() as AnswerCard.DraftTransaction).draft
        assertEquals(0L, draft.categoryId)
        assertEquals("", draft.categoryName)
        assertEquals("", draft.categoryEmoji)
        assertEquals("", draft.note)
        assertEquals(TransactionType.INCOME, draft.type)
    }

    @Test
    fun `help lists example sentences`() {
        val answer = ask(AssistantIntent.Help, sample)
        val examples = answer.text.lines().count { it.startsWith("•") }
        assertTrue(examples in 4..5)
        assertTrue(answer.cards.isEmpty())
    }

    @Test
    fun `unknown prompts for details and gives three examples`() {
        val answer = ask(AssistantIntent.Unknown("abc xyz"), sample)
        assertTrue(answer.text.contains("thêm thông tin"))
        assertEquals(3, answer.text.lines().count { it.startsWith("•") })
    }

    @Test
    fun `amounts in text always go through formatMoney`() {
        val custom: (Long) -> String = { "<$it>" }
        val answer = engine.answer(
            AssistantIntent.SpendingQuery(Period.ThisMonth),
            sample,
            categories,
            now,
            zone,
            custom,
        )
        assertEquals("Tháng này bạn đã chi <200000> (4 giao dịch).", answer.text)
    }

    @Test
    fun `an unfinished month is compared with the same days of the previous one`() {
        val rows = sample + tx(500_000, study, at(2026, 10, 29))
        val same = ask(AssistantIntent.ComparePeriods(Period.ThisMonth, Period.LastMonth), rows).cards.single() as AnswerCard.Comparison
        assertEquals(100_000L, same.previousAmount)
        val whole = ask(AssistantIntent.ComparePeriods(Period.ThisMonth, Period.LastMonth, wholePrevious = true), rows)
        assertEquals(600_000L, (whole.cards.single() as AnswerCard.Comparison).previousAmount)
        assertTrue(whole.text, whole.text.endsWith("Tháng trước tính trọn kỳ."))
        val early = ask(AssistantIntent.ComparePeriods(Period.ThisMonth, Period.LastMonth, throughDay = 15), rows).cards.single() as AnswerCard.Comparison
        assertEquals(50_000L to 40_000L, early.currentAmount to early.previousAmount)
        val income = ask(AssistantIntent.ComparePeriods(Period.ThisMonth, Period.LastMonth, type = TransactionType.INCOME), rows)
        assertEquals(3_000_000L, (income.cards.single() as AnswerCard.Comparison).currentAmount)
        assertEquals(ReplyStatus.NO_DATA, income.status)
    }

    @Test
    fun `short month comparisons use matching local dates across daylight saving time`() {
        val newYork = ZoneId.of("America/New_York")
        fun midnight(month: Int, day: Int): Long =
            LocalDate.of(2026, month, day).atStartOfDay(newYork).toInstant().toEpochMilli()

        val rows = (1..28).flatMap { day ->
            listOf(tx(1_000, food, midnight(2, day)), tx(1_000, food, midnight(3, day)))
        } + listOf(tx(2_000, food, midnight(3, 29)), tx(5_000, food, midnight(3, 31)))
        fun answer(intent: AssistantIntent) =
            engine.answer(intent, rows, categories, midnight(3, 31), newYork, formatMoney)

        val same = answer(AssistantIntent.ComparePeriods(Period.ThisMonth, Period.LastMonth))
        val comparison = same.cards.single() as AnswerCard.Comparison
        assertEquals(28_000L, comparison.currentAmount)
        assertEquals(28_000L, comparison.previousAmount)
        assertTrue(same.text, same.text.endsWith("Tính cùng 28 ngày đầu tháng."))

        val top = answer(AssistantIntent.TopChange())
        assertEquals("Không có nhóm chi nào tăng so với tháng trước, tính cùng 28 ngày đầu tháng.", top.text)

        val whole = answer(AssistantIntent.ComparePeriods(Period.ThisMonth, Period.LastMonth, wholePrevious = true))
        val wholeComparison = whole.cards.single() as AnswerCard.Comparison
        assertEquals(35_000L, wholeComparison.currentAmount)
        assertEquals(28_000L, wholeComparison.previousAmount)
    }

    @Test
    fun `largest transactions respect period category deletions and ties`() {
        val top = ask(AssistantIntent.TopTransactions(Period.ThisMonth), sample)
        assertEquals(listOf(100_000L), (top.cards.single() as AnswerCard.TransactionList).items.map { it.amount })
        assertTrue(top.text, top.text.contains("100.000 đ, ngày 22/11"))
        val food = ask(AssistantIntent.TopTransactions(Period.ThisMonth, categoryName = "Ăn uống"), sample)
        assertEquals(50_000L, (food.cards.single() as AnswerCard.TransactionList).items.single().amount)
        val tie = ask(AssistantIntent.TopTransactions(Period.ThisMonth), sample + tx(100_000, transport, at(2026, 11, 23)))
        assertEquals(2, (tie.cards.single() as AnswerCard.TransactionList).items.size)
        assertEquals(ReplyStatus.NO_DATA, ask(AssistantIntent.TopTransactions(Period.Yesterday), sample).status)
    }

    @Test
    fun `counting biggest change ties and assumed period are stated`() {
        val count = ask(AssistantIntent.CountTransactions(Period.ThisMonth, categoryName = "Ăn uống"), sample)
        assertEquals("Tháng này có 2 giao dịch Ăn uống, tổng 80.000 đ.", count.text)
        val rise = ask(AssistantIntent.TopChange(), sample)
        assertTrue(rise.text, rise.text.startsWith("Học tập tăng nhiều nhất, thêm 100.000 đ"))
        val fall = ask(AssistantIntent.TopChange(increase = false), sample)
        assertTrue(fall.text, fall.text.startsWith("Di chuyển giảm nhiều nhất, bớt 40.000 đ"))
        val tied = ask(AssistantIntent.TopCategories(Period.ThisMonth), sample + tx(20_000, food, at(2026, 11, 23)))
        assertTrue(tied.text, tied.text.contains("đồng hạng"))
        assertTrue(ask(AssistantIntent.TopCategories(Period.ThisMonth, assumedPeriod = true), sample).text.startsWith("Bạn chưa nêu kỳ nên mình tạm xét tháng này."))
    }

    @Test
    fun `the month end question names the current leader without predicting a winner`() {
        val answer = ask(AssistantIntent.ForecastTop, sample)
        assertTrue(answer.text, answer.text.startsWith("Tính đến hôm nay, Học tập đang đứng đầu với 100.000 đ, hơn Ăn uống 20.000 đ."))
        assertTrue(answer.text, answer.text.contains("chưa đủ dữ liệu để dự đoán"))
        assertEquals(ReplyStatus.NO_DATA, ask(AssistantIntent.ForecastTop, emptyList()).status)
    }
}
