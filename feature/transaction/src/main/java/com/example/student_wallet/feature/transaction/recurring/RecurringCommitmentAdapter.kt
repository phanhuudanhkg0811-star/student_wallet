package com.example.student_wallet.feature.transaction.recurring

import com.example.student_wallet.core.domain.budget.RecurringCommitment
import com.example.student_wallet.core.domain.budget.RecurringCommitmentObserver
import com.example.student_wallet.core.domain.budget.RecurringCommitmentSnapshot
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

internal class RecurringCommitmentAdapter(
    private val store: RecurringScheduleStore,
) : RecurringCommitmentObserver {
    override fun observeCommitments(): Flow<List<RecurringCommitment>> =
        store.schedules
            .map { schedules -> mapSchedulesToCommitments(schedules) }
            .catch { emit(emptyList()) }

    override fun observeCommitmentSnapshot(): Flow<RecurringCommitmentSnapshot> =
        store.strictSchedules
            .map<List<ExpenseSchedule>, RecurringCommitmentSnapshot> { schedules ->
                RecurringCommitmentSnapshot.Verified(mapSchedulesToCommitmentsStrict(schedules))
            }
            .catch { emit(RecurringCommitmentSnapshot.Unavailable) }
}

internal fun mapSchedulesToCommitments(schedules: List<ExpenseSchedule>): List<RecurringCommitment> =
    schedules.mapNotNull { schedule ->
        val expense = schedule.expense
        if (expense.amount <= 0L || expense.day !in 1..31 || expense.categoryId <= 0L) {
            null
        } else {
            RecurringCommitment(
                id = schedule.id,
                name = expense.name,
                amount = expense.amount,
                dayOfMonth = expense.day,
                categoryId = expense.categoryId,
                nextDueMonth = schedule.month,
                pendingTransactionId = schedule.pendingId,
            )
        }
    }

internal fun mapSchedulesToCommitmentsStrict(schedules: List<ExpenseSchedule>): List<RecurringCommitment> =
    schedules.map { schedule ->
        val expense = schedule.expense
        check(expense.amount > 0L && expense.day in 1..31 && expense.categoryId > 0L) {
            "Invalid recurring schedule ${schedule.id}"
        }
        RecurringCommitment(
            id = schedule.id,
            name = expense.name,
            amount = expense.amount,
            dayOfMonth = expense.day,
            categoryId = expense.categoryId,
            nextDueMonth = schedule.month,
            pendingTransactionId = schedule.pendingId,
        )
    }
