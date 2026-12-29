package com.example.student_wallet.feature.security

import com.example.student_wallet.core.domain.backup.RecurringRestorePreview
import com.example.student_wallet.core.domain.export.ExportFormat
import com.example.student_wallet.core.domain.export.ExportSource
import com.example.student_wallet.core.domain.export.ReportDocument
import com.example.student_wallet.core.domain.export.ReportExporter
import com.example.student_wallet.core.domain.repository.BudgetLimit
import com.example.student_wallet.core.domain.repository.BudgetMove
import com.example.student_wallet.core.domain.repository.BudgetPlan
import com.example.student_wallet.core.domain.repository.BudgetRepository
import com.example.student_wallet.core.domain.repository.SavingGoalRepository
import com.example.student_wallet.core.domain.repository.WalletSavingGoal
import java.time.LocalDate
import java.time.YearMonth
import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.ThemeMode
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.model.UserSettings
import com.example.student_wallet.core.domain.repository.SettingsRepository
import com.example.student_wallet.core.domain.repository.TransactionRepository
import com.example.student_wallet.feature.security.backup.BackupPreviewInfo
import com.example.student_wallet.feature.security.backup.BackupStats
import com.example.student_wallet.feature.security.backup.RestoreSummary
import com.example.student_wallet.feature.security.backup.WalletBackupCoordinator
import com.example.student_wallet.feature.security.backup.WalletBackupErrorReason
import com.example.student_wallet.feature.security.backup.WalletBackupException
import com.example.student_wallet.feature.security.crypto.PinHasher
import com.example.student_wallet.feature.security.lock.AppLockManager
import com.example.student_wallet.feature.security.lock.FakeSecretProtector
import com.example.student_wallet.feature.security.lock.FakeSecurityLockStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets

