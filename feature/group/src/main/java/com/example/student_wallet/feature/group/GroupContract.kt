package com.example.student_wallet.feature.group

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import com.example.student_wallet.core.domain.export.ExportFormat
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.DebtSettlement
import com.example.student_wallet.core.domain.model.ExpenseGroup
import com.example.student_wallet.core.domain.model.GroupActivityEvent
import com.example.student_wallet.core.domain.model.GroupActivityType
import com.example.student_wallet.core.domain.model.GroupExpense
import com.example.student_wallet.core.domain.model.GroupMember
import com.example.student_wallet.core.domain.model.GroupType
import com.example.student_wallet.core.domain.model.MemberBalanceSummary
import com.example.student_wallet.core.domain.model.SettlementTransfer
import com.example.student_wallet.core.domain.model.SplitMode
import com.example.student_wallet.feature.group.domain.LineItemDraftInput
import com.example.student_wallet.feature.group.domain.SplitCalculationResult
import com.example.student_wallet.core.domain.payment.VietQrPrefillDraft
import java.io.File

enum class GroupHubFilter(@StringRes val labelRes: Int) {
    ACTIVE(R.string.group_filter_active),
    ARCHIVED(R.string.group_filter_archived),
}

/** Detail tabs with clean modular structure for future Feature 06 extension. */
enum class GroupDetailTab(@StringRes val labelRes: Int) {
    OVERVIEW(R.string.group_detail_tab_overview),
    SETTLE(R.string.group_detail_tab_settle),
    TIMELINE(R.string.group_detail_tab_timeline),
    MEMBERS(R.string.group_detail_tab_members),
}

enum class TimelineTypeFilter(@StringRes val labelRes: Int) {
    ALL(R.string.group_timeline_filter_all),
    EXPENSE(R.string.group_timeline_filter_expense),
    SETTLEMENT(R.string.group_timeline_filter_settlement),
    REVERT(R.string.group_timeline_filter_revert),
}

@Immutable
data class GroupHubSummary(
    val group: ExpenseGroup,
    val activeExpenseCount: Int,
    val totalSpend: Long,
    val remainingUnsettledDebt: Long,
    val settledRatio: Float,
    val currentUserNetBalance: Long = 0L,
)

@Immutable
data class GroupFormMemberSelection(
    val memberId: Long,
    val displayName: String,
    val avatarColorHex: Long,
    val isCurrentUser: Boolean,
    val isSelected: Boolean,
)

@Immutable
data class GroupFormState(
    val editingGroupId: Long? = null,
    val name: String = "",
    val groupType: GroupType = GroupType.ROOMMATE,
    val description: String = "",
    val defaultSplitMode: SplitMode = SplitMode.EQUAL,
    val memberSelections: List<GroupFormMemberSelection> = emptyList(),
    val newMemberName: String = "",
    val newMemberColorHex: Long = 0xFF0A6847L,
    val newMemberIsCurrentUser: Boolean = false,
    val validationError: String? = null,
    val errorTrigger: Int = 0,
    val isSaving: Boolean = false,
    val hasInteracted: Boolean = false,
) {
    val hasUnsavedChanges: Boolean
        get() = hasInteracted
}

@Immutable
data class ExpenseComposerState(
    val groupId: Long,
    val title: String = "",
    val amountInput: String = "",
    val note: String = "",
    val payerMemberId: Long,
    val splitMode: SplitMode = SplitMode.EQUAL,
    val expenseAtMillis: Long = System.currentTimeMillis(),
    val participantIds: List<Long> = emptyList(),
    val percentageInputs: Map<Long, String> = emptyMap(),
    val fixedInputs: Map<Long, String> = emptyMap(),
    val lineItems: List<LineItemDraftInput> = emptyList(),
    val newItemName: String = "",
    val newItemAmountInput: String = "",
    val newItemAssigneeIds: List<Long> = emptyList(),
    val validation: SplitCalculationResult? = null,
    val submitError: String? = null,
    val errorTrigger: Int = 0,
    val isSaving: Boolean = false,
    val hasInteracted: Boolean = false,
    val isNoteExpanded: Boolean = false,
    val hasExplicitAmount: Boolean = amountInput.isNotEmpty(),
) {
    val hasUnsavedChanges: Boolean
        get() = title.isNotBlank() ||
            amountInput.isNotBlank() ||
            note.isNotBlank() ||
            lineItems.isNotEmpty() ||
            newItemName.isNotBlank() ||
            newItemAmountInput.isNotBlank()
}

@Immutable
data class SettlementConfirmState(
    val groupId: Long,
    val fromMember: GroupMember,
    val toMember: GroupMember,
    val amountInput: String,
    val initialAmountInput: String = amountInput,
    val note: String = "",
    val errorMessage: String? = null,
    val errorTrigger: Int = 0,
    val isSaving: Boolean = false,
    val syncToPersonalLedger: Boolean = false,
) {
    val canSyncToPersonalLedger: Boolean
        get() = fromMember.isCurrentUser != toMember.isCurrentUser
    val hasUnsavedChanges: Boolean
        get() = amountInput != initialAmountInput || note.isNotBlank()
}

