package com.example.student_wallet.feature.group.sync

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.student_wallet.core.account.AccountApiException
import com.example.student_wallet.core.account.AccountAuthApiClient
import com.example.student_wallet.core.account.AccountPushEventBus
import com.example.student_wallet.core.account.AccountPushManager
import com.example.student_wallet.core.account.AccountSessionStore
import com.example.student_wallet.core.account.LinkedAccountSession
import com.example.student_wallet.core.account.LinkedNotificationInbox
import com.example.student_wallet.core.account.LinkedNotificationItem
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.UserSettings
import com.example.student_wallet.core.domain.repository.SettingsRepository
import com.example.student_wallet.feature.group.R
import java.io.IOException
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.coroutineContext

data class GroupSyncUiState(
    val session: LinkedAccountSession = LinkedAccountSession(),
    val currency: CurrencyOption = CurrencyOption.VND,
    val isLoading: Boolean = false,
    val groups: List<LinkedGroupSummary> = emptyList(),
    val selectedDetail: LinkedGroupDetail? = null,
    val activeProof: LinkedSettlementProof? = null,
    val errorMessage: GroupSyncMessage? = null,
    val pendingOutboxCount: Int = 0,
    val terminalOutboxErrors: List<OutboxEntry> = emptyList(),
    val notifications: List<LinkedNotificationItem> = emptyList(),
    val unreadNotificationCount: Int = 0,
    val notificationsNextCursor: String? = null,
    val isLoadingOlderNotifications: Boolean = false,
    val loadOlderNotificationsError: GroupSyncMessage? = null,
    val hasLoadedOlderNotifications: Boolean = false,
    /** True while the open detail may predate a just-acknowledged outbox replay (payments disabled). */
    val selectedDetailStale: Boolean = false,
    /** Unresolved settlement pairs from owned outbox entries (including terminal) and pending server rows/flags. */
    val blockedSettlementPairs: Set<LinkedSettlementPairKey> = emptySet(),
    val loadingHistoryCollections: Set<LinkedHistoryCollection> = emptySet(),
    val failedHistoryCollections: Map<LinkedHistoryCollection, GroupSyncMessage> = emptyMap(),
)

sealed interface GroupSyncMessage {
    data class Raw(val value: String) : GroupSyncMessage
    data class Res(@StringRes val resId: Int, val args: List<Any> = emptyList()) : GroupSyncMessage

    fun resolve(resources: Resources): String = when (this) {
        is Raw -> value
        is Res -> if (args.isEmpty()) resources.getString(resId) else resources.getString(resId, *args.toTypedArray())
    }
}

sealed interface GroupSyncEffect {
    data class ShowMessage(val message: GroupSyncMessage) : GroupSyncEffect
    data class OpenMailFallback(
        val recipientEmail: String,
        val subject: String,
        val body: String,
    ) : GroupSyncEffect
}

internal interface GroupSyncGateway {
    val session: StateFlow<LinkedAccountSession>
    val settings: Flow<UserSettings>
    suspend fun syncDevicePushToken()
    suspend fun listGroups(serverUrl: String, token: String): List<LinkedGroupSummary>
    suspend fun createGroup(
        serverUrl: String,
        token: String,
        name: String,
        groupType: String,
        description: String,
    ): LinkedGroupDetail

    suspend fun joinGroup(
        serverUrl: String,
        token: String,
        inviteCodeOrQr: String,
    ): LinkedGroupDetail

    suspend fun addGuestMember(
        serverUrl: String,
        token: String,
        groupId: Long,
        displayName: String,
        contactEmail: String,
    ): LinkedGroupDetail

    suspend fun getGroupDetail(
        serverUrl: String,
        token: String,
        groupId: Long,
    ): LinkedGroupDetail

    suspend fun getGroupDetailPage(
        serverUrl: String,
        token: String,
        groupId: Long,
        collection: LinkedHistoryCollection,
        cursor: String,
        revision: String,
    ): LinkedGroupDetail

    suspend fun addExpense(
        serverUrl: String,
        token: String,
        groupId: Long,
        title: String,
        totalAmount: Long,
        payerUserId: Long?,
        participantUserIds: List<Long>,
        note: String,
        clientMutationId: String? = null,
    ): LinkedGroupDetail

    suspend fun sendPaymentReminder(
        serverUrl: String,
        token: String,
        groupId: Long,
        toUserId: Long,
        amount: Long,
        message: String = "",
    ): PushNoticeResult

    suspend fun submitSettlement(
        serverUrl: String,
        token: String,
        groupId: Long,
        toUserId: Long,
        amount: Long,
        transferMemo: String,
        transactionRef: String,
        note: String,
        proofImageBase64: String,
        clientMutationId: String? = null,
    ): SettlementSubmitResponse

    suspend fun confirmOfflineMemberSettlement(
        serverUrl: String,
        token: String,
        groupId: Long,
        fromUserId: Long,
        toUserId: Long,
        amount: Long,
        transferMemo: String,
        transactionRef: String,
        note: String,
        proofImageBase64: String,
        notifyEmail: String,
        clientMutationId: String? = null,
    ): OfflineConfirmSettlementResponse

    suspend fun confirmSettlement(
        serverUrl: String,
        token: String,
        groupId: Long,
        settlementId: Long,
    ): LinkedGroupDetail

    suspend fun rejectSettlement(
        serverUrl: String,
        token: String,
        groupId: Long,
        settlementId: Long,
        reason: String,
    ): LinkedGroupDetail

    suspend fun getSettlementProof(
        serverUrl: String,
        token: String,
        groupId: Long,
        settlementId: Long,
    ): LinkedSettlementProof

    suspend fun sendOfflineSettlementEmail(
        serverUrl: String,
        token: String,
        recipientEmail: String,
        groupName: String,
        fromName: String,
        toName: String,
        amount: Long,
        currency: String,
        note: String,
    ): EmailNoticeResult

    suspend fun getNotifications(
        serverUrl: String,
        token: String,
        limit: Int = 30,
        cursor: String? = null,
    ): LinkedNotificationInbox = LinkedNotificationInbox()

    suspend fun markNotificationsRead(
        serverUrl: String,
        token: String,
        notificationIds: List<Long>? = null,
    ): Int = 0
}

