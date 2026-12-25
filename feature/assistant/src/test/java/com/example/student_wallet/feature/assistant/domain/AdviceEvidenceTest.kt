package com.example.student_wallet.feature.assistant.domain

import com.example.student_wallet.feature.assistant.CloudWorld.Companion.row
import com.example.student_wallet.core.domain.model.Transaction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdviceEvidenceTest {
    private var id = 0L
    private val food = 0
    private val rent = 1
    private val transport = 2
    private val fun_ = 4
    private val income = 6
    private fun of(vararg rows: Pair<Int, Long>) = rows.map { (category, amount) -> row(++id, category, amount, "", 0) }

    private fun weigh(rows: List<Transaction>, earlier: List<Transaction>? = null, limit: Long? = null, day: Int = 15, tools: List<AdviceTool> = AdviceTool.entries, asked: List<String> = emptyList(), goal: Long? = null, usual: Long? = null,
        unusual: Map<Long, Double> = emptyMap()) = AdviceEvidence.weigh(LedgerReading(Period.ThisMonth, rows, earlier, limit, day, 30, unusual, goal, usual), tools, asked).signals

    @Test fun incomeAgainstSpending() {
        assertEquals(Figures(amount = 900, left = 100), weigh(of(income to 1_000, food to 900))[Signal.INCOME_MOSTLY_SPENT])
        assertEquals(Figures(amount = 899, left = 101), weigh(of(income to 1_000, food to 899))[Signal.MONEY_LEFT])
        assertEquals(Figures(amount = 1_200, change = 200), weigh(of(income to 1_000, food to 1_200))[Signal.SPENT_OVER_INCOME])
        val broke = weigh(of(food to 500))
        assertTrue("no income on record says nothing about income", broke.keys.none { it.tool == AdviceTool.CASH_FLOW })
        assertTrue("income only", weigh(of(income to 1_000)).isEmpty())
        assertTrue("nothing at all", weigh(emptyList(), emptyList(), 0).isEmpty())
    }

    @Test fun theLimitIsComparedWithTheDaysGone() {
        assertEquals(Figures(amount = 1_100, change = 100, left = 0), weigh(of(food to 1_100), limit = 1_000)[Signal.OVER_BUDGET])
        assertEquals(Figures(amount = 600, left = 400), weigh(of(food to 600), limit = 1_000)[Signal.BUDGET_RUNNING_FAST])
        assertFalse("in step with the month", Signal.BUDGET_RUNNING_FAST in weigh(of(food to 540), limit = 1_000))
        assertTrue("no limit or a limit of zero is no limit", listOf(null, 0L).all { limit -> weigh(of(food to 600), limit = limit).keys.none { it.tool == AdviceTool.BUDGET_ANALYSIS } })
    }

    @Test fun aRiseNeedsSpendingBeforeAndSaysWhichKindOfGroup() {
        val signals = weigh(of(food to 1_300, rent to 2_000), of(food to 1_000, rent to 2_000))
        assertEquals(Figures("Ăn uống", 1_300, 300), signals[Signal.FLEXIBLE_GROUP_UP])
        assertFalse(Signal.ESSENTIAL_GROUP_UP in signals)
        assertEquals("Tiền trọ & điện nước", weigh(of(rent to 2_500, food to 1_000), of(rent to 2_000, food to 1_000))[Signal.ESSENTIAL_GROUP_UP]?.group)
        assertTrue("first time spent on", weigh(of(food to 1_300), of(rent to 100)).keys.none { "GROUP_UP" in it.name })
        assertTrue("a small wobble", weigh(of(food to 1_050), of(food to 1_000)).keys.none { "GROUP_UP" in it.name })
        assertTrue("no month before", weigh(of(food to 1_300), emptyList()).keys.none { it.tool == AdviceTool.PERIOD_COMPARISON })
        assertEquals(Figures(change = 400), weigh(of(income to 600, food to 100), of(income to 1_000, food to 100))[Signal.INCOME_DOWN])
        assertFalse("income not in yet is not income that fell", Signal.INCOME_DOWN in weigh(of(food to 100), of(income to 1_000, food to 100)))
        assertEquals(Figures(change = 200), weigh(of(food to 800), of(food to 1_000))[Signal.SPENDING_DOWN])
    }

    @Test fun aLeaderStandsAloneAndIsLarge() {
        assertEquals(Figures("Ăn uống", 500), weigh(of(food to 500, transport to 300, fun_ to 200))[Signal.FLEXIBLE_GROUP_LEADS])
        assertTrue("a tie has no leader", weigh(of(food to 500, fun_ to 500)).keys.none { "LEADS" in it.name })
        assertTrue("nothing to lead", weigh(of(food to 500)).keys.none { "LEADS" in it.name })
        assertTrue(Signal.ESSENTIAL_GROUP_LEADS in weigh(of(rent to 900, food to 100)))
        val own = row(99, food, 900, "", 0).copy(categoryName = "Nuôi mèo")
        assertTrue("nobody knows whether the user's own category can be cut", weigh(of(food to 100) + own).keys.none { "LEADS" in it.name })
    }

    @Test fun smallUnusualDeletedAndGoals() {
        val small = of(*Array(10) { food to 20L }) + of(rent to 400)
        assertEquals(Figures(amount = 200, count = 10), weigh(small)[Signal.MANY_SMALL_EXPENSES])
        assertNull("only a few", weigh(of(food to 20, food to 20, rent to 400))[Signal.MANY_SMALL_EXPENSES])
        assertEquals(Figures("Ăn uống", 900), weigh(of(food to 900, food to 50), unusual = mapOf(1L to 300.0))[Signal.UNUSUAL_EXPENSE])
        assertTrue("deleted rows do not count", weigh(of(food to 900, income to 100).map { it.copy(isDeleted = true) }).isEmpty())
        assertTrue(Signal.GOAL_TIGHT in weigh(emptyList(), goal = 500, usual = 300) && Signal.GOAL_FITS in weigh(emptyList(), goal = 300, usual = 300))
        assertTrue("no finished month to compare with", weigh(emptyList(), goal = 500).isEmpty())
    }

    @Test fun onlyTheToolsAskedForAreUsedAndOnlyTheCategoriesNamed() {
        assertTrue(weigh(of(income to 1_000, food to 1_300), of(food to 100), tools = listOf(AdviceTool.CASH_FLOW)).keys.all { it.tool == AdviceTool.CASH_FLOW })
        val signals = weigh(of(food to 2_000, fun_ to 1_300), of(food to 500, fun_ to 1_000), asked = listOf("Giải trí"))
        assertEquals("Giải trí", signals[Signal.FLEXIBLE_GROUP_UP]?.group)
        assertFalse(Signal.FLEXIBLE_GROUP_LEADS in signals)
    }

    @Test fun aLongerGoalIsOfferedOnlyWhenItHelps() {
        fun room(target: Long, months: Int, usual: Long?) = ScenarioMath.goalRoom(Turn.Goal(target, 0, months), usual, 3) { "$it đ" }
        assertTrue(room(12_000_000, 6, 1_500_000).endsWith("Kéo dài thành 8 tháng thì mỗi tháng còn 1500000 đ."))
        assertTrue("nằm trong khoản đó" in room(12_000_000, 6, 2_000_000))
        assertFalse("nothing was ever left over", "Kéo dài" in room(12_000_000, 6, -100_000))
        assertEquals("", room(12_000_000, 6, null))
    }
}
