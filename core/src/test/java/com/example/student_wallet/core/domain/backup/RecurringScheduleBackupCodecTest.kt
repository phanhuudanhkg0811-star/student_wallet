package com.example.student_wallet.core.domain.backup

import com.example.student_wallet.core.domain.model.AmountPolicy
import com.example.student_wallet.core.domain.model.PaymentMethod
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecurringScheduleBackupCodecTest {
    @Test fun restoresPausedIncomeAndExactDueDate() {
        val rule = com.example.student_wallet.core.domain.model.Recurrence(
            com.example.student_wallet.core.domain.model.PeriodUnit.WEEK, 2,
            com.example.student_wallet.core.domain.model.TransactionType.INCOME,
            java.time.LocalDate.of(2028, 4, 5), 3, true)
        val pay = RecurringScheduleSnapshot("salary", "Salary", 1000, 5, 8, PaymentMethod.CASH,
            YearMonth.of(2028, 1), 2, rule, java.time.LocalDate.of(2028, 1, 19))
        val restored = RecurringScheduleBackupCodec.decode(RecurringScheduleBackupCodec.encode(listOf(pay))).getOrThrow()
        assertEquals(listOf(pay), restored)
        assertEquals(restored, RecurringScheduleBackupCodec.reconcileAgainstCategories(restored, emptySet(), setOf(8L)).validSchedules)
        assertEquals(1, RecurringScheduleBackupCodec.reconcileAgainstCategories(restored, setOf(8L)).skippedCount)
    }


    @Test
    fun `round-trip preserves Unicode names and all payment methods`() {
        val schedules = PaymentMethod.entries.mapIndexed { idx, method ->
            RecurringScheduleSnapshot(
                id = "sch-${idx + 1}",
                name = "Tiền trọ tháng ${idx + 1}",
                amount = 2_500_000L + idx,
                dayOfMonth = 1 + idx,
                categoryId = 2L,
                paymentMethod = method,
                nextDueMonth = YearMonth.of(2027, 1 + idx),
            )
        }
        val json = RecurringScheduleBackupCodec.encode(schedules)
        val decoded = RecurringScheduleBackupCodec.decode(json).getOrThrow()
        assertEquals(schedules, decoded)
    }

    @Test
    fun `rejects invalid schemaVersion, corrupt json, out-of-range fields, and over-limit count`() {
        assertTrue(RecurringScheduleBackupCodec.decode("not json").isFailure)
        assertTrue(RecurringScheduleBackupCodec.decode("""{"schemaVersion":99,"schedules":[]}""").isFailure)
        assertTrue(
            RecurringScheduleBackupCodec.decode(
                """{"schemaVersion":1,"schedules":[{"id":"1","name":"A","amount":0,"dayOfMonth":1,"categoryId":1,"paymentMethod":"CASH","nextDueMonth":"2026-12"}]}""",
            ).isFailure,
        )
        assertTrue(
            RecurringScheduleBackupCodec.decode(
                """{"schemaVersion":1,"schedules":[{"id":"1","name":"A","amount":${AmountPolicy.MAX_AMOUNT + 1},"dayOfMonth":1,"categoryId":1,"paymentMethod":"CASH","nextDueMonth":"2026-12"}]}""",
            ).isFailure,
        )
        assertTrue(
            RecurringScheduleBackupCodec.decode(
                """{"schemaVersion":1,"schedules":[{"id":"1","name":"A","amount":1000,"dayOfMonth":32,"categoryId":1,"paymentMethod":"CASH","nextDueMonth":"2026-12"}]}""",
            ).isFailure,
        )
        assertTrue(
            RecurringScheduleBackupCodec.decode(
                """{"schemaVersion":1,"schedules":[{"id":"1","name":"A","amount":1000,"dayOfMonth":5,"categoryId":1,"paymentMethod":"CRYPTO","nextDueMonth":"2026-12"}]}""",
            ).isFailure,
        )
        assertTrue(
            RecurringScheduleBackupCodec.decode(
                """{"schemaVersion":1,"schedules":[{"id":"1","name":"A","amount":1000,"dayOfMonth":5,"categoryId":1,"paymentMethod":"CASH","nextDueMonth":"2026-13"}]}""",
            ).isFailure,
        )
        val tooMany = (1..(RecurringScheduleBackupCodec.MAX_SCHEDULES + 1)).map { i ->
            RecurringScheduleSnapshot("s-$i", "N$i", 1000L, 1, 1L, PaymentMethod.CASH, YearMonth.of(2026, 12))
        }
        assertTrue(runCatching { RecurringScheduleBackupCodec.encode(tooMany) }.isFailure)
    }

    @Test
    fun `deduplicates duplicate ids deterministically and reconciles orphaned categories`() {
        val raw = """
            {
              "schemaVersion": 1,
              "schedules": [
                {"id":"dup","name":"First","amount":10000,"dayOfMonth":5,"categoryId":1,"paymentMethod":"CASH","nextDueMonth":"2026-12"},
                {"id":"dup","name":"Second","amount":20000,"dayOfMonth":6,"categoryId":1,"paymentMethod":"MOMO","nextDueMonth":"2027-01"},
                {"id":"orphan","name":"Orphan","amount":30000,"dayOfMonth":7,"categoryId":999,"paymentMethod":"BANK_TRANSFER","nextDueMonth":"2027-01"}
              ]
            }
        """.trimIndent()
        val decoded = RecurringScheduleBackupCodec.decode(raw).getOrThrow()
        assertEquals(2, decoded.size)
        assertEquals("First", decoded.first().name)

        val plan = RecurringScheduleBackupCodec.reconcileAgainstCategories(decoded, setOf(1L, 2L))
        assertEquals(1, plan.validSchedules.size)
        assertEquals("dup", plan.validSchedules.single().id)
        assertEquals(1, plan.skippedCount)
    }
}
