package com.example.student_wallet.feature.security.lock

import com.example.student_wallet.feature.security.crypto.PinHasher
import com.example.student_wallet.feature.security.crypto.SecretProtector
import com.example.student_wallet.feature.security.data.SecurityLockPrefs
import com.example.student_wallet.feature.security.data.SecurityLockStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.yield
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AppLockManagerTest {

    @Test
    fun `cold start locks when PIN is already enabled and stays unlocked when disabled`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val hasher = PinHasher(defaultIterations = 1_000)
        val protector = FakeSecretProtector()

        val disabledScope = CoroutineScope(SupervisorJob() + dispatcher)
        val disabledManager = AppLockManager(
            lockStore = FakeSecurityLockStore(SecurityLockPrefs(isPinEnabled = false)),
            pinHasher = hasher,
            secretProtector = protector,
            scope = disabledScope,
            elapsedRealtimeMillis = { 0L },
            computeDispatcher = dispatcher,
        )
        advanceUntilIdle()
        assertTrue(disabledManager.state.value.isInitialized)
        assertFalse(disabledManager.state.value.isLocked)
        disabledScope.cancel()

        val enabledScope = CoroutineScope(SupervisorJob() + dispatcher)
        val enabledManager = AppLockManager(
            lockStore = FakeSecurityLockStore(
                SecurityLockPrefs(
                    encryptedPinBlob = protector.encrypt(hasher.hash("123456")),
                    isPinEnabled = true,
                ),
            ),
            pinHasher = hasher,
            secretProtector = protector,
            scope = enabledScope,
            elapsedRealtimeMillis = { 0L },
            computeDispatcher = dispatcher,
        )
        advanceUntilIdle()
        assertTrue(enabledManager.state.value.isInitialized)
        assertTrue(enabledManager.state.value.isLocked)
        enabledScope.cancel()
    }

    @Test
    fun `background auto-lock triggers only at or after 30 seconds`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val hasher = PinHasher(defaultIterations = 1_000)
        val protector = FakeSecretProtector()
        var elapsedMs = 1_000L
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val manager = AppLockManager(
            lockStore = FakeSecurityLockStore(
                SecurityLockPrefs(
                    encryptedPinBlob = protector.encrypt(hasher.hash("654321")),
                    isPinEnabled = true,
                    autoLockSeconds = 30,
                ),
            ),
            pinHasher = hasher,
            secretProtector = protector,
            scope = scope,
            elapsedRealtimeMillis = { elapsedMs },
            computeDispatcher = dispatcher,
        )
        advanceUntilIdle()
        assertTrue(manager.verifyPinToUnlock("654321") is PinVerifyResult.Success)
        assertFalse(manager.state.value.isLocked)

        manager.onAppBackgrounded()
        elapsedMs += 29_999L
        manager.onAppForegrounded()
        assertFalse(manager.state.value.isLocked)

        manager.onAppBackgrounded()
        elapsedMs += 30_000L
        manager.onAppForegrounded()
        assertTrue(manager.state.value.isLocked)
        scope.cancel()
    }

    @Test
    fun `5 failed attempts trigger 30 second lockout and reset after valid unlock`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val hasher = PinHasher(defaultIterations = 1_000)
        val protector = FakeSecretProtector()
        var wallMs = 10_000L
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val manager = AppLockManager(
            lockStore = FakeSecurityLockStore(
                SecurityLockPrefs(
                    encryptedPinBlob = protector.encrypt(hasher.hash("112233")),
                    isPinEnabled = true,
                ),
            ),
            pinHasher = hasher,
            secretProtector = protector,
            scope = scope,
            elapsedRealtimeMillis = { wallMs },
            wallClockEpochMillis = { wallMs },
            computeDispatcher = dispatcher,
        )
        advanceUntilIdle()

        repeat(4) { attempt ->
            val result = manager.verifyPinToUnlock("000000")
            assertEquals(PinVerifyResult.Incorrect(remainingAttempts = 4 - attempt), result)
        }

        val fifthResult = manager.verifyPinToUnlock("000000")
        assertTrue(fifthResult is PinVerifyResult.LockedOut)

        val blockedEvenWithRightPin = manager.verifyPinToUnlock("112233")
        assertTrue(blockedEvenWithRightPin is PinVerifyResult.LockedOut)

        wallMs += 30_001L
        val unlocked = manager.verifyPinToUnlock("112233")
        assertEquals(PinVerifyResult.Success, unlocked)
        assertFalse(manager.state.value.isLocked)
        scope.cancel()
    }

    @Test
    fun `advancing or rewinding wall clock does not bypass or extend monotonic lockout`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val hasher = PinHasher(defaultIterations = 1_000)
        val protector = FakeSecretProtector()
        var elapsedMs = 5_000L
        var wallMs = 1_000_000L
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val manager = AppLockManager(
            lockStore = FakeSecurityLockStore(
                SecurityLockPrefs(
                    encryptedPinBlob = protector.encrypt(hasher.hash("112233")),
                    isPinEnabled = true,
                ),
            ),
            pinHasher = hasher,
            secretProtector = protector,
            scope = scope,
            elapsedRealtimeMillis = { elapsedMs },
            wallClockEpochMillis = { wallMs },
            computeDispatcher = dispatcher,
        )
        advanceUntilIdle()

        repeat(5) { manager.verifyPinToUnlock("000000") }

        // Advancing wall clock by 1 hour must not bypass monotonic lockout.
        wallMs += 3_600_000L
        assertTrue(manager.verifyPinToUnlock("112233") is PinVerifyResult.LockedOut)

        // Rewinding wall clock far back must not extend monotonic lockout once elapsed expires.
        wallMs -= 7_200_000L
        elapsedMs += 30_001L
        assertEquals(PinVerifyResult.Success, manager.verifyPinToUnlock("112233"))
        scope.cancel()
    }

    @Test
    fun `concurrent verifyPinToUnlock calls are serialized by Mutex and enforce 5-attempt cap`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val hasher = PinHasher(defaultIterations = 1_000)
        val protector = FakeSecretProtector()
        val store = FakeSecurityLockStore(
            initial = SecurityLockPrefs(
                encryptedPinBlob = protector.encrypt(hasher.hash("112233")),
                isPinEnabled = true,
            ),
            yieldBeforeRecord = true,
        )
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val manager = AppLockManager(
            lockStore = store,
            pinHasher = hasher,
            secretProtector = protector,
            scope = scope,
            elapsedRealtimeMillis = { 10_000L },
            wallClockEpochMillis = { 10_000L },
            computeDispatcher = dispatcher,
        )
        advanceUntilIdle()

        val deferreds = List(8) {
            async(dispatcher) { manager.verifyPinToUnlock("000000") }
        }
        advanceUntilIdle()
        val results = deferreds.awaitAll()

        val incorrectResults = results.filterIsInstance<PinVerifyResult.Incorrect>()
        val lockedOutResults = results.filterIsInstance<PinVerifyResult.LockedOut>()
        assertEquals(4, incorrectResults.size)
        assertEquals(4, lockedOutResults.size)
        assertEquals(listOf(4, 3, 2, 1), incorrectResults.map { it.remainingAttempts }.sortedDescending())
        scope.cancel()
    }

    @Test
    fun `reboot clamps remaining lockout to LOCKOUT_DURATION_MS`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val hasher = PinHasher(defaultIterations = 1_000)
        val protector = FakeSecretProtector()
        // Simulated pre-reboot lockout recorded at elapsed=50_000 (until 80_000) and wall=1_000_000 (until 1_030_000)
        val store = FakeSecurityLockStore(
            SecurityLockPrefs(
                encryptedPinBlob = protector.encrypt(hasher.hash("112233")),
                isPinEnabled = true,
                failedAttempts = 5,
                lockoutUntilEpochMillis = 1_030_000L,
                lockoutUntilElapsedMillis = 80_000L,
            ),
        )
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        // After reboot elapsed restarted near 0 (500L), so diff (79_500L) > LOCKOUT_DURATION_MS (30_000L).
        // Wall clock also moved far backward (500_000L), so wallDiff (530_000L) must clamp to 30_000L.
        val manager = AppLockManager(
            lockStore = store,
            pinHasher = hasher,
            secretProtector = protector,
            scope = scope,
            elapsedRealtimeMillis = { 500L },
            wallClockEpochMillis = { 500_000L },
            computeDispatcher = dispatcher,
        )
        advanceUntilIdle()

        assertEquals(AppLockManager.LOCKOUT_DURATION_MS, manager.remainingLockoutMillis())
        val result = manager.verifyPinToUnlock("112233")
        assertEquals(PinVerifyResult.LockedOut(AppLockManager.LOCKOUT_DURATION_MS / 1000L), result)
        scope.cancel()
    }

    @Test
    fun `enforceAutoLockIfExpired preserves timer before timeout and locks once expired`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val hasher = PinHasher(defaultIterations = 1_000)
        val protector = FakeSecretProtector()
        var elapsedMs = 10_000L
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val manager = AppLockManager(
            lockStore = FakeSecurityLockStore(
                SecurityLockPrefs(
                    encryptedPinBlob = protector.encrypt(hasher.hash("654321")),
                    isPinEnabled = true,
                    autoLockSeconds = 30,
                ),
            ),
            pinHasher = hasher,
            secretProtector = protector,
            scope = scope,
            elapsedRealtimeMillis = { elapsedMs },
            computeDispatcher = dispatcher,
        )
        advanceUntilIdle()
        assertTrue(manager.verifyPinToUnlock("654321") is PinVerifyResult.Success)
        assertFalse(manager.state.value.isLocked)

        manager.onAppBackgrounded()
        elapsedMs += 20_000L
        manager.enforceAutoLockIfExpired()
        assertFalse(manager.state.value.isLocked)

        // Timer was preserved, so 10 more seconds (30s total) must lock immediately.
        elapsedMs += 10_000L
        manager.enforceAutoLockIfExpired()
        assertTrue(manager.state.value.isLocked)
        scope.cancel()
    }

    @Test
    fun `enforceAutoLockIfExpired is a no-op when PIN is disabled`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        var elapsedMs = 1_000L
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val manager = AppLockManager(
            lockStore = FakeSecurityLockStore(SecurityLockPrefs(isPinEnabled = false, autoLockSeconds = 30)),
            pinHasher = PinHasher(defaultIterations = 1_000),
            secretProtector = FakeSecretProtector(),
            scope = scope,
            elapsedRealtimeMillis = { elapsedMs },
            computeDispatcher = dispatcher,
        )
        advanceUntilIdle()

        manager.onAppBackgrounded()
        elapsedMs += 60_000L
        manager.enforceAutoLockIfExpired()
        assertFalse(manager.state.value.isLocked)
        scope.cancel()
    }
}