private class DefaultGroupSyncGateway(
    private val sessionStore: AccountSessionStore,
    private val api: GroupSyncApiClient,
    private val pushManager: AccountPushManager,
    private val settingsRepository: SettingsRepository,
    private val authApi: AccountAuthApiClient? = null,
) : GroupSyncGateway {
    override val session: StateFlow<LinkedAccountSession> get() = sessionStore.session
    override val settings: Flow<UserSettings> get() = settingsRepository.observeSettings()

    override suspend fun syncDevicePushToken() {
        pushManager.syncDevicePushToken()
    }

    override suspend fun listGroups(serverUrl: String, token: String): List<LinkedGroupSummary> =
        api.listGroups(serverUrl, token)

    override suspend fun createGroup(
        serverUrl: String,
        token: String,
        name: String,
        groupType: String,
        description: String,
    ): LinkedGroupDetail = api.createGroup(serverUrl, token, name, groupType, description)

    override suspend fun joinGroup(
        serverUrl: String,
        token: String,
        inviteCodeOrQr: String,
    ): LinkedGroupDetail = api.joinGroup(serverUrl, token, inviteCodeOrQr)

    override suspend fun addGuestMember(
        serverUrl: String,
        token: String,
        groupId: Long,
        displayName: String,
        contactEmail: String,
    ): LinkedGroupDetail = api.addGuestMember(serverUrl, token, groupId, displayName, contactEmail)

    override suspend fun getGroupDetail(
        serverUrl: String,
        token: String,
        groupId: Long,
    ): LinkedGroupDetail = api.getGroupDetail(serverUrl, token, groupId)

    override suspend fun getGroupDetailPage(
        serverUrl: String,
        token: String,
        groupId: Long,
        collection: LinkedHistoryCollection,
        cursor: String,
        revision: String,
    ): LinkedGroupDetail = api.getGroupDetailPage(
        serverUrl = serverUrl,
        token = token,
        groupId = groupId,
        collection = collection,
        cursor = cursor,
        revision = revision,
    )

    override suspend fun addExpense(
        serverUrl: String,
        token: String,
        groupId: Long,
        title: String,
        totalAmount: Long,
        payerUserId: Long?,
        participantUserIds: List<Long>,
        note: String,
        clientMutationId: String?,
    ): LinkedGroupDetail = api.addExpense(
        serverUrl = serverUrl,
        token = token,
        groupId = groupId,
        title = title,
        totalAmount = totalAmount,
        payerUserId = payerUserId,
        participantUserIds = participantUserIds,
        note = note,
        clientMutationId = clientMutationId,
    )

    override suspend fun submitSettlement(
        serverUrl: String,
        token: String,
        groupId: Long,
        toUserId: Long,
        amount: Long,
        transferMemo: String,
        transactionRef: String,
        note: String,
        proofImageBase64: String,
        clientMutationId: String?,
    ): SettlementSubmitResponse = api.submitSettlement(
        serverUrl = serverUrl,
        token = token,
        groupId = groupId,
        toUserId = toUserId,
        amount = amount,
        transferMemo = transferMemo,
        transactionRef = transactionRef,
        note = note,
        proofImageBase64 = proofImageBase64,
        clientMutationId = clientMutationId,
    )

    override suspend fun confirmOfflineMemberSettlement(
        serverUrl: String,
        token: String,
        groupId: Long,
        fromUserId: Long,
        toUserId: Long,
        amount: Long,
        transferMemo: String,
        transactionRef: String,
        note: String,
        proofImageBase64: String,
        notifyEmail: String,
        clientMutationId: String?,
    ): OfflineConfirmSettlementResponse = api.confirmOfflineMemberSettlement(
        serverUrl = serverUrl,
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
        clientMutationId = clientMutationId,
    )

    override suspend fun confirmSettlement(
        serverUrl: String,
        token: String,
        groupId: Long,
        settlementId: Long,
    ): LinkedGroupDetail = api.confirmSettlement(serverUrl, token, groupId, settlementId)

    override suspend fun rejectSettlement(
        serverUrl: String,
        token: String,
        groupId: Long,
        settlementId: Long,
        reason: String,
    ): LinkedGroupDetail = api.rejectSettlement(serverUrl, token, groupId, settlementId, reason)

    override suspend fun getSettlementProof(
        serverUrl: String,
        token: String,
        groupId: Long,
        settlementId: Long,
    ): LinkedSettlementProof = api.getSettlementProof(serverUrl, token, groupId, settlementId)

    override suspend fun sendPaymentReminder(
        serverUrl: String,
        token: String,
        groupId: Long,
        toUserId: Long,
        amount: Long,
        message: String,
    ): PushNoticeResult = api.sendPaymentReminder(
        serverUrl = serverUrl,
        token = token,
        groupId = groupId,
        toUserId = toUserId,
        amount = amount,
        message = message,
    )

    override suspend fun sendOfflineSettlementEmail(
        serverUrl: String,
        token: String,
        recipientEmail: String,
        groupName: String,
        fromName: String,
        toName: String,
        amount: Long,
        currency: String,
        note: String,
    ): EmailNoticeResult = api.sendOfflineSettlementEmail(
        serverUrl = serverUrl,
        token = token,
        recipientEmail = recipientEmail,
        groupName = groupName,
        fromName = fromName,
        toName = toName,
        amount = amount,
        currency = currency,
        note = note,
    )

    override suspend fun getNotifications(
        serverUrl: String,
        token: String,
        limit: Int,
        cursor: String?,
    ): LinkedNotificationInbox = authApi?.getNotifications(serverUrl, token, limit, cursor) ?: LinkedNotificationInbox()

    override suspend fun markNotificationsRead(
        serverUrl: String,
        token: String,
        notificationIds: List<Long>?,
    ): Int = authApi?.markNotificationsRead(serverUrl, token, notificationIds) ?: 0
}

