package com.example.student_wallet.feature.transaction.recurring

import com.example.student_wallet.core.domain.budget.RecurringCommitmentSnapshot
import com.example.student_wallet.core.domain.model.PaymentMethod
import java.io.IOException
import java.time.YearMonth
import java.time.ZonedDateTime
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RecurringCommitmentAdapterTest {

    @Test
    fun `maps schedules to RecurringCommitments preserving nextDueMonth pendingTransactionId and fields`() {
        val rent = ExpenseSchedule(
            id = "rent",
            expense = MonthlyExpense("Tiền trọ", 2_500_000L, 25, 2L, PaymentMethod.BANK_TRANSFER),
            month = YearMonth.of(2026, 12),
            pendingId = 77L,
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
        assertEquals(77L, mapped[0].pendingTransactionId)

        assertEquals("net", mapped[1].id)
        assertEquals(YearMonth.of(2027, 1), mapped[1].nextDueMonth)
        assertNull(mapped[1].pendingTransactionId)
    }

    @Test
    fun `observeCommitmentSnapshot distinguishes verified empty from failed or corrupt store reads`() = runBlocking {
        val emptyStore = fakeStore(
            schedules = flowOf(emptyList()),
            strictSchedules = flowOf(emptyList()),
        )
        val emptySnapshot = RecurringCommitmentAdapter(emptyStore).observeCommitmentSnapshot().first()
        assertEquals(RecurringCommitmentSnapshot.Verified(emptyList()), emptySnapshot)

        val failingStore = fakeStore(
            schedules = flowOf(emptyList()),
            strictSchedules = flow { throw IOException("DataStore read error") },
        )
        val adapter = RecurringCommitmentAdapter(failingStore)
        assertEquals(emptyList<Any>(), adapter.observeCommitments().first())
        assertEquals(RecurringCommitmentSnapshot.Unavailable, adapter.observeCommitmentSnapshot().first())

        val corruptStore = fakeStore(
            schedules = flowOf(emptyList()),
            strictSchedules = flow { throw IllegalStateException("Corrupt recurring JSON") },
        )
        assertEquals(RecurringCommitmentSnapshot.Unavailable, RecurringCommitmentAdapter(corruptStore).observeCommitmentSnapshot().first())
    }

    @Test
    fun `observeCommitmentSnapshot exposes pendingTransactionId for in-flight reconciliation`() = runBlocking {
        val inFlight = ExpenseSchedule(
            id = "rent",
            expense = MonthlyExpense("Tiền trọ", 3_000_000L, 11, 2L, PaymentMethod.BANK_TRANSFER),
            month = YearMonth.of(2026, 4),
            pendingId = 42L,
        )
        val store = fakeStore(
            schedules = flowOf(listOf(inFlight)),
            strictSchedules = flowOf(listOf(inFlight)),
        )
        val snapshot = RecurringCommitmentAdapter(store).observeCommitmentSnapshot().first()
        val verified = snapshot as RecurringCommitmentSnapshot.Verified
        assertEquals(1, verified.commitments.size)
        assertEquals(42L, verified.commitments.single().pendingTransactionId)
    }

    private fun fakeStore(
        schedules: Flow<List<ExpenseSchedule>>,
        strictSchedules: Flow<List<ExpenseSchedule>>,
    ): RecurringScheduleStore = object : RecurringScheduleStore {
        override val schedules: Flow<List<ExpenseSchedule>> = schedules
        override val strictSchedules: Flow<List<ExpenseSchedule>> = strictSchedules
        override suspend fun add(expense: MonthlyExpense, now: ZonedDateTime) = Unit
        override suspend fun remove(id: String) = Unit
    }
}