internal class FakeSecretProtector : SecretProtector {
    override fun encrypt(plaintext: String): String = "enc:$plaintext"
    override fun decrypt(payload: String): String? =
        if (payload.startsWith("enc:")) payload.removePrefix("enc:") else null
}

internal class FakeSecurityLockStore(
    initial: SecurityLockPrefs = SecurityLockPrefs(),
    private val yieldBeforeRecord: Boolean = false,
) : SecurityLockStore {
    private val flow = MutableStateFlow(initial)
    override val lockPrefsFlow: Flow<SecurityLockPrefs> = flow

    override suspend fun savePin(encryptedPinBlob: String) {
        flow.value = flow.value.copy(
            encryptedPinBlob = encryptedPinBlob,
            isPinEnabled = true,
            failedAttempts = 0,
            lockoutUntilEpochMillis = 0L,
            lockoutUntilElapsedMillis = 0L,
        )
    }

    override suspend fun clearPinAndDisableLock() {
        flow.value = SecurityLockPrefs(autoLockSeconds = flow.value.autoLockSeconds)
    }

    override suspend fun setBiometricEnabled(enabled: Boolean) {
        flow.value = flow.value.copy(isBiometricEnabled = enabled)
    }

    override suspend fun setAutoLockSeconds(seconds: Int) {
        flow.value = flow.value.copy(autoLockSeconds = seconds)
    }

    override suspend fun recordFailedAttempt(
        failedAttempts: Int,
        lockoutUntilEpochMillis: Long,
        lockoutUntilElapsedMillis: Long,
    ) {
        if (yieldBeforeRecord) yield()
        flow.value = flow.value.copy(
            failedAttempts = failedAttempts,
            lockoutUntilEpochMillis = lockoutUntilEpochMillis,
            lockoutUntilElapsedMillis = lockoutUntilElapsedMillis,
        )
    }

    override suspend fun resetFailedAttempts() {
        flow.value = flow.value.copy(
            failedAttempts = 0,
            lockoutUntilEpochMillis = 0L,
            lockoutUntilElapsedMillis = 0L,
        )
    }
}
