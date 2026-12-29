package com.example.student_wallet.core.data.local

import android.content.Context
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class LedgerRecoveryPendingException : IOException("Wallet recovery is blocking ledger writes")

public class RecoveryLedgerGate internal constructor() {
    @Volatile
    private var recoveryInProgress = false

    @Volatile
    internal var pendingDirectory: File? = null

    internal fun beginRecovery() {
        recoveryInProgress = true
    }

    internal fun endRecovery() {
        recoveryInProgress = false
    }

    internal suspend fun requireWritesAllowed() {
        if (recoveryInProgress) throw LedgerRecoveryPendingException()
        val pending = pendingDirectory ?: return
        val blocked = withContext(Dispatchers.IO) {
            pending.exists() && readOutcome(pending) != Outcome.COMPLETE
        }
        if (recoveryInProgress || blocked) throw LedgerRecoveryPendingException()
    }

    public enum class Outcome { PENDING, COMPLETE }

    public companion object {
        public const val OUTCOME_MARKER = "recovery.outcome"

        public fun recoveryRoot(context: Context): File = File(context.filesDir, "restore_recovery")

        public fun pendingDirectory(context: Context): File = File(recoveryRoot(context), "pending")

        /** A missing or unreadable outcome in a published recovery copy is pending. */
        public fun readOutcome(directory: File): Outcome = runCatching {
            Outcome.valueOf(File(directory, OUTCOME_MARKER).readText())
        }.getOrDefault(Outcome.PENDING)
    }
}
