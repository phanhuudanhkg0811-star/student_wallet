package com.example.student_wallet.feature.security

import com.example.student_wallet.core.domain.export.ExportFormat
import com.example.student_wallet.core.domain.export.ExportSource
import com.example.student_wallet.core.domain.model.AppLanguage
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.ThemeMode
import com.example.student_wallet.core.domain.model.UserSettings
import com.example.student_wallet.core.domain.repository.BudgetPlan
import com.example.student_wallet.feature.security.backup.BackupPreviewInfo
import com.example.student_wallet.feature.security.lock.AppLockState
import java.io.File
import java.io.InputStream
import java.io.OutputStream

enum class PinDialogMode {
    CREATE,
    CHANGE,
    DISABLE,
}

sealed interface BackupDialogState {
    data object CreatePassphrase : BackupDialogState

    data class RestoreFlow(
        val fileName: String,
        val preview: BackupPreviewInfo? = null,
        val recurringRiskAcknowledged: Boolean = false,
        val previewMismatchDetected: Boolean = false,
    ) : BackupDialogState {
        fun canConfirmRestore(isBusy: Boolean): Boolean {
            if (isBusy) return false
            val currentPreview = preview ?: return false
            val recurring = currentPreview.recurringPreview
            if (recurring.isConfirmBlocked) return false
            if (recurring.requiresAcknowledgment && !recurringRiskAcknowledged) return false
            return true
        }
    }
}

data class SecurityUiState(
    val settings: UserSettings = UserSettings(),
    val lockState: AppLockState = AppLockState(),
    val activePinDialog: PinDialogMode? = null,
    val pinDialogError: String? = null,
    val isProcessingPin: Boolean = false,
    val selectedExportSource: ExportSource = ExportSource.PersonalLedger,
    val budgetPlans: List<BudgetPlan> = emptyList(),
    val selectedBudgetPeriodKey: String? = null,
    val selectedPeriod: ReportPeriod = ReportPeriod.THIS_MONTH,
    val selectedFormat: ExportFormat = ExportFormat.PDF,
    val periodStats: PeriodStats = PeriodStats(0, 0L, 0L, 0L),
    val isExporting: Boolean = false,
    val totalTransactionCount: Int = 0,
    val activeBackupDialog: BackupDialogState? = null,
    val backupDialogError: String? = null,
    val isBackupBusy: Boolean = false,
    val recoveryPending: Boolean = false,
    val recoveryError: String? = null,
)

sealed interface SecurityIntent {
    data class SelectTheme(val themeMode: ThemeMode) : SecurityIntent
    data class ToggleDynamicColor(val enabled: Boolean) : SecurityIntent
    data class SelectCurrency(val currency: CurrencyOption) : SecurityIntent
    data class SelectLanguage(val language: AppLanguage) : SecurityIntent

    data object RequestTogglePinLock : SecurityIntent
    data object RequestChangePin : SecurityIntent
    data object DismissPinDialog : SecurityIntent
    data class SubmitCreatePin(val newPin: String) : SecurityIntent
    data class SubmitChangePin(val oldPin: String, val newPin: String) : SecurityIntent
    data class SubmitDisablePin(val currentPin: String) : SecurityIntent
    data class ToggleBiometricLock(val enabled: Boolean) : SecurityIntent
    data class SelectAutoLockSeconds(val seconds: Int) : SecurityIntent
    data object LockNowClick : SecurityIntent

    data class SelectExportSource(val source: ExportSource) : SecurityIntent
    data class SelectBudgetExportPeriod(val periodKey: String?) : SecurityIntent
    data class SelectPeriod(val period: ReportPeriod) : SecurityIntent
    data class SelectFormat(val format: ExportFormat) : SecurityIntent
    data object RequestSaveExport : SecurityIntent
    data object RequestShareExport : SecurityIntent
    data class ExportToStream(val openStream: () -> OutputStream?) : SecurityIntent

    data object OpenCreateBackupSheet : SecurityIntent
    data object RequestOpenBackupPicker : SecurityIntent
    data class RequestSaveBackup(val passphrase: String) : SecurityIntent
    data class RequestShareBackup(val passphrase: String) : SecurityIntent
    data class BackupToStream(val openStream: () -> OutputStream?) : SecurityIntent
    data class BackupFilePicked(
        val fileName: String,
        val openStream: () -> InputStream?,
    ) : SecurityIntent

    data class InspectRestoreWithPassphrase(val passphrase: String) : SecurityIntent
    data class SetRestoreRiskAcknowledged(val acknowledged: Boolean) : SecurityIntent
    data object ConfirmRestoreBackup : SecurityIntent
    data object RetryWalletRecovery : SecurityIntent
    data object DismissBackupDialog : SecurityIntent
}

sealed interface SecurityEffect {
    data class SettingWriteFailed(val setting: SecuritySetting) : SecurityEffect
    data class LaunchCreateDocument(
        val suggestedFileName: String,
        val mimeType: String,
    ) : SecurityEffect

    data class LaunchCreateBackupDocument(
        val suggestedFileName: String,
    ) : SecurityEffect

    data object LaunchOpenBackupDocument : SecurityEffect

    data class ShareExportedFile(
        val file: File,
        val mimeType: String,
        val title: String,
    ) : SecurityEffect

    data object RefreshWidgets : SecurityEffect

    data class ShowMessage(val message: String) : SecurityEffect
}

enum class SecuritySetting {
    THEME,
    CURRENCY,
    DYNAMIC_COLOR,
    LANGUAGE,
    BIOMETRIC_LOCK,
    AUTO_LOCK_DELAY,
}
