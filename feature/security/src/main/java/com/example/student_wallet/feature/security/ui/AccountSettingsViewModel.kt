package com.example.student_wallet.feature.security.ui

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.student_wallet.core.account.AccountApiException
import com.example.student_wallet.core.account.AccountAuthApiClient
import com.example.student_wallet.core.account.AccountAuthResponse
import com.example.student_wallet.core.account.AccountLivePushClient
import com.example.student_wallet.core.account.AccountPushManager
import com.example.student_wallet.core.account.AccountPushStatus
import com.example.student_wallet.core.account.AccountSessionStore
import com.example.student_wallet.core.account.AccountTestPushResult
import com.example.student_wallet.core.account.BankProfile
import com.example.student_wallet.core.account.LinkedAccountSession
import com.example.student_wallet.core.account.LinkedAccountUser
import com.example.student_wallet.core.account.PersonalProfile
import com.example.student_wallet.core.account.ServerAuthConfig
import com.example.student_wallet.core.domain.repository.LocalBankProfileRepository
import com.example.student_wallet.feature.security.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface AccountMessage {
    data class Raw(val value: String) : AccountMessage
    data class Res(@StringRes val resId: Int, val args: List<Any> = emptyList()) : AccountMessage

    fun resolve(resources: Resources): String = when (this) {
        is Raw -> value
        is Res -> if (args.isEmpty()) resources.getString(resId) else resources.getString(resId, *args.toTypedArray())
    }
}

data class AccountSettingsUiState(
    val session: LinkedAccountSession = LinkedAccountSession(),
    val isLoading: Boolean = false,
    val serverOnline: Boolean? = null,
    val authConfig: ServerAuthConfig = ServerAuthConfig(),
    val isFirebaseConfigured: Boolean = false,
    val isFcmTokenSynced: Boolean = false,
    val isLiveStreamConnected: Boolean = false,
    val pushStatus: AccountPushStatus = AccountPushStatus(),
    val errorMessage: AccountMessage? = null,
)

internal interface AccountSettingsGateway {
    val session: StateFlow<LinkedAccountSession>
    val isLiveStreamConnected: StateFlow<Boolean>
    fun isFirebaseConfigured(): Boolean
    fun hasRegisteredFcmToken(): Boolean
    fun saveServerUrl(serverUrl: String)
    fun saveAuth(token: String, user: LinkedAccountUser)
    fun updateUserIfCurrent(expectedSession: LinkedAccountSession, user: LinkedAccountUser): Boolean
    fun logout()
    suspend fun checkHealth(serverUrl: String): Boolean
    suspend fun getAuthConfig(serverUrl: String): ServerAuthConfig
    suspend fun loginWithGoogle(serverUrl: String, idToken: String): AccountAuthResponse
    suspend fun login(serverUrl: String, email: String, password: String): AccountAuthResponse
    suspend fun register(serverUrl: String, email: String, password: String, displayName: String): AccountAuthResponse
    suspend fun fetchMe(serverUrl: String, token: String): LinkedAccountUser
    suspend fun updateProfile(
        serverUrl: String,
        token: String,
        displayName: String,
        personalProfile: PersonalProfile,
        bankProfile: BankProfile,
    ): LinkedAccountUser
    suspend fun getPushStatus(serverUrl: String, token: String): AccountPushStatus
    suspend fun sendTestPush(serverUrl: String, token: String): AccountTestPushResult
    suspend fun syncDevicePushToken(): Boolean
    suspend fun unregisterDevicePushToken()
}

