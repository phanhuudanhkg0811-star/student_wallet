package com.example.student_wallet.ui.home

import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class HomeSpendingTest {
    private val today = LocalDate.of(2026, 12, 11)
    private val zone = ZoneId.of("Asia/Ho_Chi_Minh")

    @Test
    fun groupsOnlyActiveExpensesInTheLocalMonth() {
        val entries = listOf(
            expense(1, 20, "2026-11-30T17:00:00Z"),
            expense(1, 30, "2026-12-11T02:00:00Z"),
            expense(2, 10, "2026-12-31T16:59:59Z"),
            expense(2, 99, "2026-11-30T16:59:59Z"),
            expense(2, 99, "2026-12-31T17:00:00Z"),
            expense(2, 99).copy(isDeleted = true),
            expense(2, 99).copy(type = TransactionType.INCOME),
        )

        assertEquals(
            listOf(HomeSpendingCategory(1, "Danh mục 1", 50), HomeSpendingCategory(2, "Danh mục 2", 10)),
            monthlyHomeSpending(entries, today, zone),
        )
    }

    @Test
    fun groupsSmallerCategoriesWithoutLosingTheirAmounts() {
        val entries = (1L..5L).map { expense(it, it * 10L) }

        val spending = monthlyHomeSpending(entries, today, zone)

        assertEquals(listOf(5L, 4L, 3L, null), spending.map { it.id })
        assertEquals(listOf(50L, 40L, 30L, 30L), spending.map { it.amount })
        assertEquals(entries.sumOf { it.amount }, spending.sumOf { it.amount })
    }

    private fun expense(category: Long, amount: Long, instant: String = "2026-12-11T02:00:00Z") = Transaction(
        amount = amount,
        type = TransactionType.EXPENSE,
        categoryId = category,
        categoryName = "Danh mục $category",
        categoryEmoji = "",
        note = "",
        paymentMethod = PaymentMethod.CASH,
        timestampEpochMillis = Instant.parse(instant).toEpochMilli(),
    )
}