class GroupSyncViewModel internal constructor(
    private val gateway: GroupSyncGateway,
    private val outboxStore: LinkedOutboxStore? = null,
    private val scheduleOutboxDrain: () -> Unit = {},
    private val cancelOutboxDrain: () -> Unit = {},
) : ViewModel() {

    internal constructor(
        sessionStore: AccountSessionStore,
        api: GroupSyncApiClient,
        pushManager: AccountPushManager,
        settingsRepository: SettingsRepository,
        outboxStore: LinkedOutboxStore? = null,
        scheduleOutboxDrain: () -> Unit = {},
        cancelOutboxDrain: () -> Unit = {},
        authApi: AccountAuthApiClient? = null,
    ) : this(
        gateway = DefaultGroupSyncGateway(sessionStore, api, pushManager, settingsRepository, authApi),
        outboxStore = outboxStore,
        scheduleOutboxDrain = scheduleOutboxDrain,
        cancelOutboxDrain = cancelOutboxDrain,
    )

    private val localState = MutableStateFlow(LocalSyncState())
    private val _effects = Channel<GroupSyncEffect>(Channel.BUFFERED)
    val effects = _effects.receiveAsFlow()

    private val mutationMutex = Mutex()
    private val inboxMutex = Mutex()
    private var refreshNotificationsJob: Job? = null
    private var loadOlderNotificationsJob: Job? = null
    private var inboxGeneration = 0L
    private var loadOlderRequestSeq = 0L
    private var latestInboxWrite = 0L
    private val locallyReadNotificationIds = mutableSetOf<Long>()
    private var refreshGroupsJob: Job? = null
    private var openDetailJob: Job? = null
    private var loadProofJob: Job? = null
    private var activeMutationJob: Job? = null
    private var pendingDetailGroupId: Long? = null
    private var detailRequestSeq = 0L
    private var detailGeneration = 0L
    private var proofRequestSeq = 0L
    private var groupsRequestSeq = 0L
    private val pageLoadJobs = mutableMapOf<LinkedHistoryCollection, Job>()
    private val pageRequestSeqs = mutableMapOf<LinkedHistoryCollection, Long>()

    val uiState: StateFlow<GroupSyncUiState> = combine(
        gateway.session,
        gateway.settings,
        localState,
        outboxStore?.entries ?: MutableStateFlow(emptyList()),
    ) { session, settings, local, outboxEntries ->
        val activeUserId = session.user?.id
        val ownedOutbox = if (activeUserId != null && activeUserId > 0L) {
            outboxEntries.filter { it.ownerUserId == activeUserId && it.serverUrl == session.serverUrl }
        } else {
            emptyList()
        }
        GroupSyncUiState(
            session = session,
            currency = settings.currency,
            isLoading = local.isLoading,
            groups = local.groups,
            selectedDetail = local.selectedDetail,
            activeProof = local.activeProof,
            errorMessage = local.errorMessage,
            pendingOutboxCount = ownedOutbox.count { it.status != OutboxStatus.FAILED_TERMINAL },
            terminalOutboxErrors = ownedOutbox.filter { it.status == OutboxStatus.FAILED_TERMINAL },
            notifications = local.notifications,
            unreadNotificationCount = local.unreadNotificationCount,
            notificationsNextCursor = local.notificationsNextCursor,
            isLoadingOlderNotifications = local.isLoadingOlderNotifications,
            loadOlderNotificationsError = local.loadOlderNotificationsError,
            hasLoadedOlderNotifications = local.hasLoadedOlderNotifications,
            selectedDetailStale = local.selectedDetail?.group?.id?.let { it in local.staleDetailGroupIds } == true,
            blockedSettlementPairs = deriveBlockedSettlementPairs(ownedOutbox, local.selectedDetail),
            loadingHistoryCollections = local.loadingHistoryCollections,
            failedHistoryCollections = local.failedHistoryCollections,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = GroupSyncUiState(session = gateway.session.value),
    )

    init {
        // React seamlessly whenever the user signs in or out from Settings -> Account!
        var previousSessionIdentity: Pair<String, Long?>? = null
        viewModelScope.launch {
            gateway.session
                .map { Triple(it.token, it.serverUrl, it.user?.id) }
                .distinctUntilChanged()
                .collect { (token, serverUrl, userId) ->
                    val nextIdentity = serverUrl to userId
                    val switchedSession = previousSessionIdentity != null && previousSessionIdentity != nextIdentity
                    previousSessionIdentity = nextIdentity
                    if (!token.isNullOrBlank()) {
                        if (switchedSession) {
                            cancelAllReadJobs()
                            detailGeneration++
                            localState.update {
                                it.copy(
                                    groups = emptyList(),
                                    selectedDetail = null,
                                    activeProof = null,
                                    errorMessage = null,
                                    notifications = emptyList(),
                                    unreadNotificationCount = 0,
                                    notificationsNextCursor = null,
                                    isLoadingOlderNotifications = false,
                                    loadOlderNotificationsError = null,
                                    hasLoadedOlderNotifications = false,
                                    staleDetailGroupIds = emptySet(),
                                    loadingHistoryCollections = emptySet(),
                                    failedHistoryCollections = emptyMap(),
                                )
                            }
                        }
                        outboxStore?.let { store ->
                            val scoped = if (userId != null && userId > 0L) {
                                store.pruneEntriesNotOwnedBy(userId, serverUrl)
                            } else {
                                emptyList()
                            }
                            val updated = if (scoped.isNotEmpty()) {
                                store.update { LinkedMutationQueueReducer.resumeAfterAuth(it, System.currentTimeMillis()) }
                            } else {
                                emptyList()
                            }
                            if (updated.any { it.status == OutboxStatus.QUEUED || it.status == OutboxStatus.FAILED_RETRYABLE }) {
                                scheduleOutboxDrain()
                            }
                        }
                        refreshGroups()
                        refreshNotifications()
                        gateway.syncDevicePushToken()
                    } else {
                        cancelAllReadJobs()
                        detailGeneration++
                        cancelOutboxDrain()
                        outboxStore?.clearAll()
                        localState.update {
                            it.copy(
                                groups = emptyList(),
                                selectedDetail = null,
                                activeProof = null,
                                errorMessage = null,
                                notifications = emptyList(),
                                unreadNotificationCount = 0,
                                notificationsNextCursor = null,
                                isLoadingOlderNotifications = false,
                                loadOlderNotificationsError = null,
                                hasLoadedOlderNotifications = false,
                                staleDetailGroupIds = emptySet(),
                                loadingHistoryCollections = emptySet(),
                                failedHistoryCollections = emptyMap(),
                            )
                        }
                    }
                }
        }

        // Reconcile balances after the background outbox delivered a queued mutation for this session.
        outboxStore?.let { store ->
            viewModelScope.launch {
                store.acknowledged.collect { event -> onOutboxAcknowledged(event) }
            }
        }

        // Auto-refresh live whenever a Remote Push arrives while the app is active.
        viewModelScope.launch {
            AccountPushEventBus.events.collect { event ->
                if (!gateway.session.value.isLoggedIn) return@collect
                refreshNotifications()
                val openGroupId = localState.value.selectedDetail?.group?.id
                if (openGroupId != null && (event.groupId == openGroupId || event.groupId <= 0L)) {
                    openGroupDetail(openGroupId)
                } else {
                    refreshGroups()
                }
            }
        }
    }

    fun refreshNotifications() {
        val session = gateway.session.value
        val token = session.token ?: return
        refreshNotificationsJob?.cancel()
        loadOlderNotificationsJob?.cancel()
        loadOlderNotificationsJob = null
        val generation = ++inboxGeneration
        loadOlderRequestSeq++
        localState.update {
            it.copy(
                isLoadingOlderNotifications = false,
                loadOlderNotificationsError = null,
            )
        }
        refreshNotificationsJob = viewModelScope.launch {
            try {
                inboxMutex.withLock {
                    if (!isCurrentInboxSession(session) || generation != inboxGeneration) return@withLock
                    val inbox = gateway.getNotifications(session.serverUrl, token, limit = 30)
                    coroutineContext.ensureActive()
                    if (!isCurrentInboxSession(session) || generation != inboxGeneration) return@withLock
                    locallyReadNotificationIds.clear()
                    localState.update {
                        it.copy(
                            notifications = inbox.notifications,
                            unreadNotificationCount = inbox.unreadCount,
                            notificationsNextCursor = inbox.nextCursor,
                            isLoadingOlderNotifications = false,
                            loadOlderNotificationsError = null,
                            hasLoadedOlderNotifications = false,
                        )
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Keep inbox errors silent so they don't disrupt the group hub.
            }
        }
    }

    fun loadOlderNotifications() {
        val session = gateway.session.value
        val token = session.token ?: return
        val snapshot = localState.value
        val cursor = snapshot.notificationsNextCursor ?: return
        if (snapshot.isLoadingOlderNotifications || loadOlderNotificationsJob?.isActive == true) return

        val generation = inboxGeneration
        val requestSeq = ++loadOlderRequestSeq
        localState.update {
            it.copy(
                isLoadingOlderNotifications = true,
                loadOlderNotificationsError = null,
            )
        }
        loadOlderNotificationsJob = viewModelScope.launch {
            try {
                var writeAtStart = 0L
                var canProceed = false
                inboxMutex.withLock {
                    if (
                        isCurrentInboxSession(session) &&
                        generation == inboxGeneration &&
                        localState.value.notificationsNextCursor == cursor
                    ) {
                        writeAtStart = latestInboxWrite
                        canProceed = true
                    }
                }
                if (!canProceed) return@launch

                val page = gateway.getNotifications(
                    serverUrl = session.serverUrl,
                    token = token,
                    limit = 30,
                    cursor = cursor,
                )
                coroutineContext.ensureActive()

                inboxMutex.withLock {
                    if (
                        !isCurrentInboxSession(session) ||
                        generation != inboxGeneration ||
                        localState.value.notificationsNextCursor != cursor
                    ) {
                        return@withLock
                    }
                    val now = System.currentTimeMillis()
                    localState.update { state ->
                        val existingIds = state.notifications.mapTo(HashSet(state.notifications.size)) { it.id }
                        val appended = page.notifications
                            .asSequence()
                            .filter { it.id !in existingIds }
                            .map { item ->
                                if (item.id in locallyReadNotificationIds && item.readAt == null) {
                                    item.copy(readAt = now)
                                } else {
                                    item
                                }
                            }
                            .toList()
                        val merged = (state.notifications + appended)
                            .sortedWith(
                                compareByDescending<LinkedNotificationItem> { it.createdAt }
                                    .thenByDescending { it.id },
                            )
                        state.copy(
                            notifications = merged,
                            unreadNotificationCount = if (writeAtStart == latestInboxWrite) {
                                page.unreadCount
                            } else {
                                state.unreadNotificationCount
                            },
                            notificationsNextCursor = page.nextCursor,
                            isLoadingOlderNotifications = false,
                            loadOlderNotificationsError = null,
                            hasLoadedOlderNotifications = true,
                        )
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                if (
                    isCurrentInboxSession(session) &&
                    generation == inboxGeneration &&
                    localState.value.notificationsNextCursor == cursor
                ) {
                    val msg = if (e is AccountApiException && e.message.isNotBlank()) {
                        GroupSyncMessage.Raw(e.message)
                    } else {
                        GroupSyncMessage.Res(R.string.group_sync_inbox_load_older_failed)
                    }
                    localState.update {
                        it.copy(
                            isLoadingOlderNotifications = false,
                            loadOlderNotificationsError = msg,
                        )
                    }
                }
            } finally {
                if (loadOlderRequestSeq == requestSeq) {
                    loadOlderNotificationsJob = null
                    localState.update { it.copy(isLoadingOlderNotifications = false) }
                }
            }
        }
    }

    fun retryLoadOlderNotifications() {
        loadOlderNotifications()
    }

    fun markAllNotificationsRead() {
        markNotificationsRead(gateway.session.value, ids = null)
    }

    private fun markNotificationsRead(session: LinkedAccountSession, ids: List<Long>?) {
        val token = session.token ?: return
        if (ids != null && ids.isEmpty()) return
        refreshNotificationsJob?.cancel()
        if (ids == null) {
            loadOlderNotificationsJob?.cancel()
            loadOlderNotificationsJob = null
            inboxGeneration++
            loadOlderRequestSeq++
            localState.update {
                it.copy(
                    isLoadingOlderNotifications = false,
                    loadOlderNotificationsError = null,
                )
            }
        }
        val write = ++latestInboxWrite
        val now = System.currentTimeMillis()
        viewModelScope.launch {
            try {
                inboxMutex.withLock {
                    if (!isCurrentInboxSession(session)) return@withLock
                    val remaining = gateway.markNotificationsRead(session.serverUrl, token, ids)
                    coroutineContext.ensureActive()
                    if (!isCurrentInboxSession(session)) return@withLock
                    if (ids == null) {
                        locallyReadNotificationIds.clear()
                    }
                    localState.update { state ->
                        state.copy(
                            notifications = if (ids == null) {
                                state.notifications.map { n ->
                                    if (n.readAt == null) n.copy(readAt = now) else n
                                }
                            } else {
                                state.notifications
                            },
                            // A later write may already have changed the badge optimistically.
                            unreadNotificationCount = if (write == latestInboxWrite) {
                                remaining
                            } else {
                                state.unreadNotificationCount
                            },
                        )
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Optimistic changes stay; the next refresh reconciles.
            }
        }
    }

    private fun isCurrentInboxSession(session: LinkedAccountSession): Boolean {
        val current = gateway.session.value
        return current.token == session.token &&
            current.serverUrl == session.serverUrl &&
            current.user?.id == session.user?.id
    }

    fun openNotification(item: LinkedNotificationItem) {
        val session = gateway.session.value
        if (session.token == null) return
        if (localState.value.notifications.any { it.id == item.id && it.isUnread }) {
            val now = System.currentTimeMillis()
            locallyReadNotificationIds.add(item.id)
            localState.update { state ->
                state.copy(
                    notifications = state.notifications.map { n ->
                        if (n.id == item.id && n.readAt == null) n.copy(readAt = now) else n
                    },
                    unreadNotificationCount = (state.unreadNotificationCount - 1).coerceAtLeast(0),
                )
            }
            markNotificationsRead(session, listOf(item.id))
        }
        val groupId = item.groupId
        if (groupId != null && groupId > 0L) {
            openGroupDetail(groupId)
        }
    }

    fun refreshGroups() {
        val session = gateway.session.value
        val token = session.token ?: return
        val serverUrl = session.serverUrl
        val userId = session.user?.id
        refreshGroupsJob?.cancel()
        val seq = ++groupsRequestSeq
        refreshGroupsJob = launchTrackedRequest {
            val groups = gateway.listGroups(serverUrl, token)
            coroutineContext.ensureActive()
            val current = gateway.session.value
            if (
                seq != groupsRequestSeq ||
                current.token != token ||
                current.serverUrl != serverUrl ||
                current.user?.id != userId
            ) {
                return@launchTrackedRequest
            }
            localState.update { it.copy(groups = groups) }
        }
    }

    fun createLinkedGroup(name: String, description: String) {
        val session = gateway.session.value
        val token = session.token ?: return
        runMutation {
            val detail = gateway.createGroup(session.serverUrl, token, name, "GENERAL", description)
            val groups = gateway.listGroups(session.serverUrl, token)
            if (!isCurrentInboxSession(session)) return@runMutation
            replaceDetailFromPage1(detail, groups = groups)
            _effects.send(
                GroupSyncEffect.ShowMessage(
                    GroupSyncMessage.Res(R.string.group_sync_created, listOf(detail.group.inviteCode)),
                ),
            )
        }
    }

    fun joinLinkedGroup(inviteCodeOrQr: String) {
        val session = gateway.session.value
        val token = session.token ?: return
        runMutation {
            val detail = gateway.joinGroup(session.serverUrl, token, inviteCodeOrQr)
            val groups = gateway.listGroups(session.serverUrl, token)
            if (!isCurrentInboxSession(session)) return@runMutation
            replaceDetailFromPage1(detail, groups = groups)
            _effects.send(
                GroupSyncEffect.ShowMessage(
                    GroupSyncMessage.Res(R.string.group_sync_joined, listOf(detail.group.name)),
                ),
            )
        }
    }

    private fun onOutboxAcknowledged(event: OutboxAckEvent) {
        val session = gateway.session.value
        val userId = session.user?.id?.takeIf { it > 0L } ?: return
        if (session.token.isNullOrBlank()) return
        if (event.ownerUserId != userId || event.serverUrl != session.serverUrl) return
        refreshGroups()
        val groupId = event.groupId
        val pending = pendingDetailGroupId
        if (localState.value.selectedDetail?.group?.id != groupId && pending != groupId) return
        localState.update { it.copy(staleDetailGroupIds = it.staleDetailGroupIds + groupId) }
        // A pending navigation to another group wins; the stale marker keeps payments disabled meanwhile.
        if (pending == null || pending == groupId) openGroupDetail(groupId)
    }

    fun openGroupDetail(groupId: Long) {
        val session = gateway.session.value
        val token = session.token ?: return
        val serverUrl = session.serverUrl
        val userId = session.user?.id
        openDetailJob?.cancel()
        cancelPageLoads(clearState = true)
        cancelProofLoad()
        val seq = ++detailRequestSeq
        pendingDetailGroupId = groupId
        localState.update { it.copy(activeProof = null) }
        openDetailJob = launchTrackedRequest {
            try {
                val detail = gateway.getGroupDetail(serverUrl, token, groupId)
                coroutineContext.ensureActive()
                val current = gateway.session.value
                if (
                    seq != detailRequestSeq ||
                    current.token != token ||
                    current.serverUrl != serverUrl ||
                    current.user?.id != userId ||
                    detail.group.id != groupId
                ) {
                    return@launchTrackedRequest
                }
                replaceDetailFromPage1(detail, clearStaleGroupId = groupId)
            } finally {
                if (seq == detailRequestSeq) pendingDetailGroupId = null
            }
        }
    }

    fun loadNextHistoryPage(collection: LinkedHistoryCollection) {
        val session = gateway.session.value
        val token = session.token ?: return
        val serverUrl = session.serverUrl
        val userId = session.user?.id
        val currentDetail = localState.value.selectedDetail ?: return
        val groupId = currentDetail.group.id
        val paging = currentDetail.historyPaging ?: return
        val expectedRevision = paging.revision
        val expectedCursor = paging.nextCursorFor(collection) ?: return
        if (collection in localState.value.loadingHistoryCollections) return

        val expectedGeneration = detailGeneration
        val seq = (pageRequestSeqs[collection] ?: 0L) + 1L
        pageRequestSeqs[collection] = seq
        localState.update {
            it.copy(
                loadingHistoryCollections = it.loadingHistoryCollections + collection,
                failedHistoryCollections = it.failedHistoryCollections - collection,
            )
        }
        val job = viewModelScope.launch {
            try {
                val page = gateway.getGroupDetailPage(
                    serverUrl = serverUrl,
                    token = token,
                    groupId = groupId,
                    collection = collection,
                    cursor = expectedCursor,
                    revision = expectedRevision,
                )
                coroutineContext.ensureActive()
                if (!canApplyPage(collection, seq, token, serverUrl, userId, groupId, expectedGeneration, expectedRevision, expectedCursor)) {
                    return@launch
                }
                val pagePaging = page.historyPaging ?: return@launch
                if (page.group.id != groupId || pagePaging.revision != expectedRevision) {
                    return@launch
                }
                localState.update { state ->
                    val latest = state.selectedDetail ?: return@update state
                    val latestPaging = latest.historyPaging ?: return@update state
                    if (
                        latest.group.id != groupId ||
                        latestPaging.revision != expectedRevision ||
                        latestPaging.nextCursorFor(collection) != expectedCursor
                    ) {
                        return@update state
                    }
                    val merged = mergeHistoryPage(latest, page, collection, pagePaging)
                    state.copy(
                        selectedDetail = merged,
                        loadingHistoryCollections = state.loadingHistoryCollections - collection,
                        failedHistoryCollections = state.failedHistoryCollections - collection,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (api: GroupSyncApiException) {
                if (!canApplyPage(collection, seq, token, serverUrl, userId, groupId, expectedGeneration, expectedRevision, expectedCursor)) {
                    return@launch
                }
                if (api.isHistoryRevisionChanged) {
                    openGroupDetail(groupId)
                    return@launch
                }
                val msg = api.message.takeIf { it.isNotBlank() }?.let(GroupSyncMessage::Raw)
                    ?: GroupSyncMessage.Res(R.string.group_sync_load_more_failed)
                localState.update {
                    it.copy(
                        loadingHistoryCollections = it.loadingHistoryCollections - collection,
                        failedHistoryCollections = it.failedHistoryCollections + (collection to msg),
                    )
                }
            } catch (e: Exception) {
                if (!canApplyPage(collection, seq, token, serverUrl, userId, groupId, expectedGeneration, expectedRevision, expectedCursor)) {
                    return@launch
                }
                val msg = e.message?.takeIf { it.isNotBlank() }?.let(GroupSyncMessage::Raw)
                    ?: GroupSyncMessage.Res(R.string.group_sync_load_more_failed)
                localState.update {
                    it.copy(
                        loadingHistoryCollections = it.loadingHistoryCollections - collection,
                        failedHistoryCollections = it.failedHistoryCollections + (collection to msg),
                    )
                }
            } finally {
                if (pageRequestSeqs[collection] == seq) {
                    pageLoadJobs.remove(collection)
                    localState.update {
                        it.copy(loadingHistoryCollections = it.loadingHistoryCollections - collection)
                    }
                }
            }
        }
        pageLoadJobs[collection] = job
    }

    fun retryHistoryPage(collection: LinkedHistoryCollection) {
        loadNextHistoryPage(collection)
    }

    fun refreshCurrentDetail() {
        val id = localState.value.selectedDetail?.group?.id ?: return
        openGroupDetail(id)
    }

    fun closeGroupDetail() {
        openDetailJob?.cancel()
        openDetailJob = null
        detailRequestSeq++
        detailGeneration++
        pendingDetailGroupId = null
        cancelPageLoads(clearState = true)
        cancelProofLoad()
        localState.update {
            it.copy(
                selectedDetail = null,
                activeProof = null,
                staleDetailGroupIds = emptySet(),
                loadingHistoryCollections = emptySet(),
                failedHistoryCollections = emptyMap(),
            )
        }
        refreshGroups()
    }

    fun addOfflineGuestMember(
        groupId: Long,
        displayName: String,
        contactEmail: String,
    ) {
        val session = gateway.session.value
        val token = session.token ?: return
        runMutation {
            val detail = gateway.addGuestMember(
                serverUrl = session.serverUrl,
                token = token,
                groupId = groupId,
                displayName = displayName,
                contactEmail = contactEmail,
            )
            if (!isCurrentInboxSession(session)) return@runMutation
            replaceDetailFromPage1(detail)
            _effects.send(
                GroupSyncEffect.ShowMessage(
                    GroupSyncMessage.Res(R.string.group_sync_guest_added, listOf(displayName.trim())),
                ),
            )
        }
    }

    internal fun addSharedExpense(
        owner: LinkedExpenseDraftOwner,
        title: String,
        amount: Long,
        payerUserId: Long,
        participantUserIds: List<Long>,
        note: String,
    ): Boolean {
        val session = gateway.session.value
        val token = session.token ?: return false
        val groupId = owner.groupId
        val selectedDetail = localState.value.selectedDetail ?: return false
        if (LinkedExpenseDraftOwner.from(session, selectedDetail.group.id) != owner) return false
        if (pendingDetailGroupId?.let { it != groupId } == true) return false
        val selection = LinkedExpenseSelection(payerUserId, participantUserIds.toSet())
        if (!selection.canSubmit || selection.reconcile(selectedDetail.members) != selection) return false

        val mutationId = UUID.randomUUID().toString()
        runMutation {
            val detail = try {
                gateway.addExpense(
                    serverUrl = session.serverUrl,
                    token = token,
                    groupId = groupId,
                    title = title,
                    totalAmount = amount,
                    payerUserId = payerUserId,
                    participantUserIds = participantUserIds,
                    note = note,
                    clientMutationId = mutationId,
                )
            } catch (api: GroupSyncApiException) {
                throw api
            } catch (_: IOException) {
                val store = outboxStore ?: throw IOException("Không thể kết nối server.")
                val ownerUserId = session.user?.id?.takeIf { it > 0L }
                    ?: throw IOException("Không thể kết nối server.")
                val payload = JSONObject().apply {
                    put("title", title)
                    put("totalAmount", amount)
                    put("payerUserId", payerUserId)
                    put("participantUserIds", JSONArray(participantUserIds))
                    put("note", note)
                }
                val entry = OutboxEntry(
                    mutationId = mutationId,
                    groupId = groupId,
                    kind = OutboxMutationKind.ADD_EXPENSE,
                    payloadJson = payload.toString(),
                    createdAtMillis = System.currentTimeMillis(),
                    ownerUserId = ownerUserId,
                    serverUrl = session.serverUrl,
                )
                store.update { LinkedMutationQueueReducer.enqueue(it, entry) }
                scheduleOutboxDrain()
                _effects.send(GroupSyncEffect.ShowMessage(GroupSyncMessage.Res(R.string.group_sync_outbox_queued)))
                return@runMutation
            }
            val currentSession = gateway.session.value
            if (!isCurrentInboxSession(session) || LinkedExpenseDraftOwner.from(currentSession, groupId) != owner) {
                return@runMutation
            }
            if (localState.value.selectedDetail?.group?.id == groupId) {
                replaceDetailFromPage1(detail)
            }
            _effects.send(GroupSyncEffect.ShowMessage(GroupSyncMessage.Res(R.string.group_sync_expense_synced)))
        }
        return true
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
        val session = gateway.session.value
        val token = session.token ?: return
        if (groupId in localState.value.staleDetailGroupIds) return
        if (isSettlementPairBlocked(session, groupId, fromUserId, toUserId)) return
        val currency = uiState.value.currency
        val mutationId = UUID.randomUUID().toString()
        runMutation {
            val res = try {
                gateway.confirmOfflineMemberSettlement(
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
                    clientMutationId = mutationId,
                )
            } catch (api: GroupSyncApiException) {
                throw api
            } catch (_: IOException) {
                val store = outboxStore ?: throw IOException("Không thể kết nối server.")
                val ownerUserId = session.user?.id?.takeIf { it > 0L }
                    ?: throw IOException("Không thể kết nối server.")
                val proofFile = store.writeProofBase64(mutationId, proofImageBase64)
                val payload = JSONObject().apply {
                    put("fromUserId", fromUserId)
                    put("toUserId", toUserId)
                    put("amount", amount)
                    put("transferMemo", transferMemo)
                    put("transactionRef", transactionRef)
                    put("note", note)
                    put("proofFile", proofFile)
                    put("notifyEmail", notifyEmail)
                }
                val entry = OutboxEntry(
                    mutationId = mutationId,
                    groupId = groupId,
                    kind = OutboxMutationKind.OFFLINE_CONFIRM_SETTLEMENT,
                    payloadJson = payload.toString(),
                    createdAtMillis = System.currentTimeMillis(),
                    ownerUserId = ownerUserId,
                    serverUrl = session.serverUrl,
                )
                store.update { LinkedMutationQueueReducer.enqueue(it, entry) }
                scheduleOutboxDrain()
                _effects.send(GroupSyncEffect.ShowMessage(GroupSyncMessage.Res(R.string.group_sync_outbox_queued)))
                return@runMutation
            }
            if (!isCurrentInboxSession(session)) return@runMutation
            replaceDetailFromPage1(res.detail)
            val trimmedEmail = notifyEmail.trim()
            if (trimmedEmail.isNotBlank() && res.emailNotice?.status == "SENT") {
                _effects.send(
                    GroupSyncEffect.ShowMessage(
                        GroupSyncMessage.Res(
                            R.string.group_sync_offline_confirmed_emailed,
                            listOf(res.verificationHash, trimmedEmail),
                        ),
                    ),
                )
            } else {
                _effects.send(
                    GroupSyncEffect.ShowMessage(
                        GroupSyncMessage.Res(R.string.group_sync_offline_confirmed, listOf(res.verificationHash)),
                    ),
                )
                if (trimmedEmail.isNotBlank()) {
                    val subject = "[Student Wallet] Biên nhận tất toán $groupName"
                    val body = buildOfflineMailFallbackBody(
                        groupName = groupName,
                        fromName = fromName,
                        toName = toName,
                        amount = amount,
                        currency = currency,
                        note = note,
                        verificationHash = res.verificationHash,
                        transferMemo = transferMemo,
                        transactionRef = transactionRef,
                    )
                    _effects.send(GroupSyncEffect.OpenMailFallback(trimmedEmail, subject, body))
                }
            }
        }
    }

    fun remindDebtor(
        groupId: Long,
        toUserId: Long,
        toDisplayName: String,
        amount: Long,
    ) {
        val session = gateway.session.value
        val token = session.token ?: return
        runMutation {
            val res = gateway.sendPaymentReminder(
                serverUrl = session.serverUrl,
                token = token,
                groupId = groupId,
                toUserId = toUserId,
                amount = amount,
            )
            val detail = gateway.getGroupDetail(session.serverUrl, token, groupId)
            if (!isCurrentInboxSession(session)) return@runMutation
            replaceDetailFromPage1(detail)
            val msg = if (res.status == "SENT") {
                GroupSyncMessage.Res(R.string.group_sync_remind_sent, listOf(toDisplayName))
            } else {
                GroupSyncMessage.Res(R.string.group_sync_remind_logged, listOf(toDisplayName, res.detail))
            }
            _effects.send(GroupSyncEffect.ShowMessage(msg))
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
        val session = gateway.session.value
        val token = session.token ?: return
        if (groupId in localState.value.staleDetailGroupIds) return
        val senderUserId = session.user?.id?.takeIf { it > 0L }
        if (senderUserId != null && isSettlementPairBlocked(session, groupId, senderUserId, toUserId)) return
        val mutationId = UUID.randomUUID().toString()
        runMutation {
            val res = try {
                gateway.submitSettlement(
                    serverUrl = session.serverUrl,
                    token = token,
                    groupId = groupId,
                    toUserId = toUserId,
                    amount = amount,
                    transferMemo = transferMemo,
                    transactionRef = transactionRef,
                    note = note,
                    proofImageBase64 = proofImageBase64,
                    clientMutationId = mutationId,
                )
            } catch (api: GroupSyncApiException) {
                throw api
            } catch (_: IOException) {
                val store = outboxStore ?: throw IOException("Không thể kết nối server.")
                val ownerUserId = session.user?.id?.takeIf { it > 0L }
                    ?: throw IOException("Không thể kết nối server.")
                val proofFile = store.writeProofBase64(mutationId, proofImageBase64)
                val payload = JSONObject().apply {
                    put("toUserId", toUserId)
                    put("amount", amount)
                    put("transferMemo", transferMemo)
                    put("transactionRef", transactionRef)
                    put("note", note)
                    put("proofFile", proofFile)
                }
                val entry = OutboxEntry(
                    mutationId = mutationId,
                    groupId = groupId,
                    kind = OutboxMutationKind.SUBMIT_SETTLEMENT,
                    payloadJson = payload.toString(),
                    createdAtMillis = System.currentTimeMillis(),
                    ownerUserId = ownerUserId,
                    serverUrl = session.serverUrl,
                )
                store.update { LinkedMutationQueueReducer.enqueue(it, entry) }
                scheduleOutboxDrain()
                _effects.send(GroupSyncEffect.ShowMessage(GroupSyncMessage.Res(R.string.group_sync_outbox_queued)))
                return@runMutation
            }
            if (!isCurrentInboxSession(session)) return@runMutation
            replaceDetailFromPage1(res.detail)
            _effects.send(
                GroupSyncEffect.ShowMessage(
                    GroupSyncMessage.Res(R.string.group_sync_proof_submitted, listOf(res.verificationHash)),
                ),
            )
        }
    }

    fun confirmSettlement(groupId: Long, settlementId: Long) {
        val session = gateway.session.value
        val token = session.token ?: return
        if (findAuthorizedPendingSettlement(groupId, settlementId) == null) return
        runMutation {
            val detail = gateway.confirmSettlement(session.serverUrl, token, groupId, settlementId)
            if (!isCurrentInboxSession(session)) return@runMutation
            replaceDetailFromPage1(detail)
            _effects.send(GroupSyncEffect.ShowMessage(GroupSyncMessage.Res(R.string.group_sync_settlement_confirmed)))
        }
    }

    fun rejectSettlement(groupId: Long, settlementId: Long, reason: String) {
        val session = gateway.session.value
        val token = session.token ?: return
        if (findAuthorizedPendingSettlement(groupId, settlementId) == null) return
        runMutation {
            val detail = gateway.rejectSettlement(session.serverUrl, token, groupId, settlementId, reason)
            if (!isCurrentInboxSession(session)) return@runMutation
            replaceDetailFromPage1(detail)
            _effects.send(GroupSyncEffect.ShowMessage(GroupSyncMessage.Res(R.string.group_sync_settlement_rejected)))
        }
    }

    fun loadSettlementProof(groupId: Long, settlementId: Long) {
        val session = gateway.session.value
        val token = session.token ?: return
        val serverUrl = session.serverUrl
        val userId = session.user?.id
        loadProofJob?.cancel()
        val seq = ++proofRequestSeq
        val expectedGeneration = detailGeneration
        loadProofJob = launchTrackedRequest {
            val proof = gateway.getSettlementProof(serverUrl, token, groupId, settlementId)
            coroutineContext.ensureActive()
            val current = gateway.session.value
            val openGroupId = localState.value.selectedDetail?.group?.id
            if (
                seq != proofRequestSeq ||
                detailGeneration != expectedGeneration ||
                current.token != token ||
                current.serverUrl != serverUrl ||
                current.user?.id != userId ||
                (openGroupId != null && openGroupId != groupId)
            ) {
                return@launchTrackedRequest
            }
            localState.update { it.copy(activeProof = proof) }
        }
    }

    fun dismissProof() {
        cancelProofLoad()
        localState.update { it.copy(activeProof = null) }
    }

    fun retryOutboxEntry(mutationId: String) {
        val store = outboxStore ?: return
        viewModelScope.launch {
            store.update { queue ->
                queue.map { entry ->
                    if (entry.mutationId == mutationId) {
                        entry.copy(
                            status = OutboxStatus.QUEUED,
                            attemptCount = 0,
                            nextAttemptAtMillis = System.currentTimeMillis(),
                            lastError = null,
                        )
                    } else {
                        entry
                    }
                }
            }
            scheduleOutboxDrain()
        }
    }

    fun dismissOutboxEntry(mutationId: String) {
        val store = outboxStore ?: return
        viewModelScope.launch {
            var dismissed: OutboxEntry? = null
            val remaining = store.update { queue ->
                dismissed = queue.firstOrNull { it.mutationId == mutationId }
                queue.filterNot { it.mutationId == mutationId }
            }
            val entry = dismissed ?: return@launch
            val proofFile = runCatching { JSONObject(entry.payloadJson).optString("proofFile") }.getOrDefault("")
            store.deleteProofFile(proofFile)

            val session = gateway.session.value
            val userId = session.user?.id?.takeIf { it > 0L } ?: return@launch
            if (session.token.isNullOrBlank()) return@launch
            val owned = remaining.filter { it.ownerUserId == userId && it.serverUrl == session.serverUrl }
            val now = System.currentTimeMillis()
            if (
                LinkedMutationQueueReducer.nextReadyForGroup(owned, now).isNotEmpty() ||
                LinkedMutationQueueReducer.nextDelayedAttemptMillis(owned, now) != null
            ) {
                scheduleOutboxDrain()
            }
        }
    }

    fun clearError() {
        localState.update { it.copy(errorMessage = null) }
    }

    /**
     * Optional Gmail notice strictly for offline / unlinked local settlements (no account required).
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
        val session = gateway.session.value
        val token = session.token
        val subject = "[Student Wallet] Biên nhận tất toán $groupName"
        viewModelScope.launch {
            if (!session.isLoggedIn || token.isNullOrBlank()) {
                _effects.send(
                    GroupSyncEffect.OpenMailFallback(
                        recipientEmail = email,
                        subject = subject,
                        body = buildOfflineMailFallbackBody(
                            groupName = groupName,
                            fromName = fromName,
                            toName = toName,
                            amount = amount,
                            currency = currency,
                            note = note,
                        ),
                    ),
                )
                return@launch
            }
            try {
                val res = gateway.sendOfflineSettlementEmail(
                    serverUrl = session.serverUrl,
                    token = token,
                    recipientEmail = email,
                    groupName = groupName,
                    fromName = fromName,
                    toName = toName,
                    amount = amount,
                    currency = currency.name,
                    note = note,
                )
                if (res.status == "SENT") {
                    _effects.send(
                        GroupSyncEffect.ShowMessage(
                            GroupSyncMessage.Res(R.string.group_sync_email_sent, listOf(res.detail, res.verificationHash)),
                        ),
                    )
                } else {
                    _effects.send(
                        GroupSyncEffect.OpenMailFallback(
                            recipientEmail = email,
                            subject = subject,
                            body = buildOfflineMailFallbackBody(
                                groupName = groupName,
                                fromName = fromName,
                                toName = toName,
                                amount = amount,
                                currency = currency,
                                note = note,
                                verificationHash = res.verificationHash,
                            ),
                        ),
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _effects.send(
                    GroupSyncEffect.OpenMailFallback(
                        recipientEmail = email,
                        subject = subject,
                        body = buildOfflineMailFallbackBody(
                            groupName = groupName,
                            fromName = fromName,
                            toName = toName,
                            amount = amount,
                            currency = currency,
                            note = note,
                        ),
                    ),
                )
            }
        }
    }

    private fun buildOfflineMailFallbackBody(
        groupName: String,
        fromName: String,
        toName: String,
        amount: Long,
        currency: CurrencyOption,
        note: String,
        verificationHash: String? = null,
        transferMemo: String = "",
        transactionRef: String = "",
    ): String = buildString {
        appendLine("Biên nhận tất toán từ Student Wallet:")
        appendLine("- Nhóm: $groupName")
        appendLine("- Người trả: $fromName")
        appendLine("- Người nhận: $toName")
        appendLine("- Số tiền: $amount ${currency.symbol}")
        if (transferMemo.isNotBlank()) appendLine("- Nội dung CK: $transferMemo")
        if (transactionRef.isNotBlank()) appendLine("- Mã giao dịch: $transactionRef")
        if (note.isNotBlank()) appendLine("- Ghi chú: $note")
        if (!verificationHash.isNullOrBlank()) appendLine("- Mã đối chiếu: #$verificationHash")
    }

    private fun replaceDetailFromPage1(
        detail: LinkedGroupDetail,
        groups: List<LinkedGroupSummary>? = null,
        clearStaleGroupId: Long? = null,
    ) {
        cancelPageLoads(clearState = false)
        cancelProofLoad()
        detailGeneration++
        localState.update { state ->
            state.copy(
                groups = groups ?: state.groups,
                selectedDetail = detail,
                activeProof = null,
                staleDetailGroupIds = if (clearStaleGroupId != null) {
                    state.staleDetailGroupIds - clearStaleGroupId
                } else {
                    state.staleDetailGroupIds
                },
                loadingHistoryCollections = emptySet(),
                failedHistoryCollections = emptyMap(),
            )
        }
    }

    private fun canApplyPage(
        collection: LinkedHistoryCollection,
        seq: Long,
        token: String,
        serverUrl: String,
        userId: Long?,
        groupId: Long,
        expectedGeneration: Long,
        expectedRevision: String,
        expectedCursor: String,
    ): Boolean {
        val current = gateway.session.value
        val latest = localState.value.selectedDetail ?: return false
        val latestPaging = latest.historyPaging ?: return false
        return pageRequestSeqs[collection] == seq &&
            detailGeneration == expectedGeneration &&
            current.token == token &&
            current.serverUrl == serverUrl &&
            current.user?.id == userId &&
            latest.group.id == groupId &&
            latestPaging.revision == expectedRevision &&
            latestPaging.nextCursorFor(collection) == expectedCursor
    }

    private fun mergeHistoryPage(
        current: LinkedGroupDetail,
        page: LinkedGroupDetail,
        collection: LinkedHistoryCollection,
        pagePaging: LinkedHistoryPaging,
    ): LinkedGroupDetail {
        val nextPaging = current.historyPaging!!.withNextCursor(collection, pagePaging.nextCursorFor(collection))
        return when (collection) {
            LinkedHistoryCollection.EXPENSES -> current.copy(
                expenses = mergeById(current.expenses, page.expenses) { it.id },
                historyPaging = nextPaging,
            )
            LinkedHistoryCollection.SETTLEMENTS -> current.copy(
                settlements = mergeById(current.settlements, page.settlements) { it.id },
                historyPaging = nextPaging,
            )
            LinkedHistoryCollection.PENDING_FOR_ME -> current.copy(
                pendingSettlementsForMe = mergeById(current.pendingSettlementsForMe, page.pendingSettlementsForMe) { it.id },
                historyPaging = nextPaging,
            )
        }
    }

    private fun <T> mergeById(existing: List<T>, incoming: List<T>, idOf: (T) -> Long): List<T> {
        val map = LinkedHashMap<Long, T>(existing.size + incoming.size)
        existing.forEach { map[idOf(it)] = it }
        incoming.forEach { item ->
            val id = idOf(item)
            if (id !in map) map[id] = item
        }
        return map.values.toList()
    }

    private fun findAuthorizedPendingSettlement(groupId: Long, settlementId: Long): LinkedSettlement? {
        val state = localState.value
        if (groupId in state.staleDetailGroupIds) return null
        val detail = state.selectedDetail ?: return null
        if (detail.group.id != groupId) return null
        val row = detail.findSettlementById(settlementId) ?: return null
        return row.takeIf { it.canConfirm && it.status == LinkedSettlementStatus.PENDING_CONFIRMATION }
    }

    private fun cancelPageLoads(clearState: Boolean) {
        pageLoadJobs.values.forEach { it.cancel() }
        pageLoadJobs.clear()
        LinkedHistoryCollection.entries.forEach { collection ->
            pageRequestSeqs[collection] = (pageRequestSeqs[collection] ?: 0L) + 1L
        }
        if (clearState) {
            localState.update {
                it.copy(
                    loadingHistoryCollections = emptySet(),
                    failedHistoryCollections = emptyMap(),
                )
            }
        }
    }

    private fun cancelProofLoad() {
        loadProofJob?.cancel()
        loadProofJob = null
        proofRequestSeq++
    }

    private fun cancelAllReadJobs() {
        refreshNotificationsJob?.cancel()
        refreshNotificationsJob = null
        loadOlderNotificationsJob?.cancel()
        loadOlderNotificationsJob = null
        inboxGeneration++
        loadOlderRequestSeq++
        locallyReadNotificationIds.clear()
        refreshGroupsJob?.cancel()
        refreshGroupsJob = null
        groupsRequestSeq++
        openDetailJob?.cancel()
        openDetailJob = null
        detailRequestSeq++
        pendingDetailGroupId = null
        cancelPageLoads(clearState = false)
        cancelProofLoad()
        activeMutationJob?.cancel()
        activeMutationJob = null
    }

    private fun beginRequest() {
        localState.update { it.copy(activeRequests = it.activeRequests + 1, errorMessage = null) }
    }

    private fun endRequest() {
        localState.update { it.copy(activeRequests = (it.activeRequests - 1).coerceAtLeast(0)) }
    }

    private fun launchTrackedRequest(block: suspend () -> Unit): Job {
        val released = AtomicBoolean(false)
        fun release() {
            if (released.compareAndSet(false, true)) {
                endRequest()
            }
        }
        beginRequest()
        return try {
            val job = viewModelScope.launch {
                try {
                    block()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    localState.update {
                        it.copy(
                            errorMessage = e.message?.takeIf { m -> m.isNotBlank() }?.let(GroupSyncMessage::Raw)
                                ?: GroupSyncMessage.Res(R.string.group_sync_connect_error),
                        )
                    }
                } finally {
                    release()
                }
            }
            job.invokeOnCompletion { release() }
            job
        } catch (t: Throwable) {
            release()
            throw t
        }
    }

    private fun runMutation(block: suspend () -> Unit) {
        if (!mutationMutex.tryLock()) {
            _effects.trySend(GroupSyncEffect.ShowMessage(GroupSyncMessage.Res(R.string.group_sync_busy_message)))
            return
        }
        val expectedToken = gateway.session.value.token
        val released = AtomicBoolean(false)
        var launchedJob: Job? = null
        fun release() {
            if (released.compareAndSet(false, true)) {
                if (activeMutationJob === launchedJob) {
                    activeMutationJob = null
                }
                endRequest()
                mutationMutex.unlock()
            }
        }
        beginRequest()
        try {
            val job = viewModelScope.launch {
                try {
                    block()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    if (gateway.session.value.token == expectedToken) {
                        localState.update {
                            it.copy(
                            errorMessage = e.message?.takeIf { m -> m.isNotBlank() }?.let(GroupSyncMessage::Raw)
                                ?: GroupSyncMessage.Res(R.string.group_sync_connect_error),
                        )
                        }
                    }
                } finally {
                    release()
                }
            }
            launchedJob = job
            activeMutationJob = job
            job.invokeOnCompletion { release() }
        } catch (t: Throwable) {
            release()
            throw t
        }
    }

    private fun isSettlementPairBlocked(
        session: LinkedAccountSession,
        groupId: Long,
        fromUserId: Long,
        toUserId: Long,
    ): Boolean {
        val activeUserId = session.user?.id
        val ownedOutbox = if (activeUserId != null && activeUserId > 0L) {
            outboxStore?.entries?.value.orEmpty()
                .filter { it.ownerUserId == activeUserId && it.serverUrl == session.serverUrl }
        } else {
            emptyList()
        }
        val key = LinkedSettlementPairKey(groupId, fromUserId, toUserId)
        return key in deriveBlockedSettlementPairs(ownedOutbox, localState.value.selectedDetail)
    }

    private data class LocalSyncState(
        val activeRequests: Int = 0,
        val groups: List<LinkedGroupSummary> = emptyList(),
        val selectedDetail: LinkedGroupDetail? = null,
        val activeProof: LinkedSettlementProof? = null,
        val errorMessage: GroupSyncMessage? = null,
        val notifications: List<LinkedNotificationItem> = emptyList(),
        val unreadNotificationCount: Int = 0,
        val notificationsNextCursor: String? = null,
        val isLoadingOlderNotifications: Boolean = false,
        val loadOlderNotificationsError: GroupSyncMessage? = null,
        val hasLoadedOlderNotifications: Boolean = false,
        val staleDetailGroupIds: Set<Long> = emptySet(),
        val loadingHistoryCollections: Set<LinkedHistoryCollection> = emptySet(),
        val failedHistoryCollections: Map<LinkedHistoryCollection, GroupSyncMessage> = emptyMap(),
    ) {
        val isLoading: Boolean get() = activeRequests > 0
    }
}

internal fun deriveBlockedSettlementPairs(
    ownedOutbox: List<OutboxEntry>,
    selectedDetail: LinkedGroupDetail?,
): Set<LinkedSettlementPairKey> = buildSet {
    ownedOutbox.forEach { entry ->
        outboxSettlementPairKey(entry)?.let(this::add)
    }
    selectedDetail?.let { detail ->
        detail.suggestedTransfers.forEach { transfer ->
            if (transfer.hasPendingSettlement) {
                add(transfer.pairKey(detail.group.id))
            }
        }
        detail.settlements.forEach { settlement ->
            if (settlement.status == LinkedSettlementStatus.PENDING_CONFIRMATION) {
                add(
                    LinkedSettlementPairKey(
                        groupId = detail.group.id,
                        fromUserId = settlement.fromUserId,
                        toUserId = settlement.toUserId,
                    ),
                )
            }
        }
        detail.pendingSettlementsForMe.forEach { settlement ->
            if (settlement.status == LinkedSettlementStatus.PENDING_CONFIRMATION) {
                add(
                    LinkedSettlementPairKey(
                        groupId = detail.group.id,
                        fromUserId = settlement.fromUserId,
                        toUserId = settlement.toUserId,
                    ),
                )
            }
        }
    }
}

private fun outboxSettlementPairKey(entry: OutboxEntry): LinkedSettlementPairKey? {
    val payload = runCatching { JSONObject(entry.payloadJson) }.getOrNull() ?: return null
    val (fromUserId, toUserId) = when (entry.kind) {
        OutboxMutationKind.SUBMIT_SETTLEMENT -> {
            entry.ownerUserId to payload.optLong("toUserId", 0L)
        }
        OutboxMutationKind.OFFLINE_CONFIRM_SETTLEMENT -> {
            payload.optLong("fromUserId", 0L) to payload.optLong("toUserId", 0L)
        }
        OutboxMutationKind.ADD_EXPENSE -> return null
    }
    if (entry.groupId <= 0L || fromUserId <= 0L || toUserId <= 0L) return null
    return LinkedSettlementPairKey(
        groupId = entry.groupId,
        fromUserId = fromUserId,
        toUserId = toUserId,
    )
}
