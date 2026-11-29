package com.example.student_wallet.feature.budget

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class BudgetPlanTest {
    private val start = LocalDate.of(2026, 11, 1)
    private val november = BudgetPeriod(start, start.plusDays(29))
    private val december = BudgetPeriod(start.plusMonths(1), start.plusMonths(2).minusDays(1))
    @Test fun `switching plans preserves limits history and global goals`() {
        val original = BudgetWorkspace(period = november, income = 100, allocations = listOf(Allocation(1, "Ăn", 100)),
            history = listOf(Reallocation(1, 2, 5, start)), goals = listOf(SavingGoal(1, "Laptop", 1000)))
        val next = original.selectPlan(december, 200)
        assertTrue(next.allocations.isEmpty())
        assertTrue(next.history.isEmpty())
        assertEquals(original.goals, next.goals)
        val restored = next.selectPlan(november, 100)
        assertEquals(original.allocations, restored.allocations)
        assertEquals(original.history, restored.history)
        assertEquals(1, restored.otherPlans.size)
        assertEquals(december, restored.otherPlans.single().period)
    }
    @Test fun `restoring plan cannot reduce income below allocated total`() {
        val original = BudgetWorkspace(period = november, income = 100, allocations = listOf(Allocation(1, "Ăn", 100)))
        val next = original.selectPlan(december, 200)
        assertThrows(IllegalArgumentException::class.java) { next.selectPlan(november, 99) }
    }
    @Test fun `oversized period rejected`() {
        assertThrows(IllegalArgumentException::class.java) { BudgetWorkspace().selectPlan(BudgetPeriod(start, start.plusDays(366)), 100) }
    }
}
