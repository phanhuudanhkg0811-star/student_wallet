package com.example.student_wallet.feature.transaction.recurring

import com.example.student_wallet.core.domain.backup.RecurringBackupPort
import com.example.student_wallet.core.domain.backup.RecurringScheduleSnapshot

internal class RecurringBackupAdapter(
    private val store: RecurringStore,
) : RecurringBackupPort {

    override suspend fun exportSnapshot(): List<RecurringScheduleSnapshot> =
        store.exportAll().map { schedule ->
            RecurringScheduleSnapshot(
                id = schedule.id,
                name = schedule.expense.name,
                amount = schedule.expense.amount,
                dayOfMonth = schedule.expense.day,
                categoryId = schedule.expense.categoryId,
                paymentMethod = schedule.expense.payment,
                nextDueMonth = schedule.month,
            )
        }

    override suspend fun pauseWorker() {
        store.pauseScheduling()
    }

    override suspend fun replaceFromSnapshot(schedules: List<RecurringScheduleSnapshot>) {
        store.replaceAll(
            schedules.map { snapshot ->
                ExpenseSchedule(
                    id = snapshot.id,
                    expense = MonthlyExpense(
                        name = snapshot.name,
                        amount = snapshot.amount,
                        day = snapshot.dayOfMonth,
                        categoryId = snapshot.categoryId,
                        payment = snapshot.paymentMethod,
                    ),
                    month = snapshot.nextDueMonth,
                    pendingId = null,
                )
            },
        )
    }

    override suspend fun resumeWorker() {
        store.resumeScheduling()
    }
}
