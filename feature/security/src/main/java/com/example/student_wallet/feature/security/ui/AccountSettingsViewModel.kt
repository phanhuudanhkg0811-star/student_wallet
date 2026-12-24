package com.example.student_wallet.feature.security.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.student_wallet.core.account.AccountApiException
import com.example.student_wallet.core.account.AccountAuthApiClient
import com.example.student_wallet.core.account.AccountPushManager
import com.example.student_wallet.core.account.AccountSessionStore
import com.example.student_wallet.core.account.BankProfile
import com.example.student_wallet.core.account.LinkedAccountSession
import com.example.student_wallet.core.account.PersonalProfile
import com.example.student_wallet.core.account.ServerAuthConfig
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

data class AccountSettingsUiState(
    val session: LinkedAccountSession = LinkedAccountSession(),
    val isLoading: Boolean = false,
    val serverOnline: Boolean? = null,
    val authConfig: ServerAuthConfig = ServerAuthConfig(),
    val errorMessage: String? = null,
)

class AccountSettingsViewModel(
    private val sessionStore: AccountSessionStore,
    private val authApi: AccountAuthApiClient,
    private val pushManager: AccountPushManager,
) : ViewModel() {

    private val localState = MutableStateFlow(LocalState())
    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    val uiState: StateFlow<AccountSettingsUiState> = combine(
        sessionStore.session,
        localState,
    ) { session, local ->
        AccountSettingsUiState(
            session = session,
            isLoading = local.isLoading,
            serverOnline = local.serverOnline,
            authConfig = local.authConfig,
            errorMessage = local.errorMessage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AccountSettingsUiState(session = sessionStore.session.value),
    )

    init {
        loadServerConfig(sessionStore.session.value.serverUrl)
        if (sessionStore.session.value.isLoggedIn) {
            refreshProfile()
        }
    }

    fun loadServerConfig(serverUrl: String) {
        val normalized = AccountSessionStore.normalizeServerUrl(serverUrl)
        viewModelScope.launch {
            runCatching { authApi.getAuthConfig(normalized) }
                .onSuccess { cfg ->
                    localState.update { it.copy(authConfig = cfg, serverOnline = true) }
                }
        }
    }

    suspend fun resolveGoogleWebClientId(serverUrl: String): String? {
        sessionStore.saveServerUrl(serverUrl)
        val normalized = sessionStore.session.value.serverUrl
        return runCatching {
            val cfg = authApi.getAuthConfig(normalized)
            localState.update { it.copy(authConfig = cfg, serverOnline = true, errorMessage = null) }
            cfg.googleWebClientId.takeIf { it.isNotBlank() }
        }.onFailure { err ->
            localState.update {
                it.copy(
                    serverOnline = false,
                    errorMessage = err.message ?: "Không thể kết nối server để lấy cấu hình Google OpenID.",
                )
            }
        }.getOrNull()
    }

    fun testConnection(serverUrl: String) {
        sessionStore.saveServerUrl(serverUrl)
        runBusy {
            val normalized = sessionStore.session.value.serverUrl
            val ok = authApi.checkHealth(normalized)
            val cfg = if (ok) runCatching { authApi.getAuthConfig(normalized) }.getOrNull() else null
            localState.update {
                it.copy(serverOnline = ok, authConfig = cfg ?: it.authConfig)
            }
            if (ok) {
                _messages.send("Kết nối server thành công.")
            } else {
                localState.update { it.copy(errorMessage = "Server không phản hồi trạng thái sẵn sàng.") }
            }
        }
    }

    fun loginWithGoogle(serverUrl: String, idToken: String) {
        sessionStore.saveServerUrl(serverUrl)
        runBusy {
            val normalized = sessionStore.session.value.serverUrl
            val auth = authApi.loginWithGoogle(normalized, idToken)
            sessionStore.saveAuth(auth.token, auth.user)
            pushManager.syncDevicePushToken()
            localState.update { it.copy(serverOnline = true, errorMessage = null) }
            _messages.send("Đăng nhập Google thành công: ${auth.user.displayName}")
        }
    }

    fun login(serverUrl: String, email: String, password: String) {
        sessionStore.saveServerUrl(serverUrl)
        runBusy {
            val normalized = sessionStore.session.value.serverUrl
            val auth = authApi.login(normalized, email, password)
            sessionStore.saveAuth(auth.token, auth.user)
            pushManager.syncDevicePushToken()
            localState.update { it.copy(serverOnline = true, errorMessage = null) }
            _messages.send("Đăng nhập thành công: ${auth.user.displayName}")
        }
    }

    fun register(serverUrl: String, email: String, password: String, displayName: String) {
        sessionStore.saveServerUrl(serverUrl)
        runBusy {
            val normalized = sessionStore.session.value.serverUrl
            val auth = authApi.register(
                serverUrl = normalized,
                email = email,
                password = password,
                displayName = displayName,
            )
            sessionStore.saveAuth(auth.token, auth.user)
            pushManager.syncDevicePushToken()
            localState.update { it.copy(serverOnline = true, errorMessage = null) }
            _messages.send("Tạo tài khoản thành công! Hãy cập nhật thông tin cá nhân của bạn.")
        }
    }

    fun refreshProfile() {
        val session = sessionStore.session.value
        val token = session.token ?: return
        viewModelScope.launch {
            runCatching { authApi.fetchMe(session.serverUrl, token) }
                .onSuccess { user ->
                    sessionStore.updateUser(user)
                    localState.update { it.copy(serverOnline = true) }
                }
        }
    }

    fun saveProfile(
        displayName: String,
        personalProfile: PersonalProfile,
        bankProfile: BankProfile,
    ) {
        val session = sessionStore.session.value
        val token = session.token ?: return
        runBusy {
            val updated = authApi.updateProfile(
                serverUrl = session.serverUrl,
                token = token,
                displayName = displayName,
                personalProfile = personalProfile,
                bankProfile = bankProfile,
            )
            sessionStore.updateUser(updated)
            _messages.send("Đã lưu thông tin cá nhân & hồ sơ VietQR.")
        }
    }

    fun onNotificationPermissionGranted() {
        viewModelScope.launch {
            pushManager.syncDevicePushToken()
            _messages.send("Đã bật Remote Push Notification cho tài khoản.")
        }
    }

    fun logout() {
        viewModelScope.launch {
            pushManager.unregisterDevicePushToken()
            sessionStore.logout()
            localState.update { it.copy(errorMessage = null) }
            _messages.send("Đã đăng xuất khỏi tài khoản liên kết.")
            loadServerConfig(sessionStore.session.value.serverUrl)
        }
    }

    fun reportError(message: String) {
        localState.update { it.copy(errorMessage = message) }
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
                        errorMessage = e.message ?: "Không thể kết nối server.",
                    )
                }
            } finally {
                localState.update { it.copy(isLoading = false) }
            }
        }
    }

    private data class LocalState(
        val isLoading: Boolean = false,
        val serverOnline: Boolean? = null,
        val authConfig: ServerAuthConfig = ServerAuthConfig(),
        val errorMessage: String? = null,
    )
}