@OptIn(ExperimentalCoroutinesApi::class)
class SecurityViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var lockScope: CoroutineScope

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        lockScope = CoroutineScope(SupervisorJob() + testDispatcher)
    }

    @After
    fun tearDown() {
        lockScope.cancel()
        Dispatchers.resetMain()
    }

    private fun createAppLockManager(): AppLockManager = AppLockManager(
        lockStore = FakeSecurityLockStore(),
        pinHasher = PinHasher(defaultIterations = 1_000),
        secretProtector = FakeSecretProtector(),
        scope = lockScope,
        elapsedRealtimeMillis = { 0L },
        computeDispatcher = testDispatcher,
    )

    @Test
    fun `theme and currency intents update SettingsRepository and state`() = runTest(testDispatcher) {
        val settingsRepo = FakeSettingsRepository()
        val txRepo = FakeTransactionRepository()
        val exporter = FakeReportExporter()
        val viewModel = SecurityViewModel(
            settingsRepo,
            txRepo,
            exporter,
            createAppLockManager(),
            FakeWalletBackupCoordinator(),
        )

        val collectJob = launch { viewModel.uiState.collect {} }
        advanceUntilIdle()

        viewModel.onIntent(SecurityIntent.SelectTheme(ThemeMode.DARK))
        viewModel.onIntent(SecurityIntent.ToggleDynamicColor(true))
        viewModel.onIntent(SecurityIntent.SelectCurrency(CurrencyOption.USD))
        advanceUntilIdle()

        assertEquals(ThemeMode.DARK, viewModel.uiState.value.settings.themeMode)
        assertTrue(viewModel.uiState.value.settings.dynamicColor)
        assertEquals(CurrencyOption.USD, viewModel.uiState.value.settings.currency)
        collectJob.cancel()
    }

    @Test
    fun `pin create and disable flow updates lockState and closes dialog`() = runTest(testDispatcher) {
        val viewModel = SecurityViewModel(
            FakeSettingsRepository(),
            FakeTransactionRepository(),
            FakeReportExporter(),
            createAppLockManager(),
            FakeWalletBackupCoordinator(),
        )

        val collectJob = launch { viewModel.uiState.collect {} }
        advanceUntilIdle()

        viewModel.onIntent(SecurityIntent.RequestTogglePinLock)
        advanceUntilIdle()
        assertEquals(PinDialogMode.CREATE, viewModel.uiState.value.activePinDialog)

        viewModel.onIntent(SecurityIntent.SubmitCreatePin("135790"))
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.lockState.isPinEnabled)
        assertNull(viewModel.uiState.value.activePinDialog)

        viewModel.onIntent(SecurityIntent.RequestTogglePinLock)
        advanceUntilIdle()
        assertEquals(PinDialogMode.DISABLE, viewModel.uiState.value.activePinDialog)

        viewModel.onIntent(SecurityIntent.SubmitDisablePin("135790"))
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.lockState.isPinEnabled)
        assertNull(viewModel.uiState.value.activePinDialog)
        collectJob.cancel()
    }

    @Test
    fun `requestSaveExport emits document effect and ExportToStream writes report`() = runTest(testDispatcher) {
        val settingsRepo = FakeSettingsRepository()
        val txRepo = FakeTransactionRepository(
            listOf(
                Transaction(
                    id = 1L,
                    amount = 45_000L,
                    type = TransactionType.EXPENSE,
                    categoryId = 1L,
                    categoryName = "Ăn uống",
                    categoryEmoji = "🍜",
                    note = "Phở",
                    paymentMethod = PaymentMethod.CASH,
                    timestampEpochMillis = System.currentTimeMillis(),
                ),
            ),
        )
        val exporter = FakeReportExporter()
        val viewModel = SecurityViewModel(
            settingsRepo,
            txRepo,
            exporter,
            createAppLockManager(),
            FakeWalletBackupCoordinator(),
        )

        val collectJob = launch { viewModel.uiState.collect {} }
        advanceUntilIdle()

        viewModel.onIntent(SecurityIntent.SelectFormat(ExportFormat.CSV))
        advanceUntilIdle()

        viewModel.onIntent(SecurityIntent.RequestSaveExport)
        val createEffect = viewModel.effects.first() as SecurityEffect.LaunchCreateDocument
        assertEquals(ExportFormat.CSV.mimeType, createEffect.mimeType)
        assertTrue(createEffect.suggestedFileName.endsWith(".csv"))

        val buffer = ByteArrayOutputStream()
        viewModel.onIntent(SecurityIntent.ExportToStream { buffer })
        advanceUntilIdle()

        val messageEffect = viewModel.effects.first() as SecurityEffect.ShowMessage
        assertTrue(messageEffect.message.contains("thành công"))
        assertEquals("CSV:Báo cáo", String(buffer.toByteArray(), StandardCharsets.UTF_8))
        collectJob.cancel()
    }

    @Test
    fun `budgetAndSavings export source uses BudgetReportBuilder prefix and exports to stream`() = runTest(testDispatcher) {
        val plan = BudgetPlan(
            start = LocalDate.of(2026, 12, 1),
            end = LocalDate.of(2026, 12, 31),
            income = 5_000_000L,
        )
        val limit = BudgetLimit(
            periodKey = plan.key,
            categoryId = 1L,
            name = "Ăn uống",
            amount = 2_000_000L,
        )
        val goal = WalletSavingGoal(
            id = 1L,
            name = "Laptop",
            target = 15_000_000L,
            saved = 3_000_000L,
            daily = 100_000L,
        )
        val exporter = FakeReportExporter()
        val viewModel = SecurityViewModel(
            settingsRepository = FakeSettingsRepository(),
            transactionRepository = FakeTransactionRepository(),
            reportExporter = exporter,
            appLockManager = createAppLockManager(),
            backupCoordinator = FakeWalletBackupCoordinator(),
            budgetRepository = FakeBudgetRepository(listOf(plan), listOf(limit)),
            savingGoalRepository = FakeSavingGoalRepository(listOf(goal)),
        )

        val collectJob = launch { viewModel.uiState.collect {} }
        advanceUntilIdle()

        viewModel.onIntent(SecurityIntent.SelectExportSource(ExportSource.BudgetAndSavings(plan.key)))
        viewModel.onIntent(SecurityIntent.SelectFormat(ExportFormat.XLSX))
        advanceUntilIdle()

        viewModel.onIntent(SecurityIntent.RequestSaveExport)
        val createEffect = viewModel.effects.first() as SecurityEffect.LaunchCreateDocument
        assertEquals(ExportFormat.XLSX.mimeType, createEffect.mimeType)
        assertTrue(createEffect.suggestedFileName.startsWith("StudentWallet_Budget_"))
        assertTrue(createEffect.suggestedFileName.endsWith(".xlsx"))

        val buffer = ByteArrayOutputStream()
        viewModel.onIntent(SecurityIntent.ExportToStream { buffer })
        advanceUntilIdle()

        val messageEffect = viewModel.effects.first() as SecurityEffect.ShowMessage
        assertTrue(messageEffect.message.contains("thành công"))
        assertNotNull(exporter.lastDocument)
        collectJob.cancel()
    }

    @Test
    fun `requestShareExport emits ShareExportedFile and resets isExporting on success and failure`() = runTest(testDispatcher) {
        val plan = BudgetPlan(
            start = LocalDate.of(2026, 12, 1),
            end = LocalDate.of(2026, 12, 31),
            income = 5_000_000L,
        )
        val exporter = FakeReportExporter()
        val viewModel = SecurityViewModel(
            settingsRepository = FakeSettingsRepository(),
            transactionRepository = FakeTransactionRepository(),
            reportExporter = exporter,
            appLockManager = createAppLockManager(),
            backupCoordinator = FakeWalletBackupCoordinator(),
            budgetRepository = FakeBudgetRepository(listOf(plan)),
            savingGoalRepository = FakeSavingGoalRepository(),
        )
        val collectJob = launch { viewModel.uiState.collect {} }
        advanceUntilIdle()

        // PersonalLedger share
        viewModel.onIntent(SecurityIntent.SelectExportSource(ExportSource.PersonalLedger))
        viewModel.onIntent(SecurityIntent.SelectFormat(ExportFormat.CSV))
        advanceUntilIdle()
        viewModel.onIntent(SecurityIntent.RequestShareExport)
        val personalShare = viewModel.effects.first() as SecurityEffect.ShareExportedFile
        advanceUntilIdle()
        assertEquals(ExportFormat.CSV.mimeType, personalShare.mimeType)
        assertFalse(viewModel.uiState.value.isExporting)

        // BudgetAndSavings share
        viewModel.onIntent(SecurityIntent.SelectExportSource(ExportSource.BudgetAndSavings(plan.key)))
        viewModel.onIntent(SecurityIntent.SelectFormat(ExportFormat.XLSX))
        advanceUntilIdle()
        viewModel.onIntent(SecurityIntent.RequestShareExport)
        val budgetShare = viewModel.effects.first() as SecurityEffect.ShareExportedFile
        advanceUntilIdle()
        assertEquals(ExportFormat.XLSX.mimeType, budgetShare.mimeType)
        assertFalse(viewModel.uiState.value.isExporting)

        // Failure resets isExporting = false
        exporter.failNext = true
        viewModel.onIntent(SecurityIntent.RequestShareExport)
        val errEffect = viewModel.effects.first() as SecurityEffect.ShowMessage
        advanceUntilIdle()
        assertTrue(errEffect.message.isNotBlank())
        assertFalse(viewModel.uiState.value.isExporting)
        collectJob.cancel()
    }

    @Test
    fun `backup save flow launches wallet document and writes encrypted bytes`() = runTest(testDispatcher) {
        val backupCoordinator = FakeWalletBackupCoordinator()
        val viewModel = SecurityViewModel(
            FakeSettingsRepository(),
            FakeTransactionRepository(),
            FakeReportExporter(),
            createAppLockManager(),
            backupCoordinator,
        )

        val collectJob = launch { viewModel.uiState.collect {} }
        advanceUntilIdle()

        viewModel.onIntent(SecurityIntent.OpenCreateBackupSheet)
        advanceUntilIdle()
        assertEquals(BackupDialogState.CreatePassphrase, viewModel.uiState.value.activeBackupDialog)

        viewModel.onIntent(SecurityIntent.RequestSaveBackup("Secret#2026"))
        val createEffect = viewModel.effects.first() as SecurityEffect.LaunchCreateBackupDocument
        assertTrue(createEffect.suggestedFileName.endsWith(".wallet"))

        val buffer = ByteArrayOutputStream()
        viewModel.onIntent(SecurityIntent.BackupToStream { buffer })
        advanceUntilIdle()

        val msg = viewModel.effects.first() as SecurityEffect.ShowMessage
        assertTrue(msg.message.contains("thành công"))
        assertNull(viewModel.uiState.value.activeBackupDialog)
        assertEquals("WALLET:Secret#2026", String(buffer.toByteArray(), StandardCharsets.UTF_8))
        collectJob.cancel()
    }

    @Test
    fun `two-step restore verifies passphrase shows preview and confirms replacement`() = runTest(testDispatcher) {
        val backupCoordinator = FakeWalletBackupCoordinator(expectedPassphrase = "Pass@999")
        val viewModel = SecurityViewModel(
            FakeSettingsRepository(),
            FakeTransactionRepository(),
            FakeReportExporter(),
            createAppLockManager(),
            backupCoordinator,
        )

        val collectJob = launch { viewModel.uiState.collect {} }
        advanceUntilIdle()

        viewModel.onIntent(
            SecurityIntent.BackupFilePicked(
                fileName = "backup_nov.wallet",
                openStream = { ByteArrayInputStream("encrypted".toByteArray()) },
            ),
        )
        advanceUntilIdle()

        val initialDialog = viewModel.uiState.value.activeBackupDialog as BackupDialogState.RestoreFlow
        assertEquals("backup_nov.wallet", initialDialog.fileName)
        assertNull(initialDialog.preview)

        viewModel.onIntent(SecurityIntent.InspectRestoreWithPassphrase("WrongPass"))
        advanceUntilIdle()
        assertNotNull(viewModel.uiState.value.backupDialogError)
        assertNull((viewModel.uiState.value.activeBackupDialog as BackupDialogState.RestoreFlow).preview)

        viewModel.onIntent(SecurityIntent.InspectRestoreWithPassphrase("Pass@999"))
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.backupDialogError)
        val previewDialog = viewModel.uiState.value.activeBackupDialog as BackupDialogState.RestoreFlow
        assertEquals(18, previewDialog.preview?.transactionCount)

        viewModel.onIntent(SecurityIntent.ConfirmRestoreBackup)
        advanceUntilIdle()
        assertTrue(backupCoordinator.confirmedRestore)
        assertNull(viewModel.uiState.value.activeBackupDialog)
        val msg = viewModel.effects.first() as SecurityEffect.ShowMessage
        assertTrue(msg.message.contains("18 giao dịch"))
        collectJob.cancel()
    }

    @Test
    fun `pending recovery remains visible after retry failure and clears after success`() = runTest(testDispatcher) {
        val coordinator = FakeWalletBackupCoordinator().apply { pendingRecovery = true }
        val viewModel = SecurityViewModel(
            FakeSettingsRepository(),
            FakeTransactionRepository(),
            FakeReportExporter(),
            createAppLockManager(),
            coordinator,
        )
        val collectJob = launch { viewModel.uiState.collect {} }
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.recoveryPending)

        coordinator.retryError = true
        viewModel.onIntent(SecurityIntent.RetryWalletRecovery)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.recoveryPending)
        assertNotNull(viewModel.uiState.value.recoveryError)

        coordinator.retryError = false
        viewModel.onIntent(SecurityIntent.RetryWalletRecovery)
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.recoveryPending)
        collectJob.cancel()
    }

    @Test
    fun `confirmRestore_enteringRecoveryNeeded_dismissesRestoreDialogAndExposesRecoveryBanner`() = runTest(testDispatcher) {
        val coordinator = FakeWalletBackupCoordinator(expectedPassphrase = "Pass@999").apply {
            confirmThrowsRecoveryNeeded = true
        }
        val viewModel = SecurityViewModel(
            FakeSettingsRepository(),
            FakeTransactionRepository(),
            FakeReportExporter(),
            createAppLockManager(),
            coordinator,
        )
        val collectJob = launch { viewModel.uiState.collect {} }
        advanceUntilIdle()

        viewModel.onIntent(
            SecurityIntent.BackupFilePicked(
                fileName = "backup.wallet",
                openStream = { ByteArrayInputStream("encrypted".toByteArray()) },
            ),
        )
        advanceUntilIdle()
        viewModel.onIntent(SecurityIntent.InspectRestoreWithPassphrase("Pass@999"))
        advanceUntilIdle()

        viewModel.onIntent(SecurityIntent.ConfirmRestoreBackup)
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.activeBackupDialog)
        assertNull(viewModel.uiState.value.backupDialogError)
        assertFalse(viewModel.uiState.value.isBackupBusy)
        assertTrue(viewModel.uiState.value.recoveryPending)
        assertNotNull(viewModel.uiState.value.recoveryError)
        collectJob.cancel()
    }

    @Test
    fun `confirmRestore_ignoresDuplicateTapWhileBusy`() = runTest(testDispatcher) {
        val gate = CompletableDeferred<RestoreSummary>()
        val coordinator = FakeWalletBackupCoordinator(expectedPassphrase = "Pass@999").apply {
            confirmGate = gate
        }
        val viewModel = SecurityViewModel(
            FakeSettingsRepository(),
            FakeTransactionRepository(),
            FakeReportExporter(),
            createAppLockManager(),
            coordinator,
        )
        val collectJob = launch { viewModel.uiState.collect {} }
        advanceUntilIdle()

        viewModel.onIntent(
            SecurityIntent.BackupFilePicked(
                fileName = "backup.wallet",
                openStream = { ByteArrayInputStream("encrypted".toByteArray()) },
            ),
        )
        advanceUntilIdle()
        viewModel.onIntent(SecurityIntent.InspectRestoreWithPassphrase("Pass@999"))
        advanceUntilIdle()

        viewModel.onIntent(SecurityIntent.ConfirmRestoreBackup)
        viewModel.onIntent(SecurityIntent.ConfirmRestoreBackup)
        testDispatcher.scheduler.runCurrent()

        assertEquals(1, coordinator.confirmCallCount)
        assertTrue(viewModel.uiState.value.isBackupBusy)

        gate.complete(RestoreSummary(18, 7, 2))
        advanceUntilIdle()

        assertEquals(1, coordinator.confirmCallCount)
        assertFalse(viewModel.uiState.value.isBackupBusy)
        assertNull(viewModel.uiState.value.activeBackupDialog)
        collectJob.cancel()
    }

    @Test
    fun `dismissBackupDialog_isIgnoredWhileBackupBusy`() = runTest(testDispatcher) {
        val gate = CompletableDeferred<RestoreSummary>()
        val coordinator = FakeWalletBackupCoordinator(expectedPassphrase = "Pass@999").apply {
            confirmGate = gate
        }
        val viewModel = SecurityViewModel(
            FakeSettingsRepository(),
            FakeTransactionRepository(),
            FakeReportExporter(),
            createAppLockManager(),
            coordinator,
        )
        val collectJob = launch { viewModel.uiState.collect {} }
        advanceUntilIdle()

        viewModel.onIntent(
            SecurityIntent.BackupFilePicked(
                fileName = "backup.wallet",
                openStream = { ByteArrayInputStream("encrypted".toByteArray()) },
            ),
        )
        advanceUntilIdle()
        viewModel.onIntent(SecurityIntent.InspectRestoreWithPassphrase("Pass@999"))
        advanceUntilIdle()

        viewModel.onIntent(SecurityIntent.ConfirmRestoreBackup)
        testDispatcher.scheduler.runCurrent()
        assertTrue(viewModel.uiState.value.isBackupBusy)

        val discardsBeforeDismiss = coordinator.discardCallCount
        viewModel.onIntent(SecurityIntent.DismissBackupDialog)
        advanceUntilIdle()

        assertNotNull(viewModel.uiState.value.activeBackupDialog)
        assertTrue(viewModel.uiState.value.isBackupBusy)
        assertEquals(discardsBeforeDismiss, coordinator.discardCallCount)

        gate.complete(RestoreSummary(18, 7, 2))
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.activeBackupDialog)
        assertFalse(viewModel.uiState.value.isBackupBusy)
        collectJob.cancel()
    }

    @Test
    fun `destructiveZero presentEmpty and allOrphaned require explicit acknowledgment before confirming`() =
        runTest(testDispatcher) {
            val cases = listOf(
                RecurringRestorePreview.DestructiveZero(
                    reason = RecurringRestorePreview.DestructiveZero.Reason.PRESENT_EMPTY,
                    skippedCount = 0,
                ),
                RecurringRestorePreview.DestructiveZero(
                    reason = RecurringRestorePreview.DestructiveZero.Reason.ALL_ORPHANED,
                    skippedCount = 2,
                ),
            )
            for (previewOutcome in cases) {
                val coordinator = FakeWalletBackupCoordinator(expectedPassphrase = "Pass@999").apply {
                    nextRecurringPreview = previewOutcome
                }
                val viewModel = SecurityViewModel(
                    FakeSettingsRepository(),
                    FakeTransactionRepository(),
                    FakeReportExporter(),
                    createAppLockManager(),
                    coordinator,
                )
                val collectJob = launch { viewModel.uiState.collect {} }
                advanceUntilIdle()

                viewModel.onIntent(
                    SecurityIntent.BackupFilePicked("backup.wallet") {
                        ByteArrayInputStream("encrypted".toByteArray())
                    },
                )
                advanceUntilIdle()
                viewModel.onIntent(SecurityIntent.InspectRestoreWithPassphrase("Pass@999"))
                advanceUntilIdle()

                val beforeAck = viewModel.uiState.value.activeBackupDialog as BackupDialogState.RestoreFlow
                assertEquals(previewOutcome, beforeAck.preview?.recurringPreview)
                assertFalse(beforeAck.recurringRiskAcknowledged)
                assertFalse(beforeAck.canConfirmRestore(isBusy = false))

                // Confirm attempt while unchecked is blocked.
                viewModel.onIntent(SecurityIntent.ConfirmRestoreBackup)
                advanceUntilIdle()
                assertEquals(0, coordinator.confirmCallCount)

                // Acknowledging enables confirmation.
                viewModel.onIntent(SecurityIntent.SetRestoreRiskAcknowledged(true))
                advanceUntilIdle()
                val afterAck = viewModel.uiState.value.activeBackupDialog as BackupDialogState.RestoreFlow
                assertTrue(afterAck.canConfirmRestore(isBusy = false))

                viewModel.onIntent(SecurityIntent.ConfirmRestoreBackup)
                advanceUntilIdle()
                assertEquals(1, coordinator.confirmCallCount)
                assertTrue(coordinator.confirmedRestore)
                assertNull(viewModel.uiState.value.activeBackupDialog)
                collectJob.cancel()
            }
        }

    @Test
    fun `older schema Unavailable requires explicit acknowledgment before confirming`() = runTest(testDispatcher) {
        val coordinator = FakeWalletBackupCoordinator(expectedPassphrase = "Pass@999").apply {
            nextRecurringPreview = RecurringRestorePreview.Unavailable
        }
        val viewModel = SecurityViewModel(
            FakeSettingsRepository(),
            FakeTransactionRepository(),
            FakeReportExporter(),
            createAppLockManager(),
            coordinator,
        )
        val collectJob = launch { viewModel.uiState.collect {} }
        advanceUntilIdle()

        viewModel.onIntent(
            SecurityIntent.BackupFilePicked("legacy.wallet") { ByteArrayInputStream("encrypted".toByteArray()) },
        )
        advanceUntilIdle()
        viewModel.onIntent(SecurityIntent.InspectRestoreWithPassphrase("Pass@999"))
        advanceUntilIdle()

        val flow = viewModel.uiState.value.activeBackupDialog as BackupDialogState.RestoreFlow
        assertEquals(RecurringRestorePreview.Unavailable, flow.preview?.recurringPreview)
        assertFalse(flow.canConfirmRestore(isBusy = false))

        viewModel.onIntent(SecurityIntent.ConfirmRestoreBackup)
        advanceUntilIdle()
        assertEquals(0, coordinator.confirmCallCount)

        viewModel.onIntent(SecurityIntent.SetRestoreRiskAcknowledged(true))
        advanceUntilIdle()
        viewModel.onIntent(SecurityIntent.ConfirmRestoreBackup)
        advanceUntilIdle()
        assertEquals(1, coordinator.confirmCallCount)
        assertTrue(coordinator.confirmedRestore)
        collectJob.cancel()
    }

    @Test
    fun `invalid recurring payload hard-blocks confirmation even if acknowledgment is toggled`() =
        runTest(testDispatcher) {
            val coordinator = FakeWalletBackupCoordinator(expectedPassphrase = "Pass@999").apply {
                nextRecurringPreview = RecurringRestorePreview.InvalidPayload
            }
            val viewModel = SecurityViewModel(
                FakeSettingsRepository(),
                FakeTransactionRepository(),
                FakeReportExporter(),
                createAppLockManager(),
                coordinator,
            )
            val collectJob = launch { viewModel.uiState.collect {} }
            advanceUntilIdle()

            viewModel.onIntent(
                SecurityIntent.BackupFilePicked("corrupt.wallet") { ByteArrayInputStream("encrypted".toByteArray()) },
            )
            advanceUntilIdle()
            viewModel.onIntent(SecurityIntent.InspectRestoreWithPassphrase("Pass@999"))
            advanceUntilIdle()

            viewModel.onIntent(SecurityIntent.SetRestoreRiskAcknowledged(true))
            advanceUntilIdle()
            val flow = viewModel.uiState.value.activeBackupDialog as BackupDialogState.RestoreFlow
            assertFalse(flow.canConfirmRestore(isBusy = false))

            viewModel.onIntent(SecurityIntent.ConfirmRestoreBackup)
            advanceUntilIdle()
            assertEquals(0, coordinator.confirmCallCount)
            assertFalse(coordinator.confirmedRestore)
            collectJob.cancel()
        }

    @Test
    fun `preview mismatch updates preview, resets acknowledgment, blocks until reviewed, and allows renewed confirm`() =
        runTest(testDispatcher) {
            val initialPreview = RecurringRestorePreview.Replace(validCount = 1, skippedCount = 0)
            val mismatchedPreview = RecurringRestorePreview.DestructiveZero(
                reason = RecurringRestorePreview.DestructiveZero.Reason.ALL_ORPHANED,
                skippedCount = 1,
            )
            val coordinator = FakeWalletBackupCoordinator(expectedPassphrase = "Pass@999").apply {
                nextRecurringPreview = initialPreview
                confirmMismatchNext = mismatchedPreview
            }
            val viewModel = SecurityViewModel(
                FakeSettingsRepository(),
                FakeTransactionRepository(),
                FakeReportExporter(),
                createAppLockManager(),
                coordinator,
            )
            val collectJob = launch { viewModel.uiState.collect {} }
            advanceUntilIdle()

            viewModel.onIntent(
                SecurityIntent.BackupFilePicked("backup.wallet") { ByteArrayInputStream("encrypted".toByteArray()) },
            )
            advanceUntilIdle()
            viewModel.onIntent(SecurityIntent.InspectRestoreWithPassphrase("Pass@999"))
            advanceUntilIdle()

            // First confirm detects mismatch and returns updated preview for renewed review.
            viewModel.onIntent(SecurityIntent.ConfirmRestoreBackup)
            advanceUntilIdle()
            assertEquals(1, coordinator.confirmCallCount)
            assertFalse(coordinator.confirmedRestore)

            val updatedDialog = viewModel.uiState.value.activeBackupDialog as BackupDialogState.RestoreFlow
            assertEquals(mismatchedPreview, updatedDialog.preview?.recurringPreview)
            assertTrue(updatedDialog.previewMismatchDetected)
            assertFalse(updatedDialog.recurringRiskAcknowledged)
            assertFalse(updatedDialog.canConfirmRestore(isBusy = false))

            // Blocked until user acknowledges updated DestructiveZero preview.
            viewModel.onIntent(SecurityIntent.ConfirmRestoreBackup)
            advanceUntilIdle()
            assertEquals(1, coordinator.confirmCallCount)

            viewModel.onIntent(SecurityIntent.SetRestoreRiskAcknowledged(true))
            advanceUntilIdle()
            viewModel.onIntent(SecurityIntent.ConfirmRestoreBackup)
            advanceUntilIdle()

            assertEquals(2, coordinator.confirmCallCount)
            assertTrue(coordinator.confirmedRestore)
            assertNull(viewModel.uiState.value.activeBackupDialog)
            collectJob.cancel()
        }

    private class FakeSettingsRepository : SettingsRepository {
        private val flow = MutableStateFlow(UserSettings())
        override fun observeSettings(): Flow<UserSettings> = flow
        override suspend fun setThemeMode(themeMode: ThemeMode) {
            flow.value = flow.value.copy(themeMode = themeMode)
        }
        override suspend fun setCurrency(currency: CurrencyOption) {
            flow.value = flow.value.copy(currency = currency)
        }
        override suspend fun setDynamicColor(enabled: Boolean) {
            flow.value = flow.value.copy(dynamicColor = enabled)
        }
    }

    private class FakeTransactionRepository(
        initial: List<Transaction> = emptyList(),
    ) : TransactionRepository {
        private val flow = MutableStateFlow(initial)
        override fun observeTransactions(): Flow<List<Transaction>> = flow
        override fun observeCategories(): Flow<List<Category>> = MutableStateFlow(emptyList())
        override suspend fun addTransaction(transaction: Transaction): Long = 1L
    }

    private class FakeReportExporter : ReportExporter {
        var lastDocument: ReportDocument? = null
        var failNext: Boolean = false
        override suspend fun exportToStream(
            document: ReportDocument,
            format: ExportFormat,
            outputStream: OutputStream,
        ) {
            if (failNext) {
                failNext = false
                error("export boom")
            }
            lastDocument = document
            outputStream.write("${format.name}:Báo cáo".toByteArray(StandardCharsets.UTF_8))
        }

        override suspend fun exportToCacheFile(
            document: ReportDocument,
            format: ExportFormat,
            fileNamePrefix: String,
        ): File {
            if (failNext) {
                failNext = false
                error("share boom")
            }
            lastDocument = document
            return File("${fileNamePrefix}.${format.extension}")
        }
    }

    private class FakeBudgetRepository(
        plans: List<BudgetPlan> = emptyList(),
        limits: List<BudgetLimit> = emptyList(),
    ) : BudgetRepository {
        private val plansFlow = MutableStateFlow(plans)
        private val limitsFlow = MutableStateFlow(limits)
        override fun observePlans(): Flow<List<BudgetPlan>> = plansFlow
        override fun observeBudgets(): Flow<List<BudgetLimit>> = limitsFlow
        override fun observeMoves(): Flow<List<BudgetMove>> = MutableStateFlow(emptyList())
        override fun observeMonthlyTotalLimit(yearMonth: YearMonth): Flow<Long?> = MutableStateFlow(null)
        override suspend fun savePlan(plan: BudgetPlan) = Unit
        override suspend fun setLimit(limit: BudgetLimit) = Unit
        override suspend fun removeLimit(periodKey: String, categoryId: Long): BudgetLimit? = null
        override suspend fun toggleAlerts(periodKey: String, categoryId: Long) = Unit
        override suspend fun transfer(periodKey: String, from: Long, to: Long, amount: Long) = Unit
        override suspend fun markNotified(periodKey: String, categoryId: Long, tier: Int) = Unit
    }

    private class FakeSavingGoalRepository(
        goals: List<WalletSavingGoal> = emptyList(),
    ) : SavingGoalRepository {
        private val goalsFlow = MutableStateFlow(goals)
        override fun observeGoals(): Flow<List<WalletSavingGoal>> = goalsFlow
        override fun observeTotalSavedAmount(): Flow<Long> = MutableStateFlow(goalsFlow.value.sumOf { it.saved })
        override suspend fun createGoal(name: String, target: Long, daily: Long) = Unit
        override suspend fun updateGoal(id: Long, name: String, target: Long, daily: Long) = Unit
        override suspend fun contribute(id: Long, amount: Long, note: String) = Unit
    }

    private class FakeWalletBackupCoordinator(
        private val expectedPassphrase: String = "Secret#2026",
    ) : WalletBackupCoordinator {
        var confirmedRestore = false
        var pendingRecovery = false
        var retryError = false
        var confirmThrowsRecoveryNeeded = false
        var confirmMismatchNext: RecurringRestorePreview? = null
        var nextRecurringPreview: RecurringRestorePreview = RecurringRestorePreview.Retain
        var confirmGate: CompletableDeferred<RestoreSummary>? = null
        var confirmCallCount = 0
        var discardCallCount = 0
        private var hasStaged = false
        private var lastPreview: BackupPreviewInfo? = null

        override suspend fun getCurrentBackupStats(): BackupStats = BackupStats(18, 7, 2)

        override suspend fun createBackupToStream(passphrase: String, outputStream: OutputStream) {
            outputStream.write("WALLET:$passphrase".toByteArray(StandardCharsets.UTF_8))
        }

        override suspend fun createBackupCacheFile(passphrase: String, suggestedFileName: String): File =
            File(suggestedFileName)

        override suspend fun inspectBackupFile(
            fileName: String,
            passphrase: String,
            openInputStream: () -> InputStream?,
        ): BackupPreviewInfo {
            if (passphrase != expectedPassphrase) {
                throw WalletBackupException(
                    WalletBackupErrorReason.WRONG_PASSWORD,
                    "Mật khẩu giải mã không đúng.",
                )
            }
            hasStaged = true
            val preview = BackupPreviewInfo(
                fileName = fileName,
                createdAtEpochMillis = 1_764_000_000_000L,
                dbVersion = 1,
                transactionCount = 18,
                categoryCount = 7,
                receiptCount = 2,
                checksumShortHex = "abcdef123456",
                settings = UserSettings(),
                recurringPreview = nextRecurringPreview,
            )
            lastPreview = preview
            return preview
        }

        override suspend fun confirmStagedRestore(): RestoreSummary {
            confirmCallCount++
            check(hasStaged)
            confirmGate?.let { gate ->
                val result = gate.await()
                confirmedRestore = true
                hasStaged = false
                return result
            }
            confirmMismatchNext?.let { updatedRecurring ->
                confirmMismatchNext = null
                val updatedPreview = requireNotNull(lastPreview).copy(recurringPreview = updatedRecurring)
                lastPreview = updatedPreview
                throw WalletBackupException(
                    reason = WalletBackupErrorReason.PREVIEW_MISMATCH,
                    message = "Preview mismatch",
                    updatedPreview = updatedPreview,
                )
            }
            if (confirmThrowsRecoveryNeeded) {
                hasStaged = false
                pendingRecovery = true
                throw WalletBackupException(
                    WalletBackupErrorReason.RECOVERY_NEEDED,
                    "Cần khôi phục ví.",
                )
            }
            confirmedRestore = true
            hasStaged = false
            return RestoreSummary(18, 7, 2)
        }

        override suspend fun hasPendingRecovery(): Boolean = pendingRecovery

        override suspend fun retryPendingRecovery() {
            if (retryError) throw WalletBackupException(
                WalletBackupErrorReason.RECOVERY_NEEDED,
                "Thử lại sau.",
            )
            pendingRecovery = false
        }

        override fun discardStagedRestore() {
            discardCallCount++
            hasStaged = false
        }
    }
}
