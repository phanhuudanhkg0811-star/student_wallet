package com.example.student_wallet.core.domain.backup

interface RecurringBackupPort {
    suspend fun exportSnapshot(): List<RecurringScheduleSnapshot>
    suspend fun pauseWorker()
    suspend fun replaceFromSnapshot(schedules: List<RecurringScheduleSnapshot>)
    suspend fun resumeWorker()

    companion object {
        val NoOp: RecurringBackupPort = object : RecurringBackupPort {
            override suspend fun exportSnapshot(): List<RecurringScheduleSnapshot> = emptyList()
            override suspend fun pauseWorker() = Unit
            override suspend fun replaceFromSnapshot(schedules: List<RecurringScheduleSnapshot>) = Unit
            override suspend fun resumeWorker() = Unit
        }
    }
}
