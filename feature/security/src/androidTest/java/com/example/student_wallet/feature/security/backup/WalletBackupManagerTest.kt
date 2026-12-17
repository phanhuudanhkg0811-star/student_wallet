package com.example.student_wallet.feature.security.backup

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.example.student_wallet.core.data.local.AppDatabase
import com.example.student_wallet.core.data.local.DatabaseSeedCallback
import com.example.student_wallet.core.data.repository.OfflineTransactionRepository
import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.ThemeMode
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.model.UserSettings
import com.example.student_wallet.core.domain.repository.SettingsRepository
import java.io.File
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WalletBackupManagerTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private var database: AppDatabase? = null
    private val settings = FakeSettingsRepository()
    private val repository by lazy {
        OfflineTransactionRepository(requireNotNull(database).transactionDao(), requireNotNull(database).categoryDao())
    }

    @After
    fun cleanup() {
        database?.close()
        database = null
        context.deleteDatabase(DATABASE_NAME)
        File(context.filesDir, RECOVERY_DIR).deleteRecursively()
        File(context.filesDir, RECEIPTS_DIR).deleteRecursively()
        File(context.cacheDir, "exports").deleteRecursively()
        File(context.cacheDir, "restore_staging").deleteRecursively()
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
        manager().retryPendingRecovery()
        assertFalse(manager().hasPendingRecovery())
    }

    @Test
    fun completedRestoreWithFailedCleanupRetriesCleanupWithoutRestoringOldWallet() = runBlocking {
        openDatabase()
        val backup = createEmptyBackup(manager())
        addCurrentTransaction()
        val managerWithCleanupFailure = manager(setOf(WalletRestoreStep.CLEANUP))
        managerWithCleanupFailure.inspectBackupFile(backup.name, PASSPHRASE) { backup.inputStream() }

        managerWithCleanupFailure.confirmStagedRestore()

        assertTrue(repository.observeTransactions().first().isEmpty())
        assertTrue(managerWithCleanupFailure.hasPendingRecovery())
        manager().retryPendingRecovery()
        assertFalse(manager().hasPendingRecovery())
        assertTrue(repository.observeTransactions().first().isEmpty())
    }

    private fun openDatabase() {
        context.deleteDatabase(DATABASE_NAME)
        database = Room.databaseBuilder(context, AppDatabase::class.java, DATABASE_NAME)
            .addCallback(DatabaseSeedCallback())
            .build()
        database!!.openHelper.writableDatabase
    }

    private suspend fun addCurrentTransaction() {
        val category = repository.observeCategories().first().first { it.type == TransactionType.EXPENSE }
        repository.addTransaction(
            Transaction(
                amount = 25_000,
                type = TransactionType.EXPENSE,
                categoryId = category.id,
                categoryName = category.name,
                categoryEmoji = category.emoji,
                note = "Recovery fixture",
                paymentMethod = PaymentMethod.CASH,
                timestampEpochMillis = 1_700_000_000_000L,
            ),
        )
    }

    private suspend fun createEmptyBackup(manager: AndroidWalletBackupManager): File =
        manager.createBackupCacheFile(PASSPHRASE, "recovery-test")

    private fun manager(
        failAt: Set<WalletRestoreStep> = emptySet(),
    ) = AndroidWalletBackupManager(
        context = context,
        appDatabase = requireNotNull(database),
        settingsRepository = settings,
        restoreOperations = object : WalletRestoreOperations {
            override suspend fun run(step: WalletRestoreStep, operation: suspend () -> Unit) {
                if (step == WalletRestoreStep.APPLY_DATABASE_AND_RECEIPTS && step in failAt) {
                    operation()
                    throw IOException("Injected failure after staged data was applied")
                }
                if (step in failAt) throw IOException("Injected restore operation failure")
                operation()
            }
        },
    )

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
        const val RECOVERY_DIR = "restore_recovery"
        const val RECEIPTS_DIR = "receipts"
        const val PASSPHRASE = "recovery-passphrase"
    }
}
