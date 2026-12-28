package com.example.student_wallet.feature.group.sync

import com.example.student_wallet.core.account.AccountPushEvent
import com.example.student_wallet.core.account.AccountPushEventBus
import com.example.student_wallet.core.account.LinkedAccountSession
import com.example.student_wallet.core.account.LinkedAccountUser
import com.example.student_wallet.core.account.LinkedNotificationInbox
import com.example.student_wallet.core.account.LinkedNotificationItem
import com.example.student_wallet.core.domain.model.UserSettings
import java.nio.file.Files
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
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
class GroupSyncViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var gateway: FakeGroupSyncGateway
    private lateinit var viewModel: GroupSyncViewModel

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        gateway = FakeGroupSyncGateway()
        viewModel = GroupSyncViewModel(gateway)
    }

    @After
    fun teardown() {
        Dispatchers.resetMain()
    }

    private fun TestScope.collectUiState() {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }
    }

    @Test
    fun overlappingReads_keepIsLoadingTrueUntilAllComplete() = runTest {
        collectUiState()
        val listDeferred = CompletableDeferred<List<LinkedGroupSummary>>()
        val detailDeferred = CompletableDeferred<LinkedGroupDetail>()
        gateway.listGroupsHandler = { listDeferred.await() }
        gateway.getGroupDetailHandler = { detailDeferred.await() }

        // Sign in triggers initial refreshGroups().
        gateway.signIn()
        runCurrent()
        assertTrue(viewModel.uiState.value.isLoading)

        // Start a concurrent detail read.
        viewModel.openGroupDetail(1L)
        runCurrent()
        assertTrue(viewModel.uiState.value.isLoading)

        // Completing the first read must NOT clear isLoading while the second is still running.
        listDeferred.complete(listOf(sampleSummary(1L)))
        runCurrent()
        assertTrue(viewModel.uiState.value.isLoading)
        assertEquals(1, viewModel.uiState.value.groups.size)

        // Completing the second read clears isLoading.
        detailDeferred.complete(sampleDetail(1L))
        runCurrent()
        assertFalse(viewModel.uiState.value.isLoading)
        assertEquals(1L, viewModel.uiState.value.selectedDetail?.group?.id)
    }

    @Test
    fun openGroupDetail_cancelsStaleRequest_soOlderResponseCannotOverwriteNewerGroup() = runTest {
        collectUiState()
        gateway.signIn()
        advanceUntilIdle()

        val deferredA = CompletableDeferred<LinkedGroupDetail>()
        val deferredB = CompletableDeferred<LinkedGroupDetail>()
        gateway.getGroupDetailHandler = { groupId ->
            when (groupId) {
                1L -> deferredA.await()
                2L -> deferredB.await()
                else -> sampleDetail(groupId)
            }
        }

        viewModel.openGroupDetail(1L)
        runCurrent()
        viewModel.openGroupDetail(2L)
        runCurrent()

        deferredB.complete(sampleDetail(2L))
        runCurrent()
        assertEquals(2L, viewModel.uiState.value.selectedDetail?.group?.id)

        // Attempting to complete the cancelled earlier request must not overwrite group 2.
        deferredA.complete(sampleDetail(1L))
        advanceUntilIdle()
        assertEquals(2L, viewModel.uiState.value.selectedDetail?.group?.id)
        assertFalse(viewModel.uiState.value.isLoading)
    }

    @Test
    fun closeGroupDetail_cancelsInFlightDetailAndProofRequests() = runTest {
        collectUiState()
        gateway.signIn()
        advanceUntilIdle()

        val detailDeferred = CompletableDeferred<LinkedGroupDetail>()
        val proofDeferred = CompletableDeferred<LinkedSettlementProof>()
        gateway.getGroupDetailHandler = { detailDeferred.await() }
        gateway.getSettlementProofHandler = { proofDeferred.await() }

        viewModel.openGroupDetail(1L)
        viewModel.loadSettlementProof(1L, 10L)
        runCurrent()
        assertTrue(viewModel.uiState.value.isLoading)

        viewModel.closeGroupDetail()
        runCurrent()

        // Complete the old deferreds after close; state must remain null.
        detailDeferred.complete(sampleDetail(1L))
        proofDeferred.complete(sampleProof(10L))
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.selectedDetail)
        assertNull(viewModel.uiState.value.activeProof)
        assertFalse(viewModel.uiState.value.isLoading)
    }

    @Test
    fun duplicateMutationTap_isDroppedWhileMutationInFlight() = runTest {
        collectUiState()
        gateway.signIn()
        advanceUntilIdle()

        var firstGate = CompletableDeferred<SettlementSubmitResponse>()
        gateway.submitSettlementHandler = { firstGate.await() }

        // Double tap while first mutation is in flight.
        viewModel.submitSettlement(
            groupId = 1L,
            toUserId = 2L,
            amount = 50_000L,
            transferMemo = "TRA TIEN",
            transactionRef = "REF1",
            note = "",
            proofImageBase64 = "",
        )
        viewModel.submitSettlement(
            groupId = 1L,
            toUserId = 2L,
            amount = 50_000L,
            transferMemo = "TRA TIEN",
            transactionRef = "REF1",
            note = "",
            proofImageBase64 = "",
        )
        runCurrent()

        assertEquals(1, gateway.submitSettlementCallCount)
        assertTrue(viewModel.uiState.value.isLoading)

        firstGate.complete(
            SettlementSubmitResponse(
                settlementId = 99L,
                verificationHash = "abc123",
                pushNotice = null,
                detail = sampleDetail(1L),
            ),
        )
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.isLoading)
        assertNotNull(viewModel.uiState.value.selectedDetail)

        // Subsequent call after completion succeeds.
        firstGate = CompletableDeferred()
        viewModel.submitSettlement(
            groupId = 1L,
            toUserId = 2L,
            amount = 60_000L,
            transferMemo = "TRA TIEN 2",
            transactionRef = "REF2",
            note = "",
            proofImageBase64 = "",
        )
        runCurrent()
        assertEquals(2, gateway.submitSettlementCallCount)

        firstGate.complete(
            SettlementSubmitResponse(
                settlementId = 100L,
                verificationHash = "def456",
                pushNotice = null,
                detail = sampleDetail(1L),
            ),
        )
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.isLoading)
    }

    @Test
    fun signOut_cancelsInFlightRequestsAndClearsState() = runTest {
        collectUiState()
        val listDeferred = CompletableDeferred<List<LinkedGroupSummary>>()
        gateway.listGroupsHandler = { listDeferred.await() }

        gateway.signIn()
        runCurrent()
        assertTrue(viewModel.uiState.value.isLoading)

        gateway.signOut()
        runCurrent()

        // Resolving pre-logout request must not repopulate groups after sign-out.
        listDeferred.complete(listOf(sampleSummary(1L), sampleSummary(2L)))
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.groups.isEmpty())
        assertNull(viewModel.uiState.value.selectedDetail)
        assertNull(viewModel.uiState.value.activeProof)
        assertNull(viewModel.uiState.value.errorMessage)
        assertFalse(viewModel.uiState.value.isLoading)
    }

    @Test
    fun signOut_cancelsInFlightMutationAndPreventsStaleStateWrite() = runTest {
        collectUiState()
        gateway.signIn()
        advanceUntilIdle()

        val mutationDeferred = CompletableDeferred<SettlementSubmitResponse>()
        gateway.submitSettlementHandler = { mutationDeferred.await() }

        viewModel.submitSettlement(
            groupId = 1L,
            toUserId = 2L,
            amount = 50_000L,
            transferMemo = "TRA TIEN",
            transactionRef = "REF1",
            note = "",
            proofImageBase64 = "",
        )
        runCurrent()
        assertTrue(viewModel.uiState.value.isLoading)

        gateway.signOut()
        runCurrent()

        mutationDeferred.complete(
            SettlementSubmitResponse(
                settlementId = 99L,
                verificationHash = "stale",
                pushNotice = null,
                detail = sampleDetail(1L),
            ),
        )
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.groups.isEmpty())
        assertNull(viewModel.uiState.value.selectedDetail)
        assertFalse(viewModel.uiState.value.isLoading)
    }

    @Test
    fun concurrentMutation_emitsBusyFeedbackInsteadOfSilentDrop() = runTest {
        collectUiState()
        gateway.signIn()
        advanceUntilIdle()

        val gate = CompletableDeferred<SettlementSubmitResponse>()
        gateway.submitSettlementHandler = { gate.await() }

        viewModel.submitSettlement(
            groupId = 1L,
            toUserId = 2L,
            amount = 50_000L,
            transferMemo = "TRA TIEN",
            transactionRef = "REF1",
            note = "",
            proofImageBase64 = "",
        )
        runCurrent()

        viewModel.submitSettlement(
            groupId = 1L,
            toUserId = 2L,
            amount = 60_000L,
            transferMemo = "TRA TIEN 2",
            transactionRef = "REF2",
            note = "",
            proofImageBase64 = "",
        )
        val effect = viewModel.effects.first()
        assertTrue(effect is GroupSyncEffect.ShowMessage)
        assertEquals(1, gateway.submitSettlementCallCount)

        gate.complete(
            SettlementSubmitResponse(
                settlementId = 99L,
                verificationHash = "ok",
                pushNotice = null,
                detail = sampleDetail(1L),
            ),
        )
        advanceUntilIdle()
    }

    @Test
    fun remindDebtor_pushEventRefresh_andGroupSettlementMutations_workEndToEnd() = runTest {
        collectUiState()
        gateway.listGroupsHandler = { listOf(sampleSummary(1L)) }
        gateway.getGroupDetailHandler = { id -> sampleDetail(id) }
        gateway.createGroupHandler = { name -> sampleDetail(5L).copy(group = sampleSummary(5L).copy(name = name)) }
        gateway.joinGroupHandler = { sampleDetail(6L) }
        gateway.remindHandler = { PushNoticeResult(status = "SENT", targetedUsers = 1, deliveredTokens = 1, detail = "OK") }
        gateway.confirmSettlementHandler = { gid -> sampleDetail(gid) }
        gateway.rejectSettlementHandler = { gid -> sampleDetail(gid) }
        gateway.offlineConfirmHandler = { gid ->
            OfflineConfirmSettlementResponse(
                settlementId = 77L,
                verificationHash = "h77",
                emailNotice = null,
                pushNotice = null,
                detail = sampleDetail(gid),
            )
        }

        gateway.signIn()
        advanceUntilIdle()

        viewModel.createLinkedGroup("Trip", "Desc")
        advanceUntilIdle()
        assertEquals(5L, viewModel.uiState.value.selectedDetail?.group?.id)

        viewModel.joinLinkedGroup("SW-ABCDEF")
        advanceUntilIdle()
        assertEquals(6L, viewModel.uiState.value.selectedDetail?.group?.id)

        viewModel.remindDebtor(groupId = 6L, toUserId = 2L, toDisplayName = "Binh", amount = 50_000L)
        advanceUntilIdle()
        assertEquals(1, gateway.remindCallCount)

        // Push event for open group refreshes detail; different group refreshes hub only
        AccountPushEventBus.emit(AccountPushEvent(groupId = 6L, eventType = "EXPENSE_ADDED", title = "T", body = "B", pushId = "ev-detail-1"))
        advanceUntilIdle()
        assertEquals(6L, viewModel.uiState.value.selectedDetail?.group?.id)

        viewModel.confirmSettlement(6L, 10L)
        advanceUntilIdle()
        assertEquals(1, gateway.confirmCallCount)

        viewModel.rejectSettlement(6L, 11L, "Not received")
        advanceUntilIdle()
        assertEquals(1, gateway.rejectCallCount)

        viewModel.confirmOfflineMemberSettlement(
            groupId = 6L,
            groupName = "Trip",
            fromUserId = 3L,
            fromName = "Guest",
            toUserId = 1L,
            toName = "Me",
            amount = 20_000L,
            transferMemo = "SW",
            transactionRef = "REF",
            note = "",
            proofImageBase64 = "",
            notifyEmail = "",
        )
        advanceUntilIdle()
        assertEquals(1, gateway.offlineConfirmCallCount)

        // Error propagation on remindDebtor
        gateway.remindHandler = { throw GroupSyncApiException(400, "No debt") }
        viewModel.remindDebtor(groupId = 6L, toUserId = 2L, toDisplayName = "Binh", amount = 50_000L)
        advanceUntilIdle()
        assertEquals(GroupSyncMessage.Raw("No debt"), viewModel.uiState.value.errorMessage)
    }

    @Test
    fun notificationInbox_refreshOpenMarkAllAndSignOut_behaveCorrectly() = runTest {
        collectUiState()
        val n1 = LinkedNotificationItem(
            id = 101L,
            groupId = 42L,
            eventType = "REMINDER",
            title = "Pay up",
            body = "50k VND",
            deliveryStatus = "DELIVERED",
            createdAt = 1000L,
            readAt = null,
        )
        val n2 = LinkedNotificationItem(
            id = 102L,
            groupId = null,
            eventType = "SYSTEM",
            title = "Welcome",
            body = "Hi",
            deliveryStatus = "DELIVERED",
            createdAt = 2000L,
            readAt = null,
        )
        gateway.getNotificationsHandler = { LinkedNotificationInbox(notifications = listOf(n1, n2), unreadCount = 2) }
        gateway.markNotificationsReadHandler = { ids -> if (ids == null) 0 else 1 }
        gateway.getGroupDetailHandler = { id -> sampleDetail(id) }

        gateway.signIn()
        advanceUntilIdle()
        assertEquals(2, viewModel.uiState.value.notifications.size)
        assertEquals(2, viewModel.uiState.value.unreadNotificationCount)

        // Opening unread notification marks it read and deep-links into its group.
        viewModel.openNotification(n1)
        advanceUntilIdle()
        assertEquals(42L, viewModel.uiState.value.selectedDetail?.group?.id)
        assertEquals(1, viewModel.uiState.value.unreadNotificationCount)
        assertEquals(listOf(101L), gateway.lastMarkedNotificationIds)
        assertNotNull(viewModel.uiState.value.notifications.first { it.id == 101L }.readAt)

        // Mark all read clears remaining unread count.
        viewModel.markAllNotificationsRead()
        advanceUntilIdle()
        assertEquals(0, viewModel.uiState.value.unreadNotificationCount)
        assertNull(gateway.lastMarkedNotificationIds)

        // Sign out wipes inbox state.
        gateway.signOut()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.notifications.isEmpty())
        assertEquals(0, viewModel.uiState.value.unreadNotificationCount)
    }

    @Test
    fun outboxState_queuesOnIoFailure_transitionsTerminal_andSupportsRetryAndDismiss() = runTest {
        val tempDir = Files.createTempDirectory("outbox_vm_test").toFile()
        try {
            val outboxStore = LinkedOutboxStore(
                outboxFile = tempDir.resolve("outbox.json"),
                proofCacheDir = tempDir.resolve("proofs"),
                ioDispatcher = testDispatcher,
            )
            var scheduledCount = 0
            val vm = GroupSyncViewModel(
                gateway = gateway,
                outboxStore = outboxStore,
                scheduleOutboxDrain = { scheduledCount++ },
            )
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                vm.uiState.collect {}
            }
            gateway.signIn()
            advanceUntilIdle()

            // Seed a queued entry and a terminal entry owned by current user.
            outboxStore.update {
                listOf(
                    OutboxEntry(
                        mutationId = "m-queued",
                        ownerUserId = 1L,
                        serverUrl = "https://example.test",
                        groupId = 10L,
                        kind = OutboxMutationKind.ADD_EXPENSE,
                        payloadJson = "{}",
                        status = OutboxStatus.QUEUED,
                        attemptCount = 1,
                        nextAttemptAtMillis = 0L,
                        createdAtMillis = 1L,
                        lastError = null,
                    ),
                    OutboxEntry(
                        mutationId = "m-term",
                        ownerUserId = 1L,
                        serverUrl = "https://example.test",
                        groupId = 10L,
                        kind = OutboxMutationKind.ADD_EXPENSE,
                        payloadJson = "{}",
                        status = OutboxStatus.FAILED_TERMINAL,
                        attemptCount = 3,
                        nextAttemptAtMillis = 0L,
                        createdAtMillis = 2L,
                        lastError = "Conflict 409",
                    ),
                )
            }
            advanceUntilIdle()
            assertEquals(1, vm.uiState.value.pendingOutboxCount)
            assertEquals(1, vm.uiState.value.terminalOutboxErrors.size)
            assertEquals("m-term", vm.uiState.value.terminalOutboxErrors.single().mutationId)

            // Retry moves terminal entry back to QUEUED and schedules drain.
            val beforeSchedule = scheduledCount
            vm.retryOutboxEntry("m-term")
            advanceUntilIdle()
            assertEquals(2, vm.uiState.value.pendingOutboxCount)
            assertTrue(vm.uiState.value.terminalOutboxErrors.isEmpty())
            assertTrue(scheduledCount > beforeSchedule)

            // Dismiss removes the entry completely.
            vm.dismissOutboxEntry("m-queued")
            advanceUntilIdle()
            assertEquals(1, vm.uiState.value.pendingOutboxCount)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun dismissOutboxEntry_schedulesReadyTailOnce() = runTest {
        val tempDir = Files.createTempDirectory("outbox_dismiss_test").toFile()
        try {
            val store = LinkedOutboxStore(
                outboxFile = tempDir.resolve("outbox.json"),
                proofCacheDir = tempDir.resolve("proofs"),
                ioDispatcher = testDispatcher,
            )
            var scheduledCount = 0
            val vm = GroupSyncViewModel(
                gateway = gateway,
                outboxStore = store,
                scheduleOutboxDrain = { scheduledCount++ },
            )
            gateway.signIn()
            advanceUntilIdle()
            val head = OutboxEntry(
                mutationId = "head",
                ownerUserId = 1L,
                serverUrl = "https://example.test",
                groupId = 10L,
                kind = OutboxMutationKind.ADD_EXPENSE,
                payloadJson = "{}",
                status = OutboxStatus.FAILED_TERMINAL,
                createdAtMillis = 1L,
            )
            val tail = head.copy(mutationId = "tail", status = OutboxStatus.QUEUED, createdAtMillis = 2L)
            store.update { listOf(head, tail) }

            val beforeDismiss = scheduledCount
            vm.dismissOutboxEntry(head.mutationId)
            advanceUntilIdle()

            assertEquals(beforeDismiss + 1, scheduledCount)
            assertEquals(listOf(tail), store.snapshot())
            val dispatched = mutableListOf<String>()
            assertEquals(DrainResult.Complete, drainOutbox(store, 1L, head.serverUrl) { entry, _ ->
                dispatched += entry.mutationId
            })
            assertEquals(listOf(tail.mutationId), dispatched)
            assertTrue(store.snapshot().isEmpty())

            val delayedTail = tail.copy(status = OutboxStatus.FAILED_RETRYABLE, nextAttemptAtMillis = Long.MAX_VALUE)
            store.update { listOf(head, delayedTail) }
            vm.dismissOutboxEntry(head.mutationId)
            advanceUntilIdle()
            assertEquals(beforeDismiss + 2, scheduledCount)

            val paused = head.copy(mutationId = "paused", status = OutboxStatus.PAUSED_AUTH)
            val otherTerminal = head.copy(mutationId = "other-terminal", groupId = 11L)
            val foreignTail = tail.copy(mutationId = "foreign", groupId = 12L, ownerUserId = 2L)
            val otherServerTail = tail.copy(mutationId = "other-server", groupId = 13L, serverUrl = "https://other.test")
            store.update { listOf(head, paused, tail, otherTerminal, foreignTail, otherServerTail) }
            vm.dismissOutboxEntry(head.mutationId)
            advanceUntilIdle()
            assertEquals(beforeDismiss + 2, scheduledCount)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private fun sampleSummary(id: Long): LinkedGroupSummary = LinkedGroupSummary(
        id = id,
        name = "Nhóm $id",
        groupType = "GENERAL",
        description = "",
        inviteCode = "CODE$id",
        inviteQrPayload = "qr:$id",
        totalSpend = 100_000L,
        currentUserNetBalance = 50_000L,
        memberCount = 2,
        expenseCount = 1,
        pendingConfirmationsForMe = 0,
        suggestedTransferCount = 1,
    )

    private fun sampleDetail(id: Long): LinkedGroupDetail = LinkedGroupDetail(
        group = sampleSummary(id),
        members = emptyList(),
        expenses = emptyList(),
        suggestedTransfers = emptyList(),
        settlements = emptyList(),
        auditLogs = emptyList(),
    )

    private fun sampleProof(id: Long): LinkedSettlementProof = LinkedSettlementProof(
        id = id,
        amount = 50_000L,
        transferMemo = "TRA TIEN",
        transactionRef = "REF$id",
        note = "",
        proofImageBase64 = "",
        status = LinkedSettlementStatus.PENDING_CONFIRMATION,
        submittedAt = 1L,
        confirmedAt = null,
        rejectedAt = null,
        rejectReason = "",
        verificationHash = "hash$id",
    )

    private class FakeGroupSyncGateway : GroupSyncGateway {
        private val _session = MutableStateFlow(LinkedAccountSession(serverUrl = "https://example.test"))
        private val _settings = MutableStateFlow(UserSettings())

        override val session: StateFlow<LinkedAccountSession> get() = _session
        override val settings: Flow<UserSettings> get() = _settings

        var listGroupsHandler: suspend () -> List<LinkedGroupSummary> = { emptyList() }
        var getGroupDetailHandler: suspend (Long) -> LinkedGroupDetail = { error("Unused") }
        var getSettlementProofHandler: suspend (Long) -> LinkedSettlementProof = { error("Unused") }
        var submitSettlementHandler: suspend () -> SettlementSubmitResponse = { error("Unused") }
        var createGroupHandler: suspend (String) -> LinkedGroupDetail = { error("Unused") }
        var joinGroupHandler: suspend (String) -> LinkedGroupDetail = { error("Unused") }
        var remindHandler: suspend () -> PushNoticeResult = { error("Unused") }
        var confirmSettlementHandler: suspend (Long) -> LinkedGroupDetail = { error("Unused") }
        var rejectSettlementHandler: suspend (Long) -> LinkedGroupDetail = { error("Unused") }
        var offlineConfirmHandler: suspend (Long) -> OfflineConfirmSettlementResponse = { error("Unused") }
        var getNotificationsHandler: suspend () -> LinkedNotificationInbox = { LinkedNotificationInbox() }
        var markNotificationsReadHandler: suspend (List<Long>?) -> Int = { 0 }
        var lastMarkedNotificationIds: List<Long>? = emptyList()
        var submitSettlementCallCount = 0
        var remindCallCount = 0
        var confirmCallCount = 0
        var rejectCallCount = 0
        var offlineConfirmCallCount = 0

        fun signIn() {
            _session.value = LinkedAccountSession(
                serverUrl = "https://example.test",
                token = "token-123",
                user = LinkedAccountUser(
                    id = 1L,
                    email = "user@example.test",
                    displayName = "Test User",
                ),
            )
        }

        fun signOut() {
            _session.value = LinkedAccountSession(
                serverUrl = "https://example.test",
                token = null,
                user = null,
            )
        }

        override suspend fun syncDevicePushToken() = Unit

        override suspend fun listGroups(serverUrl: String, token: String): List<LinkedGroupSummary> =
            listGroupsHandler()

        override suspend fun createGroup(
            serverUrl: String,
            token: String,
            name: String,
            groupType: String,
            description: String,
        ): LinkedGroupDetail = createGroupHandler(name)

        override suspend fun joinGroup(
            serverUrl: String,
            token: String,
            inviteCodeOrQr: String,
        ): LinkedGroupDetail = joinGroupHandler(inviteCodeOrQr)

        override suspend fun addGuestMember(
            serverUrl: String,
            token: String,
            groupId: Long,
            displayName: String,
            contactEmail: String,
        ): LinkedGroupDetail = error("Unused")

        override suspend fun getGroupDetail(
            serverUrl: String,
            token: String,
            groupId: Long,
        ): LinkedGroupDetail = getGroupDetailHandler(groupId)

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
        ): LinkedGroupDetail = error("Unused")

        override suspend fun sendPaymentReminder(
            serverUrl: String,
            token: String,
            groupId: Long,
            toUserId: Long,
            amount: Long,
            message: String,
        ): PushNoticeResult {
            remindCallCount++
            return remindHandler()
        }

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
        ): SettlementSubmitResponse {
            submitSettlementCallCount++
            return submitSettlementHandler()
        }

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
        ): OfflineConfirmSettlementResponse {
            offlineConfirmCallCount++
            return offlineConfirmHandler(groupId)
        }

        override suspend fun confirmSettlement(
            serverUrl: String,
            token: String,
            groupId: Long,
            settlementId: Long,
        ): LinkedGroupDetail {
            confirmCallCount++
            return confirmSettlementHandler(groupId)
        }

        override suspend fun rejectSettlement(
            serverUrl: String,
            token: String,
            groupId: Long,
            settlementId: Long,
            reason: String,
        ): LinkedGroupDetail {
            rejectCallCount++
            return rejectSettlementHandler(groupId)
        }

        override suspend fun getSettlementProof(
            serverUrl: String,
            token: String,
            groupId: Long,
            settlementId: Long,
        ): LinkedSettlementProof = getSettlementProofHandler(settlementId)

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
        ): EmailNoticeResult = error("Unused")

        override suspend fun getNotifications(
            serverUrl: String,
            token: String,
            limit: Int,
        ): LinkedNotificationInbox = getNotificationsHandler()

        override suspend fun markNotificationsRead(
            serverUrl: String,
            token: String,
            notificationIds: List<Long>?,
        ): Int {
            lastMarkedNotificationIds = notificationIds
            return markNotificationsReadHandler(notificationIds)
        }
    }
}
