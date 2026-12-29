package com.example.student_wallet.feature.security.backup

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.platform.app.InstrumentationRegistry
import com.example.student_wallet.core.data.local.AppDatabase
import com.example.student_wallet.core.data.local.DatabaseSeedCallback
import com.example.student_wallet.core.data.local.LedgerRecoveryPendingException
import com.example.student_wallet.core.data.local.RecoveryLedgerGate
import com.example.student_wallet.core.data.local.entity.BankImportEntity
import com.example.student_wallet.core.data.local.entity.toEntity
import com.example.student_wallet.core.data.repository.OfflineTransactionRepository
import com.example.student_wallet.core.domain.backup.RecurringBackupPort
import com.example.student_wallet.core.domain.backup.RecurringRestorePreview
import com.example.student_wallet.core.domain.backup.RecurringRestoreSession
import com.example.student_wallet.core.domain.backup.RecurringScheduleBackupCodec
import com.example.student_wallet.core.domain.backup.RecurringScheduleSnapshot
import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.ThemeMode
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.model.UserSettings
import com.example.student_wallet.core.domain.repository.SettingsRepository
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.time.YearMonth
import java.util.Properties
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class WalletBackupManagerTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private var database: AppDatabase? = null
    private val settings = FakeSettingsRepository()
    private val backupStagingDir = File(context.cacheDir, "backup_staging")
    private val repository
        get() = OfflineTransactionRepository(requireNotNull(database).transactionDao(), requireNotNull(database).categoryDao())

    @After
    fun cleanup() {
        database?.close()
        database = null
        context.deleteDatabase(DATABASE_NAME)
        RecoveryLedgerGate.recoveryRoot(context).deleteRecursively()
        File(context.filesDir, RECEIPTS_DIR).deleteRecursively()
        File(context.cacheDir, "exports").deleteRecursively()
        File(context.cacheDir, "restore_staging").deleteRecursively()
        backupStagingDir.deleteRecursively()
    }

    @Test
    fun snapshotPreparationFailureLeavesLiveWalletUntouched() = runBlocking {
        openDatabase()
        val backup = createEmptyBackup(manager(failAt = setOf(WalletRestoreStep.SNAPSHOT)))
        addCurrentTransaction()
        val beforeCount = repository.observeTransactions().first().size
        val manager = manager(failAt = setOf(WalletRestoreStep.SNAPSHOT))
        manager.inspectBackupFile(backup.name, PASSPHRASE) { backup.inputStream() }

        val error = runCatching { manager.confirmStagedRestore() }.exceptionOrNull()

        assertTrue(error is WalletBackupException)
        assertEquals(WalletBackupErrorReason.IO_FAILURE, (error as WalletBackupException).reason)
        assertEquals(beforeCount, repository.observeTransactions().first().size)
        assertFalse(manager.hasPendingRecovery())
        addCurrentTransaction(note = "Expense after failed snapshot")
        assertEquals(
            setOf("Recovery fixture", "Expense after failed snapshot"),
            repository.observeTransactions().first().map { it.note }.toSet(),
        )
    }

    @Test
    fun incompleteRollbackRetainsCopyBlocksAnotherRestoreAndRetryRecovers() = runBlocking {
        openDatabase()
        val backup = createEmptyBackup(manager())
        addCurrentTransaction()
        val failingManager = manager(
            failAt = setOf(WalletRestoreStep.APPLY_DATABASE_AND_RECEIPTS, WalletRestoreStep.ROLLBACK_DATABASE),
        )
        failingManager.inspectBackupFile(backup.name, PASSPHRASE) { backup.inputStream() }

        val error = runCatching { failingManager.confirmStagedRestore() }.exceptionOrNull()

        assertTrue(error is WalletBackupException)
        assertEquals(WalletBackupErrorReason.RECOVERY_NEEDED, (error as WalletBackupException).reason)
        assertTrue(failingManager.hasPendingRecovery())
        assertTrue(repository.observeTransactions().first().isEmpty())
        val rejected = runCatching {
            failingManager.inspectBackupFile(backup.name, PASSPHRASE) { backup.inputStream() }
        }.exceptionOrNull()
        assertEquals(WalletBackupErrorReason.RECOVERY_NEEDED, (rejected as WalletBackupException).reason)

        val recoveredManager = manager()
        recoveredManager.retryPendingRecovery()

        assertFalse(recoveredManager.hasPendingRecovery())
        assertEquals(1, repository.observeTransactions().first().size)
    }

    @Test
    fun pendingRecoveryRejectsInterveningInsert() = runBlocking {
        openDatabase()
        val backup = createEmptyBackup(manager())
        addCurrentTransaction()
        val failingManager = manager(
            failAt = setOf(WalletRestoreStep.APPLY_DATABASE_AND_RECEIPTS, WalletRestoreStep.ROLLBACK_DATABASE),
        )
        failingManager.inspectBackupFile(backup.name, PASSPHRASE) { backup.inputStream() }
        val failure = runCatching { failingManager.confirmStagedRestore() }.exceptionOrNull()
        assertEquals(WalletBackupErrorReason.RECOVERY_NEEDED, (failure as WalletBackupException).reason)

        val insert = runCatching { addCurrentTransaction(note = "Intervening expense") }
        manager().retryPendingRecovery()

        val notes = repository.observeTransactions().first().map { it.note }
        assertTrue(
            "Recovery accepted an intervening insert; remaining entries: $notes",
            insert.exceptionOrNull() is LedgerRecoveryPendingException,
        )
        assertEquals(listOf("Recovery fixture"), notes)
        addCurrentTransaction(note = "Expense after recovery")
        assertEquals(
            setOf("Recovery fixture", "Expense after recovery"),
            repository.observeTransactions().first().map { it.note }.toSet(),
        )
    }

    @Test
    fun reopenStillBlocksWrites() = runBlocking {
        openDatabase()
        val backup = createEmptyBackup(manager())
        addCurrentTransaction()
        val failingManager = manager(
            failAt = setOf(WalletRestoreStep.APPLY_DATABASE_AND_RECEIPTS, WalletRestoreStep.ROLLBACK_DATABASE),
        )
        failingManager.inspectBackupFile(backup.name, PASSPHRASE) { backup.inputStream() }
        val failure = runCatching { failingManager.confirmStagedRestore() }.exceptionOrNull()
        assertEquals(WalletBackupErrorReason.RECOVERY_NEEDED, (failure as WalletBackupException).reason)

        openDatabase(deleteExisting = false)
        val insert = runCatching { addCurrentTransaction(note = "Expense after reopening") }
        manager().retryPendingRecovery()

        val notes = repository.observeTransactions().first().map { it.note }
        assertTrue(
            "Reopened database accepted an intervening insert; remaining entries: $notes",
            insert.exceptionOrNull() is LedgerRecoveryPendingException,
        )
        assertEquals(listOf("Recovery fixture"), notes)
    }

    @Test
    fun unreadableOrMissingOutcomeBlocksWrites() = runBlocking {
        openDatabase()
        val pending = RecoveryLedgerGate.pendingDirectory(context)
        assertTrue(pending.mkdirs())
        val marker = File(pending, RecoveryLedgerGate.OUTCOME_MARKER)
        assertTrue(marker.mkdir())
        assertWriteBlocked { addCurrentTransaction() }
        assertTrue(marker.delete())
        assertWriteBlocked { addCurrentTransaction() }
        assertTrue(repository.observeTransactions().first().isEmpty())
    }

    @Test
    fun claimRollsBackOnRecovery() = runBlocking {
        openDatabase()
        val db = requireNotNull(database)
        val pending = RecoveryLedgerGate.pendingDirectory(context)
        assertTrue(pending.mkdirs())

        assertWriteBlocked {
            db.withTransaction {
                assertTrue(db.budgetDao().claimBankImport(BankImportEntity("fixture-claim")) != -1L)
                addCurrentTransaction()
            }
        }

        assertTrue(db.budgetDao().bankImportsAll().isEmpty())
        assertTrue(repository.observeTransactions().first().isEmpty())
    }

    @Test
    fun pendingRecoveryRejectsBatchEditsDeletesAndReceiptChanges() = runBlocking {
        openDatabase()
        val dao = requireNotNull(database).transactionDao()
        val tx = currentTransaction().toEntity().copy(receiptImagePath = "receipt.jpg")
        val id = dao.insert(tx)
        val deletedId = dao.insert(tx.copy(receiptImagePath = null))
        assertEquals(1, dao.softDelete(deletedId))
        assertTrue(RecoveryLedgerGate.pendingDirectory(context).mkdirs())

        assertWriteBlocked { dao.insertAll(listOf(tx)) }
        assertWriteBlocked {
            dao.updateActive(
                id, 50_000, tx.type, tx.categoryId, tx.categoryName, tx.categoryEmoji,
                "Edit", tx.paymentMethod, tx.timestampEpochMillis,
            )
        }
        assertWriteBlocked { dao.softDelete(id) }
        assertWriteBlocked { dao.restore(deletedId) }
        assertWriteBlocked { dao.deleteIfDeleted(deletedId) }
        assertWriteBlocked { dao.detachReceipt("receipt.jpg") }
        assertWriteBlocked { dao.clearReceipt("receipt.jpg") }
        assertWriteBlocked { dao.restoreReceipt("receipt.jpg", listOf(deletedId)) }

        assertEquals(tx.copy(id = id), dao.findById(id))
        assertEquals(tx.copy(id = deletedId, receiptImagePath = null, isDeleted = true), dao.findById(deletedId))
    }

    @Test
    fun writerWaitsForSnapshotBoundary() = runBlocking {
        openDatabase()
        val db = requireNotNull(database)
        val backup = createEmptyBackup(manager())
        val writerEntered = CompletableDeferred<Unit>()
        val releaseWriter = CompletableDeferred<Unit>()
        val snapshotEntered = CompletableDeferred<Unit>()
        val releaseSnapshot = CompletableDeferred<Unit>()
        val failingManager = manager(
            failAt = setOf(WalletRestoreStep.APPLY_DATABASE_AND_RECEIPTS),
            beforeStep = { step ->
                if (step == WalletRestoreStep.SNAPSHOT) {
                    snapshotEntered.complete(Unit)
                    releaseSnapshot.await()
                }
            },
        )
        failingManager.inspectBackupFile(backup.name, PASSPHRASE) { backup.inputStream() }

        withTimeout(30_000) {
            val priorWriter = async {
                db.withTransaction {
                    addCurrentTransaction(note = "Expense before snapshot")
                    writerEntered.complete(Unit)
                    releaseWriter.await()
                }
            }
            writerEntered.await()
            val restore = async(start = CoroutineStart.UNDISPATCHED) {
                runCatching { failingManager.confirmStagedRestore() }
            }
            assertFalse("Snapshot began while the earlier write was uncommitted", snapshotEntered.isCompleted)
            releaseWriter.complete(Unit)
            priorWriter.await()
            snapshotEntered.await()

            assertFalse(RecoveryLedgerGate.pendingDirectory(context).exists())
            assertWriteBlocked { addCurrentTransaction(note = "Expense during snapshot") }
            releaseSnapshot.complete(Unit)
            val error = restore.await().exceptionOrNull() as WalletBackupException
            assertEquals(WalletBackupErrorReason.IO_FAILURE, error.reason)
        }

        assertEquals(listOf("Expense before snapshot"), repository.observeTransactions().first().map { it.note })
        addCurrentTransaction(note = "Expense after rollback")
    }

    @Test
    fun cancellationBeforePublishingRecoveryAllowsWrites() = runBlocking {
        openDatabase()
        val backup = createEmptyBackup(manager())
        val snapshotEntered = CompletableDeferred<Unit>()
        val restoreManager = manager(beforeStep = { step ->
            if (step == WalletRestoreStep.SNAPSHOT) {
                snapshotEntered.complete(Unit)
                awaitCancellation()
            }
        })
        restoreManager.inspectBackupFile(backup.name, PASSPHRASE) { backup.inputStream() }

        withTimeout(30_000) {
            val restore = async { restoreManager.confirmStagedRestore() }
            snapshotEntered.await()
            assertWriteBlocked { addCurrentTransaction() }
            restore.cancelAndJoin()
        }

        assertFalse(restoreManager.hasPendingRecovery())
        addCurrentTransaction()
        assertEquals(listOf("Recovery fixture"), repository.observeTransactions().first().map { it.note })
    }

    @Test
    fun rollbackSuccessAndRestoreSuccessCleanSnapshot() = runBlocking {
        openDatabase()
        val successfulManager = manager()
        val backup = createEmptyBackup(successfulManager)
        addCurrentTransaction()
        val originalCount = repository.observeTransactions().first().size
        manager(setOf(WalletRestoreStep.APPLY_DATABASE_AND_RECEIPTS)).let { failingManager ->
            failingManager.inspectBackupFile(backup.name, PASSPHRASE) { backup.inputStream() }
            val restoreFailure = runCatching { failingManager.confirmStagedRestore() }.exceptionOrNull()
            assertTrue(restoreFailure is WalletBackupException)
            assertFalse("Unexpected recovery state after successful rollback: ${restoreFailure?.cause}", failingManager.hasPendingRecovery())
            assertEquals(originalCount, repository.observeTransactions().first().size)
        }

        successfulManager.inspectBackupFile(backup.name, PASSPHRASE) { backup.inputStream() }
        successfulManager.confirmStagedRestore()

        assertFalse(successfulManager.hasPendingRecovery())
        assertTrue(repository.observeTransactions().first().isEmpty())
    }

    @Test
    fun failedRecoveryRetryKeepsCopyForAnotherAttempt() = runBlocking {
        openDatabase()
        val backup = createEmptyBackup(manager())
        addCurrentTransaction()
        val failingManager = manager(
            failAt = setOf(WalletRestoreStep.APPLY_DATABASE_AND_RECEIPTS, WalletRestoreStep.ROLLBACK_DATABASE),
        )
        failingManager.inspectBackupFile(backup.name, PASSPHRASE) { backup.inputStream() }
        runCatching { failingManager.confirmStagedRestore() }
        assertTrue(failingManager.hasPendingRecovery())

        val retryFailure = runCatching {
            manager(setOf(WalletRestoreStep.ROLLBACK_DATABASE)).retryPendingRecovery()
        }.exceptionOrNull()

        assertTrue(retryFailure is WalletBackupException)
        assertEquals(WalletBackupErrorReason.RECOVERY_NEEDED, (retryFailure as WalletBackupException).reason)
        assertTrue(manager().hasPendingRecovery())
        assertWriteBlocked { addCurrentTransaction(note = "Expense after failed retry") }
        manager().retryPendingRecovery()
        assertFalse(manager().hasPendingRecovery())
    }

    @Test
    fun completedCleanupAllowsWrites() = runBlocking {
        openDatabase()
        val backup = createEmptyBackup(manager())
        addCurrentTransaction()
        val managerWithCleanupFailure = manager(setOf(WalletRestoreStep.CLEANUP))
        managerWithCleanupFailure.inspectBackupFile(backup.name, PASSPHRASE) { backup.inputStream() }

        managerWithCleanupFailure.confirmStagedRestore()

        assertTrue(repository.observeTransactions().first().isEmpty())
        assertTrue(managerWithCleanupFailure.hasPendingRecovery())
        openDatabase(deleteExisting = false)
        addCurrentTransaction(note = "Expense after completed restore")
        manager().retryPendingRecovery()
        assertFalse(manager().hasPendingRecovery())
        assertEquals(listOf("Expense after completed restore"), repository.observeTransactions().first().map { it.note })
    }

    @Test
    fun oversizedStreamExportRejectsWithoutClosingCallerDestination() = runBlocking {
        openDatabase()
        val maxWalletFileBytes = WalletCrypto.V2_HEADER_BYTES.toLong()
        val manager = manager(maxWalletFileBytes = maxWalletFileBytes)
        val destination = object : ByteArrayOutputStream() {
            var closed = false

            override fun close() {
                closed = true
                super.close()
            }
        }

        val error = runCatching { manager.createBackupToStream(PASSPHRASE, destination) }.exceptionOrNull()

        assertTrue("Expected size rejection, got $error", error is WalletBackupException)
        assertEquals(WalletBackupErrorReason.INVALID_FORMAT, (error as WalletBackupException).reason)
        assertEquals(maxWalletFileBytes, destination.size().toLong())
        assertFalse(destination.closed)
    }

    @Test
    fun oversizedCacheExportLeavesNoPartialFileAndPreservesPreviousBackup() = runBlocking {
        openDatabase()
        val previous = createEmptyBackup(manager())
        val previousBytes = previous.readBytes()
        val manager = manager(maxWalletFileBytes = WalletCrypto.V2_HEADER_BYTES.toLong())

        for (fileName in listOf("oversized", previous.name)) {
            val error = runCatching { manager.createBackupCacheFile(PASSPHRASE, fileName) }.exceptionOrNull()

            assertTrue("Expected size rejection for $fileName, got $error", error is WalletBackupException)
            assertEquals(WalletBackupErrorReason.INVALID_FORMAT, (error as WalletBackupException).reason)
            assertEquals(listOf(previous.name), previous.parentFile?.list()?.toList())
            assertArrayEquals(previousBytes, previous.readBytes())
        }
    }

    @Test
    fun populatedWalletV2BackupAndRestorePreservesTransactionsSettingsAndReceipts() = runBlocking {
        openDatabase()
        val categories = repository.observeCategories().first()
        val expenseCategory = categories.first { it.type == TransactionType.EXPENSE }
        val incomeCategory = categories.first { it.type == TransactionType.INCOME }
        val receiptsDir = File(context.filesDir, RECEIPTS_DIR).apply { mkdirs() }
        val receiptBytes = byteArrayOf(0x52, 0x49, 0x46, 0x46, 10, 20, 30, 40, 50)
        val receiptFile = File(receiptsDir, "v2_receipt.webp").apply { writeBytes(receiptBytes) }

        repository.addTransaction(
            Transaction(
                amount = 1_500_000,
                type = TransactionType.INCOME,
                categoryId = incomeCategory.id,
                categoryName = incomeCategory.name,
                categoryEmoji = incomeCategory.emoji,
                note = "Monthly stipend",
                paymentMethod = PaymentMethod.BANK_TRANSFER,
                timestampEpochMillis = 1_700_000_000_000L,
            ),
        )
        repository.addTransaction(
            Transaction(
                amount = 45_000,
                type = TransactionType.EXPENSE,
                categoryId = expenseCategory.id,
                categoryName = expenseCategory.name,
                categoryEmoji = expenseCategory.emoji,
                note = "Lunch receipt",
                paymentMethod = PaymentMethod.CASH,
                timestampEpochMillis = 1_700_000_060_000L,
                receiptImagePath = receiptFile.absolutePath,
            ),
        )
        settings.setThemeMode(ThemeMode.DARK)
        settings.setCurrency(CurrencyOption.USD)
        settings.setDynamicColor(true)

        val backupManager = manager()
        val backup = backupManager.createBackupCacheFile(PASSPHRASE, "populated-v2")
        val header = backup.inputStream().use { it.readNBytes(WalletCrypto.MAGIC.size + 1) }
        assertArrayEquals(WalletCrypto.MAGIC, header.copyOfRange(0, WalletCrypto.MAGIC.size))
        assertEquals(WalletCrypto.FORMAT_VERSION_V2, header[WalletCrypto.MAGIC.size])

        addCurrentTransaction()
        receiptFile.writeBytes(byteArrayOf(0, 0, 0))
        settings.setThemeMode(ThemeMode.SYSTEM)
        settings.setCurrency(CurrencyOption.VND)
        settings.setDynamicColor(false)

        val preview = backupManager.inspectBackupFile(backup.name, PASSPHRASE) { backup.inputStream() }
        assertEquals(2, preview.transactionCount)
        assertEquals(1, preview.receiptCount)
        assertEquals(ThemeMode.DARK, preview.settings.themeMode)
        assertEquals(CurrencyOption.USD, preview.settings.currency)
        assertTrue(preview.settings.dynamicColor)

        backupManager.confirmStagedRestore()

        assertFalse(backupManager.hasPendingRecovery())
        val restored = repository.observeTransactions().first().sortedBy { it.timestampEpochMillis }
        assertEquals(2, restored.size)
        assertEquals(1_500_000L, restored[0].amount)
        assertEquals(TransactionType.INCOME, restored[0].type)
        assertEquals("Monthly stipend", restored[0].note)
        assertEquals(45_000L, restored[1].amount)
        assertEquals(TransactionType.EXPENSE, restored[1].type)
        assertEquals("Lunch receipt", restored[1].note)
        val restoredReceiptPath = restored[1].receiptImagePath
        assertNotNull(restoredReceiptPath)
        val restoredReceiptFile = File(restoredReceiptPath!!)
        assertTrue(restoredReceiptFile.isFile)
        assertArrayEquals(receiptBytes, restoredReceiptFile.readBytes())
        val restoredSettings = settings.observeSettings().first()
        assertEquals(ThemeMode.DARK, restoredSettings.themeMode)
        assertEquals(CurrencyOption.USD, restoredSettings.currency)
        assertTrue(restoredSettings.dynamicColor)
    }

    @Test
    fun populatedLegacyV1BackupRestoresTransactionsSettingsAndReceipts() = runBlocking {
        openDatabase()
        val categories = repository.observeCategories().first()
        val expenseCategory = categories.first { it.type == TransactionType.EXPENSE }
        val receiptsDir = File(context.filesDir, RECEIPTS_DIR).apply { mkdirs() }
        val receiptBytes = byteArrayOf(0x11, 0x22, 0x33, 0x44, 0x55, 0x66)
        val receiptFile = File(receiptsDir, "v1_receipt.jpg").apply { writeBytes(receiptBytes) }

        repository.addTransaction(
            Transaction(
                amount = 88_000,
                type = TransactionType.EXPENSE,
                categoryId = expenseCategory.id,
                categoryName = expenseCategory.name,
                categoryEmoji = expenseCategory.emoji,
                note = "Legacy v1 dinner",
                paymentMethod = PaymentMethod.MOMO,
                timestampEpochMillis = 1_700_000_120_000L,
                receiptImagePath = receiptFile.absolutePath,
            ),
        )
        settings.setThemeMode(ThemeMode.DARK)
        settings.setCurrency(CurrencyOption.USD)
        settings.setDynamicColor(true)

        val db = requireNotNull(database).openHelper.writableDatabase
        db.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }
        val dbBytes = context.getDatabasePath(DATABASE_NAME).readBytes()
        val zipBytes = WalletBackupArchive.packToZipBytes(
            dbBytes = dbBytes,
            dbVersion = db.version,
            createdAtEpochMillis = 1_700_000_120_000L,
            transactionCount = 1,
            categoryCount = categories.size,
            settings = settings.observeSettings().first(),
            receiptEntries = listOf(
                ReceiptBackupEntry(
                    archiveEntryName = receiptFile.name,
                    originalPath = receiptFile.absolutePath,
                    sourceFile = receiptFile,
                ),
            ),
        )
        val fastCrypto = WalletCrypto(defaultIterations = 1_000)
        val legacyBytes = fastCrypto.encryptV1ForTest(zipBytes, PASSPHRASE)
        assertEquals(WalletCrypto.FORMAT_VERSION_V1, legacyBytes[WalletCrypto.MAGIC.size])
        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val legacyFile = File(exportDir, "legacy-v1.wallet").apply { writeBytes(legacyBytes) }

        addCurrentTransaction()
        receiptFile.delete()
        settings.setThemeMode(ThemeMode.SYSTEM)
        settings.setCurrency(CurrencyOption.VND)
        settings.setDynamicColor(false)

        val backupManager = manager(walletCrypto = fastCrypto)
        val preview = backupManager.inspectBackupFile(legacyFile.name, PASSPHRASE) { legacyFile.inputStream() }
        assertEquals(1, preview.transactionCount)
        assertEquals(1, preview.receiptCount)
        assertEquals(ThemeMode.DARK, preview.settings.themeMode)

        backupManager.confirmStagedRestore()

        assertFalse(backupManager.hasPendingRecovery())
        val restored = repository.observeTransactions().first()
        assertEquals(1, restored.size)
        assertEquals(88_000L, restored[0].amount)
        assertEquals("Legacy v1 dinner", restored[0].note)
        val restoredReceiptPath = restored[0].receiptImagePath
        assertNotNull(restoredReceiptPath)
        assertArrayEquals(receiptBytes, File(restoredReceiptPath!!).readBytes())
        val restoredSettings = settings.observeSettings().first()
        assertEquals(ThemeMode.DARK, restoredSettings.themeMode)
        assertEquals(CurrencyOption.USD, restoredSettings.currency)
        assertTrue(restoredSettings.dynamicColor)
    }

    @Test
    fun archiveNeverSkipsDueOccurrence() = runBlocking {
        assertArchiveKeepsDueOccurrence { backupManager ->
            val backup = createEmptyBackup(backupManager)
            backupManager.inspectBackupFile(backup.name, PASSPHRASE) { backup.inputStream() }
        }
    }

    @Test
    fun streamArchiveNeverSkipsDueOccurrence() = runBlocking {
        assertArchiveKeepsDueOccurrence { backupManager ->
            val output = ByteArrayOutputStream()
            backupManager.createBackupToStream(PASSPHRASE, output)
            val backup = output.toByteArray()
            backupManager.inspectBackupFile("recurring.wallet", PASSPHRASE) { backup.inputStream() }
        }
    }

    private suspend fun assertArchiveKeepsDueOccurrence(
        exportAndInspect: suspend (AndroidWalletBackupManager) -> Unit,
    ) {
        openDatabase()
        val category = repository.observeCategories().first().first { it.type == TransactionType.EXPENSE }
        val rent = schedule("rent", category.id)
        val postedRent = rent.copy(nextDueMonth = rent.nextDueMonth.plusMonths(1))
        val port = RecordingRecurringPort(mutableListOf(), listOf(rent))
        port.onUnlockedExport = {
            repository.addTransaction(
                Transaction(
                    amount = rent.amount,
                    type = TransactionType.EXPENSE,
                    categoryId = category.id,
                    categoryName = category.name,
                    categoryEmoji = category.emoji,
                    note = rent.name,
                    paymentMethod = rent.paymentMethod,
                    timestampEpochMillis = 1_893_801_600_000L,
                ),
            )
            port.live = listOf(postedRent)
        }
        val backupManager = manager(port = port)

        exportAndInspect(backupManager)
        backupManager.confirmStagedRestore()

        val count = repository.observeTransactions().first().size
        val nextDueMonth = port.live.single().nextDueMonth
        assertEquals(
            "Mixed recurring snapshot: restored transaction count=$count, next due month=$nextDueMonth",
            0,
            count,
        )
        assertEquals(
            "Mixed recurring snapshot: restored transaction count=$count, next due month=$nextDueMonth",
            rent.nextDueMonth,
            nextDueMonth,
        )
    }

    @Test
    fun exportWithoutSchedulesRetainsLiveSchedulesOnRestore() = runBlocking {
        openDatabase()
        val categoryId = repository.observeCategories().first().first { it.type == TransactionType.EXPENSE }.id
        val port = RecordingRecurringPort(mutableListOf(), emptyList())
        val backupManager = manager(port = port)
        val backup = createEmptyBackup(backupManager)
        val liveSchedules = listOf(schedule("live-rent", categoryId))
        port.live = liveSchedules

        backupManager.inspectBackupFile(backup.name, PASSPHRASE) { backup.inputStream() }
        backupManager.confirmStagedRestore()

        assertEquals(liveSchedules, port.live)
    }

    @Test
    fun recurringReadFailureDiscardsCacheExportAndAllowsRetry() = runBlocking {
        openDatabase()
        val port = RecordingRecurringPort(mutableListOf(), emptyList())
        val backupManager = manager(port = port)
        val readFailure = IOException("Injected recurring export read failure")
        port.onLockedExport = { throw readFailure }

        val error = runCatching { createEmptyBackup(backupManager) }.exceptionOrNull()

        assertSame(readFailure, error)
        assertTrue(backupStagingDir.list().orEmpty().isEmpty())
        assertTrue(File(context.cacheDir, "exports").list().orEmpty().isEmpty())
        port.onLockedExport = null
        assertTrue(withTimeout(10_000) { createEmptyBackup(backupManager) }.isFile)
    }

    @Test
    fun databaseCopyFailureDiscardsCacheExportAndAllowsRetry() = runBlocking {
        openDatabase()
        val port = RecordingRecurringPort(mutableListOf(), emptyList())
        val backupManager = manager(port = port)
        // A file in place of the staging directory makes the SQLite snapshot copy fail.
        assertTrue(backupStagingDir.createNewFile())
        var readSchedules = false
        port.onLockedExport = { readSchedules = true }

        val error = runCatching { createEmptyBackup(backupManager) }.exceptionOrNull()

        assertTrue("Expected database copy failure, got $error", error is IOException)
        assertFalse(readSchedules)
        assertTrue(File(context.cacheDir, "exports").list().orEmpty().isEmpty())
        assertTrue(backupStagingDir.delete())
        assertTrue(withTimeout(10_000) { createEmptyBackup(backupManager) }.isFile)
        assertTrue(readSchedules)
        assertTrue(backupStagingDir.list().orEmpty().isEmpty())
    }

    @Test
    fun scheduleRestorePausesBeforeSwapAndRollbackReturnsPreviousSchedules() = runBlocking {
        openDatabase()
        val categoryId = repository.observeCategories().first().first { it.type == TransactionType.EXPENSE }.id
        val events = mutableListOf<String>()
        val port = RecordingRecurringPort(events, listOf(schedule("backup-rent", categoryId)))
        val backup = createEmptyBackup(manager(port = port, events = events))
        port.live = listOf(schedule("live-rent", categoryId, "Live rent"))
        port.failAfterReplace = true
        val failing = manager(port = port, events = events)
        failing.inspectBackupFile(backup.name, PASSPHRASE) { backup.inputStream() }
        events.clear()

        val error = runCatching { failing.confirmStagedRestore() }.exceptionOrNull()

        assertTrue(error is WalletBackupException)
        assertTrue(events.toString(), events.indexOf("pause") in 0 until events.indexOf("SNAPSHOT"))
        assertTrue(events.toString(), events.indexOf("SNAPSHOT") < events.indexOf("APPLY_DATABASE_AND_RECEIPTS"))
        assertTrue(events.toString(), events.indexOf("APPLY_DATABASE_AND_RECEIPTS") < events.indexOf("APPLY_SCHEDULES"))
        assertTrue(events.toString(), events.indexOf("ROLLBACK_SCHEDULES") > events.indexOf("APPLY_SCHEDULES"))
        assertTrue(events.toString(), events.lastIndexOf("resume") > events.indexOf("ROLLBACK_SCHEDULES"))
        assertEquals(listOf("live-rent"), port.live.map { it.id })
        assertFalse(failing.hasPendingRecovery())
    }

    @Test
    fun scheduleRollbackFailureRetainsPendingAndRetryFromNewManagerRestoresOldSchedules() = runBlocking {
        openDatabase()
        val categoryId = repository.observeCategories().first().first { it.type == TransactionType.EXPENSE }.id
        val events = mutableListOf<String>()
        val port = RecordingRecurringPort(events, listOf(schedule("backup-rent", categoryId)))
        val backup = createEmptyBackup(manager(port = port, events = events))
        addCurrentTransaction()
        port.live = listOf(schedule("live-rent", categoryId, "Live rent"))
        port.failAfterReplace = true
        val failing = manager(
            failAt = setOf(WalletRestoreStep.ROLLBACK_SCHEDULES),
            port = port,
            events = events,
        )
        failing.inspectBackupFile(backup.name, PASSPHRASE) { backup.inputStream() }
        events.clear()

        val error = runCatching { failing.confirmStagedRestore() }.exceptionOrNull()

        assertTrue(error is WalletBackupException)
        assertEquals(WalletBackupErrorReason.RECOVERY_NEEDED, (error as WalletBackupException).reason)
        assertTrue(failing.hasPendingRecovery())
        assertEquals(listOf("backup-rent"), port.live.map { it.id })
        assertFalse("Worker must remain paused while recovery is pending: $events", "resume" in events)

        port.failAfterReplace = false
        events.clear()
        val restarted = manager(port = port, events = events)
        restarted.retryPendingRecovery()

        assertFalse(restarted.hasPendingRecovery())
        assertEquals(listOf("live-rent"), port.live.map { it.id })
        assertEquals(1, repository.observeTransactions().first().size)
        assertTrue(events.toString(), events.indexOf("pause") in 0 until events.indexOf("ROLLBACK_DATABASE"))
        assertTrue(events.toString(), events.lastIndexOf("resume") > events.indexOf("ROLLBACK_SCHEDULES"))
    }

    @Test
    fun pauseFailureAbortsRestoreWithoutTouchingDatabase() = runBlocking {
        openDatabase()
        val categoryId = repository.observeCategories().first().first { it.type == TransactionType.EXPENSE }.id
        val events = mutableListOf<String>()
        val port = RecordingRecurringPort(events, listOf(schedule("backup-rent", categoryId)))
        val backup = createEmptyBackup(manager(port = port, events = events))
        addCurrentTransaction()
        port.live = listOf(schedule("live-rent", categoryId, "Live rent"))
        port.failPause = true

        val failing = manager(port = port, events = events)
        failing.inspectBackupFile(backup.name, PASSPHRASE) { backup.inputStream() }
        val error = runCatching { failing.confirmStagedRestore() }.exceptionOrNull()

        assertTrue(error is WalletBackupException)
        assertEquals(WalletBackupErrorReason.IO_FAILURE, (error as WalletBackupException).reason)
        assertEquals(1, repository.observeTransactions().first().size)
        assertEquals(listOf("live-rent"), port.live.map { it.id })
        assertFalse(failing.hasPendingRecovery())
    }

    @Test
    fun missingRecurringEntryRetainsSchedulesAndCoordinatesWorker() = runBlocking {
        openDatabase()
        val categoryId = repository.observeCategories().first().first { it.type == TransactionType.EXPENSE }.id
        val backup = createArchiveBackup(recurringSchedulesJson = null)
        val events = mutableListOf<String>()
        val port = RecordingRecurringPort(events, listOf(schedule("live-rent", categoryId, "Live rent")))
        val backupManager = manager(port = port, events = events)
        val preview = backupManager.inspectBackupFile(backup.name, PASSPHRASE) { backup.inputStream() }
        assertEquals(RecurringRestorePreview.Retain, preview.recurringPreview)
        events.clear()

        backupManager.confirmStagedRestore()

        assertFalse(backupManager.hasPendingRecovery())
        assertEquals(listOf("live-rent"), port.live.map { it.id })
        assertFalse("replace" in events)
        assertTrue(events.toString(), events.indexOf("pause") in 0 until events.indexOf("APPLY_DATABASE_AND_RECEIPTS"))
        assertTrue(events.toString(), "resume" in events)
    }

    @Test
    fun invalidRecurringEntryAbortsBeforeDestructiveWrites() = runBlocking {
        openDatabase()
        val categoryId = repository.observeCategories().first().first { it.type == TransactionType.EXPENSE }.id
        addCurrentTransaction()
        val backup = createArchiveBackup(recurringSchedulesJson = "{not-valid-json")
        val events = mutableListOf<String>()
        val port = RecordingRecurringPort(events, listOf(schedule("live-rent", categoryId, "Live rent")))
        val backupManager = manager(port = port, events = events)
        val preview = backupManager.inspectBackupFile(backup.name, PASSPHRASE) { backup.inputStream() }
        assertEquals(RecurringRestorePreview.InvalidPayload, preview.recurringPreview)
        events.clear()

        val error = runCatching { backupManager.confirmStagedRestore() }.exceptionOrNull()

        assertTrue(error is WalletBackupException)
        assertEquals(WalletBackupErrorReason.IO_FAILURE, (error as WalletBackupException).reason)
        assertEquals(1, repository.observeTransactions().first().size)
        assertEquals(listOf("live-rent"), port.live.map { it.id })
        assertTrue("No lock/swap steps should run on invalid JSON: $events", events.isEmpty())
        assertFalse(backupManager.hasPendingRecovery())
    }

    @Test
    fun invalidCategoryReconcilesSchedulesAndSkipsOrphans() = runBlocking {
        openDatabase()
        val expenseCategoryId = repository.observeCategories().first().first { it.type == TransactionType.EXPENSE }.id
        val encoded = RecurringScheduleBackupCodec.encode(
            listOf(
                schedule("valid-rent", expenseCategoryId),
                schedule("orphan-rent", 999_999L, "Orphan"),
            ),
        )
        val backup = createArchiveBackup(recurringSchedulesJson = encoded)
        val events = mutableListOf<String>()
        val port = RecordingRecurringPort(events, emptyList())
        val backupManager = manager(port = port, events = events)
        backupManager.inspectBackupFile(backup.name, PASSPHRASE) { backup.inputStream() }

        backupManager.confirmStagedRestore()

        assertFalse(backupManager.hasPendingRecovery())
        assertEquals(listOf("valid-rent"), port.live.map { it.id })
    }

    @Test
    fun resumeFailureRetainsPendingRecoveryAndRetryCompletes() = runBlocking {
        openDatabase()
        val categoryId = repository.observeCategories().first().first { it.type == TransactionType.EXPENSE }.id
        val events = mutableListOf<String>()
        val port = RecordingRecurringPort(events, listOf(schedule("backup-rent", categoryId)))
        val backup = createEmptyBackup(manager(port = port, events = events))
        addCurrentTransaction()
        port.live = listOf(schedule("live-rent", categoryId, "Live rent"))
        port.failResume = true

        val failing = manager(port = port, events = events)
        failing.inspectBackupFile(backup.name, PASSPHRASE) { backup.inputStream() }
        val error = runCatching { failing.confirmStagedRestore() }.exceptionOrNull()

        assertTrue(error is WalletBackupException)
        assertEquals(WalletBackupErrorReason.RECOVERY_NEEDED, (error as WalletBackupException).reason)
        assertTrue(failing.hasPendingRecovery())
        assertEquals(listOf("live-rent"), port.live.map { it.id })
        assertEquals(1, repository.observeTransactions().first().size)

        port.failResume = false
        manager(port = port, events = events).retryPendingRecovery()
        assertFalse(manager(port = port, events = events).hasPendingRecovery())
        assertEquals(listOf("live-rent"), port.live.map { it.id })
    }

    @Test
    fun legacySnapshotUsesOriginalBehaviorAndV2MissingRecurringFileIsRejected() = runBlocking {
        openDatabase()
        val categoryId = repository.observeCategories().first().first { it.type == TransactionType.EXPENSE }.id
        addCurrentTransaction()
        val pendingDir = RecoveryLedgerGate.pendingDirectory(context).apply { mkdirs() }
        val db = requireNotNull(database).openHelper.writableDatabase
        db.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }
        context.getDatabasePath(DATABASE_NAME).copyTo(File(pendingDir, WalletRecoveryCopy.DATABASE_SNAPSHOT), overwrite = true)
        File(pendingDir, WalletRecoveryCopy.RECEIPTS_SNAPSHOT).mkdirs()
        File(pendingDir, WalletRecoveryCopy.SETTINGS_SNAPSHOT).outputStream().use { out ->
            Properties().apply {
                setProperty("themeMode", ThemeMode.SYSTEM.name)
                setProperty("currency", CurrencyOption.VND.name)
                setProperty("dynamicColor", "false")
                setProperty("language", "SYSTEM")
            }.store(out, null)
        }
        File(pendingDir, WalletRecoveryCopy.OUTCOME_MARKER).writeText(WalletRecoveryOutcome.PENDING.name)
        File(pendingDir, WalletRecoveryCopy.SNAPSHOT_COMPLETE_MARKER).writeText("complete")

        val events = mutableListOf<String>()
        val port = RecordingRecurringPort(events, listOf(schedule("keep-me", categoryId)))
        manager(port = port, events = events).retryPendingRecovery()
        assertFalse(events.contains("restoreLocalState"))
        assertEquals(listOf("keep-me"), port.live.map { it.id })
        assertFalse(pendingDir.exists())

        // If snapshot_v2.complete is present without recurring_state.json, it must NOT be treated as legacy.
        pendingDir.mkdirs()
        context.getDatabasePath(DATABASE_NAME).copyTo(File(pendingDir, WalletRecoveryCopy.DATABASE_SNAPSHOT), overwrite = true)
        File(pendingDir, WalletRecoveryCopy.RECEIPTS_SNAPSHOT).mkdirs()
        File(pendingDir, WalletRecoveryCopy.SETTINGS_SNAPSHOT).writeText("themeMode=SYSTEM\ncurrency=VND\ndynamicColor=false\nlanguage=SYSTEM\n")
        File(pendingDir, WalletRecoveryCopy.OUTCOME_MARKER).writeText(WalletRecoveryOutcome.PENDING.name)
        File(pendingDir, WalletRecoveryCopy.SNAPSHOT_COMPLETE_MARKER).writeText("complete")
        File(pendingDir, WalletRecoveryCopy.SNAPSHOT_V2_COMPLETE_MARKER).writeText("complete")
        val error = runCatching { manager(port = port, events = events).retryPendingRecovery() }.exceptionOrNull()
        assertTrue(error is WalletBackupException)
        assertEquals(WalletBackupErrorReason.RECOVERY_NEEDED, (error as WalletBackupException).reason)
        assertTrue(pendingDir.exists())
    }

    @Test
    fun cleanupOnlyRetryDoesNotTouchSchedulesOrWorker() = runBlocking {
        openDatabase()
        val categoryId = repository.observeCategories().first().first { it.type == TransactionType.EXPENSE }.id
        val events = mutableListOf<String>()
        val port = RecordingRecurringPort(events, listOf(schedule("backup-rent", categoryId)))
        val backup = createEmptyBackup(manager(port = port, events = events))
        port.live = listOf(schedule("live-rent", categoryId))
        val failingCleanup = manager(failAt = setOf(WalletRestoreStep.CLEANUP), port = port, events = events)
        failingCleanup.inspectBackupFile(backup.name, PASSPHRASE) { backup.inputStream() }
        failingCleanup.confirmStagedRestore()
        assertTrue(failingCleanup.hasPendingRecovery())

        events.clear()
        manager(port = port, events = events).retryPendingRecovery()
        assertFalse(manager(port = port, events = events).hasPendingRecovery())
        assertEquals(listOf("CLEANUP"), events)
        assertEquals(listOf("backup-rent"), port.live.map { it.id })
    }

    @Test
    fun inspectPreviewDuplicateIdAndOrphanReportsPostDeduplicationCounts() = runBlocking {
        openDatabase()
        val expenseCategoryId = repository.observeCategories().first().first { it.type == TransactionType.EXPENSE }.id
        val raw = """
            {
              "schemaVersion": 1,
              "schedules": [
                {"id":"dup","name":"First","amount":10000,"dayOfMonth":5,"categoryId":$expenseCategoryId,"paymentMethod":"CASH","nextDueMonth":"2026-12"},
                {"id":"dup","name":"Second","amount":20000,"dayOfMonth":6,"categoryId":$expenseCategoryId,"paymentMethod":"MOMO","nextDueMonth":"2027-01"},
                {"id":"orphan","name":"Orphan","amount":30000,"dayOfMonth":7,"categoryId":999999,"paymentMethod":"BANK_TRANSFER","nextDueMonth":"2027-01"}
              ]
            }
        """.trimIndent()
        val backup = createArchiveBackup(recurringSchedulesJson = raw)
        val events = mutableListOf<String>()
        val port = RecordingRecurringPort(
            events,
            listOf(schedule("live-1", expenseCategoryId), schedule("live-2", expenseCategoryId)),
        )
        val backupManager = manager(port = port, events = events)

        val preview = backupManager.inspectBackupFile(backup.name, PASSPHRASE) { backup.inputStream() }

        assertEquals(RecurringRestorePreview.Replace(validCount = 1, skippedCount = 1), preview.recurringPreview)
        assertTrue("Inspection must not trigger side effects: $events", events.isEmpty())
        assertFalse(backupManager.hasPendingRecovery())

        backupManager.confirmStagedRestore()
        assertEquals(listOf("dup"), port.live.map { it.id })
        assertEquals("First", port.live.single().name)
    }

    @Test
    fun inspectPreviewReconcilesAgainstStagedCategoriesNotLiveCategories() = runBlocking {
        openDatabase()
        val stagedExpenseId = repository.observeCategories().first().first { it.type == TransactionType.EXPENSE }.id
        val encoded = RecurringScheduleBackupCodec.encode(listOf(schedule("staged-rent", stagedExpenseId)))
        val backup = createArchiveBackup(recurringSchedulesJson = encoded)

        // Mutate live DB so its EXPENSE category IDs no longer include stagedExpenseId.
        val liveDb = requireNotNull(database).openHelper.writableDatabase
        liveDb.execSQL("DELETE FROM categories")
        liveDb.execSQL(
            "INSERT INTO categories (id, name, emoji, colorHex, type) VALUES (100, 'LiveCatA', '🏠', ${0xFFFF0000L}, 'EXPENSE')",
        )
        liveDb.execSQL(
            "INSERT INTO categories (id, name, emoji, colorHex, type) VALUES (200, 'LiveCatB', '🍜', ${0xFF00FF00L}, 'EXPENSE')",
        )
        val events = mutableListOf<String>()
        val port = RecordingRecurringPort(
            events,
            listOf(schedule("live-1", 100L), schedule("live-2", 200L)),
        )
        val backupManager = manager(port = port, events = events)

        val preview = backupManager.inspectBackupFile(backup.name, PASSPHRASE) { backup.inputStream() }

        assertEquals(RecurringRestorePreview.Replace(validCount = 1, skippedCount = 0), preview.recurringPreview)
        assertTrue("Inspection must not touch worker or live state: $events", events.isEmpty())

        backupManager.confirmStagedRestore()
        assertEquals(listOf("staged-rent"), port.live.map { it.id })
    }

    @Test
    fun inspectPreviewAbsentEntryReportsRetainWithZeroSideEffects() = runBlocking {
        openDatabase()
        val categoryId = repository.observeCategories().first().first { it.type == TransactionType.EXPENSE }.id
        val backup = createArchiveBackup(recurringSchedulesJson = null)
        val events = mutableListOf<String>()
        val liveSchedules = listOf(schedule("live-1", categoryId), schedule("live-2", categoryId))
        val port = RecordingRecurringPort(events, liveSchedules)
        val backupManager = manager(port = port, events = events)

        val preview = backupManager.inspectBackupFile(backup.name, PASSPHRASE) { backup.inputStream() }

        assertEquals(RecurringRestorePreview.Retain, preview.recurringPreview)
        assertTrue("Inspection must have zero side effects: $events", events.isEmpty())
        assertEquals(liveSchedules, port.live)
        assertFalse(backupManager.hasPendingRecovery())
    }

    @Test
    fun inspectPreviewPresentEmptyReportsDestructiveZeroAndConfirmClearsSchedules() = runBlocking {
        openDatabase()
        val categoryId = repository.observeCategories().first().first { it.type == TransactionType.EXPENSE }.id
        val backup = createArchiveBackup(recurringSchedulesJson = """{"schemaVersion":1,"schedules":[]}""")
        val events = mutableListOf<String>()
        val port = RecordingRecurringPort(
            events,
            listOf(schedule("live-1", categoryId), schedule("live-2", categoryId)),
        )
        val backupManager = manager(port = port, events = events)

        val preview = backupManager.inspectBackupFile(backup.name, PASSPHRASE) { backup.inputStream() }

        assertEquals(
            RecurringRestorePreview.DestructiveZero(
                reason = RecurringRestorePreview.DestructiveZero.Reason.PRESENT_EMPTY,
                skippedCount = 0,
            ),
            preview.recurringPreview,
        )
        assertTrue(events.isEmpty())

        backupManager.confirmStagedRestore()
        assertTrue(port.live.isEmpty())
        assertTrue("resume" in events)
    }

    @Test
    fun inspectPreviewAllOrphanedReportsDestructiveZeroAndConfirmClearsSchedules() = runBlocking {
        openDatabase()
        val categoryId = repository.observeCategories().first().first { it.type == TransactionType.EXPENSE }.id
        val encoded = RecurringScheduleBackupCodec.encode(
            listOf(schedule("orphan-1", 999_001L), schedule("orphan-2", 999_002L)),
        )
        val backup = createArchiveBackup(recurringSchedulesJson = encoded)
        val events = mutableListOf<String>()
        val port = RecordingRecurringPort(
            events,
            listOf(schedule("live-1", categoryId), schedule("live-2", categoryId)),
        )
        val backupManager = manager(port = port, events = events)

        val preview = backupManager.inspectBackupFile(backup.name, PASSPHRASE) { backup.inputStream() }

        assertEquals(
            RecurringRestorePreview.DestructiveZero(
                reason = RecurringRestorePreview.DestructiveZero.Reason.ALL_ORPHANED,
                skippedCount = 2,
            ),
            preview.recurringPreview,
        )
        assertTrue(events.isEmpty())

        backupManager.confirmStagedRestore()
        assertTrue(port.live.isEmpty())
    }

    @Test
    fun inspectPreviewOlderSchemaLackingCategoriesTypeReportsUnavailableAndAllowsConfirm() = runBlocking {
        openDatabase()
        val categoryId = repository.observeCategories().first().first { it.type == TransactionType.EXPENSE }.id
        val encoded = RecurringScheduleBackupCodec.encode(listOf(schedule("legacy-bill", categoryId)))

        val legacyNoTypeDb = File(context.cacheDir, "legacy-no-type-${System.nanoTime()}.db")
        val legacyNoCategoriesTableDb = File(context.cacheDir, "legacy-no-categories-${System.nanoTime()}.db")
        try {
            // 1) Older schema with categories table lacking the `type` column -> Unavailable (never infers 0).
            SQLiteDatabase.openOrCreateDatabase(legacyNoTypeDb, null).use { db ->
                db.version = 1
                db.execSQL("CREATE TABLE transactions (id INTEGER PRIMARY KEY)")
                db.execSQL("CREATE TABLE categories (id INTEGER PRIMARY KEY, name TEXT)")
                db.execSQL("INSERT INTO categories (id, name) VALUES ($categoryId, 'Food')")
            }
            val noTypeBackup = createArchiveBackupFromDbBytes(
                dbBytes = legacyNoTypeDb.readBytes(),
                dbVersion = 1,
                recurringSchedulesJson = encoded,
            )
            val events = mutableListOf<String>()
            val port = RecordingRecurringPort(
                events,
                listOf(schedule("live-1", categoryId), schedule("live-2", categoryId)),
            )
            val backupManager = manager(port = port, events = events)

            val noTypePreview = backupManager.inspectBackupFile(noTypeBackup.name, PASSPHRASE) {
                noTypeBackup.inputStream()
            }
            assertEquals(RecurringRestorePreview.Unavailable, noTypePreview.recurringPreview)
            assertFalse(noTypePreview.recurringPreview is RecurringRestorePreview.DestructiveZero)
            assertTrue(events.isEmpty())

            // 2) Older schema lacking the `categories` table entirely -> Unavailable, and confirm restores cleanly.
            SQLiteDatabase.openOrCreateDatabase(legacyNoCategoriesTableDb, null).use { db ->
                db.version = 1
                db.execSQL("CREATE TABLE transactions (id INTEGER PRIMARY KEY)")
            }
            val noCategoriesBackup = createArchiveBackupFromDbBytes(
                dbBytes = legacyNoCategoriesTableDb.readBytes(),
                dbVersion = 1,
                recurringSchedulesJson = encoded,
            )
            val noCategoriesPreview = backupManager.inspectBackupFile(noCategoriesBackup.name, PASSPHRASE) {
                noCategoriesBackup.inputStream()
            }
            assertEquals(RecurringRestorePreview.Unavailable, noCategoriesPreview.recurringPreview)
            assertFalse(noCategoriesPreview.recurringPreview is RecurringRestorePreview.DestructiveZero)
            assertTrue(events.isEmpty())

            // After explicit user acknowledgment in UI, confirm restores cleanly.
            backupManager.confirmStagedRestore()
            assertFalse(backupManager.hasPendingRecovery())
            assertTrue("resume" in events)
        } finally {
            legacyNoTypeDb.delete()
            legacyNoCategoriesTableDb.delete()
        }
    }

    @Test
    fun confirmStagedRestoreRollsBackOnPreviewMismatchAndRestagesUpdatedPreview() = runBlocking {
        openDatabase()
        val categoryId = repository.observeCategories().first().first { it.type == TransactionType.EXPENSE }.id
        val encoded = RecurringScheduleBackupCodec.encode(listOf(schedule("backup-rent", categoryId)))
        val backup = createArchiveBackup(recurringSchedulesJson = encoded)
        addCurrentTransaction(note = "Live tx before mismatch")
        val events = mutableListOf<String>()
        val port = RecordingRecurringPort(
            events,
            listOf(schedule("live-1", categoryId), schedule("live-2", categoryId)),
        )
        val backupManager = manager(
            port = port,
            events = events,
            beforeStep = { step ->
                if (step == WalletRestoreStep.REVALIDATE_SCHEDULES) {
                    // Simulate live DB schema adaptation removing the matching EXPENSE category.
                    requireNotNull(database).openHelper.writableDatabase.execSQL(
                        "DELETE FROM categories WHERE id = $categoryId",
                    )
                }
            },
        )

        val preview = backupManager.inspectBackupFile(backup.name, PASSPHRASE) { backup.inputStream() }
        assertEquals(RecurringRestorePreview.Replace(validCount = 1, skippedCount = 0), preview.recurringPreview)

        val error = runCatching { backupManager.confirmStagedRestore() }.exceptionOrNull()

        assertTrue("Expected WalletBackupException, got $error", error is WalletBackupException)
        val mismatch = error as WalletBackupException
        assertEquals(WalletBackupErrorReason.PREVIEW_MISMATCH, mismatch.reason)
        assertEquals(
            RecurringRestorePreview.DestructiveZero(
                reason = RecurringRestorePreview.DestructiveZero.Reason.ALL_ORPHANED,
                skippedCount = 1,
            ),
            mismatch.updatedPreview?.recurringPreview,
        )
        assertFalse(backupManager.hasPendingRecovery())
        assertEquals(listOf("live-1", "live-2"), port.live.map { it.id })
        assertEquals(listOf("Live tx before mismatch"), repository.observeTransactions().first().map { it.note })
        assertFalse("replace" in events)
        assertTrue("resume" in events)

        // Renewed review confirms the re-staged session with updated DestructiveZero preview.
        backupManager.confirmStagedRestore()
        assertTrue(port.live.isEmpty())
        assertFalse(backupManager.hasPendingRecovery())
    }

    @Test
    fun rollbackOnMidRestoreScheduleFailureRestoresTwoLiveSchedules() = runBlocking {
        openDatabase()
        val categoryId = repository.observeCategories().first().first { it.type == TransactionType.EXPENSE }.id
        val encoded = RecurringScheduleBackupCodec.encode(listOf(schedule("backup-rent", categoryId)))
        val backup = createArchiveBackup(recurringSchedulesJson = encoded)
        addCurrentTransaction(note = "Live tx before rollback")
        val events = mutableListOf<String>()
        val port = RecordingRecurringPort(
            events,
            listOf(schedule("live-1", categoryId, "Rent"), schedule("live-2", categoryId, "Wifi")),
        )
        port.failAfterReplace = true
        val backupManager = manager(port = port, events = events)

        val preview = backupManager.inspectBackupFile(backup.name, PASSPHRASE) { backup.inputStream() }
        assertEquals(RecurringRestorePreview.Replace(validCount = 1, skippedCount = 0), preview.recurringPreview)

        val error = runCatching { backupManager.confirmStagedRestore() }.exceptionOrNull()

        assertTrue(error is WalletBackupException)
        assertFalse(backupManager.hasPendingRecovery())
        assertEquals(listOf("live-1", "live-2"), port.live.map { it.id })
        assertEquals(listOf("Live tx before rollback"), repository.observeTransactions().first().map { it.note })
        assertTrue(events.lastIndexOf("resume") > events.indexOf("ROLLBACK_SCHEDULES"))
    }
    private fun openDatabase(deleteExisting: Boolean = true) {
        database?.close()
        if (deleteExisting) context.deleteDatabase(DATABASE_NAME)
        database = Room.databaseBuilder(context, AppDatabase::class.java, DATABASE_NAME)
            .addCallback(DatabaseSeedCallback())
            .build()
            .bindLedgerRecovery(context)
        database!!.openHelper.writableDatabase
    }

    private suspend fun addCurrentTransaction(note: String = "Recovery fixture") {
        repository.addTransaction(currentTransaction(note))
    }

    private suspend fun currentTransaction(note: String = "Recovery fixture"): Transaction {
        val category = repository.observeCategories().first().first { it.type == TransactionType.EXPENSE }
        return Transaction(
            amount = 25_000,
            type = TransactionType.EXPENSE,
            categoryId = category.id,
            categoryName = category.name,
            categoryEmoji = category.emoji,
            note = note,
            paymentMethod = PaymentMethod.CASH,
            timestampEpochMillis = 1_700_000_000_000L,
        )
    }

    private suspend fun assertWriteBlocked(write: suspend () -> Unit) {
        val error = runCatching { write() }.exceptionOrNull()
        assertTrue("Expected ledger write rejection, got $error", error is LedgerRecoveryPendingException)
    }

    private suspend fun createEmptyBackup(manager: AndroidWalletBackupManager): File =
        manager.createBackupCacheFile(PASSPHRASE, "recovery-test")

    private suspend fun createArchiveBackup(recurringSchedulesJson: String?): File {
        val db = requireNotNull(database).openHelper.writableDatabase
        db.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }
        return createArchiveBackupFromDbBytes(
            dbBytes = context.getDatabasePath(DATABASE_NAME).readBytes(),
            dbVersion = db.version,
            recurringSchedulesJson = recurringSchedulesJson,
        )
    }

    private suspend fun createArchiveBackupFromDbBytes(
        dbBytes: ByteArray,
        dbVersion: Int,
        recurringSchedulesJson: String?,
    ): File {
        val zipBytes = WalletBackupArchive.packToZipBytes(
            dbBytes = dbBytes,
            dbVersion = dbVersion,
            createdAtEpochMillis = 1_700_000_000_000L,
            transactionCount = 0,
            categoryCount = repository.observeCategories().first().size,
            settings = settings.observeSettings().first(),
            receiptEntries = emptyList(),
            recurringSchedulesJson = recurringSchedulesJson,
        )
        val encrypted = WalletCrypto().encrypt(zipBytes, PASSPHRASE)
        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
        return File(exportDir, "archive-${System.nanoTime()}.wallet").apply { writeBytes(encrypted) }
    }

    private fun manager(
        failAt: Set<WalletRestoreStep> = emptySet(),
        walletCrypto: WalletCrypto = WalletCrypto(),
        maxWalletFileBytes: Long = WalletCrypto.MAX_WALLET_FILE_BYTES,
        port: RecurringBackupPort = RecurringBackupPort.NoOp,
        events: MutableList<String>? = null,
        beforeStep: suspend (WalletRestoreStep) -> Unit = {},
    ) = AndroidWalletBackupManager(
        context = context,
        appDatabase = requireNotNull(database),
        settingsRepository = settings,
        walletCrypto = walletCrypto,
        maxWalletFileBytes = maxWalletFileBytes,
        recurringBackupPort = port,
        restoreOperations = object : WalletRestoreOperations {
            override suspend fun run(step: WalletRestoreStep, operation: suspend () -> Unit) {
                events?.add(step.name)
                beforeStep(step)
                if (step == WalletRestoreStep.APPLY_DATABASE_AND_RECEIPTS && step in failAt) {
                    operation()
                    throw IOException("Injected failure after staged data was applied")
                }
                if (step in failAt) throw IOException("Injected restore operation failure")
                operation()
            }
        },
    )

    private fun schedule(id: String, categoryId: Long, name: String = "Rent") = RecurringScheduleSnapshot(
        id = id,
        name = name,
        amount = 1_000_000,
        dayOfMonth = 5,
        categoryId = categoryId,
        paymentMethod = PaymentMethod.CASH,
        nextDueMonth = YearMonth.of(2030, 1),
    )

    private class RecordingRecurringPort(
        val events: MutableList<String>,
        var live: List<RecurringScheduleSnapshot>,
    ) : RecurringBackupPort {
        var failAfterReplace = false
        var failPause = false
        var failResume = false
        var onUnlockedExport: (suspend () -> Unit)? = null
        var onLockedExport: (suspend () -> Unit)? = null
        private val mutex = Mutex()

        private val session = object : RecurringRestoreSession {
            override suspend fun exportSnapshotLocked(): List<RecurringScheduleSnapshot> {
                onLockedExport?.invoke()
                return live
            }

            override suspend fun captureLocalState(): String {
                events += "captureLocalState"
                return """{"ids":${live.joinToString(",", "[", "]") { "\"${it.id}:${it.categoryId}:${it.name}\"" }}}"""
            }

            override suspend fun restoreLocalState(state: String) {
                events += "restoreLocalState"
                val inner = state.substringAfter("[").substringBefore("]")
                live = if (inner.isBlank()) {
                    emptyList()
                } else {
                    inner.split(",").map { token ->
                        val parts = token.trim('"').split(":")
                        RecurringScheduleSnapshot(
                            id = parts[0],
                            name = parts[2],
                            amount = 1_000_000,
                            dayOfMonth = 5,
                            categoryId = parts[1].toLong(),
                            paymentMethod = PaymentMethod.CASH,
                            nextDueMonth = YearMonth.of(2030, 1),
                        )
                    }
                }
            }

            override suspend fun pauseWorker() {
                events += "pause"
                if (failPause) throw IOException("Injected pause failure")
            }

            override suspend fun replaceFromSnapshot(schedules: List<RecurringScheduleSnapshot>) {
                events += "replace"
                live = schedules
                if (failAfterReplace) throw IOException("Injected failure after schedule replacement")
            }

            override suspend fun resumeWorker() {
                events += "resume"
                if (failResume) throw IOException("Injected resume failure")
            }
        }

        override suspend fun exportSnapshot(): List<RecurringScheduleSnapshot> {
            onUnlockedExport?.invoke()
            return live
        }
        override suspend fun <T> withRestoreLock(block: suspend (RecurringRestoreSession) -> T): T =
            mutex.withLock { block(session) }
        override suspend fun pauseWorker() = session.pauseWorker()
        override suspend fun replaceFromSnapshot(schedules: List<RecurringScheduleSnapshot>) =
            session.replaceFromSnapshot(schedules)
        override suspend fun resumeWorker() = session.resumeWorker()
    }
    private class FakeSettingsRepository : SettingsRepository {
        private val settings = MutableStateFlow(UserSettings())
        override fun observeSettings() = settings
        override suspend fun setThemeMode(themeMode: ThemeMode) {
            settings.value = settings.value.copy(themeMode = themeMode)
        }
        override suspend fun setCurrency(currency: CurrencyOption) {
            settings.value = settings.value.copy(currency = currency)
        }
        override suspend fun setDynamicColor(enabled: Boolean) {
            settings.value = settings.value.copy(dynamicColor = enabled)
        }
    }

    private companion object {
        const val DATABASE_NAME = "student_wallet.db"
        const val RECEIPTS_DIR = "receipts"
        const val PASSPHRASE = "recovery-passphrase"
    }
}
