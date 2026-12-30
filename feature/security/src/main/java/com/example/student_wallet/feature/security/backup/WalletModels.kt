package com.example.student_wallet.feature.security.backup

import com.example.student_wallet.core.domain.model.UserSettings
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

enum class WalletBackupErrorReason {
    INVALID_FORMAT,
    CORRUPTED_CHECKSUM,
    WRONG_PASSWORD,
    INCOMPATIBLE_DB_VERSION,
    DATABASE_CORRUPTED,
    IO_FAILURE,
    RECOVERY_NEEDED,
}

class WalletBackupException(
    val reason: WalletBackupErrorReason,
    override val message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

enum class BackupDestination {
    SAVE_TO_DEVICE,
    SHARE_FILE,
}

data class BackupStats(
    val transactionCount: Int,
    val categoryCount: Int,
    val receiptCount: Int,
)

data class BackupPreviewInfo(
    val fileName: String,
    val createdAtEpochMillis: Long,
    val dbVersion: Int,
    val transactionCount: Int,
    val categoryCount: Int,
    val receiptCount: Int,
    val checksumShortHex: String,
    val settings: UserSettings,
)

data class RestoreSummary(
    val transactionCount: Int,
    val categoryCount: Int,
    val receiptCount: Int,
)

internal enum class WalletRecoveryOutcome { PENDING, COMPLETE }

/** File-backed recovery state. A missing or unreadable outcome is conservatively pending. */
internal data class WalletRecoveryCopy(val recoveryDirectory: File) {
    val hasRecurringSnapshot: Boolean
        get() = File(recoveryDirectory, SNAPSHOT_V2_COMPLETE_MARKER).isFile

    val snapshotComplete: Boolean
        get() {
            val baseComplete = databaseSnapshot.isFile &&
                receiptsSnapshot.isDirectory &&
                settingsSnapshot.isFile
            if (!baseComplete) return false
            return when {
                hasRecurringSnapshot -> recurringSnapshot.isFile && recurringSnapshot.length() > 0L
                File(recoveryDirectory, SNAPSHOT_COMPLETE_MARKER).isFile -> true
                else -> false
            }
        }

    val databaseSnapshot: File get() = File(recoveryDirectory, DATABASE_SNAPSHOT)
    val receiptsSnapshot: File get() = File(recoveryDirectory, RECEIPTS_SNAPSHOT)
    val settingsSnapshot: File get() = File(recoveryDirectory, SETTINGS_SNAPSHOT)
    val recurringSnapshot: File get() = File(recoveryDirectory, RECURRING_SNAPSHOT)

    val recoveryOutcome: WalletRecoveryOutcome
        get() = runCatching {
            WalletRecoveryOutcome.valueOf(File(recoveryDirectory, OUTCOME_MARKER).readText())
        }.getOrDefault(WalletRecoveryOutcome.PENDING)

    fun updateOutcome(outcome: WalletRecoveryOutcome) {
        val temp = File(recoveryDirectory, "$OUTCOME_MARKER.tmp")
        val marker = File(recoveryDirectory, OUTCOME_MARKER)
        temp.writeText(outcome.name)
        try {
            try {
                Files.move(
                    temp.toPath(), marker.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temp.toPath(), marker.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (error: Exception) {
            temp.delete()
            throw java.io.IOException("Could not persist recovery outcome", error)
        }
    }

    companion object {
        const val DATABASE_SNAPSHOT = "rollback.db"
        const val RECEIPTS_SNAPSHOT = "receipts"
        const val SETTINGS_SNAPSHOT = "settings.properties"
        const val RECURRING_SNAPSHOT = "recurring_state.json"
        const val SNAPSHOT_COMPLETE_MARKER = "snapshot.complete"
        const val SNAPSHOT_V2_COMPLETE_MARKER = "snapshot_v2.complete"
        const val OUTCOME_MARKER = "recovery.outcome"
    }
}

internal class StagedRestoreSession(
    val stagingDir: File,
    val extracted: ExtractedBackupPayload,
    val preview: BackupPreviewInfo,
)
