package com.example.student_wallet.feature.group.sync

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.repository.SettingsRepository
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

data class GroupSyncUiState(
    val session: LinkedSession = LinkedSession(),
    val currency: CurrencyOption = CurrencyOption.VND,
    val isLoading: Boolean = false,
    val serverOnline: Boolean? = null,
    val authConfig: ServerAuthConfig = ServerAuthConfig(),
    val isFirebaseConfigured: Boolean = false,
    val groups: List<LinkedGroupSummary> = emptyList(),
    val selectedDetail: LinkedGroupDetail? = null,
    val activeProof: LinkedSettlementProof? = null,
    val errorMessage: String? = null,
)

sealed interface GroupSyncEffect {
    data class ShowMessage(val message: String) : GroupSyncEffect
    data class OpenMailFallback(
        val recipientEmail: String,
        val subject: String,
        val body: String,
    ) : GroupSyncEffect
}

class GroupSyncViewModel(
    private val sessionStore: GroupSyncSessionStore,
    private val api: GroupSyncApiClient,
    private val pushManager: GroupPushManager,
    settingsRepository: SettingsRepository,
) : ViewModel() {

    private val localState = MutableStateFlow(
        LocalSyncState(isFirebaseConfigured = pushManager.isFirebaseConfigured()),
    )
    private val _effects = Channel<GroupSyncEffect>(Channel.BUFFERED)
    val effects = _effects.receiveAsFlow()

    val uiState: StateFlow<GroupSyncUiState> = combine(
        sessionStore.session,
        settingsRepository.observeSettings(),
        localState,
    ) { session, settings, local ->
        GroupSyncUiState(
            session = session,
            currency = settings.currency,
            isLoading = local.isLoading,
            serverOnline = local.serverOnline,
            authConfig = local.authConfig,
            isFirebaseConfigured = local.isFirebaseConfigured,
            groups = local.groups,
            selectedDetail = local.selectedDetail,
            activeProof = local.activeProof,
            errorMessage = local.errorMessage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = GroupSyncUiState(
            session = sessionStore.session.value,
            isFirebaseConfigured = pushManager.isFirebaseConfigured(),
        ),
    )

    init {
        if (sessionStore.session.value.isLoggedIn) {
            refreshGroups()
            viewModelScope.launch { pushManager.syncDevicePushToken() }
        } else {
            loadServerConfig(sessionStore.session.value.serverUrl)
        }

        // Auto-refresh live whenever a Remote Push Notification arrives while the app is active.
        viewModelScope.launch {
            GroupPushEventBus.events.collect { event ->
                if (!sessionStore.session.value.isLoggedIn) return@collect
                val openGroupId = localState.value.selectedDetail?.group?.id
                if (openGroupId != null && (event.groupId == openGroupId || event.groupId <= 0L)) {
                    openGroupDetail(openGroupId)
                } else {
                    refreshGroups()
                }
            }
        }
    }

    fun updateServerUrl(url: String) {
        sessionStore.saveServerUrl(url)
        localState.update { it.copy(serverOnline = null, errorMessage = null) }
    }

    fun loadServerConfig(serverUrl: String) {
        val normalized = GroupSyncSessionStore.normalizeServerUrl(serverUrl)
        viewModelScope.launch {
            runCatching { api.getAuthConfig(normalized) }
                .onSuccess { cfg ->
                    localState.update { it.copy(authConfig = cfg, serverOnline = true) }
                }
        }
    }

    suspend fun resolveGoogleWebClientId(serverUrl: String): String? {
        sessionStore.saveServerUrl(serverUrl)
        val normalized = sessionStore.session.value.serverUrl
        return runCatching {
            val cfg = api.getAuthConfig(normalized)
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
            val ok = api.checkHealth(normalized)
            val cfg = if (ok) runCatching { api.getAuthConfig(normalized) }.getOrNull() else null
            localState.update {
                it.copy(
                    serverOnline = ok,
                    authConfig = cfg ?: it.authConfig,
                )
            }
            if (ok) {
                _effects.send(GroupSyncEffect.ShowMessage("Kết nối server thành công."))
            } else {
                localState.update { it.copy(errorMessage = "Server không phản hồi trạng thái sẵn sàng.") }
            }
        }
    }

    fun loginWithGoogle(serverUrl: String, idToken: String) {
        sessionStore.saveServerUrl(serverUrl)
        runBusy {
            val normalized = sessionStore.session.value.serverUrl
            val auth = api.loginWithGoogle(normalized, idToken)
            sessionStore.saveAuth(auth.token, auth.user)
            pushManager.syncDevicePushToken()
            val groups = api.listGroups(normalized, auth.token)
            localState.update { it.copy(groups = groups, serverOnline = true, errorMessage = null) }
            _effects.send(GroupSyncEffect.ShowMessage("Đăng nhập Google thành công: ${auth.user.displayName}"))
        }
    }

    fun register(
        serverUrl: String,
        email: String,
        password: String,
        displayName: String,
        bankProfile: BankProfile,
    ) {
        sessionStore.saveServerUrl(serverUrl)
        runBusy {
            val normalized = sessionStore.session.value.serverUrl
            val auth = api.register(
                serverUrl = normalized,
                email = email,
                password = password,
                displayName = displayName,
                bankProfile = bankProfile,
            )
            sessionStore.saveAuth(auth.token, auth.user)
            pushManager.syncDevicePushToken()
            val groups = api.listGroups(normalized, auth.token)
            localState.update { it.copy(groups = groups, serverOnline = true, errorMessage = null) }
            _effects.send(GroupSyncEffect.ShowMessage("Đăng ký và liên kết tài khoản thành công."))
        }
    }

    fun login(serverUrl: String, email: String, password: String) {
        sessionStore.saveServerUrl(serverUrl)
        runBusy {
            val normalized = sessionStore.session.value.serverUrl
            val auth = api.login(normalized, email, password)
            sessionStore.saveAuth(auth.token, auth.user)
            pushManager.syncDevicePushToken()
            val groups = api.listGroups(normalized, auth.token)
            localState.update { it.copy(groups = groups, serverOnline = true, errorMessage = null) }
            _effects.send(GroupSyncEffect.ShowMessage("Đăng nhập thành công: ${auth.user.displayName}"))
        }
    }

    fun logout() {
        viewModelScope.launch {
            pushManager.unregisterDevicePushToken()
            sessionStore.logout()
            localState.update {
                it.copy(groups = emptyList(), selectedDetail = null, activeProof = null, errorMessage = null)
            }
            loadServerConfig(sessionStore.session.value.serverUrl)
        }
    }

    fun onNotificationPermissionGranted() {
        viewModelScope.launch {
            pushManager.syncDevicePushToken()
            _effects.send(GroupSyncEffect.ShowMessage("Đã bật Remote Push Notification cho nhóm liên kết."))
        }
    }

    fun reportUiError(message: String) {
        localState.update { it.copy(errorMessage = message) }
    }

    fun updateBankProfile(displayName: String, bankProfile: BankProfile) {
        val session = sessionStore.session.value
        val token = session.token ?: return
        runBusy {
            val updated = api.updateBankProfile(session.serverUrl, token, displayName, bankProfile)
            sessionStore.updateUser(updated)
            localState.value.selectedDetail?.let { current ->
                val refreshed = api.getGroupDetail(session.serverUrl, token, current.group.id)
                localState.update { it.copy(selectedDetail = refreshed) }
            }
            _effects.send(GroupSyncEffect.ShowMessage("Đã lưu hồ sơ nhận tiền VietQR."))
        }
    }

    fun refreshGroups() {
        val session = sessionStore.session.value
        val token = session.token ?: return
        runBusy {
            val groups = api.listGroups(session.serverUrl, token)
            localState.update { it.copy(groups = groups, serverOnline = true) }
        }
    }

    fun createLinkedGroup(name: String, description: String) {
        val session = sessionStore.session.value
        val token = session.token ?: return
        runBusy {
            val detail = api.createGroup(session.serverUrl, token, name, "GENERAL", description)
            val groups = api.listGroups(session.serverUrl, token)
            localState.update { it.copy(groups = groups, selectedDetail = detail) }
            _effects.send(GroupSyncEffect.ShowMessage("Đã tạo nhóm liên kết · Mã mời ${detail.group.inviteCode}"))
        }
    }

    fun joinLinkedGroup(inviteCodeOrQr: String) {
        val session = sessionStore.session.value
        val token = session.token ?: return
        runBusy {
            val detail = api.joinGroup(session.serverUrl, token, inviteCodeOrQr)
            val groups = api.listGroups(session.serverUrl, token)
            localState.update { it.copy(groups = groups, selectedDetail = detail) }
            _effects.send(GroupSyncEffect.ShowMessage("Đã liên kết vào nhóm \"${detail.group.name}\"."))
        }
    }

    fun openGroupDetail(groupId: Long) {
        val session = sessionStore.session.value
        val token = session.token ?: return
        runBusy {
            val detail = api.getGroupDetail(session.serverUrl, token, groupId)
            localState.update { it.copy(selectedDetail = detail) }
        }
    }

    fun refreshCurrentDetail() {
        val id = localState.value.selectedDetail?.group?.id ?: return
        openGroupDetail(id)
    }

    fun closeGroupDetail() {
        localState.update { it.copy(selectedDetail = null, activeProof = null) }
        refreshGroups()
    }

    fun addOfflineGuestMember(
        groupId: Long,
        displayName: String,
        contactEmail: String,
    ) {
        val session = sessionStore.session.value
        val token = session.token ?: return
        runBusy {
            val detail = api.addGuestMember(
                serverUrl = session.serverUrl,
                token = token,
                groupId = groupId,
                displayName = displayName,
                contactEmail = contactEmail,
            )
            localState.update { it.copy(selectedDetail = detail) }
            _effects.send(GroupSyncEffect.ShowMessage("Đã thêm thành viên Offline \"${displayName.trim()}\" vào nhóm."))
        }
    }

    fun addSharedExpense(
        groupId: Long,
        title: String,
        amount: Long,
        payerUserId: Long?,
        participantUserIds: List<Long>,
        note: String,
    ) {
        val session = sessionStore.session.value
        val token = session.token ?: return
        runBusy {
            val detail = api.addExpense(
                serverUrl = session.serverUrl,
                token = token,
                groupId = groupId,
                title = title,
                totalAmount = amount,
                payerUserId = payerUserId ?: session.user?.id,
                participantUserIds = participantUserIds,
                note = note,
            )
            localState.update { it.copy(selectedDetail = detail) }
            _effects.send(GroupSyncEffect.ShowMessage("Đã đồng bộ khoản chi & gửi thông báo tới nhóm."))
        }
    }

    fun confirmOfflineMemberSettlement(
        groupId: Long,
        groupName: String,
        fromUserId: Long,
        fromName: String,
        toUserId: Long,
        toName: String,
        amount: Long,
        transferMemo: String,
        transactionRef: String,
        note: String,
        proofImageBase64: String,
        notifyEmail: String,
    ) {
        val session = sessionStore.session.value
        val token = session.token ?: return
        val currency = uiState.value.currency
        runBusy {
            val res = api.confirmOfflineMemberSettlement(
                serverUrl = session.serverUrl,
                token = token,
                groupId = groupId,
                fromUserId = fromUserId,
                toUserId = toUserId,
                amount = amount,
                transferMemo = transferMemo,
                transactionRef = transactionRef,
                note = note,
                proofImageBase64 = proofImageBase64,
                notifyEmail = notifyEmail,
            )
            localState.update { it.copy(selectedDetail = res.detail) }
            val trimmedEmail = notifyEmail.trim()
            if (trimmedEmail.isNotBlank() && res.emailNotice?.status == "SENT") {
                _effects.send(
                    GroupSyncEffect.ShowMessage(
                        "Đã xác nhận tại chỗ (Mã #${res.verificationHash}) & gửi biên nhận tới $trimmedEmail.",
                    ),
                )
            } else {
                _effects.send(
                    GroupSyncEffect.ShowMessage(
                        "Đã xác nhận tất toán tại chỗ (Mã #${res.verificationHash}).",
                    ),
                )
                if (trimmedEmail.isNotBlank()) {
                    val subject = "[Student Wallet] Biên nhận tất toán $groupName"
                    val body = buildString {
                        appendLine("Biên nhận xác nhận tất toán tại chỗ từ nhóm \"$groupName\":")
                        appendLine("- Người chuyển: $fromName")
                        appendLine("- Người nhận: $toName")
                        appendLine("- Số tiền: $amount ${currency.symbol}")
                        if (transferMemo.isNotBlank()) appendLine("- Nội dung CK: $transferMemo")
                        if (transactionRef.isNotBlank()) appendLine("- Mã giao dịch: $transactionRef")
                        if (note.isNotBlank()) appendLine("- Ghi chú: $note")
                        appendLine("- Mã kiểm chứng (SHA-256): #${res.verificationHash}")
                    }
                    _effects.send(GroupSyncEffect.OpenMailFallback(trimmedEmail, subject, body))
                }
            }
        }
    }

    fun submitSettlement(
        groupId: Long,
        toUserId: Long,
        amount: Long,
        transferMemo: String,
        transactionRef: String,
        note: String,
        proofImageBase64: String,
    ) {
        val session = sessionStore.session.value
        val token = session.token ?: return
        runBusy {
            val res = api.submitSettlement(
                serverUrl = session.serverUrl,
                token = token,
                groupId = groupId,
                toUserId = toUserId,
                amount = amount,
                transferMemo = transferMemo,
                transactionRef = transactionRef,
                note = note,
                proofImageBase64 = proofImageBase64,
            )
            localState.update { it.copy(selectedDetail = res.detail) }
            _effects.send(GroupSyncEffect.ShowMessage("Đã gửi biên lai kiểm chứng (Mã #${res.verificationHash})."))
        }
    }

    fun confirmSettlement(groupId: Long, settlementId: Long) {
        val session = sessionStore.session.value
        val token = session.token ?: return
        runBusy {
            val detail = api.confirmSettlement(session.serverUrl, token, groupId, settlementId)
            localState.update { it.copy(selectedDetail = detail, activeProof = null) }
            _effects.send(GroupSyncEffect.ShowMessage("Đã xác nhận nhận tiền & gửi thông báo hoàn tất."))
        }
    }

    fun rejectSettlement(groupId: Long, settlementId: Long, reason: String) {
        val session = sessionStore.session.value
        val token = session.token ?: return
        runBusy {
            val detail = api.rejectSettlement(session.serverUrl, token, groupId, settlementId, reason)
            localState.update { it.copy(selectedDetail = detail, activeProof = null) }
            _effects.send(GroupSyncEffect.ShowMessage("Đã từ chối lệnh tất toán & gửi thông báo."))
        }
    }

    fun loadSettlementProof(groupId: Long, settlementId: Long) {
        val session = sessionStore.session.value
        val token = session.token ?: return
        runBusy {
            val proof = api.getSettlementProof(session.serverUrl, token, groupId, settlementId)
            localState.update { it.copy(activeProof = proof) }
        }
    }

    fun dismissProof() {
        localState.update { it.copy(activeProof = null) }
    }

    fun clearError() {
        localState.update { it.copy(errorMessage = null) }
    }

    /**
     * Optional Gmail notice strictly for offline / unlinked local settlements (no account required).
     * Attempts the sync server if reachable; otherwise opens the local Gmail/Email app with prefilled receipt.
     */
    fun notifyOfflineSettlementByEmail(
        recipientEmail: String,
        groupName: String,
        fromName: String,
        toName: String,
        amount: Long,
        currency: CurrencyOption,
        note: String,
    ) {
        val email = recipientEmail.trim()
        if (email.isBlank()) return
        val session = sessionStore.session.value
        viewModelScope.launch {
            try {
                val res = api.sendOfflineSettlementEmail(
                    serverUrl = session.serverUrl,
                    recipientEmail = email,
                    groupName = groupName,
                    fromName = fromName,
                    toName = toName,
                    amount = amount,
                    currency = currency.name,
                    note = note,
                )
                _effects.send(GroupSyncEffect.ShowMessage("${res.detail} (Mã ${res.verificationHash})"))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                val subject = "[Student Wallet] Biên nhận tất toán $groupName"
                val body = buildString {
                    appendLine("Biên nhận tất toán từ Student Wallet:")
                    appendLine("- Nhóm: $groupName")
                    appendLine("- Người trả: $fromName")
                    appendLine("- Người nhận: $toName")
                    appendLine("- Số tiền: $amount ${currency.symbol}")
                    if (note.isNotBlank()) appendLine("- Ghi chú: $note")
                }
                _effects.send(GroupSyncEffect.OpenMailFallback(email, subject, body))
            }
        }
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
                        serverOnline = if (e is GroupSyncApiException) it.serverOnline else false,
                        errorMessage = e.message ?: "Không thể kết nối server.",
                    )
                }
            } finally {
                localState.update { it.copy(isLoading = false) }
            }
        }
    }

    private data class LocalSyncState(
        val isLoading: Boolean = false,
        val serverOnline: Boolean? = null,
        val authConfig: ServerAuthConfig = ServerAuthConfig(),
        val isFirebaseConfigured: Boolean = false,
        val groups: List<LinkedGroupSummary> = emptyList(),
        val selectedDetail: LinkedGroupDetail? = null,
        val activeProof: LinkedSettlementProof? = null,
        val errorMessage: String? = null,
    )
}
