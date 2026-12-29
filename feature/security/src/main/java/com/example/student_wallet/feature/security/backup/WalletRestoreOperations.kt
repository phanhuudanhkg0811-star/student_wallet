package com.example.student_wallet.feature.security.backup

/** Restore phases exposed only inside the security feature for deterministic failure testing. */
internal enum class WalletRestoreStep {
    SNAPSHOT,
    APPLY_DATABASE_AND_RECEIPTS,
    REVALIDATE_SCHEDULES,
    APPLY_SCHEDULES,
    ROLLBACK_DATABASE,
    ROLLBACK_RECEIPTS,
    ROLLBACK_SETTINGS,
    ROLLBACK_SCHEDULES,
    CLEANUP,
}

/** Decorates one restore phase; production delegates directly while tests can inject failures. */
internal interface WalletRestoreOperations {
    suspend fun run(step: WalletRestoreStep, operation: suspend () -> Unit)
}

internal object DirectWalletRestoreOperations : WalletRestoreOperations {
    override suspend fun run(step: WalletRestoreStep, operation: suspend () -> Unit) {
        operation()
    }
}
