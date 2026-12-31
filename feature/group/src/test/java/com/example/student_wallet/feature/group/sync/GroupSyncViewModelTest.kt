package com.example.student_wallet.feature.group.sync

import com.example.student_wallet.core.account.AccountPushEvent
import com.example.student_wallet.core.account.AccountPushEventBus
import com.example.student_wallet.core.account.BankProfile
import com.example.student_wallet.core.account.LinkedAccountSession
import com.example.student_wallet.core.account.LinkedAccountUser
import com.example.student_wallet.core.account.LinkedNotificationInbox
import com.example.student_wallet.core.account.LinkedNotificationItem
import com.example.student_wallet.core.domain.model.AmountPolicy
import com.example.student_wallet.core.domain.model.UserSettings
import java.io.IOException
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
        val joined = sampleDetail(6L).copy(members = (1L..3L).map { id ->
            LinkedGroupMember(id, "", "Member $id", "MEMBER", id == 1L, 0L, BankProfile())
        })
        val refreshed = joined.copy(
            members = joined.members.map { it.copy(netBalance = it.userId * 1_000L) },
            settlements = listOf(
                sampleSettlement(id = 10L, fromUserId = 2L, toUserId = 1L, canConfirm = true),
                sampleSettlement(id = 11L, fromUserId = 2L, toUserId = 1L, canConfirm = true),
            ),
        )
        gateway.getGroupDetailHandler = { id -> if (id == 6L) joined else sampleDetail(id) }
        gateway.createGroupHandler = { name -> sampleDetail(5L).copy(group = sampleSummary(5L).copy(name = name)) }
        gateway.joinGroupHandler = { joined }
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

        val cappedTransfer = LinkedTransferSuggestion(
            fromUserId = 2L,
            fromDisplayName = "Binh",
            toUserId = 1L,
            toDisplayName = "Test User 1",
            amount = 1_200_000_000L,
            suggestedMemo = "SW CAP",
            recipientBankProfile = BankProfile(),
            isCurrentUserDebtor = false,
            isCurrentUserCreditor = true,
        )
        viewModel.remindDebtor(
            groupId = 6L,
            toUserId = cappedTransfer.fromUserId,
            toDisplayName = cappedTransfer.fromDisplayName,
            amount = cappedTransfer.nextPaymentAmount,
        )
        advanceUntilIdle()
        assertEquals(1, gateway.remindCallCount)
        assertEquals(AmountPolicy.MAX_AMOUNT, gateway.lastRemindAmount)

        gateway.submitSettlementHandler = {
            SettlementSubmitResponse(
                settlementId = 88L,
                verificationHash = "h88",
                pushNotice = null,
                detail = joined,
            )
        }
        viewModel.submitSettlement(
            groupId = 6L,
            toUserId = 2L,
            amount = cappedTransfer.nextPaymentAmount,
            transferMemo = cappedTransfer.suggestedMemo,
            transactionRef = "REF88",
            note = "",
            proofImageBase64 = "",
        )
        advanceUntilIdle()
        assertEquals(1, gateway.submitSettlementCallCount)
        assertEquals(AmountPolicy.MAX_AMOUNT, gateway.lastSubmittedAmount)

        // Push event for open group refreshes detail; different group refreshes hub only
        val membersBeforePush = checkNotNull(viewModel.uiState.value.selectedDetail).members
        gateway.getGroupDetailHandler = { id -> if (id == 6L) refreshed else sampleDetail(id) }
        AccountPushEventBus.emit(AccountPushEvent(groupId = 6L, eventType = "EXPENSE_ADDED", title = "T", body = "B", pushId = "ev-detail-1"))
        advanceUntilIdle()
        assertEquals(6L, viewModel.uiState.value.selectedDetail?.group?.id)
        val membersAfterPush = checkNotNull(viewModel.uiState.value.selectedDetail).members
        assertEquals(joined.members, membersBeforePush)
        assertEquals(refreshed.members, membersAfterPush)
        assertFalse(membersBeforePush == membersAfterPush)
        assertEquals(membersBeforePush.map { it.userId }, membersAfterPush.map { it.userId })

        viewModel.confirmSettlement(6L, 10L)
        advanceUntilIdle()
        assertEquals(1, gateway.confirmCallCount)

        gateway.getGroupDetailHandler = { id ->
            sampleDetail(id).copy(
                settlements = listOf(sampleSettlement(id = 11L, fromUserId = 2L, toUserId = 1L, canConfirm = true)),
            )
        }
        viewModel.openGroupDetail(6L)
        advanceUntilIdle()
        viewModel.rejectSettlement(6L, 11L, "Not received")
        advanceUntilIdle()
        assertEquals(1, gateway.rejectCallCount)

        val cappedGuestTransfer = cappedTransfer.copy(fromUserId = 3L, fromDisplayName = "Guest", fromIsGuest = true)
        viewModel.confirmOfflineMemberSettlement(
            groupId = 6L,
            groupName = "Trip",
            fromUserId = cappedGuestTransfer.fromUserId,
            fromName = cappedGuestTransfer.fromDisplayName,
            toUserId = cappedGuestTransfer.toUserId,
            toName = cappedGuestTransfer.toDisplayName,
            amount = cappedGuestTransfer.nextPaymentAmount,
            transferMemo = "SW",
            transactionRef = "REF",
            note = "",
            proofImageBase64 = "",
            notifyEmail = "",
        )
        advanceUntilIdle()
        assertEquals(1, gateway.offlineConfirmCallCount)
        assertEquals(AmountPolicy.MAX_AMOUNT, gateway.lastOfflineConfirmAmount)

        // Error propagation on remindDebtor
        gateway.remindHandler = { throw GroupSyncApiException(400, "No debt") }
        viewModel.remindDebtor(groupId = 6L, toUserId = 2L, toDisplayName = "Binh", amount = cappedTransfer.nextPaymentAmount)
        advanceUntilIdle()
        assertEquals(GroupSyncMessage.Raw("No debt"), viewModel.uiState.value.errorMessage)
    }

    @Test
    fun addSharedExpenseRejectsStaleOwnerBeforeUiStateUpdates() = runTest {
        val tempDir = Files.createTempDirectory("outbox_expense_owner").toFile()
        try {
            val store = LinkedOutboxStore(tempDir.resolve("outbox.json"), tempDir.resolve("proofs"), testDispatcher)
            var scheduledCount = 0
            val vm = GroupSyncViewModel(gateway, outboxStore = store, scheduleOutboxDrain = { scheduledCount++ })
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
            gateway.getGroupDetailHandler = { id ->
                sampleDetail(id).copy(
                    members = listOf(LinkedGroupMember(1L, "", "Member 1", "MEMBER", true, 0L, BankProfile())),
                )
            }

            for ((userId, serverUrl) in listOf(1L to "https://other.test", 2L to "https://example.test")) {
                gateway.signIn()
                runCurrent()
                vm.openGroupDetail(7L)
                runCurrent()
                val oldState = vm.uiState.value
                val owner = checkNotNull(LinkedExpenseDraftOwner.from(oldState.session, oldState.selectedDetail?.group?.id))
                gateway.switchUser(userId, serverUrl, token = "token-1")
                assertEquals(oldState, vm.uiState.value)
                assertEquals(userId, gateway.session.value.user?.id)
                assertEquals(serverUrl, gateway.session.value.serverUrl)

                assertFalse(vm.addSharedExpense(owner, "Draft", 101L, 1L, listOf(1L), ""))
                runCurrent()

                assertEquals(0, gateway.addExpenseCallCount)
                assertTrue(store.entries.value.isEmpty())
                assertEquals(0, scheduledCount)
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun blockedSettlementPairs_blocksOutboxTerminalAndServerPending_untilConfirmedOrRejected() = runTest {
        val tempDir = Files.createTempDirectory("outbox_blocked_pairs").toFile()
        try {
            val store = LinkedOutboxStore(tempDir.resolve("outbox.json"), tempDir.resolve("proofs"), testDispatcher)
            val vm = GroupSyncViewModel(gateway = gateway, outboxStore = store)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
            gateway.signIn()
            advanceUntilIdle()

            // Terminal outbox entries for both settlement kinds stay blocked until dismissed/retried.
            store.update {
                listOf(
                    OutboxEntry(
                        mutationId = "term-submit",
                        ownerUserId = 1L,
                        serverUrl = "https://example.test",
                        groupId = 6L,
                        kind = OutboxMutationKind.SUBMIT_SETTLEMENT,
                        payloadJson = """{"toUserId":2,"amount":999000000}""",
                        status = OutboxStatus.FAILED_TERMINAL,
                        createdAtMillis = 1L,
                        lastError = "409 Conflict",
                    ),
                    OutboxEntry(
                        mutationId = "term-offline",
                        ownerUserId = 1L,
                        serverUrl = "https://example.test",
                        groupId = 6L,
                        kind = OutboxMutationKind.OFFLINE_CONFIRM_SETTLEMENT,
                        payloadJson = """{"fromUserId":5,"toUserId":1,"amount":999000000}""",
                        status = OutboxStatus.FAILED_TERMINAL,
                        createdAtMillis = 2L,
                        lastError = "409 Conflict",
                    ),
                )
            }
            advanceUntilIdle()

            val payerKey = LinkedSettlementPairKey(6L, 1L, 2L)
            val guestKey = LinkedSettlementPairKey(6L, 5L, 1L)
            assertEquals(setOf(payerKey, guestKey), vm.uiState.value.blockedSettlementPairs)

            // Blocked pairs cannot submit another installment.
            vm.submitSettlement(6L, 2L, AmountPolicy.MAX_AMOUNT, "SW", "", "", "")
            vm.confirmOfflineMemberSettlement(6L, "Trip", 5L, "Guest", 1L, "Me", AmountPolicy.MAX_AMOUNT, "SW", "", "", "", "")
            runCurrent()
            assertEquals(0, gateway.submitSettlementCallCount)
            assertEquals(0, gateway.offlineConfirmCallCount)

            // Dismissing clears outbox blocks.
            vm.dismissOutboxEntry("term-submit")
            vm.dismissOutboxEntry("term-offline")
            advanceUntilIdle()
            assertTrue(vm.uiState.value.blockedSettlementPairs.isEmpty())

            // Server pending confirmation blocks pair until confirmed or rejected.
            val pendingRow = LinkedSettlement(
                id = 55L,
                fromUserId = 1L,
                fromDisplayName = "Test User 1",
                toUserId = 2L,
                toDisplayName = "Binh",
                amount = AmountPolicy.MAX_AMOUNT,
                transferMemo = "SW",
                transactionRef = "REF",
                note = "",
                hasProofImage = false,
                status = LinkedSettlementStatus.PENDING_CONFIRMATION,
                submittedAt = 1L,
                confirmedAt = null,
                rejectedAt = null,
                rejectReason = "",
                verificationHash = "h55",
                notifyEmail = "",
                canConfirm = false,
            )
            gateway.getGroupDetailHandler = { id ->
                sampleDetail(id).copy(settlements = listOf(pendingRow))
            }
            vm.openGroupDetail(6L)
            advanceUntilIdle()
            assertEquals(setOf(payerKey), vm.uiState.value.blockedSettlementPairs)
            vm.submitSettlement(6L, 2L, 201_000_000L, "SW", "", "", "")
            runCurrent()
            assertEquals(0, gateway.submitSettlementCallCount)

            // Confirming unblocks the pair once an authorized pending row is loaded.
            gateway.getGroupDetailHandler = { id ->
                sampleDetail(id).copy(settlements = listOf(pendingRow.copy(canConfirm = true)))
            }
            vm.openGroupDetail(6L)
            advanceUntilIdle()
            gateway.confirmSettlementHandler = { id ->
                sampleDetail(id).copy(settlements = listOf(pendingRow.copy(status = LinkedSettlementStatus.CONFIRMED)))
            }
            gateway.submitSettlementHandler = {
                SettlementSubmitResponse(56L, "h56", null, sampleDetail(6L))
            }
            vm.confirmSettlement(6L, 55L)
            advanceUntilIdle()
            assertTrue(vm.uiState.value.blockedSettlementPairs.isEmpty())
            vm.submitSettlement(6L, 2L, 201_000_000L, "SW", "", "", "")
            advanceUntilIdle()
            assertEquals(1, gateway.submitSettlementCallCount)
            assertEquals(201_000_000L, gateway.lastSubmittedAmount)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun offlineQueuePersistsNextPaymentAmount_andRequeuesOnlyAfterAckRefreshGap() = runTest {
        val tempDir = Files.createTempDirectory("outbox_capped_amount").toFile()
        try {
            val store = LinkedOutboxStore(tempDir.resolve("outbox.json"), tempDir.resolve("proofs"), testDispatcher)
            val vm = GroupSyncViewModel(gateway = gateway, outboxStore = store)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
            gateway.getGroupDetailHandler = { sampleDetail(1L, listOf(sampleTransfer())) }
            gateway.signIn()
            advanceUntilIdle()
            vm.openGroupDetail(1L)
            advanceUntilIdle()

            val capped = LinkedTransferSuggestion(
                fromUserId = 1L,
                fromDisplayName = "Test User 1",
                toUserId = 2L,
                toDisplayName = "Binh",
                amount = 1_200_000_000L,
                suggestedMemo = "SW CAP",
                recipientBankProfile = BankProfile(),
                isCurrentUserDebtor = true,
                isCurrentUserCreditor = false,
            )
            gateway.submitSettlementHandler = { throw IOException("offline") }
            vm.submitSettlement(1L, 2L, capped.nextPaymentAmount, capped.suggestedMemo, "", "", "")
            advanceUntilIdle()

            val entry = store.snapshot().single()
            assertEquals(OutboxMutationKind.SUBMIT_SETTLEMENT, entry.kind)
            assertTrue(entry.payloadJson.contains("\"amount\":999000000"))
            assertEquals(setOf(LinkedSettlementPairKey(1L, 1L, 2L)), vm.uiState.value.blockedSettlementPairs)

            // Gap between ACK removal and refreshed detail keeps group stale & blocks duplicate submit.
            val reload = CompletableDeferred<LinkedGroupDetail>()
            gateway.getGroupDetailHandler = { reload.await() }
            store.update { emptyList() }
            store.emitAcknowledged(OutboxAckEvent(1L, "https://example.test", 1L))
            runCurrent()
            assertTrue(vm.uiState.value.selectedDetailStale)
            vm.submitSettlement(1L, 2L, 201_000_000L, capped.suggestedMemo, "", "", "")
            runCurrent()
            assertEquals(1, gateway.submitSettlementCallCount)

            reload.complete(sampleDetail(1L))
            advanceUntilIdle()
            assertFalse(vm.uiState.value.selectedDetailStale)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun notificationInbox_oldRefreshDoesNotUndoMarkAll() = runTest {
        collectUiState()
        val notifications = listOf(inboxItem(101L), inboxItem(102L))
        val unreadInbox = LinkedNotificationInbox(notifications = notifications, unreadCount = 2)
        gateway.getNotificationsHandler = { unreadInbox }
        gateway.signIn()
        runCurrent()
        assertEquals(2, viewModel.uiState.value.unreadNotificationCount)

        val oldRefresh = CompletableDeferred<LinkedNotificationInbox>()
        gateway.getNotificationsHandler = { oldRefresh.await() }
        viewModel.refreshNotifications()
        runCurrent()

        viewModel.markAllNotificationsRead()
        runCurrent()
        assertEquals(0, viewModel.uiState.value.unreadNotificationCount)

        oldRefresh.complete(unreadInbox)
        runCurrent()
        assertEquals(0, viewModel.uiState.value.unreadNotificationCount)
        assertEquals(2, viewModel.uiState.value.notifications.count { !it.isUnread })
    }

    @Test
    fun notificationInbox_twoQuickOpensKeepOptimisticBadgeUntilBothWritesFinish() = runTest {
        collectUiState()
        val first = inboxItem(101L)
        val second = inboxItem(102L)
        gateway.getNotificationsHandler = { LinkedNotificationInbox(listOf(first, second), unreadCount = 42) }
        val firstAck = CompletableDeferred<Int>()
        val secondAck = CompletableDeferred<Int>()
        val writes = mutableListOf<List<Long>?>()
        gateway.markNotificationsReadHandler = { ids ->
            writes += ids
            if (ids == listOf(first.id)) firstAck.await() else secondAck.await()
        }
        gateway.signIn()
        runCurrent()

        viewModel.openNotification(first)
        viewModel.openNotification(second)
        runCurrent()
        assertEquals(listOf(listOf(first.id)), writes)
        assertEquals(40, viewModel.uiState.value.unreadNotificationCount)

        firstAck.complete(41)
        runCurrent()
        assertEquals(listOf(listOf(first.id), listOf(second.id)), writes)
        assertEquals(40, viewModel.uiState.value.unreadNotificationCount)
        assertTrue(viewModel.uiState.value.notifications.none { it.isUnread })

        secondAck.complete(45)
        runCurrent()
        assertEquals(45, viewModel.uiState.value.unreadNotificationCount)
    }

    @Test
    fun notificationInbox_duplicateTapDoesNotDecrementOrWriteTwice() = runTest {
        collectUiState()
        val first = inboxItem(101L)
        val second = inboxItem(102L)
        gateway.getNotificationsHandler = { LinkedNotificationInbox(listOf(first, second), unreadCount = 2) }
        val ack = CompletableDeferred<Int>()
        var writes = 0
        gateway.markNotificationsReadHandler = {
            writes++
            ack.await()
        }
        gateway.signIn()
        runCurrent()

        viewModel.openNotification(first)
        viewModel.openNotification(first)
        runCurrent()
        assertEquals(1, viewModel.uiState.value.unreadNotificationCount)

        ack.complete(1)
        runCurrent()
        assertEquals(1, writes)
        assertEquals(1, viewModel.uiState.value.unreadNotificationCount)
        assertTrue(viewModel.uiState.value.notifications.first { it.id == second.id }.isUnread)
    }

    @Test
    fun notificationInbox_pushRefreshWaitsForWriteButGroupNavigationDoesNot() = runTest {
        collectUiState()
        val item = inboxItem(101L, groupId = 42L)
        gateway.getNotificationsHandler = { LinkedNotificationInbox(listOf(item), unreadCount = 1) }
        val ack = CompletableDeferred<Int>()
        gateway.markNotificationsReadHandler = { ack.await() }
        val openedGroups = mutableListOf<Long>()
        gateway.getGroupDetailHandler = { id ->
            openedGroups += id
            sampleDetail(id)
        }
        gateway.signIn()
        runCurrent()

        viewModel.openNotification(item)
        runCurrent()
        assertEquals(42L, viewModel.uiState.value.selectedDetail?.group?.id)

        var refreshes = 0
        gateway.getNotificationsHandler = {
            refreshes++
            LinkedNotificationInbox(listOf(item.copy(readAt = 2000L)), unreadCount = 34)
        }
        AccountPushEventBus.emit(AccountPushEvent(
            groupId = 99L,
            eventType = "EXPENSE_ADDED",
            title = "T",
            body = "B",
            pushId = "ev-inbox-1",
        ))
        runCurrent()
        assertEquals(0, refreshes)

        ack.complete(0)
        runCurrent()
        assertEquals(1, refreshes)
        assertEquals(listOf(42L), openedGroups)
        assertEquals(34, viewModel.uiState.value.unreadNotificationCount)
        assertFalse(viewModel.uiState.value.notifications.single().isUnread)
    }

    @Test
    fun notificationInbox_refreshReconcilesFailedWrite() = runTest {
        collectUiState()
        val item = inboxItem(101L)
        gateway.getNotificationsHandler = { LinkedNotificationInbox(listOf(item), unreadCount = 1) }
        gateway.markNotificationsReadHandler = { throw java.io.IOException("Write failed") }
        gateway.signIn()
        runCurrent()

        viewModel.openNotification(item)
        runCurrent()
        assertEquals(0, viewModel.uiState.value.unreadNotificationCount)
        assertFalse(viewModel.uiState.value.notifications.single().isUnread)

        viewModel.refreshNotifications()
        runCurrent()
        assertEquals(1, viewModel.uiState.value.unreadNotificationCount)
        assertTrue(viewModel.uiState.value.notifications.single().isUnread)
    }

    @Test
    fun notificationInbox_sessionSwitchSkipsQueuedOldWriteAndIgnoresOldResponse() = runTest {
        collectUiState()
        val first = inboxItem(101L)
        val second = inboxItem(102L)
        gateway.getNotificationsHandler = { LinkedNotificationInbox(listOf(first, second), unreadCount = 2) }
        val oldAck = CompletableDeferred<Int>()
        val writes = mutableListOf<List<Long>?>()
        gateway.markNotificationsReadHandler = { ids ->
            writes += ids
            oldAck.await()
        }
        gateway.signIn()
        runCurrent()

        viewModel.markAllNotificationsRead()
        runCurrent()
        viewModel.openNotification(first)
        runCurrent()
        assertEquals(listOf(null), writes)
        assertEquals(1, viewModel.uiState.value.unreadNotificationCount)
        assertTrue(viewModel.uiState.value.notifications.first { it.id == second.id }.isUnread)

        val newRefresh = CompletableDeferred<LinkedNotificationInbox>()
        gateway.getNotificationsHandler = { newRefresh.await() }
        gateway.signIn(serverUrl = "https://other.example.test")
        runCurrent()
        assertTrue(viewModel.uiState.value.notifications.isEmpty())
        assertEquals(0, viewModel.uiState.value.unreadNotificationCount)

        oldAck.complete(0)
        runCurrent()
        assertEquals(listOf(null), writes)
        assertTrue(viewModel.uiState.value.notifications.isEmpty())
        assertEquals(0, viewModel.uiState.value.unreadNotificationCount)

        val newItem = inboxItem(201L)
        newRefresh.complete(LinkedNotificationInbox(listOf(newItem), unreadCount = 1))
        runCurrent()
        assertEquals(listOf(newItem), viewModel.uiState.value.notifications)
        assertEquals(1, viewModel.uiState.value.unreadNotificationCount)
    }

    private fun inboxItem(
        id: Long,
        groupId: Long? = null,
        createdAt: Long = 1000L + id,
        readAt: Long? = null,
        title: String = "Pay up",
    ) = LinkedNotificationItem(
        id = id,
        groupId = groupId,
        eventType = "REMINDER",
        title = title,
        body = "50k VND",
        deliveryStatus = "DELIVERED",
        createdAt = createdAt,
        readAt = readAt,
    )

    @Test
    fun notificationInbox_31NotificationsOldestUnread_pagesReachesAndMarksOnlyOldest() = runTest {
        collectUiState()
        val page1Items = (31L downTo 2L).map { id ->
            inboxItem(id = id, groupId = 10L, createdAt = id * 1000L, readAt = id * 1000L + 50L)
        }
        val oldestUnread = inboxItem(id = 1L, groupId = 10L, createdAt = 1000L, readAt = null)
        val writes = mutableListOf<List<Long>?>()
        gateway.getNotificationsPagedHandler = { _, cursor ->
            if (cursor == null) {
                LinkedNotificationInbox(notifications = page1Items, unreadCount = 1, nextCursor = "cursor-2")
            } else {
                assertEquals("cursor-2", cursor)
                LinkedNotificationInbox(notifications = listOf(oldestUnread), unreadCount = 1, nextCursor = null)
            }
        }
        gateway.markNotificationsReadHandler = { ids ->
            writes += ids
            0
        }
        gateway.getGroupDetailHandler = { id -> sampleDetail(id) }

        gateway.signIn()
        runCurrent()
        assertEquals(30, viewModel.uiState.value.notifications.size)
        assertEquals(1, viewModel.uiState.value.unreadNotificationCount)
        assertEquals("cursor-2", viewModel.uiState.value.notificationsNextCursor)
        assertFalse(viewModel.uiState.value.hasLoadedOlderNotifications)
        assertTrue(writes.isEmpty())
        assertTrue(shouldConfirmMarkAllRead(viewModel.uiState.value.unreadNotificationCount, viewModel.uiState.value.notifications))
        assertEquals(1, unseenOlderUnreadCount(viewModel.uiState.value.unreadNotificationCount, viewModel.uiState.value.notifications))

        viewModel.loadOlderNotifications()
        runCurrent()
        assertEquals((31L downTo 1L).toList(), viewModel.uiState.value.notifications.map { it.id })
        assertEquals(1, viewModel.uiState.value.unreadNotificationCount)
        assertNull(viewModel.uiState.value.notificationsNextCursor)
        assertTrue(viewModel.uiState.value.hasLoadedOlderNotifications)
        assertTrue(writes.isEmpty())
        assertFalse(shouldConfirmMarkAllRead(viewModel.uiState.value.unreadNotificationCount, viewModel.uiState.value.notifications))
        assertTrue(
            shouldShowNoOlderNotificationsFooter(
                nextCursor = viewModel.uiState.value.notificationsNextCursor,
                hasLoadedOlderPages = viewModel.uiState.value.hasLoadedOlderNotifications,
                isLoadingOlder = viewModel.uiState.value.isLoadingOlderNotifications,
                loadOlderError = viewModel.uiState.value.loadOlderNotificationsError,
            ),
        )

        viewModel.openNotification(oldestUnread)
        runCurrent()
        assertEquals(listOf(listOf(1L)), writes)
        assertEquals(0, viewModel.uiState.value.unreadNotificationCount)
        assertFalse(viewModel.uiState.value.notifications.first { it.id == 1L }.isUnread)
        assertEquals(10L, viewModel.uiState.value.selectedDetail?.group?.id)
    }

    @Test
    fun notificationInbox_loadOlder_isSingleFlight_deduplicatesOverlap_andOrdersTimestampTies() = runTest {
        collectUiState()
        val page1 = listOf(
            inboxItem(id = 32L, createdAt = 1000L, readAt = 2000L),
            inboxItem(id = 31L, createdAt = 1000L, readAt = 2000L),
        )
        val page2Deferred = CompletableDeferred<LinkedNotificationInbox>()
        var page2Calls = 0
        gateway.getNotificationsPagedHandler = { _, cursor ->
            if (cursor == null) {
                LinkedNotificationInbox(notifications = page1, unreadCount = 2, nextCursor = "tie-cursor")
            } else {
                page2Calls++
                page2Deferred.await()
            }
        }
        gateway.signIn()
        runCurrent()

        // Double tap Load older issues at most one GET request.
        viewModel.loadOlderNotifications()
        viewModel.loadOlderNotifications()
        runCurrent()
        assertEquals(1, page2Calls)
        assertTrue(viewModel.uiState.value.isLoadingOlderNotifications)

        // Page 2 carries overlapping id=31 (even with readAt=null) + older timestamp ties 2 and 1.
        page2Deferred.complete(
            LinkedNotificationInbox(
                notifications = listOf(
                    inboxItem(id = 31L, createdAt = 1000L, readAt = null),
                    inboxItem(id = 1L, createdAt = 1000L, readAt = null),
                    inboxItem(id = 2L, createdAt = 1000L, readAt = null),
                ),
                unreadCount = 2,
                nextCursor = null,
            ),
        )
        runCurrent()
        assertFalse(viewModel.uiState.value.isLoadingOlderNotifications)
        assertEquals(listOf(32L, 31L, 2L, 1L), viewModel.uiState.value.notifications.map { it.id })
        assertFalse(viewModel.uiState.value.notifications.first { it.id == 31L }.isUnread)
        assertEquals(2, viewModel.uiState.value.unreadNotificationCount)
    }

    @Test
    fun notificationInbox_headRefreshSupersedesInFlightOlderPage() = runTest {
        collectUiState()
        val page1 = listOf(inboxItem(id = 31L, createdAt = 3100L), inboxItem(id = 30L, createdAt = 3000L))
        val page2Deferred = CompletableDeferred<LinkedNotificationInbox>()
        var headCalls = 0
        gateway.getNotificationsPagedHandler = { _, cursor ->
            if (cursor == null) {
                headCalls++
                if (headCalls == 1) {
                    LinkedNotificationInbox(notifications = page1, unreadCount = 2, nextCursor = "cursor-30")
                } else {
                    LinkedNotificationInbox(
                        notifications = listOf(inboxItem(id = 32L, createdAt = 3200L), inboxItem(id = 31L, createdAt = 3100L)),
                        unreadCount = 3,
                        nextCursor = "cursor-31",
                    )
                }
            } else {
                page2Deferred.await()
            }
        }
        gateway.signIn()
        runCurrent()

        viewModel.loadOlderNotifications()
        runCurrent()
        assertTrue(viewModel.uiState.value.isLoadingOlderNotifications)

        // Head refresh arrives while page 2 is still in flight.
        viewModel.refreshNotifications()
        runCurrent()
        assertEquals(listOf(32L, 31L), viewModel.uiState.value.notifications.map { it.id })
        assertEquals(3, viewModel.uiState.value.unreadNotificationCount)
        assertEquals("cursor-31", viewModel.uiState.value.notificationsNextCursor)
        assertFalse(viewModel.uiState.value.hasLoadedOlderNotifications)
        assertFalse(viewModel.uiState.value.isLoadingOlderNotifications)

        // Resolving stale page 2 must be ignored.
        page2Deferred.complete(
            LinkedNotificationInbox(
                notifications = listOf(inboxItem(id = 1L, createdAt = 100L)),
                unreadCount = 1,
                nextCursor = null,
            ),
        )
        runCurrent()
        assertEquals(listOf(32L, 31L), viewModel.uiState.value.notifications.map { it.id })
        assertEquals(3, viewModel.uiState.value.unreadNotificationCount)
    }

    @Test
    fun notificationInbox_latePageAfterMarkAll_neverRevivesUnreadOrOverwritesBadge() = runTest {
        collectUiState()
        val page1 = listOf(inboxItem(id = 31L, createdAt = 3100L, readAt = null))
        val page2Deferred = CompletableDeferred<LinkedNotificationInbox>()
        gateway.getNotificationsPagedHandler = { _, cursor ->
            if (cursor == null) {
                LinkedNotificationInbox(notifications = page1, unreadCount = 2, nextCursor = "cursor-31")
            } else {
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                    page2Deferred.await()
                }
            }
        }
        gateway.markNotificationsReadHandler = { 0 }
        gateway.signIn()
        runCurrent()

        viewModel.loadOlderNotifications()
        runCurrent()

        viewModel.markAllNotificationsRead()
        runCurrent()
        assertEquals(0, viewModel.uiState.value.unreadNotificationCount)
        assertTrue(viewModel.uiState.value.notifications.none { it.isUnread })

        // Even a non-cancellable late page carrying unread row 1 and unreadCount=1 is dropped by generation check.
        page2Deferred.complete(
            LinkedNotificationInbox(
                notifications = listOf(inboxItem(id = 1L, createdAt = 100L, readAt = null)),
                unreadCount = 1,
                nextCursor = null,
            ),
        )
        runCurrent()
        assertEquals(0, viewModel.uiState.value.unreadNotificationCount)
        assertEquals(listOf(31L), viewModel.uiState.value.notifications.map { it.id })
        assertTrue(viewModel.uiState.value.notifications.none { it.isUnread })
    }

    @Test
    fun notificationInbox_latePageAfterOpenNotification_neverRevivesItemOrOverwritesNewerBadge() = runTest {
        collectUiState()
        val item31 = inboxItem(id = 31L, groupId = 77L, createdAt = 3100L, readAt = null)
        val page2Deferred = CompletableDeferred<LinkedNotificationInbox>()
        gateway.getNotificationsPagedHandler = { _, cursor ->
            if (cursor == null) {
                LinkedNotificationInbox(notifications = listOf(item31), unreadCount = 2, nextCursor = "cursor-31")
            } else {
                page2Deferred.await()
            }
        }
        gateway.markNotificationsReadHandler = { 1 }
        gateway.getGroupDetailHandler = { id -> sampleDetail(id) }
        gateway.signIn()
        runCurrent()

        viewModel.loadOlderNotifications()
        runCurrent()
        assertTrue(viewModel.uiState.value.isLoadingOlderNotifications)

        // User opens unread item 31 while page 2 is still in flight; navigation is immediate.
        viewModel.openNotification(item31)
        runCurrent()
        assertEquals(77L, viewModel.uiState.value.selectedDetail?.group?.id)
        assertEquals(1, viewModel.uiState.value.unreadNotificationCount)
        assertFalse(viewModel.uiState.value.notifications.first { it.id == 31L }.isUnread)

        // Page 2 resolves carrying stale unreadCount=2, overlapping unread item 31, and older unread item 1.
        page2Deferred.complete(
            LinkedNotificationInbox(
                notifications = listOf(
                    item31.copy(readAt = null),
                    inboxItem(id = 1L, createdAt = 100L, readAt = null),
                ),
                unreadCount = 2,
                nextCursor = null,
            ),
        )
        runCurrent()
        assertEquals(listOf(31L, 1L), viewModel.uiState.value.notifications.map { it.id })
        assertFalse(viewModel.uiState.value.notifications.first { it.id == 31L }.isUnread)
        assertTrue(viewModel.uiState.value.notifications.first { it.id == 1L }.isUnread)
        assertEquals(1, viewModel.uiState.value.unreadNotificationCount)
    }

    @Test
    fun notificationInbox_offlineLoadOlderFailsSafely_andRetryPreservesRowsAndCursor() = runTest {
        collectUiState()
        val page1 = listOf(inboxItem(id = 31L, createdAt = 3100L, readAt = 3200L))
        val oldest = inboxItem(id = 1L, createdAt = 100L, readAt = null)
        var failPage2 = true
        gateway.getNotificationsPagedHandler = { _, cursor ->
            if (cursor == null) {
                LinkedNotificationInbox(notifications = page1, unreadCount = 1, nextCursor = "cursor-31")
            } else {
                if (failPage2) throw java.io.IOException("Offline")
                LinkedNotificationInbox(notifications = listOf(oldest), unreadCount = 1, nextCursor = null)
            }
        }
        gateway.signIn()
        runCurrent()

        viewModel.loadOlderNotifications()
        runCurrent()
        assertEquals(page1, viewModel.uiState.value.notifications)
        assertEquals("cursor-31", viewModel.uiState.value.notificationsNextCursor)
        assertEquals(1, viewModel.uiState.value.unreadNotificationCount)
        assertFalse(viewModel.uiState.value.isLoadingOlderNotifications)
        assertNotNull(viewModel.uiState.value.loadOlderNotificationsError)
        assertFalse(viewModel.uiState.value.hasLoadedOlderNotifications)

        failPage2 = false
        viewModel.retryLoadOlderNotifications()
        runCurrent()
        assertEquals(listOf(31L, 1L), viewModel.uiState.value.notifications.map { it.id })
        assertNull(viewModel.uiState.value.notificationsNextCursor)
        assertNull(viewModel.uiState.value.loadOlderNotificationsError)
        assertTrue(viewModel.uiState.value.hasLoadedOlderNotifications)
        assertEquals(1, viewModel.uiState.value.unreadNotificationCount)
    }

    @Test
    fun notificationInbox_legacyServerOmittingNextCursor_hidesLoadOlderAndEndFooter() = runTest {
        collectUiState()
        val page1 = listOf(inboxItem(id = 31L, createdAt = 3100L, readAt = 3200L))
        gateway.getNotificationsPagedHandler = { _, _ ->
            LinkedNotificationInbox(notifications = page1, unreadCount = 1, nextCursor = null)
        }
        gateway.signIn()
        runCurrent()
        val initialCalls = gateway.getNotificationsRequests.size

        assertNull(viewModel.uiState.value.notificationsNextCursor)
        assertFalse(viewModel.uiState.value.hasLoadedOlderNotifications)
        assertFalse(
            shouldShowNoOlderNotificationsFooter(
                nextCursor = viewModel.uiState.value.notificationsNextCursor,
                hasLoadedOlderPages = viewModel.uiState.value.hasLoadedOlderNotifications,
                isLoadingOlder = viewModel.uiState.value.isLoadingOlderNotifications,
                loadOlderError = viewModel.uiState.value.loadOlderNotificationsError,
            ),
        )

        viewModel.loadOlderNotifications()
        runCurrent()
        assertEquals(initialCalls, gateway.getNotificationsRequests.size)
    }

    @Test
    fun notificationInbox_prunedRowBetweenPages_clearsCursorAndUpdatesBadge() = runTest {
        collectUiState()
        val page1 = listOf(inboxItem(id = 31L, createdAt = 3100L, readAt = 3200L))
        gateway.getNotificationsPagedHandler = { _, cursor ->
            if (cursor == null) {
                LinkedNotificationInbox(notifications = page1, unreadCount = 1, nextCursor = "cursor-pruned")
            } else {
                LinkedNotificationInbox(notifications = emptyList(), unreadCount = 0, nextCursor = null)
            }
        }
        gateway.signIn()
        runCurrent()

        viewModel.loadOlderNotifications()
        runCurrent()
        assertEquals(listOf(31L), viewModel.uiState.value.notifications.map { it.id })
        assertNull(viewModel.uiState.value.notificationsNextCursor)
        assertEquals(0, viewModel.uiState.value.unreadNotificationCount)
        assertTrue(viewModel.uiState.value.hasLoadedOlderNotifications)
    }

    @Test
    fun notificationInbox_serverSwitchWithEqualIds_dropsLatePageAndIsolatesState() = runTest {
        collectUiState()
        val serverAItem = inboxItem(id = 101L, createdAt = 2000L, readAt = null, title = "Server A")
        val serverBItem = inboxItem(id = 101L, createdAt = 3000L, readAt = 3500L, title = "Server B")
        val serverAPage2 = CompletableDeferred<LinkedNotificationInbox>()
        val serverBHead = CompletableDeferred<LinkedNotificationInbox>()

        gateway.getNotificationsPagedHandler = { _, cursor ->
            val currentServer = gateway.session.value.serverUrl
            when {
                currentServer == "https://server-a.test" && cursor == null ->
                    LinkedNotificationInbox(notifications = listOf(serverAItem), unreadCount = 2, nextCursor = "cursor-a")
                cursor == "cursor-a" ->
                    kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { serverAPage2.await() }
                else ->
                    serverBHead.await()
            }
        }

        gateway.signIn(serverUrl = "https://server-a.test")
        runCurrent()
        assertEquals("Server A", viewModel.uiState.value.notifications.single().title)
        assertEquals("cursor-a", viewModel.uiState.value.notificationsNextCursor)

        viewModel.loadOlderNotifications()
        runCurrent()
        assertTrue(viewModel.uiState.value.isLoadingOlderNotifications)

        // Switch to Server B which reuses ID 101 with different content and read state.
        gateway.signIn(serverUrl = "https://server-b.test")
        runCurrent()
        assertTrue(viewModel.uiState.value.notifications.isEmpty())
        assertEquals(0, viewModel.uiState.value.unreadNotificationCount)
        assertNull(viewModel.uiState.value.notificationsNextCursor)
        assertFalse(viewModel.uiState.value.isLoadingOlderNotifications)

        // Late Server A page 2 resolves -> must be dropped completely.
        serverAPage2.complete(
            LinkedNotificationInbox(
                notifications = listOf(inboxItem(id = 100L, createdAt = 1000L, readAt = null, title = "Late A")),
                unreadCount = 2,
                nextCursor = null,
            ),
        )
        runCurrent()
        assertTrue(viewModel.uiState.value.notifications.isEmpty())
        assertEquals(0, viewModel.uiState.value.unreadNotificationCount)

        // Server B head completes cleanly with its own ID 101.
        serverBHead.complete(LinkedNotificationInbox(notifications = listOf(serverBItem), unreadCount = 0, nextCursor = null))
        runCurrent()
        assertEquals(1, viewModel.uiState.value.notifications.size)
        assertEquals("Server B", viewModel.uiState.value.notifications.single().title)
        assertFalse(viewModel.uiState.value.notifications.single().isUnread)
        assertEquals(0, viewModel.uiState.value.unreadNotificationCount)
    }

    @Test
    fun notificationInbox_unavailableGroup_marksReadAndSurfacesGroupErrorImmediately() = runTest {
        collectUiState()
        val item = inboxItem(id = 1L, groupId = 999L, createdAt = 1000L, readAt = null)
        val writes = mutableListOf<List<Long>?>()
        val ack = CompletableDeferred<Int>()
        gateway.getNotificationsPagedHandler = { _, _ ->
            LinkedNotificationInbox(notifications = listOf(item), unreadCount = 1, nextCursor = null)
        }
        gateway.markNotificationsReadHandler = { ids ->
            writes += ids
            ack.await()
        }
        gateway.getGroupDetailHandler = {
            throw GroupSyncApiException(403, "Không còn quyền truy cập nhóm này.")
        }
        gateway.signIn()
        runCurrent()

        viewModel.openNotification(item)
        runCurrent()
        // Group navigation ran immediately without waiting for inboxMutex ack and surfaced the error.
        assertNotNull(viewModel.uiState.value.errorMessage)
        assertEquals(0, viewModel.uiState.value.unreadNotificationCount)
        assertEquals(listOf(listOf(1L)), writes)

        ack.complete(0)
        runCurrent()
        assertEquals(0, viewModel.uiState.value.unreadNotificationCount)
    }

    @Test
    fun notificationInbox_uiHelpers_markAllConfirmationAndEndFooterRules() {
        val twoRead = listOf(inboxItem(1L, readAt = 500L), inboxItem(2L, readAt = 500L))
        val twoUnread = listOf(inboxItem(1L, readAt = null), inboxItem(2L, readAt = null))

        // Unseen older unread items exist -> confirm dialog required.
        assertEquals(1, unseenOlderUnreadCount(unreadCount = 1, notifications = twoRead))
        assertTrue(shouldConfirmMarkAllRead(unreadCount = 1, notifications = twoRead))
        assertEquals(21, unseenOlderUnreadCount(unreadCount = 23, notifications = twoUnread))
        assertTrue(shouldConfirmMarkAllRead(unreadCount = 23, notifications = twoUnread))

        // All unread items already visible -> immediate mark all, no dialog.
        assertEquals(0, unseenOlderUnreadCount(unreadCount = 2, notifications = twoUnread))
        assertFalse(shouldConfirmMarkAllRead(unreadCount = 2, notifications = twoUnread))
        assertFalse(shouldConfirmMarkAllRead(unreadCount = 0, notifications = twoRead))

        // End-of-list footer hidden on page 1, shown only after paging past page 1 and reaching nextCursor == null.
        assertFalse(shouldShowNoOlderNotificationsFooter(nextCursor = null, hasLoadedOlderPages = false, isLoadingOlder = false, loadOlderError = null))
        assertFalse(shouldShowNoOlderNotificationsFooter(nextCursor = "c-2", hasLoadedOlderPages = true, isLoadingOlder = false, loadOlderError = null))
        assertFalse(shouldShowNoOlderNotificationsFooter(nextCursor = null, hasLoadedOlderPages = true, isLoadingOlder = true, loadOlderError = null))
        assertFalse(shouldShowNoOlderNotificationsFooter(nextCursor = null, hasLoadedOlderPages = true, isLoadingOlder = false, loadOlderError = GroupSyncMessage.Raw("err")))
        assertTrue(shouldShowNoOlderNotificationsFooter(nextCursor = null, hasLoadedOlderPages = true, isLoadingOlder = false, loadOlderError = null))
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
    fun retryOutboxEntry_revalidatesMissingSettlementProofAndLogoutCleansUp() = runTest {
        val tempDir = Files.createTempDirectory("outbox_retry_missing_proof").toFile()
        try {
            val outbox = tempDir.resolve("outbox.json")
            val proofs = tempDir.resolve("proofs")
            val store = LinkedOutboxStore(outbox, proofs, testDispatcher)
            val vm = GroupSyncViewModel(gateway = gateway, outboxStore = store, scheduleOutboxDrain = {})
            gateway.signIn()
            advanceUntilIdle()

            val missing = queuedEntry("missing", groupId = 1L).copy(
                kind = OutboxMutationKind.SUBMIT_SETTLEMENT,
                payloadJson = """{"proofFile":"missing.b64"}""",
                status = OutboxStatus.FAILED_TERMINAL,
                lastError = OUTBOX_ERROR_MISSING_PROOF,
            )
            val retainedProof = store.writeProofBase64("retained", "cmVjZWlwdA==")
            val retained = missing.copy(
                mutationId = "retained",
                payloadJson = """{"proofFile":"$retainedProof"}""",
                status = OutboxStatus.QUEUED,
                lastError = null,
            )
            store.update { listOf(missing, retained) }

            vm.retryOutboxEntry(missing.mutationId)
            advanceUntilIdle()
            val retried = store.snapshot().first()
            assertEquals(missing.mutationId, retried.mutationId)
            assertEquals(OutboxStatus.QUEUED, retried.status)
            val dispatched = mutableListOf<String>()
            drainOutbox(store, missing.ownerUserId, missing.serverUrl, nowProvider = { retried.nextAttemptAtMillis }) { entry, _, _ ->
                dispatched += entry.mutationId
            }
            assertTrue(dispatched.isEmpty())
            assertEquals(
                listOf(retried.copy(status = OutboxStatus.FAILED_TERMINAL, lastError = OUTBOX_ERROR_MISSING_PROOF), retained),
                store.snapshot(),
            )
            assertTrue(proofs.resolve(retainedProof).isFile)

            gateway.signOut()
            advanceUntilIdle()
            assertTrue(store.snapshot().isEmpty())
            assertFalse(outbox.exists())
            assertFalse(proofs.resolve(retainedProof).exists())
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
            val proofRef = store.writeProofBase64("head", "cmVjZWlwdA==")
            val head = OutboxEntry(
                mutationId = "head",
                ownerUserId = 1L,
                serverUrl = "https://example.test",
                groupId = 10L,
                kind = OutboxMutationKind.SUBMIT_SETTLEMENT,
                payloadJson = """{"proofFile":"$proofRef"}""",
                status = OutboxStatus.FAILED_TERMINAL,
                createdAtMillis = 1L,
            )
            val tail = head.copy(
                mutationId = "tail",
                kind = OutboxMutationKind.ADD_EXPENSE,
                payloadJson = "{}",
                status = OutboxStatus.QUEUED,
                createdAtMillis = 2L,
            )
            store.update { listOf(head, tail) }

            val beforeDismiss = scheduledCount
            vm.dismissOutboxEntry(head.mutationId)
            advanceUntilIdle()

            assertEquals(beforeDismiss + 1, scheduledCount)
            assertEquals(listOf(tail), store.snapshot())
            assertNull(store.readProofBase64(proofRef))
            val dispatched = mutableListOf<String>()
            assertEquals(DrainResult.Complete, drainOutbox(store, 1L, head.serverUrl) { entry, _, _ ->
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

    @Test
    fun outboxReplayAck_reloadsOpenGroupAndClearsSuggestedTransfer() = runTest {
        val tempDir = Files.createTempDirectory("outbox_replay_refresh").toFile()
        try {
            val store = LinkedOutboxStore(tempDir.resolve("outbox.json"), tempDir.resolve("proofs"), testDispatcher)
            val vm = GroupSyncViewModel(gateway = gateway, outboxStore = store)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
            gateway.getGroupDetailHandler = { sampleDetail(1L, listOf(sampleTransfer())) }
            gateway.signIn()
            advanceUntilIdle()
            vm.openGroupDetail(1L)
            advanceUntilIdle()
            assertEquals(1, vm.uiState.value.selectedDetail?.suggestedTransfers?.size)
            val detailCallsBefore = gateway.getGroupDetailCallCount
            val listCallsBefore = gateway.listGroupsCallCount

            gateway.getGroupDetailHandler = { sampleDetail(1L) }
            gateway.offlineConfirmHandler = { sampleOfflineResponse(it) }
            store.update { listOf(queuedEntry("m-1", groupId = 1L)) }
            drainOutbox(store, 1L, "https://example.test") { entry, _, proofBase64 ->
                gateway.confirmOfflineMemberSettlement(
                    "https://example.test", "token-123", entry.groupId, 5L, 1L, 50_000L, "", "", "", proofBase64, "", entry.mutationId,
                )
            }
            advanceUntilIdle()

            assertTrue(store.snapshot().isEmpty())
            assertEquals(detailCallsBefore + 1, gateway.getGroupDetailCallCount)
            assertEquals(listCallsBefore + 1, gateway.listGroupsCallCount)
            assertTrue(vm.uiState.value.selectedDetail!!.suggestedTransfers.isEmpty())
            assertFalse(vm.uiState.value.selectedDetailStale)
            assertEquals(1, gateway.offlineConfirmCallCount)
            assertEquals(0, gateway.submitSettlementCallCount)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun outboxReplayAck_delayedReload_marksDetailStaleAndBlocksPaymentPosts() = runTest {
        val tempDir = Files.createTempDirectory("outbox_replay_delayed").toFile()
        try {
            val store = LinkedOutboxStore(tempDir.resolve("outbox.json"), tempDir.resolve("proofs"), testDispatcher)
            val vm = GroupSyncViewModel(gateway = gateway, outboxStore = store)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
            gateway.getGroupDetailHandler = { sampleDetail(1L, listOf(sampleTransfer())) }
            gateway.signIn()
            advanceUntilIdle()
            vm.openGroupDetail(1L)
            advanceUntilIdle()

            val reloadDeferred = CompletableDeferred<LinkedGroupDetail>()
            gateway.getGroupDetailHandler = { reloadDeferred.await() }
            store.emitAcknowledged(OutboxAckEvent(1L, "https://example.test", 1L))
            runCurrent()

            assertTrue(vm.uiState.value.selectedDetailStale)
            vm.confirmOfflineMemberSettlement(1L, "Nhóm 1", 5L, "Guest", 1L, "Test User", 50_000L, "", "", "", "", "")
            vm.submitSettlement(1L, 2L, 50_000L, "", "", "", "")
            runCurrent()
            assertEquals(0, gateway.offlineConfirmCallCount)
            assertEquals(0, gateway.submitSettlementCallCount)

            reloadDeferred.complete(sampleDetail(1L))
            advanceUntilIdle()
            assertFalse(vm.uiState.value.selectedDetailStale)
            assertTrue(vm.uiState.value.selectedDetail!!.suggestedTransfers.isEmpty())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun outboxReplayAck_ignoresForeignSessionAndHandlesDirectSessionSwitch() = runTest {
        val tempDir = Files.createTempDirectory("outbox_replay_session").toFile()
        try {
            val store = LinkedOutboxStore(tempDir.resolve("outbox.json"), tempDir.resolve("proofs"), testDispatcher)
            val vm = GroupSyncViewModel(gateway = gateway, outboxStore = store)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
            gateway.getGroupDetailHandler = { sampleDetail(1L, listOf(sampleTransfer())) }
            gateway.signIn()
            advanceUntilIdle()
            vm.openGroupDetail(1L)
            advanceUntilIdle()
            val detailCallsBefore = gateway.getGroupDetailCallCount

            // Foreign owner and foreign server acks are ignored.
            store.emitAcknowledged(OutboxAckEvent(2L, "https://example.test", 1L))
            store.emitAcknowledged(OutboxAckEvent(1L, "https://other.test", 1L))
            runCurrent()
            assertEquals(detailCallsBefore, gateway.getGroupDetailCallCount)
            assertFalse(vm.uiState.value.selectedDetailStale)

            // Direct switch from user 1 to user 2 while user 1's replay reload is in flight.
            val user1Deferred = CompletableDeferred<LinkedGroupDetail>()
            gateway.getGroupDetailHandler = { user1Deferred.await() }
            store.emitAcknowledged(OutboxAckEvent(1L, "https://example.test", 1L))
            runCurrent()
            assertTrue(vm.uiState.value.selectedDetailStale)

            gateway.switchUser(2L)
            runCurrent()
            assertNull(vm.uiState.value.selectedDetail)
            assertFalse(vm.uiState.value.selectedDetailStale)

            user1Deferred.complete(sampleDetail(1L))
            store.emitAcknowledged(OutboxAckEvent(1L, "https://example.test", 1L))
            advanceUntilIdle()
            assertNull(vm.uiState.value.selectedDetail)
            assertFalse(vm.uiState.value.selectedDetailStale)
            assertEquals(detailCallsBefore + 1, gateway.getGroupDetailCallCount)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun outboxReplayAck_navigationToB_preventsLateAReopenAndPreservesB() = runTest {
        val tempDir = Files.createTempDirectory("outbox_replay_nav").toFile()
        try {
            val store = LinkedOutboxStore(tempDir.resolve("outbox.json"), tempDir.resolve("proofs"), testDispatcher)
            val vm = GroupSyncViewModel(gateway = gateway, outboxStore = store)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
            gateway.getGroupDetailHandler = { sampleDetail(it, listOf(sampleTransfer())) }
            gateway.signIn()
            advanceUntilIdle()
            vm.openGroupDetail(1L)
            advanceUntilIdle()

            // (a) Ack triggers delayed A; navigate to B; B wins and late A cannot reopen A.
            val delayedA = CompletableDeferred<LinkedGroupDetail>()
            gateway.getGroupDetailHandler = { id -> if (id == 1L) delayedA.await() else sampleDetail(id) }
            store.emitAcknowledged(OutboxAckEvent(1L, "https://example.test", 1L))
            runCurrent()
            vm.openGroupDetail(2L)
            advanceUntilIdle()
            assertEquals(2L, vm.uiState.value.selectedDetail?.group?.id)
            assertFalse(vm.uiState.value.selectedDetailStale)

            delayedA.complete(sampleDetail(1L))
            advanceUntilIdle()
            assertEquals(2L, vm.uiState.value.selectedDetail?.group?.id)
            assertFalse(vm.uiState.value.selectedDetailStale)

            // (b) While on B, ack for A refreshes summaries only and does not touch B.
            val detailCallsOnB = gateway.getGroupDetailCallCount
            val listCallsOnB = gateway.listGroupsCallCount
            store.emitAcknowledged(OutboxAckEvent(1L, "https://example.test", 1L))
            advanceUntilIdle()
            assertEquals(detailCallsOnB, gateway.getGroupDetailCallCount)
            assertEquals(listCallsOnB + 1, gateway.listGroupsCallCount)
            assertEquals(2L, vm.uiState.value.selectedDetail?.group?.id)
            assertFalse(vm.uiState.value.selectedDetailStale)

            // (c) Open A, start navigating to B (pending), then ack for A arrives: A marked stale, B still wins.
            gateway.getGroupDetailHandler = { sampleDetail(it, listOf(sampleTransfer())) }
            vm.openGroupDetail(1L)
            advanceUntilIdle()
            val pendingB = CompletableDeferred<LinkedGroupDetail>()
            val requestedGroups = mutableListOf<Long>()
            gateway.getGroupDetailHandler = { id ->
                requestedGroups += id
                if (id == 2L) pendingB.await() else sampleDetail(id)
            }
            vm.openGroupDetail(2L)
            runCurrent()
            store.emitAcknowledged(OutboxAckEvent(1L, "https://example.test", 1L))
            runCurrent()
            assertEquals(listOf(2L), requestedGroups)
            assertTrue(vm.uiState.value.selectedDetailStale)

            pendingB.complete(sampleDetail(2L))
            advanceUntilIdle()
            assertEquals(2L, vm.uiState.value.selectedDetail?.group?.id)
            assertFalse(vm.uiState.value.selectedDetailStale)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun outboxReplayAck_closeGroupDetail_cancelsReloadAndClearsStale() = runTest {
        val tempDir = Files.createTempDirectory("outbox_replay_back").toFile()
        try {
            val store = LinkedOutboxStore(tempDir.resolve("outbox.json"), tempDir.resolve("proofs"), testDispatcher)
            val vm = GroupSyncViewModel(gateway = gateway, outboxStore = store)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
            gateway.getGroupDetailHandler = { sampleDetail(1L, listOf(sampleTransfer())) }
            gateway.signIn()
            advanceUntilIdle()
            vm.openGroupDetail(1L)
            advanceUntilIdle()

            val delayedA = CompletableDeferred<LinkedGroupDetail>()
            gateway.getGroupDetailHandler = { delayedA.await() }
            store.emitAcknowledged(OutboxAckEvent(1L, "https://example.test", 1L))
            runCurrent()
            assertTrue(vm.uiState.value.selectedDetailStale)

            vm.closeGroupDetail()
            runCurrent()
            assertNull(vm.uiState.value.selectedDetail)
            assertFalse(vm.uiState.value.selectedDetailStale)

            delayedA.complete(sampleDetail(1L))
            advanceUntilIdle()
            assertNull(vm.uiState.value.selectedDetail)

            val detailCallsOnHub = gateway.getGroupDetailCallCount
            val listCallsOnHub = gateway.listGroupsCallCount
            store.emitAcknowledged(OutboxAckEvent(1L, "https://example.test", 1L))
            advanceUntilIdle()
            assertEquals(detailCallsOnHub, gateway.getGroupDetailCallCount)
            assertEquals(listCallsOnHub + 1, gateway.listGroupsCallCount)
            assertNull(vm.uiState.value.selectedDetail)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun outboxReplayAck_refreshFailure_keepsStaleAndBlocksPaymentsUntilManualRetrySucceeds() = runTest {
        val tempDir = Files.createTempDirectory("outbox_replay_retry").toFile()
        try {
            val store = LinkedOutboxStore(tempDir.resolve("outbox.json"), tempDir.resolve("proofs"), testDispatcher)
            val vm = GroupSyncViewModel(gateway = gateway, outboxStore = store)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
            gateway.getGroupDetailHandler = { sampleDetail(1L, listOf(sampleTransfer())) }
            gateway.signIn()
            advanceUntilIdle()
            vm.openGroupDetail(1L)
            advanceUntilIdle()

            gateway.getGroupDetailHandler = { throw IOException("temporary failure") }
            store.emitAcknowledged(OutboxAckEvent(1L, "https://example.test", 1L))
            advanceUntilIdle()

            assertTrue(vm.uiState.value.selectedDetailStale)
            assertNotNull(vm.uiState.value.errorMessage)
            assertFalse(vm.uiState.value.isLoading)
            vm.confirmOfflineMemberSettlement(1L, "Nhóm 1", 5L, "Guest", 1L, "Test User", 50_000L, "", "", "", "", "")
            vm.submitSettlement(1L, 2L, 50_000L, "", "", "", "")
            runCurrent()
            assertEquals(0, gateway.offlineConfirmCallCount)
            assertEquals(0, gateway.submitSettlementCallCount)

            gateway.getGroupDetailHandler = { sampleDetail(1L) }
            vm.refreshCurrentDetail()
            advanceUntilIdle()
            assertFalse(vm.uiState.value.selectedDetailStale)
            assertNull(vm.uiState.value.errorMessage)
            assertTrue(vm.uiState.value.selectedDetail!!.suggestedTransfers.isEmpty())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun outboxReplayAck_repeatedBurst_coalescesAndAppliesLatestDetailOnly() = runTest {
        val tempDir = Files.createTempDirectory("outbox_replay_burst").toFile()
        try {
            val store = LinkedOutboxStore(tempDir.resolve("outbox.json"), tempDir.resolve("proofs"), testDispatcher)
            val vm = GroupSyncViewModel(gateway = gateway, outboxStore = store)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
            gateway.getGroupDetailHandler = { sampleDetail(1L, listOf(sampleTransfer())) }
            gateway.signIn()
            advanceUntilIdle()
            vm.openGroupDetail(1L)
            advanceUntilIdle()

            val firstReload = CompletableDeferred<LinkedGroupDetail>()
            val secondReload = CompletableDeferred<LinkedGroupDetail>()
            var attempt = 0
            gateway.getGroupDetailHandler = {
                attempt++
                if (attempt == 1) firstReload.await() else secondReload.await()
            }
            store.emitAcknowledged(OutboxAckEvent(1L, "https://example.test", 1L))
            runCurrent()
            store.emitAcknowledged(OutboxAckEvent(1L, "https://example.test", 1L))
            runCurrent()

            assertEquals(2, attempt)
            assertTrue(vm.uiState.value.selectedDetailStale)
            secondReload.complete(sampleDetail(1L))
            runCurrent()
            firstReload.complete(sampleDetail(1L, listOf(sampleTransfer())))
            advanceUntilIdle()

            assertFalse(vm.uiState.value.selectedDetailStale)
            assertFalse(vm.uiState.value.isLoading)
            assertTrue(vm.uiState.value.selectedDetail!!.suggestedTransfers.isEmpty())
            assertEquals(0, gateway.offlineConfirmCallCount)
            assertEquals(0, gateway.submitSettlementCallCount)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun dismissOutboxEntry_doesNotReloadOpenDetailOrMarkStale() = runTest {
        val tempDir = Files.createTempDirectory("outbox_dismiss_no_ack").toFile()
        try {
            val store = LinkedOutboxStore(tempDir.resolve("outbox.json"), tempDir.resolve("proofs"), testDispatcher)
            val vm = GroupSyncViewModel(gateway = gateway, outboxStore = store)
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
            gateway.getGroupDetailHandler = { sampleDetail(1L, listOf(sampleTransfer())) }
            gateway.signIn()
            advanceUntilIdle()
            vm.openGroupDetail(1L)
            advanceUntilIdle()
            val detailCallsBefore = gateway.getGroupDetailCallCount

            store.update { listOf(queuedEntry("m-term", groupId = 1L).copy(status = OutboxStatus.FAILED_TERMINAL)) }
            vm.dismissOutboxEntry("m-term")
            advanceUntilIdle()

            assertTrue(store.snapshot().isEmpty())
            assertEquals(detailCallsBefore, gateway.getGroupDetailCallCount)
            assertFalse(vm.uiState.value.selectedDetailStale)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun olderPendingProofRemainsActionable() = runTest {
        collectUiState()
        val olderPending = sampleSettlement(id = 1L, fromUserId = 2L, toUserId = 1L, canConfirm = true)
        val fiftyNewerConfirmed = (52L downTo 3L).map { id ->
            sampleSettlement(
                id = id,
                fromUserId = 3L,
                toUserId = 1L,
                status = LinkedSettlementStatus.CONFIRMED,
                canConfirm = false,
                amount = 10_000L,
            )
        }
        val transferWithServerPending = sampleTransfer().copy(
            fromUserId = 2L,
            toUserId = 1L,
            hasPendingSettlement = true,
            fromIsGuest = false,
        )
        val paging = LinkedHistoryPaging(
            revision = "rev-1",
            pageSize = 50,
            expensesNextCursor = "exp-c1",
            settlementsNextCursor = "st-c1",
            pendingForMeNextCursor = "pfm-c1",
        )
        gateway.getGroupDetailHandler = { id ->
            sampleDetail(id, listOf(transferWithServerPending)).copy(
                group = sampleSummary(id).copy(
                    expenseCount = 120,
                    confirmedSettlementTotal = 5_000_000L,
                    pendingConfirmationsForMe = 2,
                ),
                settlements = fiftyNewerConfirmed,
                pendingSettlementsForMe = listOf(olderPending),
                historyPaging = paging,
            )
        }
        gateway.getSettlementProofHandler = { sampleProof(it) }
        gateway.confirmSettlementHandler = { id ->
            sampleDetail(id).copy(
                group = sampleSummary(id).copy(
                    expenseCount = 120,
                    confirmedSettlementTotal = 5_050_000L,
                    pendingConfirmationsForMe = 1,
                ),
                settlements = fiftyNewerConfirmed,
                pendingSettlementsForMe = emptyList(),
                historyPaging = paging.copy(revision = "rev-2", pendingForMeNextCursor = null),
            )
        }

        gateway.signIn()
        advanceUntilIdle()
        viewModel.openGroupDetail(10L)
        advanceUntilIdle()

        val detail = viewModel.uiState.value.selectedDetail!!
        assertEquals(120, detail.effectiveExpenseCount)
        assertEquals(5_000_000L, detail.effectiveConfirmedSettlementTotal)
        assertEquals(2, detail.effectivePendingCountForMe)
        assertEquals(olderPending, detail.findSettlementById(1L))
        assertTrue(LinkedSettlementPairKey(10L, 2L, 1L) in viewModel.uiState.value.blockedSettlementPairs)

        // Loading and confirming the older pending proof (absent from page 1 of settlements) works.
        viewModel.loadSettlementProof(10L, 1L)
        advanceUntilIdle()
        assertEquals(1L, viewModel.uiState.value.activeProof?.id)

        viewModel.confirmSettlement(10L, 1L)
        advanceUntilIdle()
        assertEquals(1, gateway.confirmCallCount)
        assertNull(viewModel.uiState.value.activeProof)
        assertEquals(5_050_000L, viewModel.uiState.value.selectedDetail?.effectiveConfirmedSettlementTotal)
    }

    @Test
    fun latePageCannotReplaceNewGroup() = runTest {
        collectUiState()
        val pagingA = LinkedHistoryPaging("rev-1", 50, "exp-c1", null, null)
        val pagingB = LinkedHistoryPaging("rev-1", 50, "exp-c1", null, null)
        gateway.getGroupDetailHandler = { id ->
            when (id) {
                1L -> sampleDetail(1L).copy(expenses = listOf(sampleExpense(101L, "A1")), historyPaging = pagingA)
                2L -> sampleDetail(2L).copy(expenses = listOf(sampleExpense(201L, "B1")), historyPaging = pagingB)
                else -> sampleDetail(id).copy(expenses = listOf(sampleExpense(901L, "ServerB")), historyPaging = pagingA)
            }
        }
        gateway.signIn(serverUrl = "https://server-a.test")
        advanceUntilIdle()
        viewModel.openGroupDetail(1L)
        advanceUntilIdle()

        // (a) Switch to group 2 while group 1's page request is in flight.
        val latePageA = CompletableDeferred<LinkedGroupDetail>()
        gateway.getGroupDetailPageHandler = { _, _, _ -> latePageA.await() }
        viewModel.loadNextHistoryPage(LinkedHistoryCollection.EXPENSES)
        runCurrent()
        assertTrue(LinkedHistoryCollection.EXPENSES in viewModel.uiState.value.loadingHistoryCollections)

        viewModel.openGroupDetail(2L)
        advanceUntilIdle()
        assertEquals(2L, viewModel.uiState.value.selectedDetail?.group?.id)
        assertTrue(viewModel.uiState.value.loadingHistoryCollections.isEmpty())

        latePageA.complete(
            sampleDetail(1L).copy(
                expenses = listOf(sampleExpense(102L, "A2")),
                historyPaging = pagingA.copy(expensesNextCursor = null),
            ),
        )
        advanceUntilIdle()
        assertEquals(listOf(201L), viewModel.uiState.value.selectedDetail?.expenses?.map { it.id })
        assertEquals("exp-c1", viewModel.uiState.value.selectedDetail?.historyPaging?.expensesNextCursor)

        // (b) Server switch with equal user ID (1L), group ID (2L), revision ("rev-1"), cursor ("exp-c1").
        val lateServerAPage = CompletableDeferred<LinkedGroupDetail>()
        gateway.getGroupDetailPageHandler = { _, _, _ -> lateServerAPage.await() }
        viewModel.loadNextHistoryPage(LinkedHistoryCollection.EXPENSES)
        runCurrent()

        gateway.getGroupDetailHandler = { id ->
            sampleDetail(id).copy(expenses = listOf(sampleExpense(501L, "ServerB-Exp")), historyPaging = pagingB)
        }
        gateway.signIn(serverUrl = "https://server-b.test")
        advanceUntilIdle()
        viewModel.openGroupDetail(2L)
        advanceUntilIdle()

        lateServerAPage.complete(
            sampleDetail(2L).copy(
                expenses = listOf(sampleExpense(999L, "ServerA-Leak")),
                historyPaging = pagingB.copy(expensesNextCursor = null),
            ),
        )
        advanceUntilIdle()
        assertEquals(listOf(501L), viewModel.uiState.value.selectedDetail?.expenses?.map { it.id })
        assertEquals("exp-c1", viewModel.uiState.value.selectedDetail?.historyPaging?.expensesNextCursor)

        // (c) Sign-out discards in-flight page load.
        val preLogoutPage = CompletableDeferred<LinkedGroupDetail>()
        gateway.getGroupDetailPageHandler = { _, _, _ -> preLogoutPage.await() }
        viewModel.loadNextHistoryPage(LinkedHistoryCollection.EXPENSES)
        runCurrent()
        gateway.signOut()
        runCurrent()
        preLogoutPage.complete(
            sampleDetail(2L).copy(expenses = listOf(sampleExpense(888L, "PostLogout")), historyPaging = pagingB),
        )
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.selectedDetail)
        assertTrue(viewModel.uiState.value.loadingHistoryCollections.isEmpty())
    }

    @Test
    fun refreshInvalidatesOldConfirmation() = runTest {
        collectUiState()
        val pendingRow = sampleSettlement(id = 10L, fromUserId = 2L, toUserId = 1L, canConfirm = true)
        val confirmedRow = pendingRow.copy(status = LinkedSettlementStatus.CONFIRMED, canConfirm = false)
        gateway.getGroupDetailHandler = { id ->
            sampleDetail(id).copy(
                settlements = listOf(pendingRow),
                pendingSettlementsForMe = listOf(pendingRow),
                historyPaging = LinkedHistoryPaging("rev-1", 50, "exp-c1", null, null),
            )
        }
        gateway.getSettlementProofHandler = { sampleProof(it) }
        gateway.signIn()
        advanceUntilIdle()
        viewModel.openGroupDetail(1L)
        advanceUntilIdle()

        viewModel.loadSettlementProof(1L, 10L)
        advanceUntilIdle()
        assertEquals(10L, viewModel.uiState.value.activeProof?.id)

        // Refresh invalidates active proof and updated status blocks confirm/reject.
        val refreshDeferred = CompletableDeferred<LinkedGroupDetail>()
        gateway.getGroupDetailHandler = { refreshDeferred.await() }
        viewModel.refreshCurrentDetail()
        runCurrent()
        assertNull(viewModel.uiState.value.activeProof)

        refreshDeferred.complete(
            sampleDetail(1L).copy(
                settlements = listOf(confirmedRow),
                pendingSettlementsForMe = emptyList(),
                historyPaging = LinkedHistoryPaging("rev-2", 50, "exp-c1", null, null),
            ),
        )
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.activeProof)

        viewModel.confirmSettlement(1L, 10L)
        viewModel.rejectSettlement(1L, 10L, "stale")
        advanceUntilIdle()
        assertEquals(0, gateway.confirmCallCount)
        assertEquals(0, gateway.rejectCallCount)

        // Failed page load exposes explicit retry, then merges by stable ID without duplicates.
        gateway.getGroupDetailPageHandler = { _, _, _ -> throw IOException("network blip") }
        viewModel.loadNextHistoryPage(LinkedHistoryCollection.EXPENSES)
        advanceUntilIdle()
        assertNotNull(viewModel.uiState.value.failedHistoryCollections[LinkedHistoryCollection.EXPENSES])

        gateway.getGroupDetailPageHandler = { _, _, _ ->
            sampleDetail(1L).copy(
                expenses = listOf(sampleExpense(1L, "E1"), sampleExpense(1L, "E1-dup"), sampleExpense(2L, "E2")),
                historyPaging = LinkedHistoryPaging("rev-2", 50, "exp-c2", null, null),
            )
        }
        viewModel.retryHistoryPage(LinkedHistoryCollection.EXPENSES)
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.failedHistoryCollections[LinkedHistoryCollection.EXPENSES])
        assertEquals(listOf(1L, 2L), viewModel.uiState.value.selectedDetail?.expenses?.map { it.id })
        assertEquals("exp-c2", viewModel.uiState.value.selectedDetail?.historyPaging?.expensesNextCursor)

        // HTTP 409 HISTORY_REVISION_CHANGED resets cleanly from page 1 instead of merging stale pages.
        val callsBefore409 = gateway.getGroupDetailCallCount
        gateway.getGroupDetailPageHandler = { _, _, _ ->
            throw GroupSyncApiException(409, "History changed", code = GroupSyncApiException.HISTORY_REVISION_CHANGED_CODE)
        }
        gateway.getGroupDetailHandler = { id ->
            sampleDetail(id).copy(
                expenses = listOf(sampleExpense(99L, "Fresh")),
                historyPaging = LinkedHistoryPaging("rev-3", 50, null, null, null),
            )
        }
        viewModel.loadNextHistoryPage(LinkedHistoryCollection.EXPENSES)
        advanceUntilIdle()
        assertEquals(callsBefore409 + 1, gateway.getGroupDetailCallCount)
        assertEquals("rev-3", viewModel.uiState.value.selectedDetail?.historyPaging?.revision)
        assertEquals(listOf(99L), viewModel.uiState.value.selectedDetail?.expenses?.map { it.id })
    }

    private fun sampleExpense(id: Long, title: String) = LinkedExpense(
        id = id,
        title = title,
        payerUserId = 1L,
        payerName = "Test User 1",
        totalAmount = 50_000L,
        splitMode = "EQUAL",
        note = "",
        createdAt = 1000L + id,
        splits = emptyList(),
    )

    private fun sampleSettlement(
        id: Long,
        fromUserId: Long,
        toUserId: Long,
        status: LinkedSettlementStatus = LinkedSettlementStatus.PENDING_CONFIRMATION,
        canConfirm: Boolean = true,
        amount: Long = 50_000L,
    ) = LinkedSettlement(
        id = id,
        fromUserId = fromUserId,
        fromDisplayName = "User $fromUserId",
        toUserId = toUserId,
        toDisplayName = "User $toUserId",
        amount = amount,
        transferMemo = "MEMO$id",
        transactionRef = "REF$id",
        note = "",
        hasProofImage = true,
        status = status,
        submittedAt = 1000L + id,
        confirmedAt = if (status == LinkedSettlementStatus.CONFIRMED) 2000L + id else null,
        rejectedAt = null,
        rejectReason = "",
        verificationHash = "hash$id",
        notifyEmail = "",
        canConfirm = canConfirm,
    )

    private fun sampleTransfer(): LinkedTransferSuggestion = LinkedTransferSuggestion(
        fromUserId = 5L,
        fromDisplayName = "Guest",
        toUserId = 1L,
        toDisplayName = "Test User",
        amount = 50_000L,
        suggestedMemo = "memo",
        recipientBankProfile = BankProfile(),
        isCurrentUserDebtor = false,
        isCurrentUserCreditor = true,
        fromIsGuest = true,
    )

    private fun sampleOfflineResponse(groupId: Long) = OfflineConfirmSettlementResponse(
        settlementId = 9L,
        verificationHash = "hash",
        emailNotice = null,
        pushNotice = null,
        detail = sampleDetail(groupId),
    )

    private fun queuedEntry(mutationId: String, groupId: Long, createdAt: Long = 1L) = OutboxEntry(
        mutationId = mutationId,
        ownerUserId = 1L,
        serverUrl = "https://example.test",
        groupId = groupId,
        kind = OutboxMutationKind.OFFLINE_CONFIRM_SETTLEMENT,
        payloadJson = """{"fromUserId":5,"toUserId":1,"amount":50000}""",
        createdAtMillis = createdAt,
    )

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

    private fun sampleDetail(
        id: Long,
        transfers: List<LinkedTransferSuggestion> = emptyList(),
    ): LinkedGroupDetail = LinkedGroupDetail(
        group = sampleSummary(id),
        members = emptyList(),
        expenses = emptyList(),
        suggestedTransfers = transfers,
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
        var getGroupDetailPageHandler: suspend (Long, LinkedHistoryCollection, String) -> LinkedGroupDetail = { _, _, _ -> error("Unused") }
        var getSettlementProofHandler: suspend (Long) -> LinkedSettlementProof = { error("Unused") }
        var submitSettlementHandler: suspend () -> SettlementSubmitResponse = { error("Unused") }
        var createGroupHandler: suspend (String) -> LinkedGroupDetail = { error("Unused") }
        var joinGroupHandler: suspend (String) -> LinkedGroupDetail = { error("Unused") }
        var remindHandler: suspend () -> PushNoticeResult = { error("Unused") }
        var confirmSettlementHandler: suspend (Long) -> LinkedGroupDetail = { error("Unused") }
        var rejectSettlementHandler: suspend (Long) -> LinkedGroupDetail = { error("Unused") }
        var offlineConfirmHandler: suspend (Long) -> OfflineConfirmSettlementResponse = { error("Unused") }
        var getNotificationsHandler: suspend () -> LinkedNotificationInbox = { LinkedNotificationInbox() }
        var getNotificationsPagedHandler: (suspend (Int, String?) -> LinkedNotificationInbox)? = null
        val getNotificationsRequests = mutableListOf<Pair<Int, String?>>()
        var markNotificationsReadHandler: suspend (List<Long>?) -> Int = { 0 }
        var lastMarkedNotificationIds: List<Long>? = emptyList()
        var listGroupsCallCount = 0
        var getGroupDetailCallCount = 0
        var addExpenseCallCount = 0
        var getGroupDetailPageCallCount = 0
        var submitSettlementCallCount = 0
        var remindCallCount = 0
        var confirmCallCount = 0
        var rejectCallCount = 0
        var offlineConfirmCallCount = 0
        var lastRemindAmount: Long? = null
        var lastSubmittedAmount: Long? = null
        var lastOfflineConfirmAmount: Long? = null

        fun signIn(serverUrl: String = "https://example.test") {
            switchUser(1L, serverUrl = serverUrl)
        }

        fun switchUser(
            id: Long,
            serverUrl: String = "https://example.test",
            token: String = "token-$id",
        ) {
            _session.value = LinkedAccountSession(
                serverUrl = serverUrl,
                token = token,
                user = LinkedAccountUser(
                    id = id,
                    email = "user$id@example.test",
                    displayName = "Test User $id",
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

        override suspend fun listGroups(serverUrl: String, token: String): List<LinkedGroupSummary> {
            listGroupsCallCount++
            return listGroupsHandler()
        }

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
        ): LinkedGroupDetail {
            getGroupDetailCallCount++
            return getGroupDetailHandler(groupId)
        }

        override suspend fun getGroupDetailPage(
            serverUrl: String,
            token: String,
            groupId: Long,
            collection: LinkedHistoryCollection,
            cursor: String,
            revision: String,
        ): LinkedGroupDetail {
            getGroupDetailPageCallCount++
            return getGroupDetailPageHandler(groupId, collection, cursor)
        }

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
        ): LinkedGroupDetail {
            addExpenseCallCount++
            throw java.io.IOException("Fixture has no network")
        }

        override suspend fun sendPaymentReminder(
            serverUrl: String,
            token: String,
            groupId: Long,
            toUserId: Long,
            amount: Long,
            message: String,
        ): PushNoticeResult {
            remindCallCount++
            lastRemindAmount = amount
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
            lastSubmittedAmount = amount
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
            lastOfflineConfirmAmount = amount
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
            cursor: String?,
        ): LinkedNotificationInbox {
            getNotificationsRequests += limit to cursor
            return getNotificationsPagedHandler?.invoke(limit, cursor) ?: getNotificationsHandler()
        }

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