@Immutable
data class TimelineDetailState(
    val event: GroupActivityEvent,
    val expense: GroupExpense? = null,
    val settlement: DebtSettlement? = null,
    val isReverted: Boolean = false,
    val canSafeRevert: Boolean = false,
)

@Immutable
data class SafeRevertConfirmState(
    val event: GroupActivityEvent,
    val isReverting: Boolean = false,
    val errorMessage: String? = null,
)

@Immutable
data class ExportSheetState(
    val groupId: Long,
    val selectedFormat: ExportFormat = ExportFormat.PDF,
    val isExporting: Boolean = false,
    val errorMessage: String? = null,
    val errorTrigger: Int = 0,
)

@Immutable
data class AddMemberSheetState(
    val groupId: Long,
    val existingUnlinkedMembers: List<GroupMember> = emptyList(),
    val newMemberName: String = "",
    val newMemberColorHex: Long = 0xFF285F75L,
    val errorMessage: String? = null,
    val errorTrigger: Int = 0,
    val isSaving: Boolean = false,
) {
    val hasUnsavedChanges: Boolean
        get() = newMemberName.isNotBlank()
}

@Immutable
data class RemoveMemberConfirmState(
    val groupId: Long,
    val memberId: Long,
    val displayName: String,
    val blockedUnsettledBalance: Long? = null,
    val isSubmitting: Boolean = false,
    val errorMessage: String? = null,
)

@Immutable
data class DeleteGroupConfirmState(
    val group: ExpenseGroup,
    val remainingUnsettledDebt: Long,
    val isDeleting: Boolean = false,
    val errorMessage: String? = null,
)

@Immutable
data class ArchiveGroupConfirmState(
    val group: ExpenseGroup,
    val targetArchived: Boolean,
    val remainingUnsettledDebt: Long,
    val isSubmitting: Boolean = false,
    val errorMessage: String? = null,
)

@Immutable
data class GroupUiState(
    val isLoading: Boolean = true,
    val loadError: String? = null,
    val currency: CurrencyOption = CurrencyOption.VND,
    val hubFilter: GroupHubFilter = GroupHubFilter.ACTIVE,
    val hubGroups: List<GroupHubSummary> = emptyList(),
    val totalActiveSpend: Long = 0L,
    val unsettledGroupCount: Int = 0,
    val totalUserReceivable: Long = 0L,
    val totalUserPayable: Long = 0L,
    val allMembers: List<GroupMember> = emptyList(),
    val selectedGroupId: Long? = null,
    val selectedTab: GroupDetailTab = GroupDetailTab.OVERVIEW,
    val selectedGroup: ExpenseGroup? = null,
    val activeExpenses: List<GroupExpense> = emptyList(),
    val allExpenses: List<GroupExpense> = emptyList(),
    val revertedSettlementIds: Set<Long> = emptySet(),
    val memberBalances: List<MemberBalanceSummary> = emptyList(),
    val optimizedTransfers: List<SettlementTransfer> = emptyList(),
    val rawDebtPairCount: Int = 0,
    val totalGroupSpend: Long = 0L,
    val totalSettledAmount: Long = 0L,
    val remainingUnsettledDebt: Long = 0L,
    val settlementCompletionRatio: Float = 1f,
    val timelineMemberFilterId: Long? = null,
    val timelineTypeFilter: TimelineTypeFilter = TimelineTypeFilter.ALL,
    val timelineTypeCounts: Map<TimelineTypeFilter, Int> = emptyMap(),
    val filteredTimelineEvents: List<GroupActivityEvent> = emptyList(),
    val groupForm: GroupFormState? = null,
    val addMemberSheet: AddMemberSheetState? = null,
    val expenseComposer: ExpenseComposerState? = null,
    val settlementConfirm: SettlementConfirmState? = null,
    val timelineDetail: TimelineDetailState? = null,
    val safeRevertConfirm: SafeRevertConfirmState? = null,
    val exportSheet: ExportSheetState? = null,
    val deleteConfirm: DeleteGroupConfirmState? = null,
    val archiveConfirm: ArchiveGroupConfirmState? = null,
    val removeMemberConfirm: RemoveMemberConfirmState? = null,
)

sealed interface GroupIntent {
    data object RetryLoad : GroupIntent
    data class SelectHubFilter(val filter: GroupHubFilter) : GroupIntent
    data class OpenGroupDetail(val groupId: Long) : GroupIntent
    data object NavigateBackToHub : GroupIntent
    data class SelectDetailTab(val tab: GroupDetailTab) : GroupIntent

    // Group CRUD & N-N Membership (Feature 19)
    data class OpenCreateGroupForm(val groupId: Long? = null) : GroupIntent
    data object DismissGroupForm : GroupIntent
    data class UpdateGroupName(val value: String) : GroupIntent
    data class UpdateGroupType(val value: GroupType) : GroupIntent
    data class UpdateGroupDescription(val value: String) : GroupIntent
    data class UpdateDefaultSplitMode(val value: SplitMode) : GroupIntent
    data class ToggleFormMember(val memberId: Long) : GroupIntent
    data class UpdateNewMemberName(val value: String) : GroupIntent
    data class UpdateNewMemberColor(val colorHex: Long) : GroupIntent
    data class ToggleNewMemberCurrentUser(val isCurrentUser: Boolean) : GroupIntent
    data object AddInlineNewMemberToForm : GroupIntent
    data object SubmitGroupForm : GroupIntent

