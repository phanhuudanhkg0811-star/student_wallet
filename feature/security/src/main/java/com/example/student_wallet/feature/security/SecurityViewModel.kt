package com.example.student_wallet.feature.security

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.student_wallet.core.domain.export.BudgetReportBuilder
import com.example.student_wallet.core.domain.export.ExportFormat
import com.example.student_wallet.core.domain.export.ExportSource
import com.example.student_wallet.core.domain.export.ReportDocument
import com.example.student_wallet.core.domain.export.ReportExporter
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.UserSettings
import com.example.student_wallet.core.domain.repository.BudgetLimit
import com.example.student_wallet.core.domain.repository.BudgetPlan
import com.example.student_wallet.core.domain.repository.BudgetRepository
import com.example.student_wallet.core.domain.repository.SavingGoalRepository
import com.example.student_wallet.core.domain.repository.SettingsRepository
import com.example.student_wallet.core.domain.repository.TransactionRepository
import com.example.student_wallet.core.domain.repository.WalletSavingGoal
import kotlinx.coroutines.flow.flowOf
import com.example.student_wallet.feature.security.backup.WalletBackupCoordinator
import com.example.student_wallet.feature.security.backup.WalletBackupErrorReason
import com.example.student_wallet.feature.security.backup.WalletBackupException
import com.example.student_wallet.feature.security.lock.AppLockManager
import com.example.student_wallet.feature.security.lock.AppLockState
import com.example.student_wallet.feature.security.lock.PinVerifyResult
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