private class DefaultAccountSettingsGateway(
    private val sessionStore: AccountSessionStore,
    private val authApi: AccountAuthApiClient,
    private val pushManager: AccountPushManager,
    private val livePushClient: AccountLivePushClient,
) : AccountSettingsGateway {
    override val session: StateFlow<LinkedAccountSession> get() = sessionStore.session
    override val isLiveStreamConnected: StateFlow<Boolean> get() = livePushClient.isConnected
    override fun isFirebaseConfigured(): Boolean = pushManager.isFirebaseConfigured()
    override fun hasRegisteredFcmToken(): Boolean = pushManager.hasRegisteredFcmToken()
    override fun saveServerUrl(serverUrl: String) = sessionStore.saveServerUrl(serverUrl)
    override fun saveAuth(token: String, user: LinkedAccountUser) = sessionStore.saveAuth(token, user)
    override fun updateUserIfCurrent(expectedSession: LinkedAccountSession, user: LinkedAccountUser): Boolean =
        sessionStore.updateUserIfCurrent(expectedSession, user)
    override fun logout() = sessionStore.logout()
    override suspend fun checkHealth(serverUrl: String): Boolean = authApi.checkHealth(serverUrl)
    override suspend fun getAuthConfig(serverUrl: String): ServerAuthConfig = authApi.getAuthConfig(serverUrl)
    override suspend fun loginWithGoogle(serverUrl: String, idToken: String): AccountAuthResponse = authApi.loginWithGoogle(serverUrl, idToken)
    override suspend fun login(serverUrl: String, email: String, password: String): AccountAuthResponse = authApi.login(serverUrl, email, password)
    override suspend fun register(serverUrl: String, email: String, password: String, displayName: String): AccountAuthResponse =
        authApi.register(serverUrl, email, password, displayName)
    override suspend fun fetchMe(serverUrl: String, token: String): LinkedAccountUser = authApi.fetchMe(serverUrl, token)
    override suspend fun updateProfile(
        serverUrl: String,
        token: String,
        displayName: String,
        personalProfile: PersonalProfile,
        bankProfile: BankProfile,
    ): LinkedAccountUser = authApi.updateProfile(serverUrl, token, displayName, personalProfile, bankProfile)
    override suspend fun getPushStatus(serverUrl: String, token: String): AccountPushStatus = authApi.getPushStatus(serverUrl, token)
    override suspend fun sendTestPush(serverUrl: String, token: String): AccountTestPushResult = authApi.sendTestPush(serverUrl, token)
    override suspend fun syncDevicePushToken(): Boolean = pushManager.syncDevicePushToken()
    override suspend fun unregisterDevicePushToken() = pushManager.unregisterDevicePushToken()
}

