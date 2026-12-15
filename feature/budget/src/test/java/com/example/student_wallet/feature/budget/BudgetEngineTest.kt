package com.example.student_wallet.feature.budget

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class BudgetEngineTest {
    private val start = LocalDate.of(2026, 11, 1)
    private val period = BudgetPeriod(start, start.plusDays(29))
    private val allocations = listOf(Allocation(1, "Ăn", 100_000), Allocation(2, "Học", 50_000))
    private fun expense(amount: Long, date: LocalDate = start) = Spending(1, 1, "Ăn", amount, date)

    @Test fun `last day includes today and excludes future spending`() {
        val result = BudgetEngine.summary(period, 100_000, listOf(expense(30_000), expense(90_000, period.end.plusDays(1))), period.end)
        assertEquals(70_000L, result.dailySafe)
        assertEquals(1L, result.daysLeft)
        assertEquals(0L, BudgetEngine.summary(period, 100_000, emptyList(), period.end.plusDays(1)).dailySafe)
    }
    @Test fun `before period uses entire period and overspent daily safe never negative`() {
        assertEquals(30L, BudgetEngine.summary(period, 100, emptyList(), start.minusDays(1)).daysLeft)
        assertEquals(0L, BudgetEngine.summary(period, 100, listOf(expense(200)), start).dailySafe)
    }
    @Test fun `allocation total cannot exceed income`() {
        assertThrows(IllegalArgumentException::class.java) { BudgetEngine.validate(149_999, allocations) }
        BudgetEngine.validate(150_000, allocations)
    }
    @Test fun `transfer preserves total and cannot transfer spent funds`() {
        val result = BudgetEngine.transfer(allocations, listOf(expense(80_000)), 1, 2, 20_000)
        assertEquals(150_000L, result.sumOf { it.limit })
        assertEquals(80_000L, result.first().limit)
        assertThrows(IllegalArgumentException::class.java) { BudgetEngine.transfer(allocations, listOf(expense(80_000)), 1, 2, 20_001) }
        assertThrows(IllegalArgumentException::class.java) { BudgetEngine.transfer(allocations, emptyList(), 1, 1, 1) }
    }
    @Test fun `alert highest threshold once per category and period`() {
        val event = BudgetEngine.alerts(period, allocations, listOf(expense(95_000)), emptySet()).single()
        assertEquals(90, event.threshold)
        assertTrue(BudgetEngine.alerts(period, allocations, listOf(expense(95_000)), setOf(event.key)).isEmpty())
        assertTrue(BudgetEngine.alerts(period, allocations.map { it.copy(alerts = false) }, listOf(expense(100_000)), emptySet()).isEmpty())
        val nextPeriod = BudgetPeriod(start.plusMonths(1), start.plusMonths(1).plusDays(29))
        assertEquals(1, BudgetEngine.alerts(nextPeriod, allocations, listOf(expense(95_000, nextPeriod.start)), setOf(event.key)).size)
    }
    @Test fun `forecast rounds up and handles unknown daily deposit`() {
        assertEquals(start.plusDays(4), SavingGoal(1, "A", 100, dailyDeposit = 30).forecast(start))
        assertNull(SavingGoal(1, "A", 100).forecast(start))
        assertEquals(start, SavingGoal(1, "A", 100, saved = 100).forecast(start))
    }
    @Test fun `daily totals fill gaps for chart`() {
        val result = BudgetEngine.dailyTotals(period, listOf(expense(50)))
        assertEquals(30, result.size)
        assertEquals(50L, result.first().second)
        assertEquals(0L, result.last().second)
    }

    @Test fun `chart keeps separate categories with the same name`() {
        val original = expense(50)
        val custom = original.copy(id = 2, categoryId = 8, amount = 70)
        val another = custom.copy(id = 3, amount = 10)

        assertEquals(mapOf(1L to 50L, 8L to 80L), BudgetEngine.categoryTotals(listOf(original, custom, another)))
    }
}
