package com.example.student_wallet.core.domain.backup

import com.example.student_wallet.core.domain.model.PaymentMethod
import java.time.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecurringRestorePreviewTest {

    @Test
    fun `case 1 duplicate ID and orphan reports post-deduplication counts without leaking bill details`() {
        val raw = """
            {
              "schemaVersion": 1,
              "schedules": [
                {"id":"dup","name":"Secret Rent Name","amount":2500000,"dayOfMonth":5,"categoryId":1,"paymentMethod":"CASH","nextDueMonth":"2026-12"},
                {"id":"dup","name":"Second Duplicate","amount":999999,"dayOfMonth":6,"categoryId":1,"paymentMethod":"MOMO","nextDueMonth":"2027-01"},
                {"id":"orphan","name":"Orphan Gym","amount":300000,"dayOfMonth":7,"categoryId":999,"paymentMethod":"BANK_TRANSFER","nextDueMonth":"2027-01"}
              ]
            }
        """.trimIndent()

        val preview = RecurringRestorePreview.compute(
            recurringSchedulesJson = raw,
            readStagedExpenseCategoryIds = { setOf(1L, 2L) },
        )

        assertEquals(RecurringRestorePreview.Replace(validCount = 1, skippedCount = 1), preview)
        assertFalse(preview.requiresAcknowledgment)
        assertFalse(preview.isConfirmBlocked)
        val rendered = preview.toString()
        assertFalse(rendered.contains("Secret Rent Name"))
        assertFalse(rendered.contains("2500000"))
        assertFalse(rendered.contains("orphan"))
    }

    @Test
    fun `case 2 reconciles against staged expense category IDs rather than live category IDs`() {
        val raw = RecurringScheduleBackupCodec.encode(
            listOf(
                RecurringScheduleSnapshot(
                    id = "rent",
                    name = "Rent",
                    amount = 1_500_000L,
                    dayOfMonth = 5,
                    categoryId = 1L,
                    paymentMethod = PaymentMethod.CASH,
                    nextDueMonth = YearMonth.of(2027, 1),
                ),
            ),
        )
        val liveExpenseCategories = setOf(10L, 20L)
        val stagedExpenseCategories = setOf(1L, 2L)

        val previewFromStaged = RecurringRestorePreview.compute(
            recurringSchedulesJson = raw,
            readStagedExpenseCategoryIds = { stagedExpenseCategories },
        )
        val hypotheticalLive = RecurringRestorePreview.compute(
            recurringSchedulesJson = raw,
            readStagedExpenseCategoryIds = { liveExpenseCategories },
        )

        assertEquals(RecurringRestorePreview.Replace(validCount = 1, skippedCount = 0), previewFromStaged)
        assertEquals(
            RecurringRestorePreview.DestructiveZero(
                reason = RecurringRestorePreview.DestructiveZero.Reason.ALL_ORPHANED,
                skippedCount = 1,
            ),
            hypotheticalLive,
        )
    }

    @Test
    fun `case 3 absent entry returns Retain without querying staged categories`() {
        var queried = false

        val preview = RecurringRestorePreview.compute(
            recurringSchedulesJson = null,
            readStagedExpenseCategoryIds = {
                queried = true
                setOf(1L, 2L)
            },
        )

        assertEquals(RecurringRestorePreview.Retain, preview)
        assertFalse(queried)
        assertFalse(preview.requiresAcknowledgment)
        assertFalse(preview.isConfirmBlocked)
    }

    @Test
    fun `case 4 present empty returns DestructiveZero PRESENT_EMPTY and requires acknowledgment`() {
        val preview = RecurringRestorePreview.compute(
            recurringSchedulesJson = """{"schemaVersion":1,"schedules":[]}""",
            readStagedExpenseCategoryIds = { setOf(1L, 2L) },
        )

        assertEquals(
            RecurringRestorePreview.DestructiveZero(
                reason = RecurringRestorePreview.DestructiveZero.Reason.PRESENT_EMPTY,
                skippedCount = 0,
            ),
            preview,
        )
        assertTrue(preview.requiresAcknowledgment)
        assertFalse(preview.isConfirmBlocked)
    }

    @Test
    fun `case 5 all orphaned returns DestructiveZero ALL_ORPHANED with skipped count and requires acknowledgment`() {
        val raw = RecurringScheduleBackupCodec.encode(
            listOf(
                RecurringScheduleSnapshot("a", "Bill A", 100_000L, 1, 999L, PaymentMethod.CASH, YearMonth.of(2027, 1)),
                RecurringScheduleSnapshot("b", "Bill B", 200_000L, 2, 999L, PaymentMethod.MOMO, YearMonth.of(2027, 1)),
            ),
        )

        val preview = RecurringRestorePreview.compute(
            recurringSchedulesJson = raw,
            readStagedExpenseCategoryIds = { setOf(1L, 2L) },
        )

        assertEquals(
            RecurringRestorePreview.DestructiveZero(
                reason = RecurringRestorePreview.DestructiveZero.Reason.ALL_ORPHANED,
                skippedCount = 2,
            ),
            preview,
        )
        assertTrue(preview.requiresAcknowledgment)
        assertFalse(preview.isConfirmBlocked)
    }

    @Test
    fun `case 6 invalid payload hard-blocks confirmation across corrupt json, schema, out-of-range, and over-limit`() {
        val overLimitEntries = (1..(RecurringScheduleBackupCodec.MAX_SCHEDULES + 1)).joinToString(",") { i ->
            """{"id":"s-$i","name":"N$i","amount":1000,"dayOfMonth":1,"categoryId":1,"paymentMethod":"CASH","nextDueMonth":"2026-12"}"""
        }
        val payloads = listOf(
            "not json",
            """{"schemaVersion":2,"schedules":[]}""",
            """{"schemaVersion":1,"schedules":[{"id":"1","name":"A","amount":0,"dayOfMonth":1,"categoryId":1,"paymentMethod":"CASH","nextDueMonth":"2026-12"}]}""",
            """{"schemaVersion":1,"schedules":[{"id":"1","name":" ","amount":1000,"dayOfMonth":1,"categoryId":1,"paymentMethod":"CASH","nextDueMonth":"2026-12"}]}""",
            """{"schemaVersion":1,"schedules":[$overLimitEntries]}""",
        )

        for (raw in payloads) {
            var queried = false
            val preview = RecurringRestorePreview.compute(
                recurringSchedulesJson = raw,
                readStagedExpenseCategoryIds = {
                    queried = true
                    null
                },
            )
            assertEquals(RecurringRestorePreview.InvalidPayload, preview)
            assertFalse("Invalid payload should fail before querying staged DB", queried)
            assertTrue(preview.isConfirmBlocked)
            assertFalse(preview.requiresAcknowledgment)
        }
    }

    @Test
    fun `case 7 older schema unable to inspect returns Unavailable and never infers zero`() {
        val raw = RecurringScheduleBackupCodec.encode(
            listOf(
                RecurringScheduleSnapshot("rent", "Rent", 1_000_000L, 5, 1L, PaymentMethod.CASH, YearMonth.of(2027, 1)),
            ),
        )

        val previewWhenMissingSchema = RecurringRestorePreview.compute(
            recurringSchedulesJson = raw,
            readStagedExpenseCategoryIds = { null },
        )
        val previewWhenQueryThrows = RecurringRestorePreview.compute(
            recurringSchedulesJson = raw,
            readStagedExpenseCategoryIds = { throw IllegalStateException("no such column: type") },
        )

        assertEquals(RecurringRestorePreview.Unavailable, previewWhenMissingSchema)
        assertEquals(RecurringRestorePreview.Unavailable, previewWhenQueryThrows)
        assertFalse(previewWhenMissingSchema is RecurringRestorePreview.DestructiveZero)
        assertTrue(previewWhenMissingSchema.requiresAcknowledgment)
        assertFalse(previewWhenMissingSchema.isConfirmBlocked)
    }

    @Test
    fun `case 8 matchesLiveOutcome detects count and mode mismatches while allowing acknowledged Unavailable`() {
        val replace10 = RecurringRestorePreview.Replace(validCount = 1, skippedCount = 0)
        val replace11 = RecurringRestorePreview.Replace(validCount = 1, skippedCount = 1)
        val allOrphaned1 = RecurringRestorePreview.DestructiveZero(
            reason = RecurringRestorePreview.DestructiveZero.Reason.ALL_ORPHANED,
            skippedCount = 1,
        )
        val presentEmpty = RecurringRestorePreview.DestructiveZero(
            reason = RecurringRestorePreview.DestructiveZero.Reason.PRESENT_EMPTY,
            skippedCount = 0,
        )

        assertTrue(RecurringRestorePreview.matchesLiveOutcome(replace10, replace10))
        assertFalse(RecurringRestorePreview.matchesLiveOutcome(replace10, allOrphaned1))
        assertFalse(RecurringRestorePreview.matchesLiveOutcome(replace10, replace11))
        assertFalse(RecurringRestorePreview.matchesLiveOutcome(replace10, RecurringRestorePreview.Retain))
        assertTrue(RecurringRestorePreview.matchesLiveOutcome(RecurringRestorePreview.Retain, RecurringRestorePreview.Retain))
        assertFalse(RecurringRestorePreview.matchesLiveOutcome(RecurringRestorePreview.Retain, replace10))
        assertTrue(RecurringRestorePreview.matchesLiveOutcome(presentEmpty, presentEmpty))
        assertFalse(RecurringRestorePreview.matchesLiveOutcome(presentEmpty, allOrphaned1))
        assertTrue(RecurringRestorePreview.matchesLiveOutcome(RecurringRestorePreview.Unavailable, allOrphaned1))
        assertTrue(RecurringRestorePreview.matchesLiveOutcome(RecurringRestorePreview.Unavailable, replace10))
        assertFalse(
            RecurringRestorePreview.matchesLiveOutcome(
                RecurringRestorePreview.Unavailable,
                RecurringRestorePreview.InvalidPayload,
            ),
        )
        assertFalse(RecurringRestorePreview.matchesLiveOutcome(RecurringRestorePreview.InvalidPayload, replace10))
    }
}
