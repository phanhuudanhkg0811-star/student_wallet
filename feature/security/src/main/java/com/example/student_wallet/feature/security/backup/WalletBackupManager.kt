package com.example.student_wallet.feature.security.backup

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteStatement
import com.example.student_wallet.core.data.local.AppDatabase
import com.example.student_wallet.core.data.local.RecoveryLedgerGate
import com.example.student_wallet.core.domain.backup.RecurringBackupPort
import com.example.student_wallet.core.domain.backup.RecurringRestorePlan
import com.example.student_wallet.core.domain.backup.RecurringRestorePreview
import com.example.student_wallet.core.domain.backup.RecurringScheduleBackupCodec
import com.example.student_wallet.core.domain.backup.RecurringScheduleSnapshot
import com.example.student_wallet.core.domain.model.UserSettings
import com.example.student_wallet.core.domain.repository.SettingsRepository
import com.example.student_wallet.feature.security.widget.WalletWidgetUpdater
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.IOException
import java.io.OutputStream
import java.util.Properties
import java.util.UUID

interface WalletBackupCoordinator {
    suspend fun getCurrentBackupStats(): BackupStats
    suspend fun createBackupToStream(passphrase: String, outputStream: OutputStream)
    suspend fun createBackupCacheFile(passphrase: String, suggestedFileName: String): File
    suspend fun inspectBackupFile(
        fileName: String,
        passphrase: String,
        openInputStream: () -> InputStream?,
    ): BackupPreviewInfo

    suspend fun confirmStagedRestore(): RestoreSummary
    suspend fun hasPendingRecovery(): Boolean
    suspend fun retryPendingRecovery()
    fun discardStagedRestore()
}

internal fun resolveContainedChild(parentDir: File, childName: String): File? {
    if (childName.isBlank() || childName.contains('/') || childName.contains('\\') || childName.contains("..")) {
        return null
    }
    val canonicalParent = runCatching { parentDir.canonicalFile }.getOrNull() ?: return null
    val candidate = runCatching { File(canonicalParent, childName).canonicalFile }.getOrNull() ?: return null
    return candidate.takeIf { it.parentFile == canonicalParent }
}

internal fun isFileInsideDirectory(parentDir: File, candidate: File): Boolean {
    val canonicalParent = runCatching { parentDir.canonicalPath }.getOrNull() ?: return false
    val canonicalCandidate = runCatching { candidate.canonicalPath }.getOrNull() ?: return false
    val prefix = if (canonicalParent.endsWith(File.separator)) canonicalParent else "$canonicalParent${File.separator}"
    return canonicalCandidate.startsWith(prefix)
}

/**
 * Coordinates checkpointed SQLite snapshots, receipt image bundling, streaming AES-256-GCM v2
 * (and legacy v1 read) + SHA-256 `.wallet` creation, two-step decrypt/preview verification, and atomic live Room restoration.
 */
