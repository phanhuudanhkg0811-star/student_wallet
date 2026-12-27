package com.example.student_wallet.feature.transaction.recurring

import com.example.student_wallet.core.domain.model.PaymentMethod
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Test

class RecurringCommitmentAdapterTest {

    @Test
    fun `maps schedules to RecurringCommitments preserving nextDueMonth and fields`() {
        val rent = ExpenseSchedule(
            id = "rent",
            expense = MonthlyExpense("Tiền trọ", 2_500_000L, 25, 2L, PaymentMethod.BANK_TRANSFER),
            month = YearMonth.of(2026, 12),
        )
        val internet = ExpenseSchedule(
            id = "net",
            expense = MonthlyExpense("Internet", 180_000L, 5, 3L, PaymentMethod.MOMO),
            month = YearMonth.of(2027, 1),
        )

        val mapped = mapSchedulesToCommitments(listOf(rent, internet))
        assertEquals(2, mapped.size)
        assertEquals("rent", mapped[0].id)
        assertEquals("Tiền trọ", mapped[0].name)
        assertEquals(2_500_000L, mapped[0].amount)
        assertEquals(25, mapped[0].dayOfMonth)
        assertEquals(2L, mapped[0].categoryId)
        assertEquals(YearMonth.of(2026, 12), mapped[0].nextDueMonth)

        assertEquals("net", mapped[1].id)
        assertEquals(YearMonth.of(2027, 1), mapped[1].nextDueMonth)
    }
}
