package com.example.student_wallet.feature.transaction.recurring

import com.example.student_wallet.core.domain.backup.RecurringBackupPort
import com.example.student_wallet.core.domain.backup.RecurringRestoreSession
import com.example.student_wallet.core.domain.backup.RecurringScheduleSnapshot

internal class RecurringBackupAdapter(
    private val store: RecurringStore,
) : RecurringBackupPort {

    private val lockedSession: RecurringRestoreSession = object : RecurringRestoreSession {
        override suspend fun exportSnapshotLocked(): List<RecurringScheduleSnapshot> =
            store.exportAllLocked().toSnapshots()

        override suspend fun captureLocalState(): String =
            RecurringLocalStateCodec.encode(store.readRawLocked())

        override suspend fun restoreLocalState(state: String) {
            store.writeRawLocked(RecurringLocalStateCodec.decode(state))
        }

        override suspend fun pauseWorker() {
            store.pauseSchedulingLocked()
        }

        override suspend fun replaceFromSnapshot(schedules: List<RecurringScheduleSnapshot>) {
            store.replaceAllLocked(schedules.toExpenseSchedules())
        }

        override suspend fun resumeWorker() {
            store.resumeSchedulingLocked()
        }
    }

    override suspend fun exportSnapshot(): List<RecurringScheduleSnapshot> =
        store.exportAll().toSnapshots()

    private fun List<ExpenseSchedule>.toSnapshots(): List<RecurringScheduleSnapshot> =
        map { schedule ->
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

    override suspend fun <T> withRestoreLock(block: suspend (RecurringRestoreSession) -> T): T =
        store.locked { block(lockedSession) }

    override suspend fun pauseWorker() {
        store.pauseScheduling()
    }

    override suspend fun replaceFromSnapshot(schedules: List<RecurringScheduleSnapshot>) {
        store.replaceAll(schedules.toExpenseSchedules())
    }

    override suspend fun resumeWorker() {
        store.resumeScheduling()
    }

    private fun List<RecurringScheduleSnapshot>.toExpenseSchedules(): List<ExpenseSchedule> =
        map { snapshot ->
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
        }
}
