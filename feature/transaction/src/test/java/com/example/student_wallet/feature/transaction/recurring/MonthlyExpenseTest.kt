package com.example.student_wallet.feature.transaction.recurring

import com.example.student_wallet.core.domain.model.PaymentMethod
import java.time.LocalDate
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class MonthlyExpenseTest {
    private val rent = MonthlyExpense("Tiền phòng", 2500000, 31, 1, PaymentMethod.BANK_TRANSFER)
    private val now = ZonedDateTime.parse("2026-12-31T00:01:00+07:00")

    @Test fun firstPostingNeverBackdatesAnExpense() {
        assertEquals(now, rent.start(now.minusSeconds(1)).due(now.zone))
        assertEquals(now, rent.start(now).due(now.zone))
        assertEquals(LocalDate.of(2027, 1, 31), rent.start(now.plusSeconds(1)).date)
    }

    @Test fun day31SurvivesLeapAndOrdinaryFebruary() {
        for (year in listOf(2027, 2028)) {
            val feb = rent.start(now.withYear(year).withMonth(1)).advance()
            assertEquals(LocalDate.of(year, 2, if (year == 2028) 29 else 28), feb.date)
            assertEquals(LocalDate.of(year, 3, 31), feb.advance().date)
        }
    }

    @Test fun nextCheckUsesLocalTimeAcrossDaylightSavingChanges() {
        val before = ZonedDateTime.parse("2026-03-08T00:01:00-05:00[America/New_York]")
        assertEquals(before, nextCheck(before.minusMinutes(1)))
        assertEquals(ZonedDateTime.parse("2026-03-09T00:01:00-04:00[America/New_York]"), nextCheck(before))
    }

    @Test fun invalidRulesAreRejected() {
        for (day in listOf(0, 32)) assertThrows(IllegalArgumentException::class.java) { rent.copy(day = day) }
        for (amount in listOf(0L, -1L, 999000001L)) {
            assertThrows(IllegalArgumentException::class.java) { rent.copy(amount = amount) }
        }
        assertThrows(IllegalArgumentException::class.java) { rent.copy(name = " ") }
        assertThrows(IllegalArgumentException::class.java) { rent.copy(name = "x".repeat(41)) }
    }
}
