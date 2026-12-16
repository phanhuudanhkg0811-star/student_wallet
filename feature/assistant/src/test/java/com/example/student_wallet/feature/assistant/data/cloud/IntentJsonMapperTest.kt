package com.example.student_wallet.feature.assistant.data.cloud

import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.feature.assistant.domain.AssistantIntent
import com.example.student_wallet.feature.assistant.domain.Period
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class IntentJsonMapperTest {

    private val categories = listOf("Ăn uống", "Di chuyển", "Lương")
    private val text = "câu hỏi"

    private fun map(json: String) = IntentJsonMapper.map(json, text, categories)

    @Test
    fun `add transaction with all fields`() {
        val intent = map(
            """{"intent":"ADD_TRANSACTION","amount":35000,"type":"EXPENSE","category":"an uong",
               "note":"bún bò","payment_method":"MOMO","day_offset":-1}""",
        )
        assertEquals(
            AssistantIntent.AddTransaction(
                amount = 35_000, type = TransactionType.EXPENSE, categoryName = "Ăn uống",
                note = "bún bò", paymentMethod = PaymentMethod.MOMO, dayOffset = -1,
            ),
            intent,
        )
    }

    @Test
    fun `add transaction defaults and clamps day offset`() {
        val intent = map("""{"intent":"ADD_TRANSACTION","amount":1000,"day_offset":-99}""")
        assertEquals(AssistantIntent.AddTransaction(amount = 1000, dayOffset = -30), intent)
        val future = map("""{"intent":"ADD_TRANSACTION","amount":1000,"day_offset":5}""")
        assertEquals(0, (future as AssistantIntent.AddTransaction).dayOffset)
    }

    @Test
    fun `invalid amounts become unknown`() {
        listOf("0", "-5", "999000001", "\"abc\"", "12.5").forEach {
            assertEquals(AssistantIntent.Unknown(text), map("""{"intent":"ADD_TRANSACTION","amount":$it}"""))
        }
        assertEquals(AssistantIntent.Unknown(text), map("""{"intent":"ADD_TRANSACTION"}"""))
        assertEquals(
            999_000_000L,
            (map("""{"intent":"ADD_TRANSACTION","amount":999000000}""") as AssistantIntent.AddTransaction).amount,
        )
    }

    @Test
    fun `unknown category keeps the query from returning unfiltered totals`() {
        val intent = map("""{"intent":"SPENDING_QUERY","period":"THIS_MONTH","category":"Game"}""")
        assertEquals(AssistantIntent.Unknown(text), intent)
        assertEquals(
            AssistantIntent.Unknown(text),
            map("""{"intent":"COMPARE_PERIODS","period":"THIS_MONTH","previous_period":"LAST_MONTH","category":12}"""),
        )
    }

    @Test
    fun `spending query with income type`() {
        val intent = map("""{"intent":"SPENDING_QUERY","period":"LAST_WEEK","type":"INCOME","category":"LƯƠNG"}""")
        assertEquals(AssistantIntent.SpendingQuery(Period.LastWeek, TransactionType.INCOME, "Lương"), intent)
    }

    @Test
    fun `spending query without period is unknown`() {
        assertEquals(AssistantIntent.Unknown(text), map("""{"intent":"SPENDING_QUERY"}"""))
    }

    @Test
    fun `top categories limit is clamped`() {
        assertEquals(
            AssistantIntent.TopCategories(Period.ThisMonth, 20),
            map("""{"intent":"TOP_CATEGORIES","period":"THIS_MONTH","limit":100}"""),
        )
        assertEquals(
            AssistantIntent.TopCategories(Period.Today, 1),
            map("""{"intent":"TOP_CATEGORIES","period":"TODAY","limit":0}"""),
        )
        assertEquals(
            AssistantIntent.TopCategories(Period.Yesterday, 3),
            map("""{"intent":"TOP_CATEGORIES","period":"YESTERDAY"}"""),
        )
    }

    @Test
    fun `compare periods needs both periods`() {
        assertEquals(
            AssistantIntent.ComparePeriods(Period.ThisMonth, Period.LastMonth, "Di chuyển"),
            map(
                """{"intent":"COMPARE_PERIODS","period":"THIS_MONTH","previous_period":"LAST_MONTH",
                   "category":"di chuyen"}""",
            ),
        )
        assertEquals(
            AssistantIntent.Unknown(text),
            map("""{"intent":"COMPARE_PERIODS","period":"THIS_MONTH"}"""),
        )
    }

    @Test
    fun `last n days is clamped and needs days`() {
        assertEquals(
            AssistantIntent.SpendingQuery(Period.LastNDays(90)),
            map("""{"intent":"SPENDING_QUERY","period":"LAST_N_DAYS","days":400}"""),
        )
        assertEquals(
            AssistantIntent.SpendingQuery(Period.LastNDays(7)),
            map("""{"intent":"SPENDING_QUERY","period":"LAST_N_DAYS","days":7}"""),
        )
        assertEquals(
            AssistantIntent.Unknown(text),
            map("""{"intent":"SPENDING_QUERY","period":"LAST_N_DAYS"}"""),
        )
    }

    @Test
    fun `recent transactions help and unknown`() {
        assertEquals(AssistantIntent.RecentTransactions(5), map("""{"intent":"RECENT_TRANSACTIONS"}"""))
        assertEquals(AssistantIntent.RecentTransactions(20), map("""{"intent":"RECENT_TRANSACTIONS","limit":50}"""))
        assertEquals(AssistantIntent.Help, map("""{"intent":"HELP"}"""))
        assertEquals(AssistantIntent.Unknown(text), map("""{"intent":"UNKNOWN"}"""))
        assertEquals(AssistantIntent.Unknown(text), map("""{"intent":"DROP_TABLE"}"""))
    }

    @Test
    fun `missing intent is unknown`() {
        assertEquals(AssistantIntent.Unknown(text), map("""{"amount":5000}"""))
    }

    @Test
    fun `garbage json returns null`() {
        assertNull(map("not json at all"))
        assertNull(map(""))
        assertNull(map("[1,2"))
    }

    @Test
    fun `code fenced json is accepted`() {
        assertEquals(AssistantIntent.Help, map("```json\n{\"intent\":\"HELP\"}\n```"))
    }
}
