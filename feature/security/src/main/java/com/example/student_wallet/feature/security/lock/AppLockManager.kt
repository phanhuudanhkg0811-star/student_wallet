package com.example.student_wallet.feature.security.lock

import com.example.student_wallet.feature.security.crypto.PinHasher
import com.example.student_wallet.feature.security.crypto.SecretProtector
import com.example.student_wallet.feature.security.data.SecurityLockPrefs
import com.example.student_wallet.feature.security.data.SecurityLockStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.ceil

data class AppLockState(
    val isInitialized: Boolean = false,
    val isLocked: Boolean = false,
    val isPinEnabled: Boolean = false,
    val isBiometricEnabled: Boolean = false,
    val autoLockSeconds: Int = SecurityLockPrefs.DEFAULT_AUTO_LOCK_SECONDS,
    val failedAttempts: Int = 0,
    val lockoutUntilEpochMillis: Long = 0L,
    val lockoutUntilElapsedMillis: Long = 0L,
)

sealed interface PinVerifyResult {
    data object Success : PinVerifyResult
    data class Incorrect(val remainingAttempts: Int) : PinVerifyResult
    data class LockedOut(val remainingSeconds: Long) : PinVerifyResult
    data object CorruptedKeystore : PinVerifyResult
}

/**
 * Coordinates PIN verification, biometric unlock, and 30-second background auto-lock across
 * `:app` and `:feature:security`.
 */
