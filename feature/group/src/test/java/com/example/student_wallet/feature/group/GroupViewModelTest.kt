package com.example.student_wallet.feature.group

import com.example.student_wallet.core.domain.export.ExportFormat
import com.example.student_wallet.core.domain.export.ReportDocument
import com.example.student_wallet.core.domain.export.ReportExporter
import com.example.student_wallet.core.domain.model.DebtSettlement
import com.example.student_wallet.core.domain.model.DebtSettlementDraft
import com.example.student_wallet.core.domain.model.ExpenseGroup
import com.example.student_wallet.core.domain.model.ExpenseLineItem
import com.example.student_wallet.core.domain.model.ExpenseSplitShare
import com.example.student_wallet.core.domain.model.GroupActivityEvent
import com.example.student_wallet.core.domain.model.GroupActivityType
import com.example.student_wallet.core.domain.model.GroupDeleteResult
import com.example.student_wallet.core.domain.model.GroupDetailSnapshot
import com.example.student_wallet.core.domain.model.GroupExpense
import com.example.student_wallet.core.domain.model.GroupExpenseDraft
import com.example.student_wallet.core.domain.model.GroupMember
import com.example.student_wallet.core.domain.model.GroupMemberRole
import com.example.student_wallet.core.domain.model.GroupMemberStatus
import com.example.student_wallet.core.domain.model.GroupMembership
import com.example.student_wallet.core.domain.model.GroupType
import com.example.student_wallet.core.domain.model.MemberDraft
import com.example.student_wallet.core.domain.model.MemberRemovalResult
import com.example.student_wallet.core.domain.model.SafeRevertResult
import com.example.student_wallet.core.domain.model.SplitMode
import com.example.student_wallet.core.domain.model.UserSettings
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.repository.GroupRepository
import com.example.student_wallet.core.domain.repository.SettingsRepository
import com.example.student_wallet.feature.group.domain.LineItemDraftInput
import com.example.student_wallet.feature.group.domain.MinCashFlowOptimizer
import com.example.student_wallet.feature.group.domain.SplitCalculationResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.toList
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
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.OutputStream