class AccountSettingsViewModel private constructor(
    private val gateway: AccountSettingsGateway,
    private val localBankProfileRepository: LocalBankProfileRepository? = null,
) : ViewModel() {

    constructor(
        sessionStore: AccountSessionStore,
        authApi: AccountAuthApiClient,
        pushManager: AccountPushManager,
        livePushClient: AccountLivePushClient,
        localBankProfileRepository: LocalBankProfileRepository? = null,
    ) : this(
        DefaultAccountSettingsGateway(sessionStore, authApi, pushManager, livePushClient),
        localBankProfileRepository,
    )

    internal companion object {
        fun forTesting(
            gateway: AccountSettingsGateway,
            localBankProfileRepository: LocalBankProfileRepository? = null,
        ): AccountSettingsViewModel =
            AccountSettingsViewModel(gateway, localBankProfileRepository)
    }

    private val localState = MutableStateFlow(
        LocalState(
            isFirebaseConfigured = gateway.isFirebaseConfigured(),
            isFcmTokenSynced = gateway.hasRegisteredFcmToken(),
        ),
    )
    private val _messages = Channel<AccountMessage>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    val uiState: StateFlow<AccountSettingsUiState> = combine(
        gateway.session,
        gateway.isLiveStreamConnected,
        localState,
    ) { session, streamConnected, local ->
        AccountSettingsUiState(
            session = session,
            isLoading = local.isLoading,
            serverOnline = local.serverOnline,
            authConfig = local.authConfig,
            isFirebaseConfigured = local.isFirebaseConfigured,
            isFcmTokenSynced = local.isFcmTokenSynced,
            isLiveStreamConnected = streamConnected,
            pushStatus = local.pushStatus,
            errorMessage = local.errorMessage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AccountSettingsUiState(
            session = gateway.session.value,
            isFirebaseConfigured = gateway.isFirebaseConfigured(),
            isFcmTokenSynced = gateway.hasRegisteredFcmToken(),
            isLiveStreamConnected = gateway.isLiveStreamConnected.value,
        ),
    )

    init {
        loadServerConfig(gateway.session.value.serverUrl)
        if (gateway.session.value.isLoggedIn) {
            refreshProfile()
            refreshPushStatus()
        }
    }

    fun loadServerConfig(serverUrl: String) {
        val target = serverUrl.trim().trimEnd('/').takeIf { it.isNotBlank() }
            ?: gateway.session.value.serverUrl
        viewModelScope.launch {
            suspendRunCatching { gateway.getAuthConfig(target) }
                .onSuccess { cfg ->
                    localState.update { it.copy(authConfig = cfg, serverOnline = true) }
                }
        }
    }

    suspend fun resolveGoogleWebClientId(serverUrl: String): String? {
        gateway.saveServerUrl(serverUrl)
        val normalized = gateway.session.value.serverUrl
        return suspendRunCatching {
            val cfg = gateway.getAuthConfig(normalized)
            localState.update { it.copy(authConfig = cfg, serverOnline = true, errorMessage = null) }
            cfg.googleWebClientId.takeIf { it.isNotBlank() }
        }.onFailure { err ->
            localState.update {
                it.copy(
                    serverOnline = false,
                    errorMessage = err.message?.takeIf { m -> m.isNotBlank() }?.let(AccountMessage::Raw)
                        ?: AccountMessage.Res(R.string.security_account_config_error),
                )
            }
        }.getOrNull()
    }

    fun testConnection(serverUrl: String) {
        gateway.saveServerUrl(serverUrl)
        runBusy {
            val normalized = gateway.session.value.serverUrl
            val ok = gateway.checkHealth(normalized)
            val cfg = if (ok) suspendRunCatching { gateway.getAuthConfig(normalized) }.getOrNull() else null
            localState.update {
                it.copy(serverOnline = ok, authConfig = cfg ?: it.authConfig)
            }
            if (ok) {
                _messages.send(AccountMessage.Res(R.string.security_account_connection_ok))
            } else {
                localState.update { it.copy(errorMessage = AccountMessage.Res(R.string.security_account_connection_unavailable)) }
            }
        }
    }

    fun loginWithGoogle(serverUrl: String, idToken: String) {
        gateway.saveServerUrl(serverUrl)
        runBusy {
            val normalized = gateway.session.value.serverUrl
            val auth = gateway.loginWithGoogle(normalized, idToken)
            completeAuthSession(
                normalized = normalized,
                auth = auth,
                message = AccountMessage.Res(R.string.security_account_google_login_ok, listOf(auth.user.displayName)),
            )
        }
    }

    fun login(serverUrl: String, email: String, password: String) {
        gateway.saveServerUrl(serverUrl)
        runBusy {
            val normalized = gateway.session.value.serverUrl
            val auth = gateway.login(normalized, email, password)
            completeAuthSession(
                normalized = normalized,
                auth = auth,
                message = AccountMessage.Res(R.string.security_account_login_ok, listOf(auth.user.displayName)),
            )
        }
    }

    fun register(serverUrl: String, email: String, password: String, displayName: String) {
        gateway.saveServerUrl(serverUrl)
        runBusy {
            val normalized = gateway.session.value.serverUrl
            val auth = gateway.register(
                serverUrl = normalized,
                email = email,
                password = password,
                displayName = displayName,
            )
            completeAuthSession(
                normalized = normalized,
                auth = auth,
                message = AccountMessage.Res(R.string.security_account_register_ok),
            )
        }
    }

    private suspend fun completeAuthSession(
        normalized: String,
        auth: AccountAuthResponse,
        message: AccountMessage,
    ) {
        gateway.saveAuth(auth.token, auth.user)
        if (auth.user.bankProfile.isConfigured) {
            localBankProfileRepository?.saveBankProfile(auth.user.bankProfile)
        }
        val synced = gateway.syncDevicePushToken()
        val status = suspendRunCatching { gateway.getPushStatus(normalized, auth.token) }.getOrNull()
        localState.update {
            it.copy(
                serverOnline = true,
                isFcmTokenSynced = synced || gateway.hasRegisteredFcmToken(),
                pushStatus = status ?: it.pushStatus,
                errorMessage = null,
            )
        }
        _messages.send(message)
    }

    fun refreshProfile() {
        val session = gateway.session.value
        val token = session.token ?: return
        viewModelScope.launch {
            suspendRunCatching { gateway.fetchMe(session.serverUrl, token) }
                .onSuccess { user ->
                    if (!gateway.updateUserIfCurrent(session, user)) return@launch
                    localState.update { it.copy(serverOnline = true) }
                }
        }
    }

    fun refreshPushStatus() {
        val session = gateway.session.value
        val token = session.token ?: return
        viewModelScope.launch {
            val synced = gateway.syncDevicePushToken()
            val status = suspendRunCatching { gateway.getPushStatus(session.serverUrl, token) }.getOrNull()
            localState.update {
                it.copy(
                    isFirebaseConfigured = gateway.isFirebaseConfigured(),
                    isFcmTokenSynced = synced || gateway.hasRegisteredFcmToken(),
                    pushStatus = status ?: it.pushStatus,
                )
            }
        }
    }

    fun sendTestPush() {
        val session = gateway.session.value
        val token = session.token ?: return
        runBusy {
            gateway.syncDevicePushToken()
            val res = gateway.sendTestPush(session.serverUrl, token)
            val status = suspendRunCatching { gateway.getPushStatus(session.serverUrl, token) }.getOrNull()
            localState.update {
                it.copy(
                    isFcmTokenSynced = gateway.hasRegisteredFcmToken(),
                    pushStatus = status ?: it.pushStatus,
                )
            }
            _messages.send(AccountMessage.Raw(res.detail))
        }
    }

    fun saveProfile(
        displayName: String,
        personalProfile: PersonalProfile,
        bankProfile: BankProfile,
    ) {
        val session = gateway.session.value
        val token = session.token ?: return
        runBusy {
            val updated = gateway.updateProfile(
                serverUrl = session.serverUrl,
                token = token,
                displayName = displayName,
                personalProfile = personalProfile,
                bankProfile = bankProfile,
            )
            if (!gateway.updateUserIfCurrent(session, updated)) return@runBusy
            if (updated.bankProfile.isConfigured) {
                localBankProfileRepository?.saveBankProfile(updated.bankProfile)
            }
            _messages.send(AccountMessage.Res(R.string.security_account_profile_saved))
        }
    }

    fun onNotificationPermissionGranted() {
        viewModelScope.launch {
            val synced = gateway.syncDevicePushToken()
            localState.update { it.copy(isFcmTokenSynced = synced || gateway.hasRegisteredFcmToken()) }
            refreshPushStatus()
            _messages.send(AccountMessage.Res(R.string.security_account_push_enabled))
        }
    }

    fun logout() {
        viewModelScope.launch {
            gateway.unregisterDevicePushToken()
            gateway.logout()
            localState.update {
                it.copy(
                    isFcmTokenSynced = false,
                    pushStatus = AccountPushStatus(),
                    errorMessage = null,
                )
            }
            _messages.send(AccountMessage.Res(R.string.security_account_logout_ok))
            loadServerConfig(gateway.session.value.serverUrl)
        }
    }

    fun reportError(message: String) {
        localState.update { it.copy(errorMessage = AccountMessage.Raw(message)) }
    }

    fun clearError() {
        localState.update { it.copy(errorMessage = null) }
    }

    private fun runBusy(block: suspend () -> Unit) {
        viewModelScope.launch {
            localState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                localState.update {
                    it.copy(
                        serverOnline = if (e is AccountApiException) it.serverOnline else false,
                        errorMessage = e.message?.takeIf { m -> m.isNotBlank() }?.let(AccountMessage::Raw)
                            ?: AccountMessage.Res(R.string.security_account_connect_error),
                    )
                }
            } finally {
                localState.update { it.copy(isLoading = false) }
            }
        }
    }

    private suspend inline fun <T> suspendRunCatching(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (e: Exception) {
        Result.failure(e)
    }

    private data class LocalState(
        val isLoading: Boolean = false,
        val serverOnline: Boolean? = null,
        val authConfig: ServerAuthConfig = ServerAuthConfig(),
        val isFirebaseConfigured: Boolean = false,
        val isFcmTokenSynced: Boolean = false,
        val pushStatus: AccountPushStatus = AccountPushStatus(),
        val errorMessage: AccountMessage? = null,
    )
}