    data object OpenAddMemberSheet : GroupIntent
    data object DismissAddMemberSheet : GroupIntent
    data class UpdateAddMemberName(val value: String) : GroupIntent
    data class UpdateAddMemberColor(val colorHex: Long) : GroupIntent
    data class LinkExistingMemberToGroup(val memberId: Long) : GroupIntent
    data object SubmitNewMemberToGroup : GroupIntent
    data class RequestRemoveMember(val memberId: Long) : GroupIntent
    data object DismissRemoveMemberConfirm : GroupIntent
    data object ConfirmRemoveMember : GroupIntent

    data class RequestArchiveGroup(val archive: Boolean) : GroupIntent
    data object DismissArchiveConfirm : GroupIntent
    data object ConfirmArchiveGroup : GroupIntent
    data object RequestDeleteGroup : GroupIntent
    data object DismissDeleteConfirm : GroupIntent
    data object ConfirmDeleteGroup : GroupIntent

    // 4-Mode Expense Composer (Feature 20)
    data object OpenExpenseComposer : GroupIntent
    data object DismissExpenseComposer : GroupIntent
    data class UpdateExpenseTitle(val value: String) : GroupIntent
    data class UpdateExpenseAmount(val value: String) : GroupIntent
    data class ApplyExpenseAmountPreset(val amount: Long) : GroupIntent
    data class UpdateExpenseDate(val epochMillis: Long) : GroupIntent
    data class UpdateExpenseNote(val value: String) : GroupIntent
    data object ToggleExpenseNoteExpanded : GroupIntent
    data class SelectExpensePayer(val memberId: Long) : GroupIntent
    data class SelectExpenseSplitMode(val mode: SplitMode) : GroupIntent
    data class ToggleExpenseParticipant(val memberId: Long) : GroupIntent
    data class UpdatePercentageInput(val memberId: Long, val value: String) : GroupIntent
    data class UpdateFixedAmountInput(val memberId: Long, val value: String) : GroupIntent
    data class UpdateNewLineItemName(val value: String) : GroupIntent
    data class UpdateNewLineItemAmount(val value: String) : GroupIntent
    data class ToggleNewLineItemAssignee(val memberId: Long) : GroupIntent
    data object AddLineItemToComposer : GroupIntent
    data class RemoveLineItemFromComposer(val index: Int) : GroupIntent
    data object SubmitExpenseComposer : GroupIntent

    // Settlement & VietQR Handoff (Feature 21 + Q2)
    data class OpenSettlementConfirm(val transfer: SettlementTransfer) : GroupIntent
    data object DismissSettlementConfirm : GroupIntent
    data class UpdateSettlementAmount(val value: String) : GroupIntent
    data class UpdateSettlementNote(val value: String) : GroupIntent
    data class ToggleSettlementSyncToLedger(val enabled: Boolean) : GroupIntent
    data object SubmitSettlementConfirm : GroupIntent
    data object TriggerVietQrPayment : GroupIntent

    // Timeline & Safe Revert (Feature 24)
    data class SelectTimelineMemberFilter(val memberId: Long?) : GroupIntent
    data class SelectTimelineTypeFilter(val filter: TimelineTypeFilter) : GroupIntent
    data class OpenExpenseDetail(val expenseId: Long) : GroupIntent
    data class OpenTimelineDetail(val event: GroupActivityEvent) : GroupIntent
    data object DismissTimelineDetail : GroupIntent
    data class RequestSafeRevert(val event: GroupActivityEvent) : GroupIntent
    data object DismissSafeRevert : GroupIntent
    data object ConfirmSafeRevert : GroupIntent

    // Offline Export (Feature 23)
    data object OpenExportSheet : GroupIntent
    data object DismissExportSheet : GroupIntent
    data class SelectExportFormat(val format: ExportFormat) : GroupIntent
    data object TriggerExportReport : GroupIntent
}

sealed interface GroupEffect {
    data class ShowMessage(val message: String) : GroupEffect
    data class HapticConfirm(val celebratory: Boolean = false) : GroupEffect
    data class OpenVietQrPayment(val prefill: VietQrPrefillDraft? = null) : GroupEffect
    data class ShareExportFile(
        val file: File,
        val mimeType: String,
        val title: String,
    ) : GroupEffect
}

internal fun GroupActivityType.matchesFilter(filter: TimelineTypeFilter): Boolean = when (filter) {
    TimelineTypeFilter.ALL -> true
    TimelineTypeFilter.EXPENSE -> this == GroupActivityType.EXPENSE
    TimelineTypeFilter.SETTLEMENT -> this == GroupActivityType.SETTLEMENT
    TimelineTypeFilter.REVERT ->
        this == GroupActivityType.REVERT_EXPENSE || this == GroupActivityType.REVERT_SETTLEMENT
}