@OptIn(ExperimentalCoroutinesApi::class)
class GroupViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var repository: FakeGroupRepository
    private lateinit var settingsRepository: FakeSettingsRepository
    private lateinit var reportExporter: FakeReportExporter
    private lateinit var viewModel: GroupViewModel

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        repository = FakeGroupRepository()
        settingsRepository = FakeSettingsRepository()
        reportExporter = FakeReportExporter()
        viewModel = GroupViewModel(repository, settingsRepository, reportExporter)
    }

    @After
    fun teardown() {
        Dispatchers.resetMain()
    }

    @Test
    fun createGroup_andReuseMemberAcrossMultipleGroups_persistsIndependentBalances() = runTest {
        advanceUntilIdle()
        viewModel.onIntent(GroupIntent.OpenCreateGroupForm())
        viewModel.onIntent(GroupIntent.UpdateGroupName("Phòng 302"))
        viewModel.onIntent(GroupIntent.UpdateNewMemberName("Thái"))
        viewModel.onIntent(GroupIntent.ToggleNewMemberCurrentUser(true))
        viewModel.onIntent(GroupIntent.AddInlineNewMemberToForm)
        viewModel.onIntent(GroupIntent.UpdateNewMemberName("Minh"))
        viewModel.onIntent(GroupIntent.AddInlineNewMemberToForm)
        viewModel.onIntent(GroupIntent.SubmitGroupForm)
        advanceUntilIdle()

        val firstGroupId = viewModel.uiState.value.selectedGroupId
        assertNotNull(firstGroupId)
        val minhId = viewModel.uiState.value.allMembers.first { it.displayName == "Minh" }.id

        // Create second group reusing Minh
        viewModel.onIntent(GroupIntent.NavigateBackToHub)
        viewModel.onIntent(GroupIntent.OpenCreateGroupForm())
        viewModel.onIntent(GroupIntent.UpdateGroupName("Đà Lạt"))
        viewModel.onIntent(GroupIntent.UpdateGroupType(GroupType.TRAVEL))
        viewModel.onIntent(GroupIntent.ToggleFormMember(minhId))
        viewModel.onIntent(GroupIntent.SubmitGroupForm)
        advanceUntilIdle()

        assertEquals(2, viewModel.uiState.value.hubGroups.size)
        assertEquals(2, viewModel.uiState.value.allMembers.size)
    }

    @Test
    fun hubSummaries_useBatchedSnapshotsWithoutPerGroupDetailSubscriptions() = runTest {
        val (g1, g1Me, g1Other) = repository.seedTwoMemberGroup()
        val g2 = repository.createGroup(
            name = "Đà Lạt",
            groupType = GroupType.TRAVEL,
            description = "",
            defaultSplitMode = SplitMode.EQUAL,
            members = listOf(
                MemberDraft.Existing(g1Me),
                MemberDraft.Existing(g1Other),
            ),
        ).getOrThrow()
        val g3 = repository.createGroup(
            name = "Cơm trưa",
            groupType = GroupType.ROOMMATE,
            description = "",
            defaultSplitMode = SplitMode.EQUAL,
            members = listOf(
                MemberDraft.Existing(g1Me),
                MemberDraft.Existing(g1Other),
            ),
        ).getOrThrow()

        // Group 1: I paid 200k split equally -> other owes me 100k.
        repository.recordExpense(
            GroupExpenseDraft(
                groupId = g1,
                title = "Tiền điện",
                payerMemberId = g1Me,
                totalAmount = 200_000L,
                splitMode = SplitMode.EQUAL,
                shares = listOf(
                    ExpenseSplitShare(memberId = g1Me, shareAmount = 100_000L),
                    ExpenseSplitShare(memberId = g1Other, shareAmount = 100_000L),
                ),
            ),
        ).getOrThrow()
        // Group 2: Other paid 120k split equally -> I owe other 60k, settled 20k -> I owe 40k.
        repository.recordExpense(
            GroupExpenseDraft(
                groupId = g2,
                title = "Homestay",
                payerMemberId = g1Other,
                totalAmount = 120_000L,
                splitMode = SplitMode.EQUAL,
                shares = listOf(
                    ExpenseSplitShare(memberId = g1Me, shareAmount = 60_000L),
                    ExpenseSplitShare(memberId = g1Other, shareAmount = 60_000L),
                ),
            ),
        ).getOrThrow()
        repository.recordSettlement(
            DebtSettlementDraft(
                groupId = g2,
                fromMemberId = g1Me,
                toMemberId = g1Other,
                amount = 20_000L,
            ),
        ).getOrThrow()
        // Group 3: I paid 100k split equally, fully settled 50k.
        repository.recordExpense(
            GroupExpenseDraft(
                groupId = g3,
                title = "Phở",
                payerMemberId = g1Me,
                totalAmount = 100_000L,
                splitMode = SplitMode.EQUAL,
                shares = listOf(
                    ExpenseSplitShare(memberId = g1Me, shareAmount = 50_000L),
                    ExpenseSplitShare(memberId = g1Other, shareAmount = 50_000L),
                ),
            ),
        ).getOrThrow()
        repository.recordSettlement(
            DebtSettlementDraft(
                groupId = g3,
                fromMemberId = g1Other,
                toMemberId = g1Me,
                amount = 50_000L,
            ),
        ).getOrThrow()

        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(3, state.hubGroups.size)
        assertEquals(420_000L, state.totalActiveSpend)
        assertEquals(2, state.unsettledGroupCount)
        assertEquals(100_000L, state.totalUserReceivable)
        assertEquals(40_000L, state.totalUserPayable)
        assertEquals(0, repository.observeGroupDetailCallCount)
        assertTrue(repository.observeGroupHubSnapshotsCallCount > 0)

        // Opening a group detail subscribes to observeGroupDetail once.
        viewModel.onIntent(GroupIntent.OpenGroupDetail(g1))
        advanceUntilIdle()
        assertEquals(1, repository.observeGroupDetailCallCount)
    }

    @Test
    fun expenseSubmission_ignoresDuplicateWhileSaving_andAllowsRetryAfterFailure() = runTest {
        val (groupId, payerId, _) = repository.seedTwoMemberGroup()
        viewModel.onIntent(GroupIntent.OpenGroupDetail(groupId))
        advanceUntilIdle()
        repository.expenseGate = CompletableDeferred()
        repository.expenseEntered = CompletableDeferred()
        viewModel.onIntent(GroupIntent.OpenExpenseComposer)
        viewModel.onIntent(GroupIntent.UpdateExpenseTitle("Bữa ăn"))
        viewModel.onIntent(GroupIntent.UpdateExpenseAmount("1000"))
        viewModel.onIntent(GroupIntent.SelectExpensePayer(payerId))
        viewModel.onIntent(GroupIntent.SubmitExpenseComposer)
        runCurrent()
        assertEquals(1, repository.expenseCalls)
        viewModel.onIntent(GroupIntent.SubmitExpenseComposer)
        runCurrent()
        assertEquals(1, repository.expenseCalls)
        repository.expenseGate!!.complete(Unit)
        advanceUntilIdle()

        repository.failNextExpense = true
        viewModel.onIntent(GroupIntent.OpenExpenseComposer)
        viewModel.onIntent(GroupIntent.UpdateExpenseTitle("Bữa sáng"))
        viewModel.onIntent(GroupIntent.UpdateExpenseAmount("1000"))
        viewModel.onIntent(GroupIntent.SubmitExpenseComposer)
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.expenseComposer!!.isSaving)
        viewModel.onIntent(GroupIntent.SubmitExpenseComposer)
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.expenseComposer)
    }

    @Test
    fun settlementSubmission_ignoresDuplicateWhileSaving_andAllowsRetryAfterFailure() = runTest {
        val (groupId, payerId, participantId) = repository.seedTwoMemberGroup()
        repository.recordExpense(
            GroupExpenseDraft(
                groupId = groupId,
                title = "Bữa ăn",
                payerMemberId = payerId,
                totalAmount = 1000L,
                splitMode = SplitMode.EQUAL,
                shares = listOf(ExpenseSplitShare(payerId, 500L), ExpenseSplitShare(participantId, 500L)),
            ),
        )
        viewModel.onIntent(GroupIntent.OpenGroupDetail(groupId))
        advanceUntilIdle()
        repository.settlementGate = CompletableDeferred()
        repository.settlementEntered = CompletableDeferred()
        viewModel.onIntent(GroupIntent.OpenSettlementConfirm(viewModel.uiState.value.optimizedTransfers.single()))
        viewModel.onIntent(GroupIntent.SubmitSettlementConfirm)
        runCurrent()
        assertEquals(1, repository.settlementCalls)
        viewModel.onIntent(GroupIntent.SubmitSettlementConfirm)
        runCurrent()
        assertEquals(1, repository.settlementCalls)
        repository.settlementGate!!.complete(Unit)
        advanceUntilIdle()

        repository.recordExpense(
            GroupExpenseDraft(
                groupId = groupId,
                title = "Bữa phụ",
                payerMemberId = payerId,
                totalAmount = 1000L,
                splitMode = SplitMode.EQUAL,
                shares = listOf(ExpenseSplitShare(payerId, 500L), ExpenseSplitShare(participantId, 500L)),
            ),
        )
        advanceUntilIdle()
        repository.failNextSettlement = true
        viewModel.onIntent(GroupIntent.OpenSettlementConfirm(viewModel.uiState.value.optimizedTransfers.single()))
        viewModel.onIntent(GroupIntent.SubmitSettlementConfirm)
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.settlementConfirm!!.isSaving)
        viewModel.onIntent(GroupIntent.SubmitSettlementConfirm)
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.settlementConfirm)
    }

    @Test
    fun hubAndDetailUseMatchingSharedFinancialSummary() = runTest {
        val (groupId, payerId, participantId) = repository.seedTwoMemberGroup()
        repository.recordExpense(
            GroupExpenseDraft(
                groupId = groupId,
                title = "Bữa ăn",
                payerMemberId = payerId,
                totalAmount = 1000L,
                splitMode = SplitMode.EQUAL,
                shares = listOf(ExpenseSplitShare(payerId, 500L), ExpenseSplitShare(participantId, 500L)),
            ),
        )
        viewModel.onIntent(GroupIntent.OpenGroupDetail(groupId))
        advanceUntilIdle()

        val hubSummary = viewModel.uiState.value.hubGroups.single()
        assertEquals(hubSummary.remainingUnsettledDebt, viewModel.uiState.value.remainingUnsettledDebt)
        assertEquals(hubSummary.settledRatio, viewModel.uiState.value.settlementCompletionRatio)
    }

    @Test
    fun recentExpense_opensExistingTimelineBreakdown_andMissingExpenseReportsError() = runTest {
        val (groupId, payerId, participantId) = repository.seedTwoMemberGroup()
        repository.recordExpense(
            GroupExpenseDraft(
                groupId = groupId,
                title = "Bữa ăn",
                payerMemberId = payerId,
                totalAmount = 1000L,
                splitMode = SplitMode.EQUAL,
                shares = listOf(ExpenseSplitShare(payerId, 500L), ExpenseSplitShare(participantId, 500L)),
            ),
        )
        viewModel.onIntent(GroupIntent.OpenGroupDetail(groupId))
        advanceUntilIdle()

        val expenseId = viewModel.uiState.value.activeExpenses.single().id
        viewModel.onIntent(GroupIntent.OpenExpenseDetail(expenseId))
        assertEquals(expenseId, viewModel.uiState.value.timelineDetail?.expense?.id)

        viewModel.onIntent(GroupIntent.DismissTimelineDetail)
        viewModel.onIntent(GroupIntent.OpenExpenseDetail(999L))
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.timelineDetail)
    }

    @Test
    fun safeRevertFailureKeepsConfirmationRetryable() = runTest {
        val (groupId, payerId, participantId) = repository.seedTwoMemberGroup()
        repository.recordExpense(
            GroupExpenseDraft(
                groupId = groupId,
                title = "Bữa ăn",
                payerMemberId = payerId,
                totalAmount = 1000L,
                splitMode = SplitMode.EQUAL,
                shares = listOf(ExpenseSplitShare(payerId, 500L), ExpenseSplitShare(participantId, 500L)),
            ),
        )
        viewModel.onIntent(GroupIntent.OpenGroupDetail(groupId))
        advanceUntilIdle()
        val event = viewModel.uiState.value.filteredTimelineEvents.first { it.eventType == GroupActivityType.EXPENSE }
        viewModel.onIntent(GroupIntent.RequestSafeRevert(event))
        repository.safeRevertFailure = IllegalStateException("Storage unavailable")
        val effects = mutableListOf<GroupEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.effects.toList(effects)
        }
        viewModel.onIntent(GroupIntent.ConfirmSafeRevert)
        advanceUntilIdle()
        assertEquals("Storage unavailable", viewModel.uiState.value.safeRevertConfirm?.errorMessage)
        assertFalse(viewModel.uiState.value.safeRevertConfirm!!.isReverting)
        assertTrue("Failed revert must not emit success feedback", effects.isEmpty())

        viewModel.onIntent(GroupIntent.ConfirmSafeRevert)
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.safeRevertConfirm)
        assertEquals(1, effects.filterIsInstance<GroupEffect.HapticConfirm>().size)
        assertEquals(1, effects.filterIsInstance<GroupEffect.ShowMessage>().size)
    }

    @Test
    fun safeRevertCancellationIsNotConvertedToOrdinaryError() = runTest {
        val (groupId, payerId, participantId) = repository.seedTwoMemberGroup()
        repository.recordExpense(
            GroupExpenseDraft(
                groupId = groupId,
                title = "Bữa ăn",
                payerMemberId = payerId,
                totalAmount = 1000L,
                splitMode = SplitMode.EQUAL,
                shares = listOf(ExpenseSplitShare(payerId, 500L), ExpenseSplitShare(participantId, 500L)),
            ),
        )
        viewModel.onIntent(GroupIntent.OpenGroupDetail(groupId))
        advanceUntilIdle()
        val event = viewModel.uiState.value.filteredTimelineEvents.first { it.eventType == GroupActivityType.EXPENSE }
        viewModel.onIntent(GroupIntent.RequestSafeRevert(event))
        repository.safeRevertFailure = CancellationException("cancelled")
        val effects = mutableListOf<GroupEffect>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.effects.toList(effects)
        }
        viewModel.onIntent(GroupIntent.ConfirmSafeRevert)
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.safeRevertConfirm?.errorMessage)
        assertTrue(viewModel.uiState.value.safeRevertConfirm!!.isReverting)
        assertTrue("Cancelled revert must not emit success feedback", effects.isEmpty())
    }

    @Test
    fun memberRemoval_requiresConfirmation_andPreventsDuplicateSubmission() = runTest {
        val (groupId, _, memberId) = repository.seedTwoMemberGroup()
        viewModel.onIntent(GroupIntent.OpenGroupDetail(groupId))
        advanceUntilIdle()

        viewModel.onIntent(GroupIntent.RequestRemoveMember(memberId))
        val pending = viewModel.uiState.value.removeMemberConfirm
        assertEquals(memberId, pending?.memberId)
        assertEquals("Minh", pending?.displayName)
        assertEquals(0, repository.removeMemberCalls)

        repository.removeMemberGate = CompletableDeferred()
        repository.removeMemberEntered = CompletableDeferred()
        viewModel.onIntent(GroupIntent.ConfirmRemoveMember)
        runCurrent()
        assertEquals(1, repository.removeMemberCalls)
        assertTrue(viewModel.uiState.value.removeMemberConfirm?.isSubmitting == true)

        viewModel.onIntent(GroupIntent.ConfirmRemoveMember)
        runCurrent()
        assertEquals(1, repository.removeMemberCalls)

        repository.removeMemberGate!!.complete(Unit)
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.removeMemberConfirm)
    }

    @Test
    fun memberRemoval_dismissalDoesNotMutateMembership() = runTest {
        val (groupId, _, memberId) = repository.seedTwoMemberGroup()
        viewModel.onIntent(GroupIntent.OpenGroupDetail(groupId))
        advanceUntilIdle()

        viewModel.onIntent(GroupIntent.RequestRemoveMember(memberId))
        viewModel.onIntent(GroupIntent.DismissRemoveMemberConfirm)
        advanceUntilIdle()

        assertEquals(0, repository.removeMemberCalls)
        assertTrue(viewModel.uiState.value.selectedGroup!!.members.any { it.member.id == memberId })
        assertNull(viewModel.uiState.value.removeMemberConfirm)
    }

    @Test
    fun memberRemoval_failureKeepsConfirmationOpenForRetry() = runTest {
        val (groupId, _, memberId) = repository.seedTwoMemberGroup()
        viewModel.onIntent(GroupIntent.OpenGroupDetail(groupId))
        advanceUntilIdle()
        repository.removeMemberFailure = IllegalStateException("Removal unavailable")

        viewModel.onIntent(GroupIntent.RequestRemoveMember(memberId))
        viewModel.onIntent(GroupIntent.ConfirmRemoveMember)
        advanceUntilIdle()

        val confirm = viewModel.uiState.value.removeMemberConfirm
        assertEquals("Removal unavailable", confirm?.errorMessage)
        assertFalse(confirm?.isSubmitting == true)
    }

    @Test
    fun removeMember_deleteAndArchiveGuards_enforceZeroDebtRules() = runTest {
        val (groupId, thaiId, minhId) = repository.seedTwoMemberGroup()
        viewModel.onIntent(GroupIntent.OpenGroupDetail(groupId))
        advanceUntilIdle()

        // Record expense -> Minh owes Thái 50k
        viewModel.onIntent(GroupIntent.OpenExpenseComposer)
        viewModel.onIntent(GroupIntent.UpdateExpenseTitle("Tiền nước"))
        viewModel.onIntent(GroupIntent.UpdateExpenseAmount("100000"))
        viewModel.onIntent(GroupIntent.SelectExpensePayer(thaiId))
        viewModel.onIntent(GroupIntent.SubmitExpenseComposer)
        advanceUntilIdle()

        // Removing Minh while owing 50k is pre-blocked before destructive confirmation
        viewModel.onIntent(GroupIntent.RequestRemoveMember(minhId))
        assertEquals(-50_000L, viewModel.uiState.value.removeMemberConfirm?.blockedUnsettledBalance)
        viewModel.onIntent(GroupIntent.ConfirmRemoveMember)
        advanceUntilIdle()
        assertEquals(0, repository.removeMemberCalls)
        assertEquals(2, viewModel.uiState.value.selectedGroup?.members?.count { it.status == GroupMemberStatus.ACTIVE })
        viewModel.onIntent(GroupIntent.DismissRemoveMemberConfirm)

        // Deleting group while unsettled is blocked (no deleteConfirm opens)
        viewModel.onIntent(GroupIntent.RequestDeleteGroup)
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.deleteConfirm)

        // Archive while unsettled is allowed (read-only)
        viewModel.onIntent(GroupIntent.RequestArchiveGroup(true))
        viewModel.onIntent(GroupIntent.ConfirmArchiveGroup)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.selectedGroup?.isArchived == true)

        // Unarchive -> Settle up -> Now delete succeeds and member removal with history marks FORMER
        viewModel.onIntent(GroupIntent.RequestArchiveGroup(false))
        viewModel.onIntent(GroupIntent.ConfirmArchiveGroup)
        advanceUntilIdle()

        val transfer = viewModel.uiState.value.optimizedTransfers.single()
        viewModel.onIntent(GroupIntent.OpenSettlementConfirm(transfer))
        viewModel.onIntent(GroupIntent.SubmitSettlementConfirm)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.optimizedTransfers.isEmpty())

        viewModel.onIntent(GroupIntent.RequestRemoveMember(minhId))
        viewModel.onIntent(GroupIntent.ConfirmRemoveMember)
        advanceUntilIdle()
        val minhMembership = viewModel.uiState.value.selectedGroup?.members?.first { it.member.id == minhId }
        assertEquals(GroupMemberStatus.FORMER, minhMembership?.status)

        viewModel.onIntent(GroupIntent.RequestDeleteGroup)
        assertNotNull(viewModel.uiState.value.deleteConfirm)
        viewModel.onIntent(GroupIntent.ConfirmDeleteGroup)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.hubGroups.isEmpty())
    }

    @Test
    fun safeRevertAfterPartialSettlement_recalculatesBalancesAndBlocksDoubleRevert() = runTest {
        val (groupId, thaiId, minhId) = repository.seedTwoMemberGroup()
        viewModel.onIntent(GroupIntent.OpenGroupDetail(groupId))
        advanceUntilIdle()

        // Expense: Thái pays 100k -> Minh owes 50k
        repository.recordExpense(
            GroupExpenseDraft(
                groupId = groupId,
                title = "Bữa trưa",
                payerMemberId = thaiId,
                totalAmount = 100_000L,
                splitMode = SplitMode.EQUAL,
                shares = listOf(ExpenseSplitShare(thaiId, 50_000L), ExpenseSplitShare(minhId, 50_000L)),
            ),
        )
        // Partial settlement: Minh pays Thái 30k -> Minh still owes 20k
        repository.recordSettlement(
            DebtSettlementDraft(groupId = groupId, fromMemberId = minhId, toMemberId = thaiId, amount = 30_000L),
        )
        advanceUntilIdle()

        // Filter timeline to Minh
        viewModel.onIntent(GroupIntent.SelectTimelineMemberFilter(minhId))
        assertEquals(2, viewModel.uiState.value.filteredTimelineEvents.size)

        // Safe Revert the 100k expense -> now Thái owes Minh 30k!
        val expenseEvent = viewModel.uiState.value.filteredTimelineEvents.first { it.eventType == GroupActivityType.EXPENSE }
        viewModel.onIntent(GroupIntent.RequestSafeRevert(expenseEvent))
        viewModel.onIntent(GroupIntent.ConfirmSafeRevert)
        advanceUntilIdle()

        val transfers = viewModel.uiState.value.optimizedTransfers
        assertEquals(1, transfers.size)
        assertEquals(thaiId, transfers.single().fromMember.id)
        assertEquals(minhId, transfers.single().toMember.id)
        assertEquals(30_000L, transfers.single().amount)

        // Double revert is prevented
        val result = repository.safeRevertExpense(expenseEvent.referenceId)
        assertEquals(SafeRevertResult.AlreadyReverted, result)
    }

    @Test
    fun vietQrCallback_andOfflineExport_emitExpectedEffects() = runTest {
        val (groupId, _, _) = repository.seedTwoMemberGroup()
        viewModel.onIntent(GroupIntent.OpenGroupDetail(groupId))
        advanceUntilIdle()

        viewModel.onIntent(GroupIntent.TriggerVietQrPayment)
        advanceUntilIdle()
        assertEquals(GroupEffect.OpenVietQrPayment(), viewModel.effects.first())

        viewModel.onIntent(GroupIntent.OpenExportSheet)
        viewModel.onIntent(GroupIntent.SelectExportFormat(ExportFormat.XLSX))
        viewModel.onIntent(GroupIntent.TriggerExportReport)
        advanceUntilIdle()

        val shareEffect = viewModel.effects.first()
        assertTrue(shareEffect is GroupEffect.ShareExportFile)
        assertEquals(ExportFormat.XLSX.mimeType, (shareEffect as GroupEffect.ShareExportFile).mimeType)
    }

    @Test
    fun editExistingGroup_updatesNameAndDefaultSplitMode() = runTest {
        val (groupId, _, _) = repository.seedTwoMemberGroup()
        viewModel.onIntent(GroupIntent.OpenGroupDetail(groupId))
        advanceUntilIdle()

        viewModel.onIntent(GroupIntent.OpenCreateGroupForm(groupId))
        viewModel.onIntent(GroupIntent.UpdateGroupName("Phòng 302 Đã Sửa"))
        viewModel.onIntent(GroupIntent.UpdateDefaultSplitMode(SplitMode.BY_ITEM))
        viewModel.onIntent(GroupIntent.SubmitGroupForm)
        advanceUntilIdle()

        val updated = viewModel.uiState.value.selectedGroup
        assertNotNull(updated)
        assertEquals("Phòng 302 Đã Sửa", updated?.name)
        assertEquals(SplitMode.BY_ITEM, updated?.defaultSplitMode)
        assertNull(viewModel.uiState.value.groupForm)
    }

    @Test
    fun timelineTypeFilter_archivedSafeRevertBlock_andSettlementRevertIdsWorkAccurately() = runTest {
        val (groupId, thaiId, minhId) = repository.seedTwoMemberGroup()
        viewModel.onIntent(GroupIntent.OpenGroupDetail(groupId))
        advanceUntilIdle()

        repository.recordExpense(
            GroupExpenseDraft(
                groupId = groupId,
                title = "Tiền mạng",
                payerMemberId = thaiId,
                totalAmount = 200_000L,
                splitMode = SplitMode.EQUAL,
                shares = listOf(ExpenseSplitShare(thaiId, 100_000L), ExpenseSplitShare(minhId, 100_000L)),
            ),
        )
        val settlementId = repository.recordSettlement(
            DebtSettlementDraft(
                groupId = groupId,
                fromMemberId = minhId,
                toMemberId = thaiId,
                amount = 100_000L,
                note = "Chuyển Momo",
            ),
        ).getOrThrow()
        advanceUntilIdle()

        viewModel.onIntent(GroupIntent.SelectTimelineTypeFilter(TimelineTypeFilter.EXPENSE))
        assertEquals(1, viewModel.uiState.value.filteredTimelineEvents.size)
        assertEquals(GroupActivityType.EXPENSE, viewModel.uiState.value.filteredTimelineEvents.single().eventType)

        viewModel.onIntent(GroupIntent.SelectTimelineTypeFilter(TimelineTypeFilter.SETTLEMENT))
        val settlementEvent = viewModel.uiState.value.filteredTimelineEvents.single()
        assertEquals(GroupActivityType.SETTLEMENT, settlementEvent.eventType)

        viewModel.onIntent(GroupIntent.OpenTimelineDetail(settlementEvent))
        assertEquals("Chuyển Momo", viewModel.uiState.value.timelineDetail?.settlement?.note)

        // Archive group -> Safe Revert is blocked
        viewModel.onIntent(GroupIntent.RequestArchiveGroup(true))
        viewModel.onIntent(GroupIntent.ConfirmArchiveGroup)
        advanceUntilIdle()
        viewModel.onIntent(GroupIntent.RequestSafeRevert(settlementEvent))
        viewModel.onIntent(GroupIntent.ConfirmSafeRevert)
        advanceUntilIdle()
        assertFalse(settlementId in viewModel.uiState.value.revertedSettlementIds)

        // Unarchive -> revert settlement -> revertedSettlementIds updated and REVERT filter matches
        viewModel.onIntent(GroupIntent.RequestArchiveGroup(false))
        viewModel.onIntent(GroupIntent.ConfirmArchiveGroup)
        advanceUntilIdle()
        viewModel.onIntent(GroupIntent.RequestSafeRevert(settlementEvent))
        viewModel.onIntent(GroupIntent.ConfirmSafeRevert)
        advanceUntilIdle()

        assertTrue(settlementId in viewModel.uiState.value.revertedSettlementIds)
        viewModel.onIntent(GroupIntent.SelectTimelineTypeFilter(TimelineTypeFilter.REVERT))
        assertEquals(1, viewModel.uiState.value.filteredTimelineEvents.size)
        assertEquals(GroupActivityType.REVERT_SETTLEMENT, viewModel.uiState.value.filteredTimelineEvents.single().eventType)
    }

    private suspend fun TestScope.openItemizedExpense() {
        val (groupId, _, _) = repository.seedTwoMemberGroup()
        viewModel.onIntent(GroupIntent.OpenGroupDetail(groupId))
        advanceUntilIdle()
        viewModel.onIntent(GroupIntent.OpenExpenseComposer)
        viewModel.onIntent(GroupIntent.UpdateExpenseTitle("Bữa trưa"))
        viewModel.onIntent(GroupIntent.SelectExpenseSplitMode(SplitMode.BY_ITEM))
    }

    private fun addLineItem(name: String, amount: Long) {
        viewModel.onIntent(GroupIntent.UpdateNewLineItemName(name))
        viewModel.onIntent(GroupIntent.UpdateNewLineItemAmount(amount.toString()))
        viewModel.onIntent(GroupIntent.AddLineItemToComposer)
    }

    @Test
    fun removeLineItem_recalculatesTotalAndSavesOnlyRemainingShares() = runTest {
        openItemizedExpense()
        addLineItem("Cơm", 50_000L)
        addLineItem("Nước", 30_000L)
        assertEquals("80000", viewModel.uiState.value.expenseComposer!!.amountInput)

        viewModel.onIntent(GroupIntent.RemoveLineItemFromComposer(1))
        val composer = viewModel.uiState.value.expenseComposer!!
        assertEquals("50000", composer.amountInput)
        assertTrue(composer.validation is SplitCalculationResult.Valid)

        viewModel.onIntent(GroupIntent.SubmitExpenseComposer)
        advanceUntilIdle()
        val saved = viewModel.uiState.value.activeExpenses.single()
        assertEquals(50_000L, saved.totalAmount)
        assertEquals("Cơm", saved.items.single().itemName)
        assertEquals(listOf(25_000L, 25_000L), saved.shares.map { it.shareAmount })
    }

    @Test
    fun removeLineItem_lastItemClearsAutoTotalAndAllowsReplacement() = runTest {
        openItemizedExpense()
        addLineItem("Cơm", 50_000L)
        viewModel.onIntent(GroupIntent.SelectExpenseSplitMode(SplitMode.EQUAL))
        viewModel.onIntent(GroupIntent.SelectExpenseSplitMode(SplitMode.BY_ITEM))
        viewModel.onIntent(GroupIntent.RemoveLineItemFromComposer(0))
        val empty = viewModel.uiState.value.expenseComposer!!
        assertEquals("", empty.amountInput)
        assertTrue(empty.hasInteracted)
        assertTrue(empty.validation is SplitCalculationResult.Invalid)

        addLineItem("Phở", 40_000L)
        val replacement = viewModel.uiState.value.expenseComposer!!
        assertEquals("40000", replacement.amountInput)
        assertTrue(replacement.validation is SplitCalculationResult.Valid)
    }

    @Test
    fun byItemMode_ignoresPriorManualAmountAndDerivesTotalFromLineItems() = runTest {
        openItemizedExpense()
        addLineItem("Cơm", 50_000L)
        addLineItem("Nước", 30_000L)
        viewModel.onIntent(GroupIntent.SelectExpenseSplitMode(SplitMode.EQUAL))
        viewModel.onIntent(GroupIntent.UpdateExpenseAmount("120000"))
        viewModel.onIntent(GroupIntent.SelectExpenseSplitMode(SplitMode.BY_ITEM))

        assertEquals("80000", viewModel.uiState.value.expenseComposer!!.amountInput)
        assertTrue(viewModel.uiState.value.expenseComposer!!.validation is SplitCalculationResult.Valid)

        viewModel.onIntent(GroupIntent.RemoveLineItemFromComposer(1))
        val composer = viewModel.uiState.value.expenseComposer!!
        assertEquals("50000", composer.amountInput)
        assertTrue(composer.validation is SplitCalculationResult.Valid)
    }

    @Test
    fun byItemMode_ignoresPriorPresetAcrossFurtherItemEdits() = runTest {
        openItemizedExpense()
        addLineItem("Cơm", 50_000L)
        viewModel.onIntent(GroupIntent.SelectExpenseSplitMode(SplitMode.EQUAL))
        viewModel.onIntent(GroupIntent.ApplyExpenseAmountPreset(100_000L))
        viewModel.onIntent(GroupIntent.SelectExpenseSplitMode(SplitMode.BY_ITEM))
        assertEquals("50000", viewModel.uiState.value.expenseComposer!!.amountInput)

        addLineItem("Nước", 30_000L)
        assertEquals("80000", viewModel.uiState.value.expenseComposer!!.amountInput)
        assertTrue(viewModel.uiState.value.expenseComposer!!.validation is SplitCalculationResult.Valid)
    }

    @Test
    fun percentageAndFixedModes_evaluateActiveMembersEvenIfUncheckedInEqualMode() = runTest {
        val (groupId, thaiId, minhId) = repository.seedTwoMemberGroup()
        viewModel.onIntent(GroupIntent.OpenGroupDetail(groupId))
        advanceUntilIdle()

        viewModel.onIntent(GroupIntent.OpenExpenseComposer)
        viewModel.onIntent(GroupIntent.UpdateExpenseTitle("Tiền phòng"))
        viewModel.onIntent(GroupIntent.UpdateExpenseAmount("100000"))
        // Uncheck Minh while in EQUAL mode
        viewModel.onIntent(GroupIntent.ToggleExpenseParticipant(minhId))

        // Switch to PERCENTAGE and type values for both members (including duplicate decimal separator)
        viewModel.onIntent(GroupIntent.SelectExpenseSplitMode(SplitMode.PERCENTAGE))
        viewModel.onIntent(GroupIntent.UpdatePercentageInput(thaiId, "40.5.9"))
        assertEquals("40.59", viewModel.uiState.value.expenseComposer!!.percentageInputs[thaiId])
        viewModel.onIntent(GroupIntent.UpdatePercentageInput(thaiId, "40"))
        viewModel.onIntent(GroupIntent.UpdatePercentageInput(minhId, "60"))
        val pctResult = viewModel.uiState.value.expenseComposer!!.validation as SplitCalculationResult.Valid
        assertEquals(mapOf(thaiId to 40_000L, minhId to 60_000L), pctResult.shares.associate { it.memberId to it.shareAmount })

        // Switch to FIXED and verify Minh's typed amount is honored
        viewModel.onIntent(GroupIntent.SelectExpenseSplitMode(SplitMode.FIXED))
        viewModel.onIntent(GroupIntent.UpdateFixedAmountInput(thaiId, "30000"))
        viewModel.onIntent(GroupIntent.UpdateFixedAmountInput(minhId, "70000"))
        val fixedResult = viewModel.uiState.value.expenseComposer!!.validation as SplitCalculationResult.Valid
        assertEquals(mapOf(thaiId to 30_000L, minhId to 70_000L), fixedResult.shares.associate { it.memberId to it.shareAmount })
    }

    @Test
    fun inFlightMutations_ignoreDismissIntentsUntilCompleted() = runTest {
        val (groupId, _, memberId) = repository.seedTwoMemberGroup()
        viewModel.onIntent(GroupIntent.OpenGroupDetail(groupId))
        advanceUntilIdle()

        // Guard RemoveMemberConfirm while submitting
        viewModel.onIntent(GroupIntent.RequestRemoveMember(memberId))
        repository.removeMemberGate = CompletableDeferred()
        repository.removeMemberEntered = CompletableDeferred()
        viewModel.onIntent(GroupIntent.ConfirmRemoveMember)
        runCurrent()
        viewModel.onIntent(GroupIntent.DismissRemoveMemberConfirm)
        assertNotNull(viewModel.uiState.value.removeMemberConfirm)
        repository.removeMemberGate!!.complete(Unit)
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.removeMemberConfirm)

        // Guard ExpenseComposer while saving
        val (groupId2, thaiId2, _) = repository.seedTwoMemberGroup()
        viewModel.onIntent(GroupIntent.OpenGroupDetail(groupId2))
        advanceUntilIdle()
        viewModel.onIntent(GroupIntent.OpenExpenseComposer)
        viewModel.onIntent(GroupIntent.UpdateExpenseTitle("Tiền điện"))
        viewModel.onIntent(GroupIntent.UpdateExpenseAmount("100000"))
        viewModel.onIntent(GroupIntent.SelectExpensePayer(thaiId2))
        repository.expenseGate = CompletableDeferred()
        repository.expenseEntered = CompletableDeferred()
        viewModel.onIntent(GroupIntent.SubmitExpenseComposer)
        runCurrent()
        viewModel.onIntent(GroupIntent.DismissExpenseComposer)
        assertNotNull(viewModel.uiState.value.expenseComposer)
        repository.expenseGate!!.complete(Unit)
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.expenseComposer)
    }

    @Test
    fun customExpenseDate_persistsIntoRecordedExpense() = runTest {
        val (groupId, thaiId, _) = repository.seedTwoMemberGroup()
        viewModel.onIntent(GroupIntent.OpenGroupDetail(groupId))
        advanceUntilIdle()

        val customEpoch = 1_760_000_000_000L
        viewModel.onIntent(GroupIntent.OpenExpenseComposer)
        viewModel.onIntent(GroupIntent.UpdateExpenseTitle("Tiền nước tùy ngày"))
        viewModel.onIntent(GroupIntent.UpdateExpenseAmount("120000"))
        viewModel.onIntent(GroupIntent.SelectExpensePayer(thaiId))
        viewModel.onIntent(GroupIntent.UpdateExpenseDate(customEpoch))
        viewModel.onIntent(GroupIntent.SubmitExpenseComposer)
        advanceUntilIdle()

        val saved = viewModel.uiState.value.activeExpenses.single()
        assertEquals(customEpoch, saved.expenseAtMillis)
    }

    @Test
    fun streamErrorRetryLoad_andExportFailure_recoverCleanly() = runTest {
        repository.seedTwoMemberGroup()
        repository.shouldThrowOnObserve = true
        viewModel.onIntent(GroupIntent.RetryLoad)
        advanceUntilIdle()

        assertNotNull(viewModel.uiState.value.loadError)
        assertFalse(viewModel.uiState.value.isLoading)

        repository.shouldThrowOnObserve = false
        viewModel.onIntent(GroupIntent.RetryLoad)
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.loadError)
        assertEquals(1, viewModel.uiState.value.hubGroups.size)

        val gid = viewModel.uiState.value.hubGroups.single().group.id
        viewModel.onIntent(GroupIntent.OpenGroupDetail(gid))
        advanceUntilIdle()
        reportExporter.shouldFail = true
        viewModel.onIntent(GroupIntent.OpenExportSheet)
        viewModel.onIntent(GroupIntent.TriggerExportReport)
        advanceUntilIdle()

        val sheet = viewModel.uiState.value.exportSheet
        assertNotNull(sheet)
        assertFalse(sheet?.isExporting ?: true)
        assertEquals("Lỗi xuất tệp giả lập", sheet?.errorMessage)
        assertEquals(1, sheet?.errorTrigger)

        // Repeated failure increments errorTrigger monotonically
        viewModel.onIntent(GroupIntent.TriggerExportReport)
        advanceUntilIdle()
        assertEquals(2, viewModel.uiState.value.exportSheet?.errorTrigger)

        // Changing format clears errorMessage while preserving sheet
        viewModel.onIntent(GroupIntent.SelectExportFormat(ExportFormat.CSV))
        assertNull(viewModel.uiState.value.exportSheet?.errorMessage)

        // Dismiss resets exportSheet state to null
        viewModel.onIntent(GroupIntent.DismissExportSheet)
        assertNull(viewModel.uiState.value.exportSheet)
    }

    @Test
    fun navigateBackToHub_exitsDetailAndIsNoOpWhenAlreadyAtHub() = runTest {
        val (groupId, _, _) = repository.seedTwoMemberGroup()
        advanceUntilIdle()

        // No-op when already at Hub
        assertNull(viewModel.uiState.value.selectedGroupId)
        viewModel.onIntent(GroupIntent.NavigateBackToHub)
        assertNull(viewModel.uiState.value.selectedGroupId)

        // Exits Group Detail back to Hub
        viewModel.onIntent(GroupIntent.OpenGroupDetail(groupId))
        advanceUntilIdle()
        assertEquals(groupId, viewModel.uiState.value.selectedGroupId)

        viewModel.onIntent(GroupIntent.NavigateBackToHub)
        assertNull(viewModel.uiState.value.selectedGroupId)
        assertNull(viewModel.uiState.value.selectedGroup)
    }

    @Test
    fun expenseComposer_startsUntouched_appliesPresetReplacement_andTogglesNote() = runTest {
        val (groupId, _, _) = repository.seedTwoMemberGroup()
        viewModel.onIntent(GroupIntent.OpenGroupDetail(groupId))
        advanceUntilIdle()

        viewModel.onIntent(GroupIntent.OpenExpenseComposer)
        val initial = viewModel.uiState.value.expenseComposer
        assertNotNull(initial)
        assertFalse(initial!!.hasInteracted)
        assertFalse(initial.isNoteExpanded)
        assertEquals("", initial.amountInput)

        // Switching split modes on an untouched blank sheet remains calm
        viewModel.onIntent(GroupIntent.SelectExpenseSplitMode(SplitMode.PERCENTAGE))
        assertFalse(viewModel.uiState.value.expenseComposer!!.hasInteracted)
        viewModel.onIntent(GroupIntent.SelectExpenseSplitMode(SplitMode.EQUAL))

        // Preset replaces amount directly rather than adding
        viewModel.onIntent(GroupIntent.ApplyExpenseAmountPreset(100_000L))
        assertEquals("100000", viewModel.uiState.value.expenseComposer!!.amountInput)
        assertTrue(viewModel.uiState.value.expenseComposer!!.hasInteracted)

        viewModel.onIntent(GroupIntent.ApplyExpenseAmountPreset(200_000L))
        assertEquals("200000", viewModel.uiState.value.expenseComposer!!.amountInput)

        // Toggle expandable note
        viewModel.onIntent(GroupIntent.ToggleExpenseNoteExpanded)
        assertTrue(viewModel.uiState.value.expenseComposer!!.isNoteExpanded)
        viewModel.onIntent(GroupIntent.ToggleExpenseNoteExpanded)
        assertFalse(viewModel.uiState.value.expenseComposer!!.isNoteExpanded)
    }

    @Test
    fun settledComposerState_staysStableAcrossUnrelatedEdits_andRevalidatesOnAmountChange() = runTest {
        val (groupId, _, _) = repository.seedTwoMemberGroup()
        viewModel.onIntent(GroupIntent.OpenGroupDetail(groupId))
        advanceUntilIdle()
        viewModel.onIntent(GroupIntent.OpenExpenseComposer)
        viewModel.onIntent(GroupIntent.ApplyExpenseAmountPreset(100_000L))

        val settled = viewModel.uiState.value.expenseComposer!!
        assertTrue(settled.validation is SplitCalculationResult.Valid)
        assertEquals(0, settled.errorTrigger)

        // Unrelated edits must keep the settled validation and one-shot trigger stable.
        viewModel.onIntent(GroupIntent.UpdateExpenseTitle("Cà phê"))
        viewModel.onIntent(GroupIntent.UpdateExpenseNote("Ghi chú"))
        val afterUnrelated = viewModel.uiState.value.expenseComposer!!
        assertEquals(settled.validation, afterUnrelated.validation)
        assertEquals(0, afterUnrelated.errorTrigger)

        // A split-affecting edit re-evaluates validation deterministically.
        viewModel.onIntent(GroupIntent.UpdateExpenseAmount("0"))
        val afterAmountChange = viewModel.uiState.value.expenseComposer!!
        assertNotEquals(settled.validation, afterAmountChange.validation)
        assertTrue(afterAmountChange.validation is SplitCalculationResult.Invalid)
    }

    @Test
    fun hubHeroUserPosition_aggregatesActiveGroupsOnly_andIgnoresArchivedFilterToggle() = runTest {
        val (g1, thaiId, minhId) = repository.seedTwoMemberGroup()
        // Active group 1: Thái pays 120k split equally -> Thái owed +60k
        repository.recordExpense(
            GroupExpenseDraft(
                groupId = g1,
                title = "Tiền điện",
                payerMemberId = thaiId,
                totalAmount = 120_000L,
                splitMode = SplitMode.EQUAL,
                shares = listOf(ExpenseSplitShare(thaiId, 60_000L), ExpenseSplitShare(minhId, 60_000L)),
            ),
        )

        // Active group 2: Minh pays 50k -> Thái owes -25k
        val g2 = repository.createGroup(
            name = "Đà Lạt",
            groupType = GroupType.TRAVEL,
            description = "",
            defaultSplitMode = SplitMode.EQUAL,
            members = listOf(MemberDraft.Existing(thaiId), MemberDraft.Existing(minhId)),
        ).getOrThrow()
        repository.recordExpense(
            GroupExpenseDraft(
                groupId = g2,
                title = "Cà phê",
                payerMemberId = minhId,
                totalAmount = 50_000L,
                splitMode = SplitMode.EQUAL,
                shares = listOf(ExpenseSplitShare(thaiId, 25_000L), ExpenseSplitShare(minhId, 25_000L)),
            ),
        )

        // Archived group 3: Thái owed +100k -> must NOT count toward active-only hero pills
        val g3 = repository.createGroup(
            name = "Chuyến cũ",
            groupType = GroupType.TRAVEL,
            description = "",
            defaultSplitMode = SplitMode.EQUAL,
            members = listOf(MemberDraft.Existing(thaiId), MemberDraft.Existing(minhId)),
        ).getOrThrow()
        repository.recordExpense(
            GroupExpenseDraft(
                groupId = g3,
                title = "Vé xe",
                payerMemberId = thaiId,
                totalAmount = 200_000L,
                splitMode = SplitMode.EQUAL,
                shares = listOf(ExpenseSplitShare(thaiId, 100_000L), ExpenseSplitShare(minhId, 100_000L)),
            ),
        )
        repository.setGroupArchived(g3, true)
        advanceUntilIdle()

        assertEquals(60_000L, viewModel.uiState.value.totalUserReceivable)
        assertEquals(25_000L, viewModel.uiState.value.totalUserPayable)

        // Switching to ARCHIVED tab preserves active-group position totals
        viewModel.onIntent(GroupIntent.SelectHubFilter(GroupHubFilter.ARCHIVED))
        advanceUntilIdle()
        assertEquals(60_000L, viewModel.uiState.value.totalUserReceivable)
        assertEquals(25_000L, viewModel.uiState.value.totalUserPayable)

        // Verify rawDebtPairCount when opening detail of g1
        viewModel.onIntent(GroupIntent.OpenGroupDetail(g1))
        advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.rawDebtPairCount)
    }

    @Test
    fun timelineTypeCounts_updateWithMemberFilter_andHapticEffectsEmitOnExpenseSettlementAndRevert() = runTest {
        val (groupId, thaiId, minhId) = repository.seedTwoMemberGroup()
        viewModel.onIntent(GroupIntent.OpenGroupDetail(groupId))
        advanceUntilIdle()

        val effects = mutableListOf<GroupEffect>()
        val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.effects.toList(effects)
        }

        // 1. Save expense via composer -> emits non-celebratory haptic
        viewModel.onIntent(GroupIntent.OpenExpenseComposer)
        viewModel.onIntent(GroupIntent.UpdateExpenseTitle("Tiền ăn tối"))
        viewModel.onIntent(GroupIntent.ApplyExpenseAmountPreset(100_000L))
        viewModel.onIntent(GroupIntent.SelectExpensePayer(thaiId))
        viewModel.onIntent(GroupIntent.SubmitExpenseComposer)
        advanceUntilIdle()

        // 2. Final full settlement -> emits celebratory haptic (0 VND reached)
        val transfer = viewModel.uiState.value.optimizedTransfers.single()
        viewModel.onIntent(GroupIntent.OpenSettlementConfirm(transfer))
        viewModel.onIntent(GroupIntent.SubmitSettlementConfirm)
        advanceUntilIdle()

        // Check member-scoped timeline counts (both EXPENSE and SETTLEMENT involve both)
        val countsAll = viewModel.uiState.value.timelineTypeCounts
        assertEquals(2, countsAll[TimelineTypeFilter.ALL])
        assertEquals(1, countsAll[TimelineTypeFilter.EXPENSE])
        assertEquals(1, countsAll[TimelineTypeFilter.SETTLEMENT])
        assertEquals(0, countsAll[TimelineTypeFilter.REVERT])

        // 3. Safe revert -> emits non-celebratory haptic and updates REVERT count
        val expEvent = viewModel.uiState.value.filteredTimelineEvents.first { it.eventType == GroupActivityType.EXPENSE }
        viewModel.onIntent(GroupIntent.RequestSafeRevert(expEvent))
        viewModel.onIntent(GroupIntent.ConfirmSafeRevert)
        advanceUntilIdle()

        viewModel.onIntent(GroupIntent.SelectTimelineMemberFilter(minhId))
        val countsMinh = viewModel.uiState.value.timelineTypeCounts
        assertEquals(3, countsMinh[TimelineTypeFilter.ALL])
        assertEquals(1, countsMinh[TimelineTypeFilter.REVERT])

        val haptics = effects.filterIsInstance<GroupEffect.HapticConfirm>()
        assertEquals(listOf(false, true, false), haptics.map { it.celebratory })
        collectJob.cancel()
    }

    @Test
    fun amountSanitizationAndValidation_enforceAmountPolicyLimits() = runTest {
        val (groupId, _, _) = repository.seedTwoMemberGroup()
        viewModel.onIntent(GroupIntent.OpenGroupDetail(groupId))
        advanceUntilIdle()
        viewModel.onIntent(GroupIntent.OpenExpenseComposer)

        // Strips non-digits and caps at 9 digits
        viewModel.onIntent(GroupIntent.UpdateExpenseAmount("abc12.345đ"))
        assertEquals("12345", viewModel.uiState.value.expenseComposer!!.amountInput)

        viewModel.onIntent(GroupIntent.UpdateExpenseAmount("9".repeat(20)))
        assertEquals("999999999", viewModel.uiState.value.expenseComposer!!.amountInput)
        assertTrue(viewModel.uiState.value.expenseComposer!!.validation is SplitCalculationResult.Invalid)

        viewModel.onIntent(GroupIntent.UpdateExpenseAmount("999000001"))
        assertEquals("999000001", viewModel.uiState.value.expenseComposer!!.amountInput)
        assertTrue(viewModel.uiState.value.expenseComposer!!.validation is SplitCalculationResult.Invalid)

        viewModel.onIntent(GroupIntent.UpdateExpenseAmount("999000000"))
        assertTrue(viewModel.uiState.value.expenseComposer!!.validation is SplitCalculationResult.Valid)

        // Fixed and line item inputs also cap at 9 digits
        viewModel.onIntent(GroupIntent.UpdateFixedAmountInput(1L, "8".repeat(20)))
        assertEquals("888888888", viewModel.uiState.value.expenseComposer!!.fixedInputs[1L])

        viewModel.onIntent(GroupIntent.UpdateNewLineItemAmount("7".repeat(20)))
        assertEquals("777777777", viewModel.uiState.value.expenseComposer!!.newItemAmountInput)
    }

    @Test
    fun groupFormAndExpenseInputs_rejectClarifiedTextLimitsBeforeSave() = runTest {
        val (groupId, payerId, _) = repository.seedTwoMemberGroup()
        viewModel.onIntent(GroupIntent.OpenCreateGroupForm())
        viewModel.onIntent(GroupIntent.UpdateGroupName("Tên nhóm hợp lệ"))
        viewModel.onIntent(GroupIntent.UpdateGroupDescription("x".repeat(161)))
        viewModel.onIntent(GroupIntent.SubmitGroupForm)
        assertTrue(viewModel.uiState.value.groupForm?.validationError?.contains("160") == true)

        viewModel.onIntent(GroupIntent.OpenGroupDetail(groupId))
        advanceUntilIdle()
        viewModel.onIntent(GroupIntent.OpenExpenseComposer)
        viewModel.onIntent(GroupIntent.UpdateExpenseTitle("Bữa ăn"))
        viewModel.onIntent(GroupIntent.UpdateExpenseAmount("1000"))
        viewModel.onIntent(GroupIntent.UpdateExpenseNote("x".repeat(161)))
        viewModel.onIntent(GroupIntent.SubmitExpenseComposer)
        assertTrue(viewModel.uiState.value.expenseComposer?.submitError?.contains("160") == true)

        viewModel.onIntent(GroupIntent.UpdateExpenseNote(""))
        viewModel.onIntent(GroupIntent.UpdateNewLineItemName("x".repeat(61)))
        viewModel.onIntent(GroupIntent.UpdateNewLineItemAmount("100"))
        viewModel.onIntent(GroupIntent.AddLineItemToComposer)
        assertTrue(viewModel.uiState.value.expenseComposer?.submitError?.contains("60") == true)

        viewModel.onIntent(GroupIntent.SelectExpensePayer(payerId))
    }

    @Test
    fun settlementNote_rejectsValuesOver160Characters() = runTest {
        val (groupId, payerId, participantId) = repository.seedTwoMemberGroup()
        repository.recordExpense(
            GroupExpenseDraft(
                groupId = groupId,
                title = "Bữa ăn",
                payerMemberId = payerId,
                totalAmount = 1000L,
                splitMode = SplitMode.EQUAL,
                shares = listOf(ExpenseSplitShare(payerId, 500L), ExpenseSplitShare(participantId, 500L)),
            ),
        )
        viewModel.onIntent(GroupIntent.OpenGroupDetail(groupId))
        advanceUntilIdle()
        viewModel.onIntent(GroupIntent.OpenSettlementConfirm(viewModel.uiState.value.optimizedTransfers.single()))
        viewModel.onIntent(GroupIntent.UpdateSettlementNote("x".repeat(161)))
        viewModel.onIntent(GroupIntent.SubmitSettlementConfirm)

        assertTrue(viewModel.uiState.value.settlementConfirm?.errorMessage?.contains("160") == true)
        assertFalse(viewModel.uiState.value.settlementConfirm?.isSaving == true)
    }

    @Test
    fun nonVndCurrency_formatsExpenseAndSettlementFeedbackMessages() = runTest {
        settingsRepository.setCurrency(CurrencyOption.USD)
        val (groupId, payerId, participantId) = repository.seedTwoMemberGroup()
        repository.recordExpense(
            GroupExpenseDraft(
                groupId = groupId,
                title = "Seed",
                payerMemberId = payerId,
                totalAmount = 1_000L,
                splitMode = SplitMode.EQUAL,
                shares = listOf(ExpenseSplitShare(payerId, 500L), ExpenseSplitShare(participantId, 500L)),
            ),
        )
        viewModel.onIntent(GroupIntent.OpenGroupDetail(groupId))
        advanceUntilIdle()

        val effects = mutableListOf<GroupEffect>()
        val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.effects.toList(effects)
        }

        val vndUnit = Regex("[\\s\\u00A0]đ(?![\\p{L}])")

        // Line item out of range
        viewModel.onIntent(GroupIntent.OpenExpenseComposer)
        viewModel.onIntent(GroupIntent.UpdateNewLineItemName("Snack"))
        viewModel.onIntent(GroupIntent.UpdateNewLineItemAmount("999000001"))
        viewModel.onIntent(GroupIntent.AddLineItemToComposer)
        val itemErr = viewModel.uiState.value.expenseComposer!!.submitError!!
        assertTrue(itemErr.contains("$"))
        assertFalse(vndUnit.containsMatchIn(itemErr))

        // Expense out of range
        viewModel.onIntent(GroupIntent.UpdateExpenseTitle("Dinner"))
        viewModel.onIntent(GroupIntent.UpdateExpenseAmount("999000001"))
        viewModel.onIntent(GroupIntent.SubmitExpenseComposer)
        val expErr = viewModel.uiState.value.expenseComposer!!.submitError!!
        assertTrue(expErr.contains("$"))
        assertFalse(vndUnit.containsMatchIn(expErr))

        // Expense save snackbar
        viewModel.onIntent(GroupIntent.UpdateExpenseAmount("1000"))
        viewModel.onIntent(GroupIntent.SelectExpensePayer(payerId))
        viewModel.onIntent(GroupIntent.SubmitExpenseComposer)
        advanceUntilIdle()
        val saveMsg = effects.filterIsInstance<GroupEffect.ShowMessage>().last().message
        assertTrue(saveMsg.contains("$"))
        assertFalse(vndUnit.containsMatchIn(saveMsg))

        // Settlement out of range
        val transfer = viewModel.uiState.value.optimizedTransfers.single()
        viewModel.onIntent(GroupIntent.OpenSettlementConfirm(transfer))
        viewModel.onIntent(GroupIntent.UpdateSettlementAmount("999000001"))
        viewModel.onIntent(GroupIntent.SubmitSettlementConfirm)
        val settleErr = viewModel.uiState.value.settlementConfirm!!.errorMessage!!
        assertTrue(settleErr.contains("$"))
        assertFalse(vndUnit.containsMatchIn(settleErr))

        collectJob.cancel()
    }

    @Test
    fun expenseComposerState_hasUnsavedChangesReflectsEditableFields() {
        val base = ExpenseComposerState(groupId = 1L, payerMemberId = 1L)
        assertFalse(base.hasUnsavedChanges)
        assertTrue(base.copy(title = "Bữa trưa").hasUnsavedChanges)
        assertTrue(base.copy(amountInput = "50000").hasUnsavedChanges)
        assertTrue(base.copy(note = "Ghi chú").hasUnsavedChanges)
        assertTrue(base.copy(newItemName = "Trà sữa").hasUnsavedChanges)
        assertTrue(base.copy(newItemAmountInput = "35000").hasUnsavedChanges)
        assertTrue(
            base.copy(
                lineItems = listOf(LineItemDraftInput(itemName = "Món 1", itemAmount = 20_000L, assignedMemberIds = listOf(1L))),
            ).hasUnsavedChanges,
        )
    }

    private class FakeSettingsRepository : SettingsRepository {
        private val flow = MutableStateFlow(UserSettings())
        override fun observeSettings(): Flow<UserSettings> = flow
        override suspend fun setCurrency(currency: CurrencyOption) {
            flow.value = flow.value.copy(currency = currency)
        }
        override suspend fun setThemeMode(themeMode: com.example.student_wallet.core.domain.model.ThemeMode) = Unit
        override suspend fun setDynamicColor(enabled: Boolean) = Unit
    }

    private class FakeReportExporter : ReportExporter {
        var shouldFail: Boolean = false
        override suspend fun exportToStream(document: ReportDocument, format: ExportFormat, outputStream: OutputStream) = Unit
        override suspend fun exportToCacheFile(document: ReportDocument, format: ExportFormat, fileNamePrefix: String): File {
            if (shouldFail) throw IllegalStateException("Lỗi xuất tệp giả lập")
            return File("${fileNamePrefix}.${format.extension}")
        }
    }

    private class FakeGroupRepository : GroupRepository {
        var shouldThrowOnObserve: Boolean = false
        var observeGroupDetailCallCount = 0
        var observeGroupHubSnapshotsCallCount = 0
        var expenseCalls = 0
        var settlementCalls = 0
        var expenseGate: CompletableDeferred<Unit>? = null
        var expenseEntered: CompletableDeferred<Unit>? = null
        var settlementGate: CompletableDeferred<Unit>? = null
        var settlementEntered: CompletableDeferred<Unit>? = null
        var failNextExpense = false
        var failNextSettlement = false
        var safeRevertFailure: Throwable? = null
        var removeMemberCalls = 0
        var removeMemberGate: CompletableDeferred<Unit>? = null
        var removeMemberEntered: CompletableDeferred<Unit>? = null
        var removeMemberFailure: Throwable? = null
        private var nextGroupId = 1L
        private var nextMemberId = 1L
        private var nextExpenseId = 1L
        private var nextSettlementId = 1L
        private var nextEventId = 1L

        private val groups = linkedMapOf<Long, ExpenseGroup>()
        private val members = linkedMapOf<Long, GroupMember>()
        private val expenses = linkedMapOf<Long, MutableList<GroupExpense>>()
        private val settlements = linkedMapOf<Long, MutableList<DebtSettlement>>()
        private val events = linkedMapOf<Long, MutableList<GroupActivityEvent>>()
        private val revision = MutableStateFlow(0)

        suspend fun seedTwoMemberGroup(): Triple<Long, Long, Long> {
            val gid = createGroup(
                name = "Trọ Linh Trung",
                groupType = GroupType.ROOMMATE,
                description = "",
                defaultSplitMode = SplitMode.EQUAL,
                members = listOf(
                    MemberDraft.New("Thái", 0xFF0A6847L, isCurrentUser = true),
                    MemberDraft.New("Minh", 0xFF285F75L, isCurrentUser = false),
                ),
            ).getOrThrow()
            val ms = groups.getValue(gid).members
            return Triple(gid, ms[0].member.id, ms[1].member.id)
        }

        override fun observeGroups(): Flow<List<ExpenseGroup>> =
            revision.map {
                if (shouldThrowOnObserve) error("Lỗi đọc cơ sở dữ liệu nhóm")
                groups.values.toList()
            }

        override fun observeGroupDetail(groupId: Long): Flow<GroupDetailSnapshot?> {
            observeGroupDetailCallCount++
            return revision.map {
                val g = groups[groupId] ?: return@map null
                GroupDetailSnapshot(
                    group = g,
                    expenses = expenses[groupId].orEmpty().toList(),
                    settlements = settlements[groupId].orEmpty().toList(),
                    activityEvents = events[groupId].orEmpty().sortedByDescending { it.createdAtMillis },
                )
            }
        }

        override fun observeGroupHubSnapshots(): Flow<List<GroupDetailSnapshot>> {
            observeGroupHubSnapshotsCallCount++
            return revision.map {
                if (shouldThrowOnObserve) error("Lỗi đọc cơ sở dữ liệu nhóm")
                groups.values.map { g ->
                    GroupDetailSnapshot(
                        group = g,
                        expenses = expenses[g.id].orEmpty().filter { !it.isReverted },
                        settlements = settlements[g.id].orEmpty().filter { !it.isReverted },
                        activityEvents = emptyList(),
                    )
                }
            }
        }

        override fun observeAllMembers(): Flow<List<GroupMember>> =
            revision.map { members.values.toList() }

        override suspend fun createGroup(
            name: String,
            groupType: GroupType,
            description: String,
            defaultSplitMode: SplitMode,
            members: List<MemberDraft>,
        ): Result<Long> = runCatching {
            val id = nextGroupId++
            val resolved = members.mapIndexed { idx, draft ->
                val member = when (draft) {
                    is MemberDraft.Existing -> this.members.getValue(draft.memberId)
                    is MemberDraft.New -> {
                        val mid = nextMemberId++
                        GroupMember(mid, draft.displayName, draft.avatarColorHex, draft.isCurrentUser).also {
                            this.members[mid] = it
                        }
                    }
                }
                GroupMembership(
                    groupId = id,
                    member = member,
                    role = if (idx == 0) GroupMemberRole.ADMIN else GroupMemberRole.MEMBER,
                    status = GroupMemberStatus.ACTIVE,
                    joinedAtMillis = 1L,
                )
            }
            groups[id] = ExpenseGroup(id, name, groupType, description, defaultSplitMode, resolved.first().member.id, 1L, false, resolved)
            revision.value++
            id
        }

        override suspend fun updateGroup(groupId: Long, name: String, groupType: GroupType, description: String, defaultSplitMode: SplitMode): Result<Unit> = runCatching {
            val existing = groups.getValue(groupId)
            groups[groupId] = existing.copy(name = name, groupType = groupType, description = description, defaultSplitMode = defaultSplitMode)
            revision.value++
        }

        override suspend fun addMemberToGroup(groupId: Long, member: MemberDraft): Result<Long> = runCatching {
            val g = groups.getValue(groupId)
            val resolved = when (member) {
                is MemberDraft.Existing -> members.getValue(member.memberId)
                is MemberDraft.New -> GroupMember(nextMemberId++, member.displayName, member.avatarColorHex, member.isCurrentUser).also {
                    members[it.id] = it
                }
            }
            groups[groupId] = g.copy(members = g.members + GroupMembership(groupId, resolved, GroupMemberRole.MEMBER, GroupMemberStatus.ACTIVE, 1L))
            revision.value++
            resolved.id
        }

        override suspend fun removeMemberFromGroup(groupId: Long, memberId: Long): MemberRemovalResult {
            removeMemberCalls++
            removeMemberEntered?.complete(Unit)
            removeMemberGate?.await()
            removeMemberGate = null
            removeMemberFailure?.let {
                removeMemberFailure = null
                throw it
            }
            val g = groups[groupId] ?: return MemberRemovalResult.NotFound
            val balances = MinCashFlowOptimizer.computeBalances(g.members.map { it.member }, expenses[groupId].orEmpty(), settlements[groupId].orEmpty())
            val bal = balances.firstOrNull { it.member.id == memberId }?.netBalance ?: 0L
            if (bal != 0L) return MemberRemovalResult.BlockedUnsettledBalance(bal)
            val hasHistory = expenses[groupId].orEmpty().any { it.payerMemberId == memberId || it.shares.any { s -> s.memberId == memberId } }
            groups[groupId] = if (hasHistory) {
                g.copy(members = g.members.map { if (it.member.id == memberId) it.copy(status = GroupMemberStatus.FORMER) else it })
            } else {
                g.copy(members = g.members.filterNot { it.member.id == memberId })
            }
            revision.value++
            return if (hasHistory) MemberRemovalResult.MarkedFormer else MemberRemovalResult.Removed
        }

        override suspend fun setGroupArchived(groupId: Long, archived: Boolean): Result<Unit> = runCatching {
            groups[groupId] = groups.getValue(groupId).copy(isArchived = archived)
            revision.value++
        }

        override suspend fun deleteGroupIfSettled(groupId: Long): GroupDeleteResult {
            val g = groups[groupId] ?: return GroupDeleteResult.NotFound
            val balances = MinCashFlowOptimizer.computeBalances(g.members.map { it.member }, expenses[groupId].orEmpty(), settlements[groupId].orEmpty())
            val debt = balances.filter { it.netBalance > 0L }.sumOf { it.netBalance }
            if (debt > 0L) return GroupDeleteResult.BlockedUnsettledDebt(debt)
            groups.remove(groupId)
            revision.value++
            return GroupDeleteResult.Deleted
        }

        override suspend fun recordExpense(draft: GroupExpenseDraft): Result<Long> = runCatching {
            expenseCalls++
            expenseEntered?.complete(Unit)
            expenseGate?.await()
            expenseGate = null
            if (failNextExpense) {
                failNextExpense = false
                error("Expense write failed")
            }
            val id = nextExpenseId++
            val exp = GroupExpense(id, draft.groupId, draft.title, draft.payerMemberId, draft.totalAmount, draft.splitMode, draft.note, draft.expenseAtMillis, id, false, null, draft.shares, draft.items)
            expenses.getOrPut(draft.groupId) { mutableListOf() }.add(exp)
            events.getOrPut(draft.groupId) { mutableListOf() }.add(
                GroupActivityEvent(nextEventId++, draft.groupId, GroupActivityType.EXPENSE, id, draft.payerMemberId, draft.shares.map { it.memberId } + draft.payerMemberId, draft.title, draft.totalAmount, id * 10L),
            )
            revision.value++
            id
        }

        override suspend fun recordSettlement(draft: DebtSettlementDraft): Result<Long> = runCatching {
            settlementCalls++
            settlementEntered?.complete(Unit)
            settlementGate?.await()
            settlementGate = null
            if (failNextSettlement) {
                failNextSettlement = false
                error("Settlement write failed")
            }
            val id = nextSettlementId++
            val st = DebtSettlement(id, draft.groupId, draft.fromMemberId, draft.toMemberId, draft.amount, draft.note, draft.settledAtMillis, false, null)
            settlements.getOrPut(draft.groupId) { mutableListOf() }.add(st)
            events.getOrPut(draft.groupId) { mutableListOf() }.add(
                GroupActivityEvent(nextEventId++, draft.groupId, GroupActivityType.SETTLEMENT, id, draft.fromMemberId, listOf(draft.fromMemberId, draft.toMemberId), "Tất toán", draft.amount, 100L + id * 10L),
            )
            revision.value++
            id
        }

        override suspend fun safeRevertExpense(expenseId: Long): SafeRevertResult {
            safeRevertFailure?.let { safeRevertFailure = null; throw it }
            for ((gid, list) in expenses) {
                val idx = list.indexOfFirst { it.id == expenseId }
                if (idx >= 0) {
                    if (groups[gid]?.isArchived == true) return SafeRevertResult.GroupArchived
                    val cur = list[idx]
                    if (cur.isReverted) return SafeRevertResult.AlreadyReverted
                    list[idx] = cur.copy(isReverted = true, revertedAtMillis = 999L)
                    val eid = nextEventId++
                    events.getOrPut(gid) { mutableListOf() }.add(
                        GroupActivityEvent(eid, gid, GroupActivityType.REVERT_EXPENSE, expenseId, cur.payerMemberId, cur.shares.map { it.memberId }, "Hoàn tác", cur.totalAmount, 999L),
                    )
                    revision.value++
                    return SafeRevertResult.Reverted(eid)
                }
            }
            return SafeRevertResult.NotFound
        }

        override suspend fun safeRevertSettlement(settlementId: Long): SafeRevertResult {
            safeRevertFailure?.let { safeRevertFailure = null; throw it }
            for ((gid, list) in settlements) {
                val idx = list.indexOfFirst { it.id == settlementId }
                if (idx >= 0) {
                    if (groups[gid]?.isArchived == true) return SafeRevertResult.GroupArchived
                    val cur = list[idx]
                    if (cur.isReverted) return SafeRevertResult.AlreadyReverted
                    list[idx] = cur.copy(isReverted = true, revertedAtMillis = 999L)
                    val eid = nextEventId++
                    events.getOrPut(gid) { mutableListOf() }.add(
                        GroupActivityEvent(eid, gid, GroupActivityType.REVERT_SETTLEMENT, settlementId, cur.fromMemberId, listOf(cur.fromMemberId, cur.toMemberId), "Hoàn tác tất toán", cur.amount, 999L),
                    )
                    revision.value++
                    return SafeRevertResult.Reverted(eid)
                }
            }
            return SafeRevertResult.NotFound
        }
    }
}

private fun worstCaseGroupMembers(count: Int = 15): List<GroupMember> =
    (0 until count).map { index ->
        GroupMember(
            id = index.toLong() + 1L,
            displayName = if (index == 0) "👩‍💻" else "Thành viên ${index + 1} có tên rất dài",
            avatarColorHex = 0xFF0A6847L,
            isCurrentUser = index == 0,
        )
    }

private fun maximumGroupAmountInput(): String = "999000000"

private fun nonVndGroupCurrency(): CurrencyOption = CurrencyOption.USD
