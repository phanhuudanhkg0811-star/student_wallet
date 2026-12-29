package com.example.student_wallet.core.domain.backup

interface RecurringRestoreSession {
    /** Reads the exportable schedules under the recurring lock and propagates read failures. */
    suspend fun exportSnapshotLocked(): List<RecurringScheduleSnapshot>
    suspend fun captureLocalState(): String
    suspend fun restoreLocalState(state: String)
    suspend fun pauseWorker()
    suspend fun replaceFromSnapshot(schedules: List<RecurringScheduleSnapshot>)
    suspend fun resumeWorker()
}

interface RecurringBackupPort {
    suspend fun exportSnapshot(): List<RecurringScheduleSnapshot>
    suspend fun <T> withRestoreLock(block: suspend (RecurringRestoreSession) -> T): T
    suspend fun pauseWorker()
    suspend fun replaceFromSnapshot(schedules: List<RecurringScheduleSnapshot>)
    suspend fun resumeWorker()

    companion object {
        private const val EMPTY_LOCAL_STATE = """{"version":1,"entries":{}}"""

        private val NoOpRestoreSession: RecurringRestoreSession = object : RecurringRestoreSession {
            override suspend fun exportSnapshotLocked(): List<RecurringScheduleSnapshot> = emptyList()
            override suspend fun captureLocalState(): String = EMPTY_LOCAL_STATE
            override suspend fun restoreLocalState(state: String) = Unit
            override suspend fun pauseWorker() = Unit
            override suspend fun replaceFromSnapshot(schedules: List<RecurringScheduleSnapshot>) = Unit
            override suspend fun resumeWorker() = Unit
        }

        val NoOp: RecurringBackupPort = object : RecurringBackupPort {
            override suspend fun exportSnapshot(): List<RecurringScheduleSnapshot> = emptyList()
            override suspend fun <T> withRestoreLock(block: suspend (RecurringRestoreSession) -> T): T =
                block(NoOpRestoreSession)
            override suspend fun pauseWorker() = Unit
            override suspend fun replaceFromSnapshot(schedules: List<RecurringScheduleSnapshot>) = Unit
            override suspend fun resumeWorker() = Unit
        }
    }
}