internal class AndroidWalletBackupManager(
    private val context: Context,
    private val appDatabase: AppDatabase,
    private val settingsRepository: SettingsRepository,
    private val walletCrypto: WalletCrypto = WalletCrypto(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val restoreOperations: WalletRestoreOperations = DirectWalletRestoreOperations,
    private val recurringBackupPort: RecurringBackupPort = RecurringBackupPort.NoOp,
    private val maxWalletFileBytes: Long = WalletCrypto.MAX_WALLET_FILE_BYTES,
) : WalletBackupCoordinator {

    @Volatile
    private var stagedSession: StagedRestoreSession? = null
    private val sessionLock = Any()
    private val restoreMutex = Mutex()

    override suspend fun getCurrentBackupStats(): BackupStats = withContext(ioDispatcher) {
        val db = appDatabase.openHelper.readableDatabase
        val txCount = queryTableRowCount(db, TABLE_TRANSACTIONS)
        val catCount = queryTableRowCount(db, TABLE_CATEGORIES)
        val receiptsCount = collectReceiptBackupEntries(db).size
        BackupStats(
            transactionCount = txCount,
            categoryCount = catCount,
            receiptCount = receiptsCount,
        )
    }

    override suspend fun createBackupToStream(passphrase: String, outputStream: OutputStream) {
        writeEncryptedWalletToStream(passphrase, outputStream)
    }

    override suspend fun createBackupCacheFile(
        passphrase: String,
        suggestedFileName: String,
    ): File {
        val (targetFile, partFile) = withContext(ioDispatcher) {
            val exportDir = File(context.cacheDir, CACHE_EXPORT_DIR).apply { mkdirs() }
            pruneOldCacheFiles(exportDir)
            val safeName = suggestedFileName
                .replace(Regex("[^a-zA-Z0-9._-]"), "_")
                .let { if (it.endsWith(".wallet")) it else "$it.wallet" }
            File(exportDir, safeName) to File(exportDir, "$safeName.${UUID.randomUUID()}.part")
        }
        try {
            withContext(ioDispatcher) {
                FileOutputStream(partFile).buffered().use { out ->
                    writeEncryptedWalletToStream(passphrase, out)
                }
                if (targetFile.exists() && !targetFile.delete()) {
                    throw IOException("Could not replace existing cache backup file")
                }
                if (!partFile.renameTo(targetFile)) {
                    partFile.copyTo(targetFile, overwrite = true)
                    partFile.delete()
                }
            }
            return targetFile
        } catch (error: Throwable) {
            partFile.delete()
            throw error
        }
    }

    override suspend fun inspectBackupFile(
        fileName: String,
        passphrase: String,
        openInputStream: () -> InputStream?,
    ): BackupPreviewInfo = restoreMutex.withLock {
        if (hasPendingRecoveryLocked()) {
            throw recoveryNeededException()
        }
        discardStagedRestore()
        withContext(ioDispatcher) {
            val stagingDir = File(context.cacheDir, "$STAGING_ROOT_DIR/${UUID.randomUUID()}").apply {
                mkdirs()
            }

            try {
                val tempWalletFile = File(stagingDir, ".incoming.wallet")
                openInputStream()?.use { input ->
                    copyStreamBoundedToFile(input, tempWalletFile, WalletCrypto.MAX_WALLET_FILE_BYTES)
                } ?: throw WalletBackupException(
                    WalletBackupErrorReason.IO_FAILURE,
                    "Không thể mở tệp .wallet đã chọn.",
                )

                val tempZipFile = File(stagingDir, ".decrypted.zip")
                val cryptoResult = FileOutputStream(tempZipFile).buffered().use { zipOut ->
                    walletCrypto.decryptStream(tempWalletFile, zipOut, passphrase)
                }
                tempWalletFile.delete()

                val extracted = tempZipFile.inputStream().buffered().use { zipIn ->
                    WalletBackupArchive.unpackFromStream(zipIn, stagingDir)
                }
                tempZipFile.delete()

                val currentDbVersion = appDatabase.openHelper.readableDatabase.version
                val verified = verifyStagedDatabase(
                    dbFile = extracted.dbFile,
                    currentDbVersion = currentDbVersion,
                    fallbackTxCount = extracted.manifestTransactionCount,
                    fallbackCatCount = extracted.manifestCategoryCount,
                    recurringSchedulesJson = extracted.recurringSchedulesJson,
                )

                val receiptCount = extracted.receiptsDir.listFiles()?.count { it.isFile }
                    ?: extracted.manifestReceiptCount

                val preview = BackupPreviewInfo(
                    fileName = fileName,
                    createdAtEpochMillis = extracted.createdAtEpochMillis,
                    dbVersion = verified.dbVersion,
                    transactionCount = verified.transactionCount,
                    categoryCount = verified.categoryCount,
                    receiptCount = receiptCount,
                    checksumShortHex = cryptoResult.outerSha256Hex.take(12),
                    settings = extracted.settings,
                    recurringPreview = verified.recurringPreview,
                )
                synchronized(sessionLock) {
                    stagedSession = StagedRestoreSession(
                        stagingDir = stagingDir,
                        extracted = extracted,
                        preview = preview,
                    )
                }
                preview
            } catch (e: Throwable) {
                stagingDir.deleteRecursively()
                throw e
            }
        }
    }

    override suspend fun confirmStagedRestore(): RestoreSummary {
        return restoreMutex.withLock { confirmStagedRestoreLocked() }
    }

    private suspend fun confirmStagedRestoreLocked(): RestoreSummary {
        val session = synchronized(sessionLock) {
            stagedSession.also { stagedSession = null }
        } ?: throw WalletBackupException(
            WalletBackupErrorReason.IO_FAILURE,
            "Phiên khôi phục đã hết hạn. Vui lòng chọn lại tệp .wallet.",
        )

        var preserveStagingForUpdatedReview = false
        return try {
            executeStagedRestore(session)
        } catch (error: WalletBackupException) {
            val updatedPreview = error.updatedPreview
            if (error.reason == WalletBackupErrorReason.PREVIEW_MISMATCH && updatedPreview != null) {
                synchronized(sessionLock) {
                    stagedSession = StagedRestoreSession(
                        stagingDir = session.stagingDir,
                        extracted = session.extracted,
                        preview = updatedPreview,
                    )
                }
                preserveStagingForUpdatedReview = true
            }
            throw error
        } finally {
            if (!preserveStagingForUpdatedReview) {
                session.stagingDir.deleteRecursively()
            }
        }
    }

    private suspend fun executeStagedRestore(session: StagedRestoreSession): RestoreSummary {
        if (session.preview.recurringPreview.isConfirmBlocked) {
            throw WalletBackupException(
                WalletBackupErrorReason.IO_FAILURE,
                "Dữ liệu lịch chi tiêu định kỳ trong bản sao lưu không hợp lệ.",
            )
        }
        val decodedSchedules = session.extracted.recurringSchedulesJson?.let { raw ->
            try {
                RecurringScheduleBackupCodec.decode(raw).getOrThrow()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                throw WalletBackupException(
                    WalletBackupErrorReason.IO_FAILURE,
                    "Dữ liệu lịch chi tiêu định kỳ trong bản sao lưu không hợp lệ.",
                    error,
                )
            }
        }
        if (decodedSchedules == null && !RecurringRestorePreview.matchesLiveOutcome(
                previewed = session.preview.recurringPreview,
                actual = RecurringRestorePreview.Retain,
            )
        ) {
            throw WalletBackupException(
                reason = WalletBackupErrorReason.PREVIEW_MISMATCH,
                message = PREVIEW_MISMATCH_ERROR,
                updatedPreview = session.preview.copy(recurringPreview = RecurringRestorePreview.Retain),
            )
        }
        val previousSettings = settingsRepository.observeSettings().first()
        val recoveryRoot = RecoveryLedgerGate.recoveryRoot(context)
        val pendingRecoveryDir = RecoveryLedgerGate.pendingDirectory(context)
        if (pendingRecoveryDir.exists()) throw recoveryNeededException()
        if (!recoveryRoot.mkdirs() && !recoveryRoot.isDirectory) {
            throw WalletBackupException(WalletBackupErrorReason.IO_FAILURE, "Không thể tạo vùng phục hồi an toàn.")
        }
        val snapshotDir = File(recoveryRoot, ".snapshot-${UUID.randomUUID()}")
        val snapshot = WalletRecoveryCopy(snapshotDir)
        val rollbackDbFile = snapshot.databaseSnapshot
        val rollbackReceiptsDir = snapshot.receiptsSnapshot
        val settingsFile = snapshot.settingsSnapshot
        val targetReceiptsDir = File(context.filesDir, RECEIPTS_DIR_NAME)

        return recurringBackupPort.withRestoreLock { recurring ->
            if (pendingRecoveryDir.exists()) throw recoveryNeededException()
            try {
                recurring.pauseWorker()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                throw WalletBackupException(
                    WalletBackupErrorReason.IO_FAILURE,
                    "Không thể tạm dừng lịch chi tiêu định kỳ. Ví chưa được thay đổi.",
                    error,
                )
            }

            var recoveryBarrierStarted = false
            try {
                try {
                    if (!snapshotDir.mkdirs()) throw IOException("Could not create recovery snapshot directory")
                    appDatabase.beginLedgerRecoveryBarrier()
                    recoveryBarrierStarted = true
                    restoreOperations.run(WalletRestoreStep.SNAPSHOT) {
                        withContext(ioDispatcher) {
                            val writableDb = appDatabase.openHelper.writableDatabase
                            writableDb.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }
                            if (!rollbackReceiptsDir.mkdirs() && !rollbackReceiptsDir.isDirectory) {
                                throw IOException("Could not create recovery receipt directory")
                            }
                            val liveDbFile = context.getDatabasePath(DATABASE_NAME)
                            if (!liveDbFile.isFile) {
                                throw WalletBackupException(
                                    WalletBackupErrorReason.IO_FAILURE,
                                    "Không thể tạo bản phục hồi trước khi khôi phục.",
                                )
                            }
                            copyCleanDatabaseSnapshot(liveDbFile, rollbackDbFile)
                            if (targetReceiptsDir.isDirectory) {
                                copyDirectoryContents(targetReceiptsDir, rollbackReceiptsDir)
                            }
                            writeSettingsSnapshot(settingsFile, previousSettings)
                            val rawRecurringState = recurring.captureLocalState()
                            validateRecurringLocalState(rawRecurringState)
                            snapshot.recurringSnapshot.writeBytes(rawRecurringState.toByteArray(Charsets.UTF_8))
                            val verifiedRecurringState = snapshot.recurringSnapshot.readText(Charsets.UTF_8)
                            if (verifiedRecurringState != rawRecurringState) {
                                throw IOException("Recurring local state snapshot verification failed")
                            }
                            snapshot.updateOutcome(WalletRecoveryOutcome.PENDING)
                            File(snapshotDir, WalletRecoveryCopy.SNAPSHOT_V2_COMPLETE_MARKER).writeText("complete")
                        }
                    }
                    if (!snapshot.snapshotComplete) {
                        throw WalletBackupException(
                            WalletBackupErrorReason.IO_FAILURE,
                            "Không thể tạo bản phục hồi trước khi khôi phục.",
                        )
                    }
                    if (!snapshotDir.renameTo(pendingRecoveryDir)) {
                        throw WalletBackupException(
                            WalletBackupErrorReason.IO_FAILURE,
                            "Không thể giữ bản phục hồi trước khi khôi phục.",
                        )
                    }
                } catch (error: Throwable) {
                    snapshotDir.deleteRecursively()
                    withContext(NonCancellable) {
                        runCatching { recurring.resumeWorker() }
                            .onFailure { resumeError -> error.addSuppressed(resumeError) }
                    }
                    if (error is CancellationException) throw error
                    if (error is WalletBackupException) throw error
                    throw WalletBackupException(
                        WalletBackupErrorReason.IO_FAILURE,
                        "Không thể tạo bản phục hồi. Ví chưa được thay đổi.",
                        error,
                    )
                }

                val recoveryCopy = WalletRecoveryCopy(pendingRecoveryDir)
                val pendingDbFile = recoveryCopy.databaseSnapshot
                val pendingReceiptsDir = recoveryCopy.receiptsSnapshot
                try {
                    restoreOperations.run(WalletRestoreStep.APPLY_DATABASE_AND_RECEIPTS) {
                        withContext(ioDispatcher) {
                            val writableDb = appDatabase.openHelper.writableDatabase
                            replaceDatabaseFromFile(writableDb, session.extracted.dbFile)
                            restoreReceiptFilesAndPaths(
                                writableDb = writableDb,
                                stagedReceiptsDir = session.extracted.receiptsDir,
                                targetReceiptsDir = targetReceiptsDir,
                                receiptMap = session.extracted.receiptEntryByOriginalPath,
                            )
                        }
                    }

                    val validatedPlan: RecurringRestorePlan?
                    val appliedRecurringPreview: RecurringRestorePreview
                    if (decodedSchedules != null) {
                        var computedPlan: RecurringRestorePlan? = null
                        restoreOperations.run(WalletRestoreStep.REVALIDATE_SCHEDULES) {
                            val expenseCategoryIds = withContext(ioDispatcher) {
                                queryLiveExpenseCategoryIds(appDatabase.openHelper.readableDatabase)
                            }
                            computedPlan = RecurringScheduleBackupCodec.reconcileAgainstCategories(
                                decodedSchedules,
                                expenseCategoryIds,
                            )
                        }
                        val plan = requireNotNull(computedPlan)
                        val actualPreview = RecurringRestorePreview.fromRestorePlan(plan)
                        if (!RecurringRestorePreview.matchesLiveOutcome(
                                previewed = session.preview.recurringPreview,
                                actual = actualPreview,
                            )
                        ) {
                            throw WalletBackupException(
                                reason = WalletBackupErrorReason.PREVIEW_MISMATCH,
                                message = PREVIEW_MISMATCH_ERROR,
                                updatedPreview = session.preview.copy(recurringPreview = actualPreview),
                            )
                        }
                        validatedPlan = plan
                        appliedRecurringPreview = actualPreview
                    } else {
                        validatedPlan = null
                        appliedRecurringPreview = RecurringRestorePreview.Retain
                    }

                    settingsRepository.setThemeMode(session.extracted.settings.themeMode)
                    settingsRepository.setCurrency(session.extracted.settings.currency)
                    settingsRepository.setDynamicColor(session.extracted.settings.dynamicColor)
                    settingsRepository.setLanguage(session.extracted.settings.language)
                    if (validatedPlan != null) {
                        restoreOperations.run(WalletRestoreStep.APPLY_SCHEDULES) {
                            recurring.replaceFromSnapshot(validatedPlan.validSchedules)
                        }
                    }
                    recurring.resumeWorker()
                    appDatabase.invalidationTracker.refreshAsync()
                    WalletWidgetUpdater.refreshAll(context)
                    recoveryCopy.updateOutcome(WalletRecoveryOutcome.COMPLETE)
                    cleanupCompletedRecoveryCopy(recoveryCopy)

                    RestoreSummary(
                        transactionCount = session.preview.transactionCount,
                        categoryCount = session.preview.categoryCount,
                        receiptCount = session.preview.receiptCount,
                        recurringPreview = appliedRecurringPreview,
                    )
                } catch (restoreError: Throwable) {
                    if (recoveryCopy.recoveryOutcome == WalletRecoveryOutcome.COMPLETE) {
                        if (restoreError is CancellationException) throw restoreError
                        throw WalletBackupException(
                            WalletBackupErrorReason.IO_FAILURE,
                            "Ví đã được khôi phục. Có thể thử lại thao tác dọn bản phục hồi.",
                            restoreError,
                        )
                    }
                    val rollbackFailures = mutableListOf<Throwable>()
                    withContext(NonCancellable) {
                        runCatching {
                            restoreOperations.run(WalletRestoreStep.ROLLBACK_DATABASE) {
                                withContext(ioDispatcher) {
                                    replaceDatabaseFromFile(appDatabase.openHelper.writableDatabase, pendingDbFile)
                                }
                            }
                        }.onFailure(rollbackFailures::add)
                        runCatching {
                            restoreOperations.run(WalletRestoreStep.ROLLBACK_RECEIPTS) {
                                withContext(ioDispatcher) {
                                    if (targetReceiptsDir.exists()) targetReceiptsDir.deleteRecursively()
                                    targetReceiptsDir.mkdirs()
                                    copyDirectoryContents(pendingReceiptsDir, targetReceiptsDir)
                                }
                            }
                        }.onFailure(rollbackFailures::add)
                        runCatching {
                            restoreOperations.run(WalletRestoreStep.ROLLBACK_SETTINGS) {
                                restoreSettingsSnapshot(recoveryCopy.settingsSnapshot)
                            }
                        }.onFailure(rollbackFailures::add)
                        if (recoveryCopy.hasRecurringSnapshot) {
                            runCatching {
                                restoreOperations.run(WalletRestoreStep.ROLLBACK_SCHEDULES) {
                                    val rawState = withContext(ioDispatcher) {
                                        recoveryCopy.recurringSnapshot.readText(Charsets.UTF_8)
                                    }
                                    validateRecurringLocalState(rawState)
                                    recurring.restoreLocalState(rawState)
                                }
                            }.onFailure(rollbackFailures::add)
                        }
                        if (rollbackFailures.isEmpty()) {
                            runCatching {
                                recurring.resumeWorker()
                            }.onFailure(rollbackFailures::add)
                        }
                    }
                    appDatabase.invalidationTracker.refreshAsync()
                    if (rollbackFailures.isEmpty()) {
                        try {
                            recoveryCopy.updateOutcome(WalletRecoveryOutcome.COMPLETE)
                        } catch (error: Throwable) {
                            rollbackFailures += error
                        }
                        if (rollbackFailures.isEmpty()) {
                            try {
                                cleanupRecoveryCopy(recoveryCopy)
                            } catch (error: Throwable) {
                                rollbackFailures += error
                            }
                        }
                    }
                    if (rollbackFailures.isEmpty()) {
                        if (restoreError is CancellationException) throw restoreError
                        if (restoreError is WalletBackupException) throw restoreError
                        throw WalletBackupException(
                            WalletBackupErrorReason.IO_FAILURE,
                            "Khôi phục thất bại. Dữ liệu trước đó đã được khôi phục.",
                            restoreError,
                        )
                    }
                    if (restoreError is CancellationException) throw restoreError
                    throw WalletBackupException(
                        WalletBackupErrorReason.RECOVERY_NEEDED,
                        "Khôi phục chưa hoàn tất. Bản phục hồi được giữ trong ứng dụng; thử khôi phục lại.",
                        rollbackFailures.first(),
                    )
                }
            } finally {
                if (recoveryBarrierStarted) {
                    appDatabase.endLedgerRecoveryBarrier()
                }
            }
        }
    }

    private fun validateRecurringLocalState(raw: String) {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) {
            throw IOException("Recurring local state must be a JSON object")
        }
    }

    override suspend fun hasPendingRecovery(): Boolean = restoreMutex.withLock { hasPendingRecoveryLocked() }

    private suspend fun hasPendingRecoveryLocked(): Boolean = withContext(ioDispatcher) {
        val pending = RecoveryLedgerGate.pendingDirectory(context)
        if (!pending.exists()) return@withContext false
        val copy = WalletRecoveryCopy(pending)
        if (copy.recoveryOutcome == WalletRecoveryOutcome.COMPLETE) {
            cleanupCompletedRecoveryCopy(copy)
        }
        pending.exists()
    }

    override suspend fun retryPendingRecovery() {
        restoreMutex.withLock {
            recurringBackupPort.withRestoreLock { recurring ->
                val pending = RecoveryLedgerGate.pendingDirectory(context)
                val copy = WalletRecoveryCopy(pending)
                if (!pending.isDirectory) throw recoveryNeededException()

                var recoveryBarrierStarted = false
                try {
                    if (copy.recoveryOutcome == WalletRecoveryOutcome.COMPLETE) {
                        cleanupRecoveryCopy(copy)
                        return@withRestoreLock
                    }
                    if (!copy.snapshotComplete) throw recoveryNeededException()
                    recurring.pauseWorker()
                    appDatabase.beginLedgerRecoveryBarrier()
                    recoveryBarrierStarted = true
                    restoreOperations.run(WalletRestoreStep.ROLLBACK_DATABASE) {
                        withContext(ioDispatcher) {
                            replaceDatabaseFromFile(appDatabase.openHelper.writableDatabase, copy.databaseSnapshot)
                        }
                    }
                    restoreOperations.run(WalletRestoreStep.ROLLBACK_RECEIPTS) {
                        withContext(ioDispatcher) {
                            val target = File(context.filesDir, RECEIPTS_DIR_NAME)
                            if (target.exists()) target.deleteRecursively()
                            target.mkdirs()
                            copyDirectoryContents(copy.receiptsSnapshot, target)
                        }
                    }
                    restoreOperations.run(WalletRestoreStep.ROLLBACK_SETTINGS) {
                        restoreSettingsSnapshot(copy.settingsSnapshot)
                    }
                    if (copy.hasRecurringSnapshot) {
                        restoreOperations.run(WalletRestoreStep.ROLLBACK_SCHEDULES) {
                            val rawState = withContext(ioDispatcher) {
                                copy.recurringSnapshot.readText(Charsets.UTF_8)
                            }
                            validateRecurringLocalState(rawState)
                            recurring.restoreLocalState(rawState)
                        }
                    }
                    recurring.resumeWorker()
                    appDatabase.invalidationTracker.refreshAsync()
                    WalletWidgetUpdater.refreshAll(context)
                    copy.updateOutcome(WalletRecoveryOutcome.COMPLETE)
                    cleanupRecoveryCopy(copy)
                } catch (error: Throwable) {
                    if (error is CancellationException) throw error
                    throw WalletBackupException(
                        WalletBackupErrorReason.RECOVERY_NEEDED,
                        "Khôi phục vẫn chưa hoàn tất. Bản phục hồi được giữ để thử lại.",
                        error,
                    )
                } finally {
                    if (recoveryBarrierStarted) {
                        appDatabase.endLedgerRecoveryBarrier()
                    }
                }
            }
        }
    }

    private fun recoveryNeededException() = WalletBackupException(
        WalletBackupErrorReason.RECOVERY_NEEDED,
        "Cần khôi phục ví trước khi bắt đầu thao tác khôi phục khác.",
    )

    private suspend fun cleanupRecoveryCopy(copy: WalletRecoveryCopy) {
        restoreOperations.run(WalletRestoreStep.CLEANUP) {
            withContext(ioDispatcher) {
                if (copy.recoveryDirectory.exists() && !copy.recoveryDirectory.deleteRecursively()) {
                    throw IOException("Could not remove completed recovery copy")
                }
            }
        }
    }

    private suspend fun cleanupCompletedRecoveryCopy(copy: WalletRecoveryCopy) {
        try {
            cleanupRecoveryCopy(copy)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // The COMPLETE marker makes a later query/retry safe: it only repeats cleanup.
        }
    }

    private fun writeSettingsSnapshot(file: File, settings: UserSettings) {
        file.outputStream().use { output ->
            Properties().apply {
                setProperty("themeMode", settings.themeMode.name)
                setProperty("currency", settings.currency.name)
                setProperty("dynamicColor", settings.dynamicColor.toString())
                setProperty("language", settings.language.name)
            }.store(output, null)
        }
    }

    private suspend fun restoreSettingsSnapshot(file: File) {
        val properties = Properties().apply { file.inputStream().use(::load) }
        settingsRepository.setThemeMode(
            com.example.student_wallet.core.domain.model.ThemeMode.valueOf(properties.getProperty("themeMode")),
        )
        settingsRepository.setCurrency(
            com.example.student_wallet.core.domain.model.CurrencyOption.valueOf(properties.getProperty("currency")),
        )
        settingsRepository.setDynamicColor(properties.getProperty("dynamicColor").toBooleanStrict())
        settingsRepository.setLanguage(
            com.example.student_wallet.core.domain.model.AppLanguage.fromStorageName(
                properties.getProperty("language"),
            ),
        )
    }

    override fun discardStagedRestore() {
        val current = synchronized(sessionLock) {
            stagedSession.also { stagedSession = null }
        } ?: return
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + ioDispatcher).launch {
            runCatching { current.stagingDir.deleteRecursively() }
        }
    }

    private suspend fun writeEncryptedWalletToStream(passphrase: String, outputStream: OutputStream) {
        val settings = settingsRepository.observeSettings().first()
        withContext(ioDispatcher) {
            val tempDir = File(context.cacheDir, "$BACKUP_STAGING_DIR/${UUID.randomUUID()}").apply {
                mkdirs()
            }
            try {
                val snapshotDbFile = File(tempDir, DATABASE_NAME)
                // Match restore's lock order so recurring posting cannot span the two reads.
                val snapshot = restoreMutex.withLock {
                    recurringBackupPort.withRestoreLock { recurring ->
                        val writableDb = appDatabase.openHelper.writableDatabase
                        writableDb.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }

                        val dbFile = context.getDatabasePath(DATABASE_NAME)
                        if (!dbFile.isFile) {
                            throw WalletBackupException(
                                WalletBackupErrorReason.IO_FAILURE,
                                "Không tìm thấy tệp cơ sở dữ liệu để sao lưu.",
                            )
                        }

                        val txCount = queryTableRowCount(writableDb, TABLE_TRANSACTIONS)
                        val catCount = queryTableRowCount(writableDb, TABLE_CATEGORIES)
                        val receiptEntries = collectReceiptBackupEntries(writableDb)
                        copyCleanDatabaseSnapshot(dbFile, snapshotDbFile)

                        BackupSnapshotMetadata(
                            dbVersion = writableDb.version,
                            transactionCount = txCount,
                            categoryCount = catCount,
                            receiptEntries = receiptEntries,
                            recurringSchedules = recurring.exportSnapshotLocked(),
                        )
                    }
                }
                val recurringJson = if (snapshot.recurringSchedules.isNotEmpty()) {
                    RecurringScheduleBackupCodec.encode(snapshot.recurringSchedules)
                } else {
                    null
                }
                val tempZipFile = File(tempDir, "payload.zip")
                FileOutputStream(tempZipFile).buffered().use { zipOut ->
                    WalletBackupArchive.packToStream(
                        dbFile = snapshotDbFile,
                        dbVersion = snapshot.dbVersion,
                        createdAtEpochMillis = System.currentTimeMillis(),
                        transactionCount = snapshot.transactionCount,
                        categoryCount = snapshot.categoryCount,
                        settings = settings,
                        receiptEntries = snapshot.receiptEntries,
                        output = zipOut,
                        recurringSchedulesJson = recurringJson,
                    )
                }

                val boundedOutput = BackupSizeLimitOutputStream(outputStream, maxWalletFileBytes, WALLET_SIZE_ERROR)
                tempZipFile.inputStream().buffered().use { zipIn ->
                    walletCrypto.encryptStream(zipIn, boundedOutput, passphrase)
                }
                boundedOutput.flush()
            } finally {
                tempDir.deleteRecursively()
            }
        }
    }

    private data class BackupSnapshotMetadata(
        val dbVersion: Int,
        val transactionCount: Int,
        val categoryCount: Int,
        val receiptEntries: List<ReceiptBackupEntry>,
        val recurringSchedules: List<RecurringScheduleSnapshot>,
    )

    private fun copyCleanDatabaseSnapshot(liveDbFile: File, targetFile: File) {
        val walFile = File("${liveDbFile.path}-wal")
        val shmFile = File("${liveDbFile.path}-shm")
        if (!walFile.isFile || walFile.length() == 0L) {
            liveDbFile.copyTo(targetFile, overwrite = true)
            return
        }

        val tempDir = File(context.cacheDir, "$BACKUP_STAGING_DIR/${UUID.randomUUID()}").apply {
            mkdirs()
        }
        try {
            val copyDb = File(tempDir, DATABASE_NAME)
            consolidateWalIntoCopy(liveDbFile, walFile, shmFile, copyDb)
            copyDb.copyTo(targetFile, overwrite = true)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private fun consolidateWalIntoCopy(
        liveDbFile: File,
        walFile: File,
        shmFile: File,
        copyDb: File,
    ) {
        // If a UI Flow reader kept frames in -wal during checkpoint, consolidate an isolated copy.
        liveDbFile.copyTo(copyDb, overwrite = true)
        walFile.copyTo(File("${copyDb.path}-wal"), overwrite = true)
        if (shmFile.isFile) {
            shmFile.copyTo(File("${copyDb.path}-shm"), overwrite = true)
        }
        SQLiteDatabase.openDatabase(copyDb.absolutePath, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.rawQuery("PRAGMA journal_mode = DELETE", null).use { it.moveToFirst() }
        }
    }

    private data class VerifiedStagedDatabase(
        val dbVersion: Int,
        val transactionCount: Int,
        val categoryCount: Int,
        val recurringPreview: RecurringRestorePreview,
    )

    private fun verifyStagedDatabase(
        dbFile: File,
        currentDbVersion: Int,
        fallbackTxCount: Int,
        fallbackCatCount: Int,
        recurringSchedulesJson: String?,
    ): VerifiedStagedDatabase {
        val sqliteDb = runCatching {
            SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        }.getOrElse { error ->
            throw WalletBackupException(
                WalletBackupErrorReason.DATABASE_CORRUPTED,
                "Không thể mở cơ sở dữ liệu bên trong bản sao lưu.",
                error,
            )
        }

        return sqliteDb.use { db ->
            val quickCheck = db.rawQuery("PRAGMA quick_check", null).use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
            if (!quickCheck.equals("ok", ignoreCase = true)) {
                throw WalletBackupException(
                    WalletBackupErrorReason.DATABASE_CORRUPTED,
                    "Cơ sở dữ liệu trong bản sao lưu bị hỏng ($quickCheck).",
                )
            }

            val stagedVersion = db.version
            if (stagedVersion > currentDbVersion) {
                throw WalletBackupException(
                    WalletBackupErrorReason.INCOMPATIBLE_DB_VERSION,
                    "Bản sao lưu được tạo từ phiên bản app mới hơn (DB v$stagedVersion > v$currentDbVersion). Vui lòng cập nhật app trước khi khôi phục.",
                )
            }

            val txCount = querySqliteTableRowCount(db, TABLE_TRANSACTIONS)
            val catCount = querySqliteTableRowCount(db, TABLE_CATEGORIES)
            if (txCount == null && catCount == null) {
                throw WalletBackupException(
                    WalletBackupErrorReason.DATABASE_CORRUPTED,
                    "Tệp .wallet không chứa bảng dữ liệu hợp lệ của StudentWallet.",
                )
            }
            val recurringPreview = RecurringRestorePreview.compute(
                recurringSchedulesJson = recurringSchedulesJson,
                readStagedExpenseCategoryIds = { querySqliteExpenseCategoryIds(db) },
            )
            VerifiedStagedDatabase(
                dbVersion = stagedVersion,
                transactionCount = txCount ?: fallbackTxCount,
                categoryCount = catCount ?: fallbackCatCount,
                recurringPreview = recurringPreview,
            )
        }
    }

    private fun querySqliteExpenseCategoryIds(db: SQLiteDatabase): Set<Long>? {
        if (!hasSqliteTable(db, TABLE_CATEGORIES)) return null
        val columns = listSqliteTableColumns(db, TABLE_CATEGORIES)
        if ("id" !in columns || "type" !in columns) return null
        return runCatching {
            db.rawQuery("SELECT id FROM \"$TABLE_CATEGORIES\" WHERE type = 'EXPENSE'", null).use { cursor ->
                buildSet {
                    while (cursor.moveToNext()) {
                        if (!cursor.isNull(0)) {
                            add(cursor.getLong(0))
                        }
                    }
                }
            }
        }.getOrNull()
    }

    private fun queryLiveExpenseCategoryIds(db: SupportSQLiteDatabase): Set<Long> =
        db.query("SELECT id FROM \"$TABLE_CATEGORIES\" WHERE type = 'EXPENSE'").use { cursor ->
            buildSet {
                while (cursor.moveToNext()) {
                    if (!cursor.isNull(0)) {
                        add(cursor.getLong(0))
                    }
                }
            }
        }

    private fun replaceDatabaseFromFile(
        writableDb: SupportSQLiteDatabase,
        sourceDbFile: File,
    ) {
        val sourceDb = SQLiteDatabase.openDatabase(
            sourceDbFile.absolutePath,
            null,
            SQLiteDatabase.OPEN_READONLY,
        )
        sourceDb.use { backupDb ->
            val mainTables = listRestoreUserTables(writableDb)
            val backupTables = listSqliteRestoreUserTables(backupDb).toSet()
            val commonTables = mainTables.filter { it in backupTables }

            runCatching { writableDb.setForeignKeyConstraintsEnabled(false) }
            try {
                writableDb.beginTransaction()
                try {
                    // Replace-All clears all current user tables first so future modules never retain orphan FKs.
                    mainTables.forEach { table ->
                        writableDb.execSQL("DELETE FROM \"$table\"")
                    }

                    commonTables.forEach { table ->
                        val mainCols = listTableColumns(writableDb, table)
                        val backupCols = listSqliteTableColumns(backupDb, table).toSet()
                        val commonCols = mainCols.filter { it in backupCols }
                        if (commonCols.isNotEmpty()) {
                            copyTableRows(
                                sourceDb = backupDb,
                                targetDb = writableDb,
                                tableName = table,
                                columns = commonCols,
                            )
                        }
                    }

                    if (hasTable(writableDb, "sqlite_sequence") &&
                        hasSqliteTable(backupDb, "sqlite_sequence")
                    ) {
                        writableDb.execSQL("DELETE FROM sqlite_sequence")
                        val commonSet = commonTables.toSet()
                        writableDb.compileStatement(
                            "INSERT INTO sqlite_sequence(name, seq) VALUES (?, ?)",
                        ).use { seqStmt ->
                            backupDb.rawQuery("SELECT name, seq FROM sqlite_sequence", null).use { cursor ->
                                while (cursor.moveToNext()) {
                                    val name = cursor.getString(0) ?: continue
                                    if (name in commonSet) {
                                        seqStmt.clearBindings()
                                        seqStmt.bindString(1, name)
                                        seqStmt.bindLong(2, cursor.getLong(1))
                                        seqStmt.executeInsert()
                                    }
                                }
                            }
                        }
                    }

                    writableDb.setTransactionSuccessful()
                } finally {
                    writableDb.endTransaction()
                }
            } finally {
                runCatching { writableDb.setForeignKeyConstraintsEnabled(true) }
            }
        }
    }

    private fun copyTableRows(
        sourceDb: SQLiteDatabase,
        targetDb: SupportSQLiteDatabase,
        tableName: String,
        columns: List<String>,
    ) {
        val colsSql = columns.joinToString(",") { "\"$it\"" }
        val placeholders = columns.joinToString(",") { "?" }
        val insertSql = "INSERT INTO \"$tableName\" ($colsSql) VALUES ($placeholders)"

        targetDb.compileStatement(insertSql).use { stmt ->
            sourceDb.rawQuery("SELECT $colsSql FROM \"$tableName\"", null).use { cursor ->
                while (cursor.moveToNext()) {
                    stmt.clearBindings()
                    for (idx in columns.indices) {
                        bindCursorColumn(stmt = stmt, bindIndex = idx + 1, cursor = cursor, columnIndex = idx)
                    }
                    stmt.executeInsert()
                }
            }
        }
    }

    private fun bindCursorColumn(
        stmt: SupportSQLiteStatement,
        bindIndex: Int,
        cursor: Cursor,
        columnIndex: Int,
    ) {
        when (cursor.getType(columnIndex)) {
            Cursor.FIELD_TYPE_NULL -> stmt.bindNull(bindIndex)
            Cursor.FIELD_TYPE_INTEGER -> stmt.bindLong(bindIndex, cursor.getLong(columnIndex))
            Cursor.FIELD_TYPE_FLOAT -> stmt.bindDouble(bindIndex, cursor.getDouble(columnIndex))
            Cursor.FIELD_TYPE_STRING -> stmt.bindString(bindIndex, cursor.getString(columnIndex))
            Cursor.FIELD_TYPE_BLOB -> stmt.bindBlob(bindIndex, cursor.getBlob(columnIndex))
            else -> stmt.bindNull(bindIndex)
        }
    }

    private fun restoreReceiptFilesAndPaths(
        writableDb: SupportSQLiteDatabase,
        stagedReceiptsDir: File,
        targetReceiptsDir: File,
        receiptMap: Map<String, String>,
    ) {
        if (targetReceiptsDir.isDirectory) {
            targetReceiptsDir.deleteRecursively()
        }
        targetReceiptsDir.mkdirs()
        if (stagedReceiptsDir.isDirectory) {
            copyDirectoryContents(stagedReceiptsDir, targetReceiptsDir)
        }

        if (!hasTable(writableDb, TABLE_TRANSACTIONS)) return
        val columns = listTableColumns(writableDb, TABLE_TRANSACTIONS)
        if ("receiptImagePath" !in columns) return

        writableDb.beginTransaction()
        try {
            receiptMap.forEach { (originalPath, archiveName) ->
                val resolvedFile = resolveContainedChild(targetReceiptsDir, archiveName) ?: return@forEach
                if (resolvedFile.isFile) {
                    writableDb.execSQL(
                        "UPDATE $TABLE_TRANSACTIONS SET receiptImagePath = ? WHERE receiptImagePath = ?",
                        arrayOf<Any>(resolvedFile.absolutePath, originalPath),
                    )
                }
            }

            // Fallback remapping by filename if a restored path pointed to a previous sandbox path.
            val pathsToRemap = mutableListOf<Pair<String, String>>()
            writableDb.query(
                "SELECT DISTINCT receiptImagePath FROM $TABLE_TRANSACTIONS " +
                    "WHERE receiptImagePath IS NOT NULL AND receiptImagePath != ''",
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    val existingPath = cursor.getString(0) ?: continue
                    if (!File(existingPath).isFile) {
                        val candidate = resolveContainedChild(targetReceiptsDir, File(existingPath).name) ?: continue
                        if (candidate.isFile) {
                            pathsToRemap += existingPath to candidate.absolutePath
                        }
                    }
                }
            }
            pathsToRemap.forEach { (oldPath, newPath) ->
                writableDb.execSQL(
                    "UPDATE $TABLE_TRANSACTIONS SET receiptImagePath = ? WHERE receiptImagePath = ?",
                    arrayOf<Any>(newPath, oldPath),
                )
            }

            writableDb.setTransactionSuccessful()
        } finally {
            writableDb.endTransaction()
        }
    }

    private fun collectReceiptBackupEntries(db: SupportSQLiteDatabase): List<ReceiptBackupEntry> {
        val entries = mutableListOf<ReceiptBackupEntry>()
        val seenCanonicalPaths = HashSet<String>()
        val usedArchiveNames = HashSet<String>()
        val receiptsDir = File(context.filesDir, RECEIPTS_DIR_NAME)

        fun addFile(originalPath: String, file: File) {
            if (!isFileInsideDirectory(receiptsDir, file)) return
            if (!file.isFile || !file.canRead()) return
            val canonical = runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)
            if (!seenCanonicalPaths.add(canonical)) return
            val baseName = file.name.ifBlank { "receipt_${entries.size + 1}.jpg" }
                .replace(Regex("[^a-zA-Z0-9._-]"), "_")
            var uniqueName = baseName
            var suffix = 1
            while (!usedArchiveNames.add(uniqueName)) {
                uniqueName = "${suffix++}_$baseName"
            }
            entries += ReceiptBackupEntry(
                archiveEntryName = uniqueName,
                originalPath = originalPath,
                sourceFile = file,
            )
        }

        if (hasTable(db, TABLE_TRANSACTIONS)) {
            val columns = listTableColumns(db, TABLE_TRANSACTIONS)
            if ("receiptImagePath" in columns) {
                db.query(
                    "SELECT DISTINCT receiptImagePath FROM $TABLE_TRANSACTIONS " +
                        "WHERE receiptImagePath IS NOT NULL AND receiptImagePath != ''",
                ).use { cursor ->
                    while (cursor.moveToNext()) {
                        val path = cursor.getString(0) ?: continue
                        addFile(originalPath = path, file = File(path))
                    }
                }
            }
        }

        if (receiptsDir.isDirectory) {
            receiptsDir.listFiles()?.forEach { file ->
                if (file.isFile) {
                    addFile(originalPath = file.absolutePath, file = file)
                }
            }
        }
        return entries
    }

    private fun listRestoreUserTables(db: SupportSQLiteDatabase): List<String> =
        db.query("SELECT name, sql FROM sqlite_master WHERE type = 'table'").use(::extractRestoreTables)

    private fun listSqliteRestoreUserTables(db: SQLiteDatabase): List<String> =
        db.rawQuery("SELECT name, sql FROM sqlite_master WHERE type = 'table'", null).use(::extractRestoreTables)

    private fun extractRestoreTables(cursor: Cursor): List<String> {
        val ftsVirtualTables = mutableSetOf<String>()
        val allTables = mutableListOf<String>()
        while (cursor.moveToNext()) {
            val name = cursor.getString(0) ?: continue
            val createSql = cursor.getString(1).orEmpty()
            if (createSql.contains("VIRTUAL TABLE", ignoreCase = true) &&
                createSql.contains("fts", ignoreCase = true)
            ) {
                ftsVirtualTables += name
            }
            allTables += name
        }

        val ftsShadowNames = ftsVirtualTables.flatMapTo(HashSet()) { vtable ->
            listOf(
                "${vtable}_content",
                "${vtable}_segments",
                "${vtable}_segdir",
                "${vtable}_docsize",
                "${vtable}_stat",
            )
        }

        return allTables.filter { name ->
            !name.startsWith("sqlite_") &&
                !name.startsWith("android_") &&
                name != "room_master_table" &&
                name !in ftsShadowNames
        }
    }

    private fun listTableColumns(db: SupportSQLiteDatabase, tableName: String): List<String> =
        db.query("PRAGMA table_info(\"$tableName\")").use(::extractColumnNames)

    private fun listSqliteTableColumns(db: SQLiteDatabase, tableName: String): List<String> =
        db.rawQuery("PRAGMA table_info(\"$tableName\")", null).use(::extractColumnNames)

    private fun extractColumnNames(cursor: Cursor): List<String> {
        val cols = mutableListOf<String>()
        val nameIdx = cursor.getColumnIndex("name")
        while (cursor.moveToNext()) {
            if (nameIdx >= 0) {
                cursor.getString(nameIdx)?.let(cols::add)
            }
        }
        return cols
    }

    private fun hasTable(db: SupportSQLiteDatabase, tableName: String): Boolean =
        db.query(
            "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ? LIMIT 1",
            arrayOf(tableName),
        ).use { it.moveToFirst() }

    private fun hasSqliteTable(db: SQLiteDatabase, tableName: String): Boolean =
        db.rawQuery(
            "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ? LIMIT 1",
            arrayOf(tableName),
        ).use { it.moveToFirst() }

    private fun queryTableRowCount(db: SupportSQLiteDatabase, tableName: String): Int {
        if (!hasTable(db, tableName)) return 0
        return db.query("SELECT COUNT(*) FROM \"$tableName\"").use { cursor ->
            if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }
    }

    private fun querySqliteTableRowCount(db: SQLiteDatabase, tableName: String): Int? {
        if (!hasSqliteTable(db, tableName)) return null
        return db.rawQuery("SELECT COUNT(*) FROM \"$tableName\"", null).use { cursor ->
            if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }
    }

    private fun copyStreamBoundedToFile(input: InputStream, targetFile: File, maxBytes: Long) {
        val chunk = ByteArray(8192)
        var total = 0L
        FileOutputStream(targetFile).buffered().use { out ->
            while (true) {
                val count = input.read(chunk)
                if (count <= 0) break
                total += count
                if (total > maxBytes) {
                    throw WalletBackupException(
                        WalletBackupErrorReason.INVALID_FORMAT,
                        WALLET_SIZE_ERROR,
                    )
                }
                out.write(chunk, 0, count)
            }
        }
    }

    private fun copyDirectoryContents(sourceDir: File, destDir: File) {
        if (!destDir.mkdirs() && !destDir.isDirectory) {
            throw IOException("Could not create directory ${destDir.name}")
        }
        val children = sourceDir.listFiles() ?: throw IOException("Could not read directory ${sourceDir.name}")
        children.forEach { child ->
            val target = File(destDir, child.name)
            if (child.isDirectory) {
                copyDirectoryContents(child, target)
            } else if (child.isFile) {
                child.copyTo(target, overwrite = true)
            }
        }
    }

    private fun pruneOldCacheFiles(exportDir: File) {
        val cutoff = System.currentTimeMillis() - CACHE_TTL_MILLIS
        exportDir.listFiles()?.forEach { file ->
            if (file.lastModified() < cutoff) {
                file.delete()
            }
        }
    }

    companion object {
        private const val DATABASE_NAME = "student_wallet.db"
        private const val TABLE_TRANSACTIONS = "transactions"
        private const val TABLE_CATEGORIES = "categories"
        private const val RECEIPTS_DIR_NAME = "receipts"
        private const val CACHE_EXPORT_DIR = "exports"
        private const val BACKUP_STAGING_DIR = "backup_staging"
        private const val STAGING_ROOT_DIR = "restore_staging"
        private const val WALLET_SIZE_ERROR = "Tệp .wallet vượt quá giới hạn dung lượng cho phép."
        private const val PREVIEW_MISMATCH_ERROR =
            "Kết quả khôi phục chi tiêu định kỳ không còn khớp với bản xem trước. Vui lòng xem lại số liệu đã cập nhật trước khi tiếp tục."
        private const val CACHE_TTL_MILLIS = 24L * 60L * 60L * 1000L
    }
}
