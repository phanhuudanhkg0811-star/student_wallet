package com.example.student_wallet.feature.security.ui

import com.example.student_wallet.core.account.AccountApiException
import com.example.student_wallet.core.account.AccountAuthResponse
import com.example.student_wallet.core.account.AccountPushStatus
import com.example.student_wallet.core.account.AccountTestPushResult
import com.example.student_wallet.core.account.BankProfile
import com.example.student_wallet.core.account.LinkedAccountSession
import com.example.student_wallet.core.account.LinkedAccountUser
import com.example.student_wallet.core.account.PersonalProfile
import com.example.student_wallet.core.account.ServerAuthConfig
import com.example.student_wallet.core.domain.repository.LocalBankProfileRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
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

@OptIn(ExperimentalCoroutinesApi::class)
class AccountSettingsViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `testConnection reports online and offline accurately`() = runTest {
        val gw = FakeGateway()
        val vm = AccountSettingsViewModel.forTesting(gw)
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        gw.healthOk = true
        vm.testConnection("https://example.test")
        advanceUntilIdle()
        assertEquals(true, vm.uiState.value.serverOnline)

        gw.healthOk = false
        vm.testConnection("https://example.test")
        advanceUntilIdle()
        assertEquals(false, vm.uiState.value.serverOnline)
        assertNotNull(vm.uiState.value.errorMessage)
        job.cancel()
    }

    @Test
    fun `login register google profile testPush and logout update state and push registration`() = runTest {
        val gw = FakeGateway()
        val vm = AccountSettingsViewModel.forTesting(gw)
        val job = launch { vm.uiState.collect {} }
        advanceUntilIdle()

        val receivedMessages = mutableListOf<AccountMessage>()
        val msgJob = launch { vm.messages.collect { receivedMessages.add(it) } }
        advanceUntilIdle()

        vm.login("https://example.test", "an@student.edu.vn", "pw123456")
        advanceUntilIdle()
        assertTrue(vm.uiState.value.session.isLoggedIn)
        assertTrue(vm.uiState.value.isFcmTokenSynced)
        assertEquals(1, gw.syncPushCalls)

        vm.saveProfile(
            displayName = "An Updated",
            personalProfile = PersonalProfile(schoolName = "UIT"),
            bankProfile = BankProfile(bankBin = "970436", accountNumber = "0123456789"),
        )
        advanceUntilIdle()
        assertEquals("An Updated", vm.uiState.value.session.user?.displayName)

        vm.sendTestPush()
        advanceUntilIdle()
        assertTrue("Expected Push OK in $receivedMessages", receivedMessages.contains(AccountMessage.Raw("Push OK")))
        msgJob.cancel()

        vm.logout()
        advanceUntilIdle()
        assertFalse(vm.uiState.value.session.isLoggedIn)
        assertFalse(vm.uiState.value.isFcmTokenSynced)
        assertEquals(1, gw.unregisterPushCalls)

        // Login failure sets errorMessage without polluting session
        gw.loginError = AccountApiException(401, "Bad credentials")
        vm.login("https://example.test", "an@student.edu.vn", "wrong")
        advanceUntilIdle()
        assertEquals(AccountMessage.Raw("Bad credentials"), vm.uiState.value.errorMessage)
        assertNull(vm.uiState.value.session.token)

        gw.loginError = null
        vm.register("https://example.test", "new@student.edu.vn", "pw123456", "New User")
        advanceUntilIdle()
        assertTrue(vm.uiState.value.session.isLoggedIn)

        vm.loginWithGoogle("https://example.test", "google-id-token-1234567890")
        advanceUntilIdle()
        assertEquals("google", vm.uiState.value.session.user?.authProvider)

        job.cancel()
    }

    @Test
    fun `refresh profile ignores a response from the previous account`() = runTest {
        val gw = FakeGateway()
        val vm = AccountSettingsViewModel.forTesting(gw)
        val job = launch { vm.uiState.collect {} }
        try {
            advanceUntilIdle()
            gw.healthOk = false
            vm.testConnection(gw.session.value.serverUrl)
            advanceUntilIdle()
            assertEquals(false, vm.uiState.value.serverOnline)

            val userA = LinkedAccountUser(1L, "a@example.test", "Account A")
            val userB = LinkedAccountUser(2L, "b@example.test", "Account B")
            gw.saveAuth("token-a", userA)
            val response = CompletableDeferred<LinkedAccountUser>()
            gw.fetchMeResponse = response
            vm.refreshProfile()
            runCurrent()

            gw.saveAuth("token-b", userB)
            val sessionB = gw.session.value
            response.complete(userA.copy(displayName = "Updated A"))
            advanceUntilIdle()

            assertTrue("Refresh must leave the new account session unchanged", sessionB == gw.session.value)
            assertEquals(false, vm.uiState.value.serverOnline)
        } finally {
            job.cancel()
        }
    }

    @Test
    fun `save profile ignores a response from the previous account`() = runTest {
        val gw = FakeGateway()
        val bankRepository = FakeBankProfileRepository()
        val vm = AccountSettingsViewModel.forTesting(gw, bankRepository)
        val messages = mutableListOf<AccountMessage>()
        val job = launch { vm.uiState.collect {} }
        val msgJob = launch { vm.messages.collect { messages.add(it) } }
        try {
            advanceUntilIdle()
            val userA = LinkedAccountUser(1L, "a@example.test", "Account A")
            val userB = LinkedAccountUser(2L, "b@example.test", "Account B")
            val bankProfile = BankProfile(bankBin = "970436", accountNumber = "0123456789")
            gw.saveAuth("token-a", userA)
            val response = CompletableDeferred<LinkedAccountUser>()
            gw.updateProfileResponse = response
            vm.saveProfile("Updated A", PersonalProfile(), bankProfile)
            runCurrent()
            assertTrue(vm.uiState.value.isLoading)

            gw.saveAuth("token-b", userB)
            val sessionB = gw.session.value
            response.complete(userA.copy(displayName = "Updated A", bankProfile = bankProfile))
            advanceUntilIdle()

            assertTrue("Save must leave the new account session unchanged", sessionB == gw.session.value)
            assertTrue(messages.isEmpty())
            assertEquals(0, bankRepository.saveCalls)
            assertFalse(vm.uiState.value.isLoading)
        } finally {
            msgJob.cancel()
            job.cancel()
        }
    }

    private class FakeBankProfileRepository : LocalBankProfileRepository {
        private val profile = MutableStateFlow(BankProfile())
        var saveCalls = 0
            private set

        override fun observeBankProfile(): StateFlow<BankProfile> = profile
        override suspend fun getBankProfile(): BankProfile = profile.value
        override suspend fun saveBankProfile(profile: BankProfile) {
            saveCalls++
            this.profile.value = profile
        }
        override suspend fun clearBankProfile() {
            profile.value = BankProfile()
        }
    }

    private class FakeGateway : AccountSettingsGateway {
        private val _session = MutableStateFlow(LinkedAccountSession(serverUrl = "https://example.test"))
        private val _live = MutableStateFlow(false)
        override val session: StateFlow<LinkedAccountSession> get() = _session
        override val isLiveStreamConnected: StateFlow<Boolean> get() = _live

        var healthOk = true
        var syncPushCalls = 0
        var unregisterPushCalls = 0
        var loginError: Exception? = null
        var fetchMeResponse: CompletableDeferred<LinkedAccountUser>? = null
        var updateProfileResponse: CompletableDeferred<LinkedAccountUser>? = null

        private val baseUser = LinkedAccountUser(1L, "an@student.edu.vn", "An")

        override fun isFirebaseConfigured(): Boolean = true
        override fun hasRegisteredFcmToken(): Boolean = syncPushCalls > unregisterPushCalls
        override fun saveServerUrl(serverUrl: String) {
            _session.value = _session.value.copy(serverUrl = serverUrl)
        }
        override fun saveAuth(token: String, user: LinkedAccountUser) {
            _session.value = _session.value.copy(token = token, user = user)
        }
        override fun updateUserIfCurrent(expectedSession: LinkedAccountSession, user: LinkedAccountUser): Boolean {
            val current = _session.value
            if (!current.isLoggedIn || current.token != expectedSession.token ||
                current.serverUrl != expectedSession.serverUrl ||
                current.user?.id != expectedSession.user?.id || user.id != expectedSession.user?.id
            ) {
                return false
            }
            _session.value = current.copy(user = user)
            return true
        }
        override fun logout() {
            _session.value = _session.value.copy(token = null, user = null)
        }
        override suspend fun checkHealth(serverUrl: String): Boolean = healthOk
        override suspend fun getAuthConfig(serverUrl: String): ServerAuthConfig = ServerAuthConfig(true, "client-id", true)
        override suspend fun loginWithGoogle(serverUrl: String, idToken: String): AccountAuthResponse =
            AccountAuthResponse("jwt-g", baseUser.copy(authProvider = "google"))
        override suspend fun login(serverUrl: String, email: String, password: String): AccountAuthResponse {
            loginError?.let { throw it }
            return AccountAuthResponse("jwt-l", baseUser)
        }
        override suspend fun register(serverUrl: String, email: String, password: String, displayName: String): AccountAuthResponse =
            AccountAuthResponse("jwt-r", baseUser.copy(email = email, displayName = displayName))
        override suspend fun fetchMe(serverUrl: String, token: String): LinkedAccountUser =
            fetchMeResponse?.await() ?: baseUser
        override suspend fun updateProfile(
            serverUrl: String,
            token: String,
            displayName: String,
            personalProfile: PersonalProfile,
            bankProfile: BankProfile,
        ): LinkedAccountUser = updateProfileResponse?.await() ?: baseUser.copy(
            displayName = displayName,
            personalProfile = personalProfile,
            bankProfile = bankProfile,
        )
        override suspend fun getPushStatus(serverUrl: String, token: String): AccountPushStatus =
            AccountPushStatus(true, 1, 1)
        override suspend fun sendTestPush(serverUrl: String, token: String): AccountTestPushResult =
            AccountTestPushResult(true, "Push OK", 1, 1)
        override suspend fun syncDevicePushToken(): Boolean {
            syncPushCalls++
            return true
        }
        override suspend fun unregisterDevicePushToken() {
            unregisterPushCalls++
        }
    }
}
