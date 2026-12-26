package com.example.student_wallet.feature.security

import com.example.student_wallet.core.domain.export.ExportFormat
import com.example.student_wallet.core.domain.export.ReportDocument
import com.example.student_wallet.core.domain.export.ReportExporter
import com.example.student_wallet.core.domain.model.AppLanguage
import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.ThemeMode
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.UserSettings
import com.example.student_wallet.core.domain.repository.SettingsRepository
import com.example.student_wallet.core.domain.repository.TransactionRepository
import com.example.student_wallet.feature.security.backup.BackupPreviewInfo
import com.example.student_wallet.feature.security.backup.BackupStats
import com.example.student_wallet.feature.security.backup.RestoreSummary
import com.example.student_wallet.feature.security.backup.WalletBackupCoordinator
import com.example.student_wallet.feature.security.crypto.PinHasher
import com.example.student_wallet.feature.security.lock.AppLockManager
import com.example.student_wallet.feature.security.lock.FakeSecretProtector
import com.example.student_wallet.feature.security.data.SecurityLockPrefs
import com.example.student_wallet.feature.security.data.SecurityLockStore
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SecuritySettingsWriteTest {
    private lateinit var dispatcher: TestDispatcher
    private lateinit var lockScope: CoroutineScope

    @Before fun setup() {
        dispatcher = StandardTestDispatcher()
        Dispatchers.setMain(dispatcher)
        lockScope = CoroutineScope(SupervisorJob() + dispatcher)
    }

    @After fun teardown() {
        lockScope.cancel()
        Dispatchers.resetMain()
    }

    @Test fun everySettingsWriterReportsFailureThenAllowsRetry() = kotlinx.coroutines.test.runTest(dispatcher) {
        val settings = FakeSettings()
        val locks = FakeLockStore()
        val viewModel = viewModel(settings, locks)
        val observedEffects = mutableListOf<SecurityEffect>()
        val effectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.effects.collect(observedEffects::add)
        }
        val stateJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }
        advanceUntilIdle()

        val cases = listOf(
            Triple(SecurityIntent.SelectTheme(ThemeMode.DARK), SecuritySetting.THEME) { settings.failNext = true },
            Triple(SecurityIntent.SelectCurrency(CurrencyOption.USD), SecuritySetting.CURRENCY) { settings.failNext = true },
            Triple(SecurityIntent.ToggleDynamicColor(true), SecuritySetting.DYNAMIC_COLOR) { settings.failNext = true },
            Triple(SecurityIntent.SelectLanguage(AppLanguage.EN), SecuritySetting.LANGUAGE) { settings.failNext = true },
            Triple(SecurityIntent.ToggleBiometricLock(true), SecuritySetting.BIOMETRIC_LOCK) { locks.failBiometric = true },
            Triple(SecurityIntent.SelectAutoLockSeconds(60), SecuritySetting.AUTO_LOCK_DELAY) { locks.failAutoLock = true },
        )
        cases.forEach { (intent, setting, fail) ->
            fail()
            val previousSettings = settings.flow.value
            val previousLocks = locks.flow.value
            viewModel.onIntent(intent)
            advanceUntilIdle()
            assertTrue(observedEffects.contains(SecurityEffect.SettingWriteFailed(setting)))
            assertEquals(previousSettings, settings.flow.value)
            assertEquals(previousLocks, locks.flow.value)
            assertEquals(previousSettings, viewModel.uiState.value.settings)

            when (intent) {
                is SecurityIntent.SelectTheme -> settings.failNext = false
                is SecurityIntent.SelectCurrency -> settings.failNext = false
                is SecurityIntent.ToggleDynamicColor -> settings.failNext = false
                is SecurityIntent.SelectLanguage -> settings.failNext = false
                is SecurityIntent.ToggleBiometricLock -> locks.failBiometric = false
                is SecurityIntent.SelectAutoLockSeconds -> locks.failAutoLock = false
                else -> error("Unexpected setting intent")
            }
            viewModel.onIntent(intent)
            advanceUntilIdle()
            when (intent) {
                is SecurityIntent.SelectTheme -> assertEquals(intent.themeMode, settings.flow.value.themeMode)
                is SecurityIntent.SelectCurrency -> assertEquals(intent.currency, settings.flow.value.currency)
                is SecurityIntent.ToggleDynamicColor -> assertEquals(intent.enabled, settings.flow.value.dynamicColor)
                is SecurityIntent.SelectLanguage -> assertEquals(intent.language, settings.flow.value.language)
                is SecurityIntent.ToggleBiometricLock -> assertEquals(intent.enabled, locks.flow.value.isBiometricEnabled)
                is SecurityIntent.SelectAutoLockSeconds -> assertEquals(intent.seconds, locks.flow.value.autoLockSeconds)
                else -> error("Unexpected setting intent")
            }
        }
        effectJob.cancel()
        stateJob.cancel()
    }

    @Test fun cancelledSettingsWriteDoesNotEmitOrdinaryFailure() = kotlinx.coroutines.test.runTest(dispatcher) {
        val settings = FakeSettings().apply { cancelNext = true }
        val viewModel = viewModel(settings, FakeLockStore())
        val observedEffects = mutableListOf<SecurityEffect>()
        val effectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.effects.collect(observedEffects::add)
        }

        viewModel.onIntent(SecurityIntent.SelectTheme(ThemeMode.DARK))
        advanceUntilIdle()

        assertFalse(observedEffects.any { it is SecurityEffect.SettingWriteFailed })
        assertEquals(ThemeMode.SYSTEM, settings.flow.value.themeMode)
        effectJob.cancel()
    }

    private fun viewModel(settings: FakeSettings, locks: FakeLockStore): SecurityViewModel {
        val manager = AppLockManager(
            lockStore = locks,
            pinHasher = PinHasher(defaultIterations = 1_000),
            secretProtector = FakeSecretProtector(),
            scope = lockScope,
            elapsedRealtimeMillis = { 0L },
            computeDispatcher = dispatcher,
        )
        return SecurityViewModel(settings, EmptyTransactions, EmptyExporter, manager, EmptyBackups)
    }

    private class FakeSettings : SettingsRepository {
        val flow = MutableStateFlow(UserSettings())
        var failNext = false
        var cancelNext = false
        override fun observeSettings(): Flow<UserSettings> = flow
        override suspend fun setThemeMode(themeMode: ThemeMode) = write { it.copy(themeMode = themeMode) }
        override suspend fun setCurrency(currency: CurrencyOption) = write { it.copy(currency = currency) }
        override suspend fun setDynamicColor(enabled: Boolean) = write { it.copy(dynamicColor = enabled) }
        override suspend fun setLanguage(language: AppLanguage) = write { it.copy(language = language) }
        private inline fun write(transform: (UserSettings) -> UserSettings) {
            if (cancelNext) { cancelNext = false; throw CancellationException("test cancellation") }
            if (failNext) { failNext = false; throw IllegalStateException("private injected failure") }
            flow.value = transform(flow.value)
        }
    }

    private class FakeLockStore : SecurityLockStore {
        val flow = MutableStateFlow(SecurityLockPrefs(isPinEnabled = true))
        var failBiometric = false
        var failAutoLock = false
        override val lockPrefsFlow: Flow<SecurityLockPrefs> = flow
        override suspend fun savePin(encryptedPinBlob: String) = Unit
        override suspend fun clearPinAndDisableLock() = Unit
        override suspend fun setBiometricEnabled(enabled: Boolean) {
            if (failBiometric) throw IllegalStateException("private injected failure")
            flow.value = flow.value.copy(isBiometricEnabled = enabled)
        }
        override suspend fun setAutoLockSeconds(seconds: Int) {
            if (failAutoLock) throw IllegalStateException("private injected failure")
            flow.value = flow.value.copy(autoLockSeconds = seconds)
        }
        override suspend fun recordFailedAttempt(
            failedAttempts: Int,
            lockoutUntilEpochMillis: Long,
            lockoutUntilElapsedMillis: Long,
        ) = Unit
        override suspend fun resetFailedAttempts() = Unit
    }

    private object EmptyTransactions : TransactionRepository {
        override fun observeTransactions(): Flow<List<Transaction>> = MutableStateFlow(emptyList())
        override fun observeCategories(): Flow<List<Category>> = MutableStateFlow(emptyList())
        override suspend fun addTransaction(transaction: Transaction): Long = 1L
    }

    private object EmptyExporter : ReportExporter {
        override suspend fun exportToStream(document: ReportDocument, format: ExportFormat, outputStream: OutputStream) = Unit
        override suspend fun exportToCacheFile(document: ReportDocument, format: ExportFormat, fileNamePrefix: String) =
            File(fileNamePrefix)
    }

    private object EmptyBackups : WalletBackupCoordinator {
        override suspend fun getCurrentBackupStats() = BackupStats(0, 0, 0)
        override suspend fun createBackupToStream(passphrase: String, outputStream: OutputStream) = Unit
        override suspend fun createBackupCacheFile(passphrase: String, suggestedFileName: String) = File(suggestedFileName)
        override suspend fun inspectBackupFile(fileName: String, passphrase: String, openInputStream: () -> InputStream?) =
            BackupPreviewInfo(fileName, 0L, 1, 0, 0, 0, "", UserSettings())
        override suspend fun confirmStagedRestore() = RestoreSummary(0, 0, 0)
        override suspend fun hasPendingRecovery() = false
        override suspend fun retryPendingRecovery() = Unit
        override fun discardStagedRestore() = Unit
    }
}