class AppLockManager(
    private val lockStore: SecurityLockStore,
    private val pinHasher: PinHasher,
    private val secretProtector: SecretProtector,
    private val scope: CoroutineScope,
    private val elapsedRealtimeMillis: () -> Long,
    private val wallClockEpochMillis: () -> Long = { System.currentTimeMillis() },
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {

    private val _state = MutableStateFlow(AppLockState())
    val state: StateFlow<AppLockState> = _state.asStateFlow()

    private val pinMutex = Mutex()

    @Volatile
    private var latestPrefs = SecurityLockPrefs()

    @Volatile
    private var backgroundedElapsedMillis: Long? = null

    init {
        scope.launch {
            lockStore.lockPrefsFlow.collect { prefs ->
                latestPrefs = prefs
                _state.update { current ->
                    val shouldLock = when {
                        !prefs.isPinEnabled -> false
                        !current.isInitialized -> true // Lock immediately on cold start when PIN is enabled
                        else -> current.isLocked
                    }
                    current.copy(
                        isInitialized = true,
                        isLocked = shouldLock,
                        isPinEnabled = prefs.isPinEnabled,
                        isBiometricEnabled = prefs.isBiometricEnabled,
                        autoLockSeconds = prefs.autoLockSeconds,
                        failedAttempts = prefs.failedAttempts,
                        lockoutUntilEpochMillis = prefs.lockoutUntilEpochMillis,
                        lockoutUntilElapsedMillis = prefs.lockoutUntilElapsedMillis,
                    )
                }
            }
        }
    }

    fun onAppBackgrounded() {
        if (backgroundedElapsedMillis == null) {
            backgroundedElapsedMillis = elapsedRealtimeMillis()
        }
    }

    fun enforceAutoLockIfExpired() {
        val backgroundAt = backgroundedElapsedMillis ?: return
        val prefs = latestPrefs
        if (!prefs.isPinEnabled) return
        val elapsedMs = elapsedRealtimeMillis() - backgroundAt
        if (elapsedMs >= prefs.autoLockSeconds * 1000L) {
            backgroundedElapsedMillis = null
            _state.update { it.copy(isLocked = true) }
        }
    }

    fun onAppForegrounded() {
        val backgroundAt = backgroundedElapsedMillis ?: return
        backgroundedElapsedMillis = null
        val prefs = latestPrefs
        if (!prefs.isPinEnabled) return

        val elapsedMs = elapsedRealtimeMillis() - backgroundAt
        if (elapsedMs >= prefs.autoLockSeconds * 1000L) {
            _state.update { it.copy(isLocked = true) }
        }
    }

    fun lockNow() {
        if (latestPrefs.isPinEnabled) {
            backgroundedElapsedMillis = null
            _state.update { it.copy(isLocked = true) }
        }
    }

    fun remainingLockoutMillis(): Long = remainingLockoutMillis(latestPrefs)

    private fun remainingLockoutMillis(prefs: SecurityLockPrefs): Long {
        val nowElapsed = elapsedRealtimeMillis()
        val elapsedUntil = prefs.lockoutUntilElapsedMillis
        if (elapsedUntil > 0L) {
            val diff = elapsedUntil - nowElapsed
            // If device rebooted, elapsedRealtime restarted near 0 so diff could exceed LOCKOUT_DURATION_MS;
            // clamp to LOCKOUT_DURATION_MS or fall back to wall-clock capped at LOCKOUT_DURATION_MS.
            if (diff in 1L..LOCKOUT_DURATION_MS) return diff
            if (diff > LOCKOUT_DURATION_MS) {
                val wallDiff = prefs.lockoutUntilEpochMillis - wallClockEpochMillis()
                return wallDiff.coerceIn(0L, LOCKOUT_DURATION_MS)
            }
            return 0L
        }
        // Legacy persisted record written before monotonic elapsed key existed:
        val wallDiff = prefs.lockoutUntilEpochMillis - wallClockEpochMillis()
        return wallDiff.coerceIn(0L, LOCKOUT_DURATION_MS)
    }

    fun unlockWithBiometric() {
        backgroundedElapsedMillis = null
        _state.update {
            it.copy(
                isLocked = false,
                failedAttempts = 0,
                lockoutUntilEpochMillis = 0L,
                lockoutUntilElapsedMillis = 0L,
            )
        }
        scope.launch { lockStore.resetFailedAttempts() }
    }

    suspend fun verifyPinToUnlock(pin: String): PinVerifyResult = pinMutex.withLock {
        val result = verifyStoredPinLocked(pin)
        if (result is PinVerifyResult.Success) {
            backgroundedElapsedMillis = null
            _state.update {
                it.copy(
                    isLocked = false,
                    failedAttempts = 0,
                    lockoutUntilEpochMillis = 0L,
                    lockoutUntilElapsedMillis = 0L,
                )
            }
        }
        result
    }

    suspend fun enablePin(newPin: String) = pinMutex.withLock {
        enablePinLocked(newPin)
    }

    private suspend fun enablePinLocked(newPin: String) {
        val encryptedBlob = withContext(computeDispatcher) {
            val hashed = pinHasher.hash(newPin)
            secretProtector.encrypt(hashed)
        }
        backgroundedElapsedMillis = null
        lockStore.savePin(encryptedBlob)
        _state.update { it.copy(isLocked = false, isPinEnabled = true) }
    }

    suspend fun changePin(oldPin: String, newPin: String): PinVerifyResult = pinMutex.withLock {
        val check = verifyStoredPinLocked(oldPin)
        if (check is PinVerifyResult.Success) {
            enablePinLocked(newPin)
        }
        check
    }

    suspend fun disablePin(currentPin: String): PinVerifyResult = pinMutex.withLock {
        val check = verifyStoredPinLocked(currentPin)
        if (check is PinVerifyResult.Success) {
            backgroundedElapsedMillis = null
            lockStore.clearPinAndDisableLock()
            _state.update {
                it.copy(
                    isLocked = false,
                    isPinEnabled = false,
                    isBiometricEnabled = false,
                    failedAttempts = 0,
                    lockoutUntilEpochMillis = 0L,
                    lockoutUntilElapsedMillis = 0L,
                )
            }
        }
        check
    }

    suspend fun resetAfterCorruptedKeystore() = pinMutex.withLock {
        backgroundedElapsedMillis = null
        lockStore.clearPinAndDisableLock()
        _state.update {
            it.copy(
                isLocked = false,
                isPinEnabled = false,
                isBiometricEnabled = false,
                failedAttempts = 0,
                lockoutUntilEpochMillis = 0L,
                lockoutUntilElapsedMillis = 0L,
            )
        }
    }

    suspend fun setBiometricEnabled(enabled: Boolean) {
        if (!latestPrefs.isPinEnabled && enabled) return
        lockStore.setBiometricEnabled(enabled)
    }

    suspend fun setAutoLockSeconds(seconds: Int) {
        lockStore.setAutoLockSeconds(seconds)
    }

    private suspend fun verifyStoredPinLocked(pin: String): PinVerifyResult {
        val prefs = lockStore.lockPrefsFlow.first()
        val remainingMs = remainingLockoutMillis(prefs)

        if (remainingMs > 0L) {
            val remainingSec = ceil(remainingMs / 1000.0).toLong()
            return PinVerifyResult.LockedOut(remainingSec.coerceAtLeast(1L))
        }

        val encryptedBlob = prefs.encryptedPinBlob ?: return PinVerifyResult.CorruptedKeystore
        val verified = withContext(computeDispatcher) {
            val decryptedHash = secretProtector.decrypt(encryptedBlob) ?: return@withContext null
            pinHasher.verify(pin, decryptedHash)
        } ?: return PinVerifyResult.CorruptedKeystore

        if (verified) {
            lockStore.resetFailedAttempts()
            return PinVerifyResult.Success
        }

        // Start a fresh attempt window if a prior temporary lockout already expired.
        val baselineAttempts =
            if (prefs.lockoutUntilElapsedMillis > 0L || prefs.lockoutUntilEpochMillis > 0L) {
                0
            } else {
                prefs.failedAttempts
            }
        val newAttempts = baselineAttempts + 1
        return if (newAttempts >= MAX_FAILED_ATTEMPTS) {
            val lockoutUntilWall = wallClockEpochMillis() + LOCKOUT_DURATION_MS
            val lockoutUntilElapsed = elapsedRealtimeMillis() + LOCKOUT_DURATION_MS
            lockStore.recordFailedAttempt(newAttempts, lockoutUntilWall, lockoutUntilElapsed)
            PinVerifyResult.LockedOut(LOCKOUT_DURATION_MS / 1000L)
        } else {
            lockStore.recordFailedAttempt(newAttempts, 0L, 0L)
            PinVerifyResult.Incorrect(MAX_FAILED_ATTEMPTS - newAttempts)
        }
    }

    companion object {
        const val MAX_FAILED_ATTEMPTS = 5
        const val LOCKOUT_DURATION_MS = 30_000L
    }
}