class SecurityViewModel(
    private val settingsRepository: SettingsRepository,
    transactionRepository: TransactionRepository,
    private val reportExporter: ReportExporter,
    private val appLockManager: AppLockManager,
    private val backupCoordinator: WalletBackupCoordinator,
    budgetRepository: BudgetRepository? = null,
    savingGoalRepository: SavingGoalRepository? = null,
) : ViewModel() {

    private val localState = MutableStateFlow(LocalSecurityState())
    private val latestTransactions = MutableStateFlow<List<Transaction>>(emptyList())
    private val latestPlans = MutableStateFlow<List<BudgetPlan>>(emptyList())
    private val latestLimits = MutableStateFlow<List<BudgetLimit>>(emptyList())
    private val latestGoals = MutableStateFlow<List<WalletSavingGoal>>(emptyList())
    private var pendingBackupPassphrase: String? = null
    private var pendingRestoreOpenStream: (() -> InputStream?)? = null

    private val _effects = Channel<SecurityEffect>(Channel.BUFFERED)
    val effects = _effects.receiveAsFlow()

    private val budgetSnapshotFlow = combine(
        budgetRepository?.observePlans() ?: flowOf(emptyList()),
        budgetRepository?.observeBudgets() ?: flowOf(emptyList()),
        savingGoalRepository?.observeGoals() ?: flowOf(emptyList()),
    ) { plans, limits, goals ->
        Triple(plans, limits, goals)
    }

    val uiState: StateFlow<SecurityUiState> = combine(
        settingsRepository.observeSettings(),
        transactionRepository.observeTransactions(),
        appLockManager.state,
        localState,
        budgetSnapshotFlow,
    ) { settings, transactions, lockState, local, (plans, limits, goals) ->
        latestTransactions.value = transactions
        latestPlans.value = plans
        latestLimits.value = limits
        latestGoals.value = goals
        val filtered = PersonalReportBuilder.filterByPeriod(transactions, local.selectedPeriod)
        SecurityUiState(
            settings = settings,
            lockState = lockState,
            activePinDialog = local.activePinDialog,
            pinDialogError = local.pinDialogError,
            isProcessingPin = local.isProcessingPin,
            selectedExportSource = local.selectedExportSource,
            budgetPlans = plans,
            selectedBudgetPeriodKey = local.selectedBudgetPeriodKey ?: plans.firstOrNull()?.key,
            selectedPeriod = local.selectedPeriod,
            selectedFormat = local.selectedFormat,
            periodStats = PersonalReportBuilder.summarize(filtered),
            isExporting = local.isExporting,
            totalTransactionCount = transactions.count { !it.isDeleted },
            activeBackupDialog = local.activeBackupDialog,
            backupDialogError = local.backupDialogError,
            isBackupBusy = local.isBackupBusy,
            recoveryPending = local.recoveryPending,
            recoveryError = local.recoveryError,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SecurityUiState(),
    )

    init {
        refreshPendingRecovery()
    }

    fun onIntent(intent: SecurityIntent) {
        when (intent) {
            is SecurityIntent.SelectTheme -> writeSetting(SecuritySetting.THEME) {
                settingsRepository.setThemeMode(intent.themeMode)
            }
            is SecurityIntent.ToggleDynamicColor -> writeSetting(SecuritySetting.DYNAMIC_COLOR) {
                settingsRepository.setDynamicColor(intent.enabled)
            }
            is SecurityIntent.SelectCurrency -> writeSetting(SecuritySetting.CURRENCY) {
                settingsRepository.setCurrency(intent.currency)
                _effects.send(SecurityEffect.RefreshWidgets)
            }
            is SecurityIntent.SelectLanguage -> writeSetting(SecuritySetting.LANGUAGE) {
                settingsRepository.setLanguage(intent.language)
                _effects.send(SecurityEffect.RefreshWidgets)
            }
            SecurityIntent.RequestTogglePinLock -> openTogglePinDialog()
            SecurityIntent.RequestChangePin -> localState.update {
                it.copy(activePinDialog = PinDialogMode.CHANGE, pinDialogError = null)
            }
            SecurityIntent.DismissPinDialog -> localState.update {
                it.copy(activePinDialog = null, pinDialogError = null, isProcessingPin = false)
            }
            is SecurityIntent.SubmitCreatePin -> submitCreatePin(intent.newPin)
            is SecurityIntent.SubmitChangePin -> submitChangePin(intent.oldPin, intent.newPin)
            is SecurityIntent.SubmitDisablePin -> submitDisablePin(intent.currentPin)
            is SecurityIntent.ToggleBiometricLock -> writeSetting(SecuritySetting.BIOMETRIC_LOCK) {
                appLockManager.setBiometricEnabled(intent.enabled)
            }
            is SecurityIntent.SelectAutoLockSeconds -> writeSetting(SecuritySetting.AUTO_LOCK_DELAY) {
                appLockManager.setAutoLockSeconds(intent.seconds)
            }
            SecurityIntent.LockNowClick -> appLockManager.lockNow()
            is SecurityIntent.SelectExportSource -> localState.update { it.copy(selectedExportSource = intent.source) }
            is SecurityIntent.SelectBudgetExportPeriod -> localState.update { current ->
                current.copy(
                    selectedBudgetPeriodKey = intent.periodKey,
                    selectedExportSource = if (current.selectedExportSource is ExportSource.BudgetAndSavings) {
                        ExportSource.BudgetAndSavings(periodKey = intent.periodKey)
                    } else {
                        current.selectedExportSource
                    },
                )
            }
            is SecurityIntent.SelectPeriod -> localState.update { it.copy(selectedPeriod = intent.period) }
            is SecurityIntent.SelectFormat -> localState.update { it.copy(selectedFormat = intent.format) }
            SecurityIntent.RequestSaveExport -> requestSaveExport()
            SecurityIntent.RequestShareExport -> requestShareExport()
            is SecurityIntent.ExportToStream -> exportToStream(intent.openStream)
            SecurityIntent.OpenCreateBackupSheet -> openCreateBackupSheet()
            SecurityIntent.RequestOpenBackupPicker -> launchBlock {
                if (backupCoordinator.hasPendingRecovery()) {
                    localState.update { it.copy(recoveryPending = true) }
                } else {
                    _effects.send(SecurityEffect.LaunchOpenBackupDocument)
                }
            }
            is SecurityIntent.RequestSaveBackup -> requestSaveBackup(intent.passphrase)
            is SecurityIntent.RequestShareBackup -> requestShareBackup(intent.passphrase)
            is SecurityIntent.BackupToStream -> backupToStream(intent.openStream)
            is SecurityIntent.BackupFilePicked -> onBackupFilePicked(intent.fileName, intent.openStream)
            is SecurityIntent.InspectRestoreWithPassphrase -> inspectRestoreBackup(intent.passphrase)
            is SecurityIntent.SetRestoreRiskAcknowledged -> setRestoreRiskAcknowledged(intent.acknowledged)
            SecurityIntent.ConfirmRestoreBackup -> confirmRestoreBackup()
            SecurityIntent.RetryWalletRecovery -> retryWalletRecovery()
            SecurityIntent.DismissBackupDialog -> dismissBackupDialog()
        }
    }

    override fun onCleared() {
        pendingBackupPassphrase = null
        pendingRestoreOpenStream = null
        backupCoordinator.discardStagedRestore()
    }

    private fun launchBlock(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }

    private fun writeSetting(setting: SecuritySetting, write: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                write()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _effects.send(SecurityEffect.SettingWriteFailed(setting))
            }
        }
    }

    private fun openTogglePinDialog() {
        val nextMode = if (uiState.value.lockState.isPinEnabled) {
            PinDialogMode.DISABLE
        } else {
            PinDialogMode.CREATE
        }
        localState.update { it.copy(activePinDialog = nextMode, pinDialogError = null) }
    }

    private fun submitCreatePin(newPin: String) {
        viewModelScope.launch {
            localState.update { it.copy(isProcessingPin = true, pinDialogError = null) }
            try {
                appLockManager.enablePin(newPin)
                localState.update {
                    it.copy(activePinDialog = null, isProcessingPin = false, pinDialogError = null)
                }
                _effects.send(SecurityEffect.ShowMessage("Đã bật khóa ứng dụng bằng PIN 6 số."))
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                localState.update {
                    it.copy(
                        isProcessingPin = false,
                        pinDialogError = "Không thể lưu mã PIN: ${error.message ?: "Lỗi bảo mật"}",
                    )
                }
            }
        }
    }

    private fun submitChangePin(oldPin: String, newPin: String) {
        handlePinVerificationFlow(
            successMessage = "Đã đổi mã PIN thành công.",
            action = { appLockManager.changePin(oldPin, newPin) },
        )
    }

    private fun submitDisablePin(currentPin: String) {
        handlePinVerificationFlow(
            successMessage = "Đã tắt khóa ứng dụng.",
            action = { appLockManager.disablePin(currentPin) },
        )
    }

    private fun handlePinVerificationFlow(
        successMessage: String,
        action: suspend () -> PinVerifyResult,
    ) {
        viewModelScope.launch {
            localState.update { it.copy(isProcessingPin = true, pinDialogError = null) }
            when (val result = action()) {
                PinVerifyResult.Success -> {
                    localState.update {
                        it.copy(activePinDialog = null, isProcessingPin = false, pinDialogError = null)
                    }
                    _effects.send(SecurityEffect.ShowMessage(successMessage))
                }
                is PinVerifyResult.Incorrect -> {
                    localState.update {
                        it.copy(
                            isProcessingPin = false,
                            pinDialogError = "Mã PIN hiện tại không đúng (còn ${result.remainingAttempts} lần thử).",
                        )
                    }
                }
                is PinVerifyResult.LockedOut -> {
                    localState.update {
                        it.copy(activePinDialog = null, isProcessingPin = false, pinDialogError = null)
                    }
                    _effects.send(
                        SecurityEffect.ShowMessage("Nhập sai quá nhiều lần. Vui lòng thử lại sau ${result.remainingSeconds}s."),
                    )
                }
                PinVerifyResult.CorruptedKeystore -> {
                    appLockManager.resetAfterCorruptedKeystore()
                    localState.update {
                        it.copy(activePinDialog = null, isProcessingPin = false, pinDialogError = null)
                    }
                    _effects.send(SecurityEffect.ShowMessage("Khóa thiết bị thay đổi nên khóa PIN cũ đã được đặt lại."))
                }
            }
        }
    }

    private fun suggestedExportPrefix(state: SecurityUiState): String = when (state.selectedExportSource) {
        is ExportSource.BudgetAndSavings -> {
            val plan = resolveSelectedBudgetPlan(state)
            BudgetReportBuilder.suggestedFileNamePrefix(plan)
        }
        else -> PersonalReportBuilder.suggestedFileNamePrefix(state.selectedPeriod)
    }

    private fun resolveSelectedBudgetPlan(state: SecurityUiState): BudgetPlan? {
        val targetKey = state.selectedBudgetPeriodKey
            ?: (state.selectedExportSource as? ExportSource.BudgetAndSavings)?.periodKey
        return latestPlans.value.firstOrNull { it.key == targetKey } ?: latestPlans.value.firstOrNull()
    }

    private fun requestSaveExport() {
        val state = uiState.value
        val fileName = "${suggestedExportPrefix(state)}.${state.selectedFormat.extension}"
        viewModelScope.launch {
            _effects.send(
                SecurityEffect.LaunchCreateDocument(
                    suggestedFileName = fileName,
                    mimeType = state.selectedFormat.mimeType,
                ),
            )
        }
    }

    private fun exportToStream(openStream: () -> java.io.OutputStream?) {
        val state = uiState.value
        viewModelScope.launch {
            localState.update { it.copy(isExporting = true) }
            try {
                val doc = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    buildReport(state)
                }
                val stream = openStream()
                if (stream == null) {
                    _effects.send(SecurityEffect.ShowMessage("Không mở được tệp đích để lưu."))
                    return@launch
                }
                stream.use { output ->
                    reportExporter.exportToStream(doc, state.selectedFormat, output)
                }
                _effects.send(SecurityEffect.ShowMessage("Đã xuất báo cáo ${state.selectedFormat.displayLabel} thành công."))
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                _effects.send(SecurityEffect.ShowMessage("Xuất báo cáo thất bại: ${e.message ?: "Lỗi không xác định"}"))
            } finally {
                localState.update { it.copy(isExporting = false) }
            }
        }
    }

    private fun requestShareExport() {
        val state = uiState.value
        val prefix = suggestedExportPrefix(state)
        viewModelScope.launch {
            localState.update { it.copy(isExporting = true) }
            try {
                val doc = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    buildReport(state)
                }
                val file = reportExporter.exportToCacheFile(doc, state.selectedFormat, prefix)
                _effects.send(
                    SecurityEffect.ShareExportedFile(
                        file = file,
                        mimeType = state.selectedFormat.mimeType,
                        title = doc.title,
                    ),
                )
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                _effects.send(SecurityEffect.ShowMessage("Không thể tạo tệp chia sẻ: ${e.message ?: "Lỗi không xác định"}"))
            } finally {
                localState.update { it.copy(isExporting = false) }
            }
        }
    }

    private fun buildReport(state: SecurityUiState): ReportDocument = when (state.selectedExportSource) {
        is ExportSource.BudgetAndSavings -> {
            val plan = resolveSelectedBudgetPlan(state)
            val limits = if (plan != null) {
                latestLimits.value.filter { it.periodKey == plan.key }
            } else {
                latestLimits.value
            }
            BudgetReportBuilder.buildDocument(
                plan = plan,
                limits = limits,
                transactions = latestTransactions.value,
                goals = latestGoals.value,
                currency = state.settings.currency,
            )
        }
        else -> PersonalReportBuilder.buildDocument(
            transactions = latestTransactions.value,
            period = state.selectedPeriod,
            currency = state.settings.currency,
        )
    }

    private fun openCreateBackupSheet() {
        pendingBackupPassphrase = null
        pendingRestoreOpenStream = null
        backupCoordinator.discardStagedRestore()
        localState.update {
            it.copy(
                activeBackupDialog = BackupDialogState.CreatePassphrase,
                backupDialogError = null,
                isBackupBusy = false,
            )
        }
    }

    private fun requestSaveBackup(passphrase: String) {
        pendingBackupPassphrase = passphrase
        viewModelScope.launch {
            _effects.send(
                SecurityEffect.LaunchCreateBackupDocument(
                    suggestedFileName = suggestedBackupFileName(),
                ),
            )
        }
    }

    private fun backupToStream(openStream: () -> OutputStream?) {
        if (localState.value.isBackupBusy) return
        val passphrase = pendingBackupPassphrase
        pendingBackupPassphrase = null
        if (passphrase == null) {
            localState.update {
                it.copy(backupDialogError = "Phiên đặt mật khẩu đã hết hạn, vui lòng thử lại.")
            }
            return
        }
        localState.update { it.copy(isBackupBusy = true, backupDialogError = null) }
        viewModelScope.launch {
            try {
                val stream = openStream()
                if (stream == null) {
                    localState.update {
                        it.copy(isBackupBusy = false, backupDialogError = "Không mở được tệp đích để lưu bản sao lưu.")
                    }
                    return@launch
                }
                stream.use { output ->
                    backupCoordinator.createBackupToStream(passphrase, output)
                }
                localState.update {
                    it.copy(activeBackupDialog = null, backupDialogError = null, isBackupBusy = false)
                }
                _effects.send(SecurityEffect.ShowMessage("Đã tạo bản sao lưu mã hóa .wallet thành công."))
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                localState.update {
                    it.copy(
                        isBackupBusy = false,
                        backupDialogError = "Sao lưu thất bại: ${e.message ?: "Lỗi không xác định"}",
                    )
                }
            }
        }
    }

    private fun requestShareBackup(passphrase: String) {
        if (localState.value.isBackupBusy) return
        pendingBackupPassphrase = null
        localState.update { it.copy(isBackupBusy = true, backupDialogError = null) }
        viewModelScope.launch {
            try {
                val file = backupCoordinator.createBackupCacheFile(
                    passphrase = passphrase,
                    suggestedFileName = suggestedBackupFileName(),
                )
                localState.update {
                    it.copy(activeBackupDialog = null, backupDialogError = null, isBackupBusy = false)
                }
                _effects.send(
                    SecurityEffect.ShareExportedFile(
                        file = file,
                        mimeType = "application/octet-stream",
                        title = "Bản sao lưu StudentWallet (.wallet)",
                    ),
                )
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                localState.update {
                    it.copy(
                        isBackupBusy = false,
                        backupDialogError = "Không thể tạo tệp chia sẻ: ${e.message ?: "Lỗi không xác định"}",
                    )
                }
            }
        }
    }

    private fun onBackupFilePicked(fileName: String, openStream: () -> InputStream?) {
        pendingBackupPassphrase = null
        pendingRestoreOpenStream = openStream
        backupCoordinator.discardStagedRestore()
        localState.update {
            it.copy(
                activeBackupDialog = BackupDialogState.RestoreFlow(fileName = fileName, preview = null),
                backupDialogError = null,
                isBackupBusy = false,
            )
        }
    }

    private fun inspectRestoreBackup(passphrase: String) {
        if (localState.value.isBackupBusy) return
        val currentRestore = uiState.value.activeBackupDialog as? BackupDialogState.RestoreFlow ?: return
        val openStream = pendingRestoreOpenStream
        if (openStream == null) {
            localState.update {
                it.copy(backupDialogError = "Không truy cập được tệp .wallet đã chọn, vui lòng chọn lại.")
            }
            return
        }
        localState.update { it.copy(isBackupBusy = true, backupDialogError = null) }
        viewModelScope.launch {
            try {
                val preview = backupCoordinator.inspectBackupFile(
                    fileName = currentRestore.fileName,
                    passphrase = passphrase,
                    openInputStream = openStream,
                )
                localState.update {
                    it.copy(
                        activeBackupDialog = currentRestore.copy(
                            preview = preview,
                            recurringRiskAcknowledged = false,
                            previewMismatchDetected = false,
                        ),
                        backupDialogError = null,
                        isBackupBusy = false,
                    )
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                localState.update {
                    it.copy(
                        isBackupBusy = false,
                        backupDialogError = e.message ?: "Không thể giải mã tệp .wallet.",
                    )
                }
            }
        }
    }

    private fun setRestoreRiskAcknowledged(acknowledged: Boolean) {
        if (localState.value.isBackupBusy) return
        localState.update { state ->
            val currentRestore = state.activeBackupDialog as? BackupDialogState.RestoreFlow ?: return@update state
            state.copy(
                activeBackupDialog = currentRestore.copy(recurringRiskAcknowledged = acknowledged),
            )
        }
    }

    private fun confirmRestoreBackup() {
        val currentState = localState.value
        if (currentState.isBackupBusy) return
        val currentRestore = currentState.activeBackupDialog as? BackupDialogState.RestoreFlow ?: return
        if (!currentRestore.canConfirmRestore(isBusy = false)) return
        localState.update { it.copy(isBackupBusy = true, backupDialogError = null) }
        viewModelScope.launch {
            try {
                val summary = backupCoordinator.confirmStagedRestore()
                pendingRestoreOpenStream = null
                localState.update {
                    it.copy(
                        activeBackupDialog = null,
                        backupDialogError = null,
                        isBackupBusy = false,
                        recoveryPending = false,
                        recoveryError = null,
                    )
                }
                _effects.send(
                    SecurityEffect.ShowMessage(
                        "Khôi phục thành công ${summary.transactionCount} giao dịch và ${summary.receiptCount} ảnh hóa đơn.",
                    ),
                )
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                refreshPendingRecovery()
                throw cancelled
            } catch (e: Exception) {
                val recoveryPending = backupCoordinator.hasPendingRecovery()
                val backupException = e as? WalletBackupException
                val updatedPreview = if (
                    !recoveryPending &&
                    backupException?.reason == WalletBackupErrorReason.PREVIEW_MISMATCH
                ) {
                    backupException.updatedPreview
                } else {
                    null
                }
                localState.update {
                    it.copy(
                        activeBackupDialog = when {
                            recoveryPending -> null
                            updatedPreview != null -> (it.activeBackupDialog as? BackupDialogState.RestoreFlow)?.copy(
                                preview = updatedPreview,
                                recurringRiskAcknowledged = false,
                                previewMismatchDetected = true,
                            ) ?: it.activeBackupDialog
                            else -> (it.activeBackupDialog as? BackupDialogState.RestoreFlow)?.copy(
                                preview = null,
                                recurringRiskAcknowledged = false,
                                previewMismatchDetected = false,
                            ) ?: it.activeBackupDialog
                        },
                        isBackupBusy = false,
                        backupDialogError = when {
                            recoveryPending -> null
                            updatedPreview != null -> null
                            else -> e.message ?: "Khôi phục dữ liệu thất bại."
                        },
                        recoveryPending = recoveryPending,
                        recoveryError = if (recoveryPending) e.message else null,
                    )
                }
            }
        }
    }

    private fun refreshPendingRecovery() {
        viewModelScope.launch {
            try {
                val pending = backupCoordinator.hasPendingRecovery()
                localState.update { it.copy(recoveryPending = pending) }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                Unit
            }
        }
    }

    private fun retryWalletRecovery() {
        if (localState.value.isBackupBusy) return
        localState.update { it.copy(isBackupBusy = true, recoveryError = null) }
        viewModelScope.launch {
            try {
                backupCoordinator.retryPendingRecovery()
                localState.update {
                    it.copy(isBackupBusy = false, recoveryPending = false, recoveryError = null)
                }
                _effects.send(SecurityEffect.ShowMessage("Đã khôi phục ví từ bản phục hồi."))
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                localState.update {
                    it.copy(isBackupBusy = false, recoveryPending = true, recoveryError = error.message)
                }
            }
        }
    }

    private fun dismissBackupDialog() {
        if (localState.value.isBackupBusy) return
        pendingBackupPassphrase = null
        pendingRestoreOpenStream = null
        backupCoordinator.discardStagedRestore()
        localState.update {
            it.copy(activeBackupDialog = null, backupDialogError = null, isBackupBusy = false)
        }
    }

    private fun suggestedBackupFileName(): String =
        "student_wallet_${LocalDateTime.now().format(BACKUP_FILE_TIME_FORMATTER)}.wallet"

    private data class LocalSecurityState(
        val activePinDialog: PinDialogMode? = null,
        val pinDialogError: String? = null,
        val isProcessingPin: Boolean = false,
        val selectedExportSource: ExportSource = ExportSource.PersonalLedger,
        val selectedBudgetPeriodKey: String? = null,
        val selectedPeriod: ReportPeriod = ReportPeriod.THIS_MONTH,
        val selectedFormat: ExportFormat = ExportFormat.PDF,
        val isExporting: Boolean = false,
        val activeBackupDialog: BackupDialogState? = null,
        val backupDialogError: String? = null,
        val isBackupBusy: Boolean = false,
        val recoveryPending: Boolean = false,
        val recoveryError: String? = null,
    )

    private companion object {
        val BACKUP_FILE_TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd_HHmm")
    }
}
