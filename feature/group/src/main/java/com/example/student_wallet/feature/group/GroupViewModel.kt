package com.example.student_wallet.feature.group

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.student_wallet.core.domain.export.ReportExporter
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.AmountPolicy
import com.example.student_wallet.core.domain.model.DebtSettlement
import com.example.student_wallet.core.domain.model.DebtSettlementDraft
import com.example.student_wallet.core.domain.model.ExpenseGroup
import com.example.student_wallet.core.domain.model.GroupActivityEvent
import com.example.student_wallet.core.domain.model.GroupActivityType
import com.example.student_wallet.core.domain.model.GroupDeleteResult
import com.example.student_wallet.core.domain.model.GroupDetailSnapshot
import com.example.student_wallet.core.domain.model.GroupExpenseDraft
import com.example.student_wallet.core.domain.model.GroupMember
import com.example.student_wallet.core.domain.model.GroupMemberStatus
import com.example.student_wallet.core.domain.model.GroupType
import com.example.student_wallet.core.domain.model.MemberDraft
import com.example.student_wallet.core.domain.model.MemberRemovalResult
import com.example.student_wallet.core.domain.model.SafeRevertResult
import com.example.student_wallet.core.domain.model.SplitMode
import com.example.student_wallet.core.domain.model.UserSettings
import com.example.student_wallet.core.domain.repository.GroupRepository
import com.example.student_wallet.core.domain.repository.SettingsRepository
import com.example.student_wallet.feature.group.domain.ExpenseSplitCalculator
import com.example.student_wallet.feature.group.domain.GroupSettlementReportBuilder
import com.example.student_wallet.feature.group.domain.GroupBalanceSummaryCalculator
import com.example.student_wallet.feature.group.domain.LineItemDraftInput
import com.example.student_wallet.feature.group.domain.MinCashFlowOptimizer
import com.example.student_wallet.feature.group.domain.SplitCalculationResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(ExperimentalCoroutinesApi::class)
class GroupViewModel(
    private val groupRepository: GroupRepository,
    private val settingsRepository: SettingsRepository,
    private val reportExporter: ReportExporter,
) : ViewModel() {

    private val selectedGroupId = MutableStateFlow<Long?>(null)
    private val _uiState = MutableStateFlow(GroupUiState())
    val uiState: StateFlow<GroupUiState> = _uiState.asStateFlow()

    private val _effects = Channel<GroupEffect>(Channel.BUFFERED)
    val effects: Flow<GroupEffect> = _effects.receiveAsFlow()

    private var latestSnapshot: GroupDetailSnapshot? = null
    private var observeJob: Job? = null
    private val groupSummaryCache = linkedMapOf<Long, GroupHubSummary>()
    private val inlinePendingMembers = linkedMapOf<Long, MemberDraft.New>()
    private var nextPendingMemberId = -1L

    init {
        observeGroupFlows()
    }

    private fun observeGroupFlows() {
        observeJob?.cancel()
        val groupSnapshotsFlow = groupRepository.observeGroups().flatMapLatest { groups ->
            if (groups.isEmpty()) {
                flowOf(emptyList())
            } else {
                combine(groups.map { g -> groupRepository.observeGroupDetail(g.id) }) { snapshots ->
                    groups.mapIndexed { index, group ->
                        summarizeGroup(group, snapshots.getOrNull(index))
                    }
                }
            }
        }

        val selectedDetailFlow = selectedGroupId.flatMapLatest { id ->
            if (id == null) flowOf(null) else groupRepository.observeGroupDetail(id)
        }

        observeJob = viewModelScope.launch {
            combine(
                groupSnapshotsFlow,
                groupRepository.observeAllMembers(),
                selectedDetailFlow,
                settingsRepository.observeSettings().catch { emit(UserSettings()) },
            ) { hubSummaries, allMembers, detailSnapshot, settings ->
                GroupDataBundle(
                    hubSummaries = hubSummaries,
                    allMembers = allMembers,
                    detailSnapshot = detailSnapshot,
                    currency = settings.currency,
                )
            }
                .catch { error ->
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            loadError = error.message ?: "Không thể tải dữ liệu nhóm",
                        )
                    }
                }
                .collect { bundle ->
                    latestSnapshot = bundle.detailSnapshot
                    groupSummaryCache.clear()
                    bundle.hubSummaries.forEach { groupSummaryCache[it.group.id] = it }

                    _uiState.update { current ->
                        runCatching { applyDataBundle(current, bundle) }
                            .getOrElse { error ->
                                current.copy(
                                    isLoading = false,
                                    loadError = error.message ?: "Không thể tải dữ liệu nhóm",
                                )
                            }
                    }
                }
        }
    }

    private fun applyDataBundle(
        current: GroupUiState,
        bundle: GroupDataBundle,
    ): GroupUiState {
        val activeSummaries = bundle.hubSummaries.filter { !it.group.isArchived }
        val totalActiveSpend = activeSummaries.sumOf { it.totalSpend }
        val unsettledCount = activeSummaries.count { it.remainingUnsettledDebt > 0L }
        val totalUserReceivable = activeSummaries
            .filter { it.currentUserNetBalance > 0L }
            .sumOf { it.currentUserNetBalance }
        val totalUserPayable = activeSummaries
            .filter { it.currentUserNetBalance < 0L }
            .sumOf { -it.currentUserNetBalance }

        val snapshot = bundle.detailSnapshot
        if (snapshot == null) {
            return current.copy(
                isLoading = false,
                loadError = null,
                currency = bundle.currency,
                hubGroups = bundle.hubSummaries,
                totalActiveSpend = totalActiveSpend,
                unsettledGroupCount = unsettledCount,
                totalUserReceivable = totalUserReceivable,
                totalUserPayable = totalUserPayable,
                allMembers = bundle.allMembers,
                selectedGroup = null,
                selectedGroupId = if (current.selectedGroupId != null && current.hubGroups.any { it.group.id == current.selectedGroupId }) {
                    current.selectedGroupId
                } else {
                    null
                },
                activeExpenses = emptyList(),
                allExpenses = emptyList(),
                revertedSettlementIds = emptySet(),
                memberBalances = emptyList(),
                optimizedTransfers = emptyList(),
                rawDebtPairCount = 0,
                totalGroupSpend = 0L,
                totalSettledAmount = 0L,
                remainingUnsettledDebt = 0L,
                settlementCompletionRatio = 1f,
                timelineTypeCounts = emptyMap(),
                filteredTimelineEvents = emptyList(),
            )
        }

        val summary = GroupBalanceSummaryCalculator.calculate(snapshot)
        val balances = summary.memberBalances
        val transfers = MinCashFlowOptimizer.optimizeTransfers(balances)
        val activeExpenses = snapshot.expenses.filter { !it.isReverted }
        val revertedSettlementIds = snapshot.settlements.filter { it.isReverted }.map { it.id }.toSet()

        val timelineTypeCounts = computeTimelineTypeCounts(
            events = snapshot.activityEvents,
            memberId = current.timelineMemberFilterId,
        )
        val filteredTimeline = filterEvents(
            events = snapshot.activityEvents,
            memberId = current.timelineMemberFilterId,
            typeFilter = current.timelineTypeFilter,
        )

        return current.copy(
            isLoading = false,
            loadError = null,
            currency = bundle.currency,
            hubGroups = bundle.hubSummaries,
            totalActiveSpend = totalActiveSpend,
            unsettledGroupCount = unsettledCount,
            totalUserReceivable = totalUserReceivable,
            totalUserPayable = totalUserPayable,
            allMembers = bundle.allMembers,
            selectedGroupId = snapshot.group.id,
            selectedGroup = snapshot.group,
            activeExpenses = activeExpenses,
            allExpenses = snapshot.expenses,
            revertedSettlementIds = revertedSettlementIds,
            memberBalances = balances,
            optimizedTransfers = transfers,
            rawDebtPairCount = summary.rawDebtPairCount,
            totalGroupSpend = summary.activeSpend,
            totalSettledAmount = summary.totalSettledAmount,
            remainingUnsettledDebt = summary.remainingUnsettledDebt,
            settlementCompletionRatio = summary.completionRatio,
            timelineTypeCounts = timelineTypeCounts,
            filteredTimelineEvents = filteredTimeline,
        )
    }

    fun onIntent(intent: GroupIntent) {
        when (intent) {
            GroupIntent.RetryLoad -> {
                _uiState.update { it.copy(isLoading = true, loadError = null) }
                observeGroupFlows()
            }
            is GroupIntent.SelectHubFilter -> _uiState.update { it.copy(hubFilter = intent.filter) }
            is GroupIntent.OpenGroupDetail -> {
                selectedGroupId.value = intent.groupId
                _uiState.update {
                    it.copy(
                        selectedGroupId = intent.groupId,
                        selectedTab = GroupDetailTab.OVERVIEW,
                        timelineMemberFilterId = null,
                        timelineTypeFilter = TimelineTypeFilter.ALL,
                    )
                }
            }
            GroupIntent.NavigateBackToHub -> {
                selectedGroupId.value = null
                _uiState.update { it.copy(selectedGroupId = null, selectedGroup = null) }
            }
            is GroupIntent.SelectDetailTab -> _uiState.update { it.copy(selectedTab = intent.tab) }

            is GroupIntent.OpenCreateGroupForm -> openGroupForm(intent.groupId)
            GroupIntent.DismissGroupForm -> {
                if (_uiState.value.groupForm?.isSaving == true) return
                inlinePendingMembers.clear()
                _uiState.update { it.copy(groupForm = null) }
            }
            is GroupIntent.UpdateGroupName -> updateForm { copy(name = intent.value, validationError = null, hasInteracted = true) }
            is GroupIntent.UpdateGroupType -> updateForm { copy(groupType = intent.value, hasInteracted = true) }
            is GroupIntent.UpdateGroupDescription -> updateForm {
                copy(
                    description = intent.value,
                    validationError = if (intent.value.length > MAX_GROUP_TEXT_LENGTH) "Mô tả nhóm tối đa $MAX_GROUP_TEXT_LENGTH ký tự" else null,
                    errorTrigger = if (intent.value.length > MAX_GROUP_TEXT_LENGTH) errorTrigger + 1 else errorTrigger,
                    hasInteracted = true,
                )
            }
            is GroupIntent.UpdateDefaultSplitMode -> updateForm { copy(defaultSplitMode = intent.value, hasInteracted = true) }
            is GroupIntent.ToggleFormMember -> updateForm {
                copy(
                    memberSelections = memberSelections.map { item ->
                        if (item.memberId == intent.memberId) item.copy(isSelected = !item.isSelected) else item
                    },
                    validationError = null,
                    hasInteracted = true,
                )
            }
            is GroupIntent.UpdateNewMemberName -> updateForm { copy(newMemberName = intent.value, validationError = null, hasInteracted = true) }
            is GroupIntent.UpdateNewMemberColor -> updateForm { copy(newMemberColorHex = intent.colorHex, hasInteracted = true) }
            is GroupIntent.ToggleNewMemberCurrentUser -> updateForm { copy(newMemberIsCurrentUser = intent.isCurrentUser, hasInteracted = true) }
            GroupIntent.AddInlineNewMemberToForm -> addInlineMemberToForm()
            GroupIntent.SubmitGroupForm -> submitGroupForm()

            GroupIntent.OpenAddMemberSheet -> openAddMemberSheet()
            GroupIntent.DismissAddMemberSheet -> _uiState.update {
                if (it.addMemberSheet?.isSaving == true) it else it.copy(addMemberSheet = null)
            }
            is GroupIntent.UpdateAddMemberName -> _uiState.update {
                it.copy(addMemberSheet = it.addMemberSheet?.copy(newMemberName = intent.value, errorMessage = null))
            }
            is GroupIntent.UpdateAddMemberColor -> _uiState.update {
                it.copy(addMemberSheet = it.addMemberSheet?.copy(newMemberColorHex = intent.colorHex))
            }
            is GroupIntent.LinkExistingMemberToGroup -> linkExistingMember(intent.memberId)
            GroupIntent.SubmitNewMemberToGroup -> submitNewMemberToGroup()
            is GroupIntent.RequestRemoveMember -> requestRemoveMember(intent.memberId)
            GroupIntent.DismissRemoveMemberConfirm -> _uiState.update {
                if (it.removeMemberConfirm?.isSubmitting == true) it else it.copy(removeMemberConfirm = null)
            }
            GroupIntent.ConfirmRemoveMember -> confirmRemoveMember()

            is GroupIntent.RequestArchiveGroup -> requestArchiveGroup(intent.archive)
            GroupIntent.DismissArchiveConfirm -> _uiState.update {
                if (it.archiveConfirm?.isSubmitting == true) it else it.copy(archiveConfirm = null)
            }
            GroupIntent.ConfirmArchiveGroup -> confirmArchiveGroup()
            GroupIntent.RequestDeleteGroup -> requestDeleteGroup()
            GroupIntent.DismissDeleteConfirm -> _uiState.update {
                if (it.deleteConfirm?.isDeleting == true) it else it.copy(deleteConfirm = null)
            }
            GroupIntent.ConfirmDeleteGroup -> confirmDeleteGroup()

            GroupIntent.OpenExpenseComposer -> openExpenseComposer()
            GroupIntent.DismissExpenseComposer -> _uiState.update {
                if (it.expenseComposer?.isSaving == true) it else it.copy(expenseComposer = null)
            }
            is GroupIntent.UpdateExpenseTitle -> updateComposer { copy(title = intent.value, submitError = null) }
            is GroupIntent.UpdateExpenseAmount -> setExpenseAmount(AmountPolicy.sanitizeDigits(intent.value))
            is GroupIntent.ApplyExpenseAmountPreset -> setExpenseAmount(intent.amount.toString())
            is GroupIntent.UpdateExpenseDate -> updateComposer { copy(expenseAtMillis = intent.epochMillis, submitError = null) }
            is GroupIntent.UpdateExpenseNote -> updateComposer {
                copy(
                    note = intent.value,
                    submitError = if (intent.value.length > MAX_GROUP_TEXT_LENGTH) "Ghi chú khoản chi tối đa $MAX_GROUP_TEXT_LENGTH ký tự" else null,
                    errorTrigger = if (intent.value.length > MAX_GROUP_TEXT_LENGTH) errorTrigger + 1 else errorTrigger,
                    isNoteExpanded = isNoteExpanded || intent.value.isNotBlank(),
                )
            }
            GroupIntent.ToggleExpenseNoteExpanded -> updateComposer {
                copy(isNoteExpanded = !isNoteExpanded)
            }
            is GroupIntent.SelectExpensePayer -> updateComposerAndValidate {
                copy(payerMemberId = intent.memberId, submitError = null)
            }
            is GroupIntent.SelectExpenseSplitMode -> updateComposerAndValidate {
                if (intent.mode == SplitMode.BY_ITEM) {
                    withLineItems(lineItems).copy(splitMode = SplitMode.BY_ITEM)
                } else {
                    copy(
                        splitMode = intent.mode,
                        hasInteracted = hasInteracted || amountInput.isNotBlank() || lineItems.isNotEmpty(),
                        submitError = null,
                    )
                }
            }
            is GroupIntent.ToggleExpenseParticipant -> toggleExpenseParticipant(intent.memberId)
            is GroupIntent.UpdatePercentageInput -> updateComposerAndValidate {
                var hasSeparator = false
                val filtered = buildString {
                    intent.value.forEach { ch ->
                        when {
                            ch.isDigit() -> append(ch)
                            (ch == '.' || ch == ',') && !hasSeparator -> {
                                hasSeparator = true
                                append(ch)
                            }
                        }
                    }
                }
                copy(
                    percentageInputs = percentageInputs + (intent.memberId to filtered),
                    hasInteracted = true,
                    submitError = null,
                )
            }
            is GroupIntent.UpdateFixedAmountInput -> updateComposerAndValidate {
                val digits = AmountPolicy.sanitizeDigits(intent.value)
                copy(
                    fixedInputs = fixedInputs + (intent.memberId to digits),
                    hasInteracted = true,
                    submitError = null,
                )
            }
            is GroupIntent.UpdateNewLineItemName -> updateComposer {
                copy(
                    newItemName = intent.value,
                    submitError = if (intent.value.length > MAX_LINE_ITEM_NAME_LENGTH) "Tên món tối đa $MAX_LINE_ITEM_NAME_LENGTH ký tự" else null,
                    errorTrigger = if (intent.value.length > MAX_LINE_ITEM_NAME_LENGTH) errorTrigger + 1 else errorTrigger,
                )
            }
            is GroupIntent.UpdateNewLineItemAmount -> updateComposer {
                copy(newItemAmountInput = AmountPolicy.sanitizeDigits(intent.value), submitError = null)
            }
            is GroupIntent.ToggleNewLineItemAssignee -> updateComposer {
                val updated = if (intent.memberId in newItemAssigneeIds) {
                    newItemAssigneeIds - intent.memberId
                } else {
                    newItemAssigneeIds + intent.memberId
                }
                copy(newItemAssigneeIds = updated)
            }
            GroupIntent.AddLineItemToComposer -> addLineItemToComposer()
            is GroupIntent.RemoveLineItemFromComposer -> updateComposerAndValidate {
                withLineItems(lineItems.filterIndexed { idx, _ -> idx != intent.index })
            }
            GroupIntent.SubmitExpenseComposer -> submitExpense()

            is GroupIntent.OpenSettlementConfirm -> openSettlementConfirm(intent)
            GroupIntent.DismissSettlementConfirm -> _uiState.update {
                if (it.settlementConfirm?.isSaving == true) it else it.copy(settlementConfirm = null)
            }
            is GroupIntent.UpdateSettlementAmount -> _uiState.update {
                it.copy(
                    settlementConfirm = it.settlementConfirm?.copy(
                        amountInput = AmountPolicy.sanitizeDigits(intent.value),
                        errorMessage = null,
                    ),
                )
            }
            is GroupIntent.UpdateSettlementNote -> _uiState.update {
                val current = it.settlementConfirm ?: return@update it
                it.copy(
                    settlementConfirm = current.copy(
                        note = intent.value,
                        errorMessage = if (intent.value.length > MAX_GROUP_TEXT_LENGTH) "Ghi chú tất toán tối đa $MAX_GROUP_TEXT_LENGTH ký tự" else null,
                        errorTrigger = if (intent.value.length > MAX_GROUP_TEXT_LENGTH) current.errorTrigger + 1 else current.errorTrigger,
                    ),
                )
            }
            GroupIntent.SubmitSettlementConfirm -> submitSettlement()
            GroupIntent.TriggerVietQrPayment -> emitEffect(GroupEffect.OpenVietQrPayment)

            is GroupIntent.SelectTimelineMemberFilter -> {
                _uiState.update { current ->
                    val events = latestSnapshot?.activityEvents.orEmpty()
                    current.copy(
                        timelineMemberFilterId = intent.memberId,
                        timelineTypeCounts = computeTimelineTypeCounts(events, intent.memberId),
                        filteredTimelineEvents = filterEvents(events, intent.memberId, current.timelineTypeFilter),
                    )
                }
            }
            is GroupIntent.SelectTimelineTypeFilter -> {
                _uiState.update { current ->
                    val events = latestSnapshot?.activityEvents.orEmpty()
                    current.copy(
                        timelineTypeFilter = intent.filter,
                        filteredTimelineEvents = filterEvents(events, current.timelineMemberFilterId, intent.filter),
                    )
                }
            }
            is GroupIntent.OpenExpenseDetail -> openExpenseDetail(intent.expenseId)
            is GroupIntent.OpenTimelineDetail -> openTimelineDetail(intent.event)
            GroupIntent.DismissTimelineDetail -> _uiState.update { it.copy(timelineDetail = null) }
            is GroupIntent.RequestSafeRevert -> _uiState.update {
                it.copy(safeRevertConfirm = SafeRevertConfirmState(event = intent.event))
            }
            GroupIntent.DismissSafeRevert -> _uiState.update {
                if (it.safeRevertConfirm?.isReverting == true) it else it.copy(safeRevertConfirm = null)
            }
            GroupIntent.ConfirmSafeRevert -> confirmSafeRevert()

            GroupIntent.OpenExportSheet -> {
                val group = _uiState.value.selectedGroup ?: return
                _uiState.update {
                    it.copy(exportSheet = ExportSheetState(groupId = group.id))
                }
            }
            GroupIntent.DismissExportSheet -> _uiState.update {
                if (it.exportSheet?.isExporting == true) it else it.copy(exportSheet = null)
            }
            is GroupIntent.SelectExportFormat -> _uiState.update {
                it.copy(exportSheet = it.exportSheet?.copy(selectedFormat = intent.format, errorMessage = null))
            }
            GroupIntent.TriggerExportReport -> triggerExportReport()
        }
    }

    private fun openGroupForm(groupId: Long?) {
        inlinePendingMembers.clear()
        val existingGroup = groupId?.let { id -> _uiState.value.hubGroups.firstOrNull { it.group.id == id }?.group }
        val existingMembers = _uiState.value.allMembers
        val selections = existingMembers.map { member ->
            GroupFormMemberSelection(
                memberId = member.id,
                displayName = member.displayName,
                avatarColorHex = member.avatarColorHex,
                isCurrentUser = member.isCurrentUser,
                isSelected = existingGroup == null && member.isCurrentUser,
            )
        }
        _uiState.update {
            it.copy(
                groupForm = GroupFormState(
                    editingGroupId = existingGroup?.id,
                    name = existingGroup?.name.orEmpty(),
                    groupType = existingGroup?.groupType ?: GroupType.ROOMMATE,
                    description = existingGroup?.description.orEmpty(),
                    defaultSplitMode = existingGroup?.defaultSplitMode ?: SplitMode.EQUAL,
                    memberSelections = selections,
                    newMemberColorHex = AVATAR_PALETTE[existingMembers.size % AVATAR_PALETTE.size],
                ),
            )
        }
    }

    private fun addInlineMemberToForm() {
        val form = _uiState.value.groupForm ?: return
        val name = form.newMemberName.trim()
        if (name.isEmpty()) {
            updateForm { copy(validationError = "Nhập tên thành viên trước khi thêm", errorTrigger = errorTrigger + 1) }
            return
        }
        if (name.length > 40) {
            updateForm { copy(validationError = "Tên thành viên tối đa 40 ký tự", errorTrigger = errorTrigger + 1) }
            return
        }
        val duplicate = form.memberSelections.any { it.displayName.equals(name, ignoreCase = true) }
        if (duplicate) {
            updateForm { copy(validationError = "Thành viên \"$name\" đã có trong danh sách", errorTrigger = errorTrigger + 1) }
            return
        }

        val tempId = nextPendingMemberId--
        val draft = MemberDraft.New(
            displayName = name,
            avatarColorHex = form.newMemberColorHex,
            isCurrentUser = form.newMemberIsCurrentUser,
        )
        inlinePendingMembers[tempId] = draft
        val addedSelection = GroupFormMemberSelection(
            memberId = tempId,
            displayName = name,
            avatarColorHex = form.newMemberColorHex,
            isCurrentUser = form.newMemberIsCurrentUser,
            isSelected = true,
        )
        val nextColor = AVATAR_PALETTE[(form.memberSelections.size + 1) % AVATAR_PALETTE.size]
        updateForm {
            copy(
                memberSelections = memberSelections + addedSelection,
                newMemberName = "",
                newMemberColorHex = nextColor,
                newMemberIsCurrentUser = false,
                validationError = null,
            )
        }
    }

    private fun submitGroupForm() {
        val form = _uiState.value.groupForm ?: return
        if (form.isSaving) return
        val trimmedName = form.name.trim()
        if (trimmedName.isEmpty()) {
            updateForm { copy(validationError = "Tên nhóm không được để trống", errorTrigger = errorTrigger + 1) }
            return
        }
        if (trimmedName.length > 60) {
            updateForm { copy(validationError = "Tên nhóm tối đa 60 ký tự", errorTrigger = errorTrigger + 1) }
            return
        }
        if (form.description.length > MAX_GROUP_TEXT_LENGTH) {
            updateForm {
                copy(
                    validationError = "Mô tả nhóm tối đa $MAX_GROUP_TEXT_LENGTH ký tự",
                    errorTrigger = errorTrigger + 1,
                )
            }
            return
        }
        val editingId = form.editingGroupId
        if (editingId == null && form.memberSelections.none { it.isSelected }) {
            updateForm { copy(validationError = "Chọn hoặc thêm ít nhất 1 thành viên", errorTrigger = errorTrigger + 1) }
            return
        }

        updateForm { copy(isSaving = true, validationError = null) }
        viewModelScope.launch {
            try {
                if (editingId == null) {
                    val drafts = form.memberSelections
                        .filter { it.isSelected }
                        .map { sel ->
                            if (sel.memberId > 0L) {
                                MemberDraft.Existing(sel.memberId)
                            } else {
                                inlinePendingMembers.getValue(sel.memberId)
                            }
                        }
                    val result = groupRepository.createGroup(
                        name = trimmedName,
                        groupType = form.groupType,
                        description = form.description,
                        defaultSplitMode = form.defaultSplitMode,
                        members = drafts,
                    )
                    result.onSuccess { createdId ->
                        inlinePendingMembers.clear()
                        selectedGroupId.value = createdId
                        _uiState.update {
                            it.copy(
                                groupForm = null,
                                selectedGroupId = createdId,
                                selectedTab = GroupDetailTab.OVERVIEW,
                            )
                        }
                        emitEffect(GroupEffect.ShowMessage("Đã tạo nhóm \"$trimmedName\""))
                    }.onFailure { err ->
                        updateForm {
                            copy(
                                isSaving = false,
                                validationError = err.message ?: "Không thể tạo nhóm",
                                errorTrigger = errorTrigger + 1,
                            )
                        }
                    }
                } else {
                    val result = groupRepository.updateGroup(
                        groupId = editingId,
                        name = trimmedName,
                        groupType = form.groupType,
                        description = form.description,
                        defaultSplitMode = form.defaultSplitMode,
                    )
                    result.onSuccess {
                        _uiState.update { it.copy(groupForm = null) }
                        emitEffect(GroupEffect.ShowMessage("Đã cập nhật thông tin nhóm"))
                    }.onFailure { err ->
                        updateForm {
                            copy(
                                isSaving = false,
                                validationError = err.message ?: "Không thể cập nhật nhóm",
                                errorTrigger = errorTrigger + 1,
                            )
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                updateForm {
                    copy(
                        isSaving = false,
                        validationError = e.message ?: "Lỗi lưu nhóm",
                        errorTrigger = errorTrigger + 1,
                    )
                }
            }
        }
    }

    private fun openAddMemberSheet() {
        val group = _uiState.value.selectedGroup ?: return
        if (group.isArchived) {
            emitEffect(GroupEffect.ShowMessage("Nhóm đang lưu trữ. Hãy khôi phục để thêm thành viên."))
            return
        }
        val activeMemberIds = group.members
            .filter { it.status == GroupMemberStatus.ACTIVE }
            .map { it.member.id }
            .toSet()
        val unlinked = _uiState.value.allMembers.filter { it.id !in activeMemberIds }
        _uiState.update {
            it.copy(
                addMemberSheet = AddMemberSheetState(
                    groupId = group.id,
                    existingUnlinkedMembers = unlinked,
                    newMemberColorHex = AVATAR_PALETTE[(group.members.size) % AVATAR_PALETTE.size],
                ),
            )
        }
    }

    private fun linkExistingMember(memberId: Long) {
        val sheet = _uiState.value.addMemberSheet ?: return
        if (sheet.isSaving) return
        val linkedName = sheet.existingUnlinkedMembers.firstOrNull { it.id == memberId }?.displayName
        _uiState.update { it.copy(addMemberSheet = sheet.copy(isSaving = true, errorMessage = null)) }
        viewModelScope.launch {
            groupRepository.addMemberToGroup(sheet.groupId, MemberDraft.Existing(memberId))
                .onSuccess {
                    _uiState.update { it.copy(addMemberSheet = null) }
                    val message = if (linkedName != null) {
                        "Đã thêm \"$linkedName\" vào nhóm"
                    } else {
                        "Đã thêm thành viên vào nhóm"
                    }
                    emitEffect(GroupEffect.ShowMessage(message))
                }
                .onFailure { err ->
                    _uiState.update {
                        val current = it.addMemberSheet ?: sheet
                        it.copy(
                            addMemberSheet = current.copy(
                                isSaving = false,
                                errorMessage = err.message ?: "Không thể thêm thành viên",
                                errorTrigger = current.errorTrigger + 1,
                            ),
                        )
                    }
                }
        }
    }

    private fun submitNewMemberToGroup() {
        val sheet = _uiState.value.addMemberSheet ?: return
        if (sheet.isSaving) return
        val name = sheet.newMemberName.trim()
        if (name.isEmpty()) {
            _uiState.update {
                it.copy(
                    addMemberSheet = sheet.copy(
                        errorMessage = "Nhập tên thành viên trước khi thêm",
                        errorTrigger = sheet.errorTrigger + 1,
                    ),
                )
            }
            return
        }
        if (name.length > 40) {
            _uiState.update {
                it.copy(
                    addMemberSheet = sheet.copy(
                        errorMessage = "Tên thành viên tối đa 40 ký tự",
                        errorTrigger = sheet.errorTrigger + 1,
                    ),
                )
            }
            return
        }
        _uiState.update { it.copy(addMemberSheet = sheet.copy(isSaving = true, errorMessage = null)) }
        viewModelScope.launch {
            groupRepository.addMemberToGroup(
                groupId = sheet.groupId,
                member = MemberDraft.New(
                    displayName = name,
                    avatarColorHex = sheet.newMemberColorHex,
                ),
            ).onSuccess {
                _uiState.update { it.copy(addMemberSheet = null) }
                emitEffect(GroupEffect.ShowMessage("Đã thêm \"$name\" vào nhóm"))
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        addMemberSheet = sheet.copy(
                            isSaving = false,
                            errorMessage = err.message ?: "Không thể thêm thành viên",
                            errorTrigger = sheet.errorTrigger + 1,
                        ),
                    )
                }
            }
        }
    }

    private fun requestRemoveMember(memberId: Long) {
        val group = _uiState.value.selectedGroup ?: return
        val member = group.members.firstOrNull { it.member.id == memberId }?.member ?: run {
            emitEffect(GroupEffect.ShowMessage("Không tìm thấy thành viên trong nhóm"))
            return
        }
        val displayName = member.displayName.trim()
        if (displayName.isBlank()) {
            emitEffect(GroupEffect.ShowMessage("Không thể xác định thành viên cần gỡ"))
            return
        }
        val netBalance = _uiState.value.memberBalances
            .firstOrNull { it.member.id == memberId }
            ?.netBalance ?: 0L
        _uiState.update {
            it.copy(
                removeMemberConfirm = RemoveMemberConfirmState(
                    groupId = group.id,
                    memberId = memberId,
                    displayName = displayName,
                    blockedUnsettledBalance = netBalance.takeIf { balance -> balance != 0L },
                ),
            )
        }
    }

    private fun confirmRemoveMember() {
        val confirmation = _uiState.value.removeMemberConfirm ?: return
        if (confirmation.isSubmitting || confirmation.blockedUnsettledBalance != null) return
        val group = _uiState.value.selectedGroup
        if (group == null || group.id != confirmation.groupId) {
            _uiState.update { it.copy(removeMemberConfirm = null) }
            return
        }
        _uiState.update {
            it.copy(removeMemberConfirm = confirmation.copy(isSubmitting = true, errorMessage = null))
        }
        viewModelScope.launch {
            val result = try {
                groupRepository.removeMemberFromGroup(group.id, confirmation.memberId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                _uiState.update {
                    it.copy(
                        removeMemberConfirm = confirmation.copy(
                            isSubmitting = false,
                            errorMessage = error.message ?: "Không thể xử lý yêu cầu gỡ thành viên",
                        ),
                    )
                }
                return@launch
            }

            when (result) {
                MemberRemovalResult.Removed -> {
                    _uiState.update { it.copy(removeMemberConfirm = null) }
                    emitEffect(GroupEffect.ShowMessage("Đã gỡ \"${confirmation.displayName}\" khỏi nhóm"))
                }
                MemberRemovalResult.MarkedFormer -> {
                    _uiState.update { it.copy(removeMemberConfirm = null) }
                    emitEffect(
                        GroupEffect.ShowMessage(
                            "Đã chuyển \"${confirmation.displayName}\" sang Thành viên cũ để giữ lịch sử chi tiêu",
                        ),
                    )
                }
                is MemberRemovalResult.BlockedUnsettledBalance -> {
                    val formatted = MoneyFormatter.formatNonBreaking(
                        kotlin.math.abs(result.netBalance),
                        _uiState.value.currency,
                    )
                    val directionMessage = if (result.netBalance > 0L) {
                        "${confirmation.displayName} vẫn đang được nhận $formatted. Hãy tất toán xong trước khi gỡ."
                    } else {
                        "${confirmation.displayName} vẫn đang cần trả $formatted. Hãy tất toán xong trước khi gỡ."
                    }
                    _uiState.update {
                        it.copy(
                            removeMemberConfirm = confirmation.copy(
                                blockedUnsettledBalance = result.netBalance,
                                isSubmitting = false,
                                errorMessage = directionMessage,
                            ),
                        )
                    }
                }
                MemberRemovalResult.BlockedLastAdmin -> {
                    _uiState.update {
                        it.copy(
                            removeMemberConfirm = confirmation.copy(
                                isSubmitting = false,
                                errorMessage = "Nhóm cần giữ lại ít nhất 1 thành viên đang hoạt động",
                            ),
                        )
                    }
                }
                MemberRemovalResult.GroupArchived -> {
                    _uiState.update {
                        it.copy(
                            removeMemberConfirm = confirmation.copy(
                                isSubmitting = false,
                                errorMessage = "Nhóm đang lưu trữ. Hãy khôi phục để gỡ thành viên.",
                            ),
                        )
                    }
                }
                MemberRemovalResult.NotFound -> {
                    _uiState.update {
                        it.copy(
                            removeMemberConfirm = confirmation.copy(
                                isSubmitting = false,
                                errorMessage = "Không tìm thấy thành viên trong nhóm",
                            ),
                        )
                    }
                }
            }
        }
    }

    private fun requestArchiveGroup(archive: Boolean) {
        val group = _uiState.value.selectedGroup ?: return
        _uiState.update {
            it.copy(
                archiveConfirm = ArchiveGroupConfirmState(
                    group = group,
                    targetArchived = archive,
                    remainingUnsettledDebt = it.remainingUnsettledDebt,
                ),
            )
        }
    }

    private fun confirmArchiveGroup() {
        val dialog = _uiState.value.archiveConfirm ?: return
        if (dialog.isSubmitting) return
        _uiState.update { it.copy(archiveConfirm = dialog.copy(isSubmitting = true, errorMessage = null)) }
        viewModelScope.launch {
            groupRepository.setGroupArchived(dialog.group.id, dialog.targetArchived)
                .onSuccess {
                    _uiState.update { it.copy(archiveConfirm = null) }
                    emitEffect(
                        GroupEffect.ShowMessage(
                            if (dialog.targetArchived) "Đã lưu trữ nhóm (chỉ đọc)" else "Đã khôi phục nhóm",
                        ),
                    )
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            archiveConfirm = dialog.copy(
                                isSubmitting = false,
                                errorMessage = err.message ?: "Không thể thay đổi trạng thái lưu trữ",
                            ),
                        )
                    }
                }
        }
    }

    private fun requestDeleteGroup() {
        val group = _uiState.value.selectedGroup ?: return
        val remaining = _uiState.value.remainingUnsettledDebt
        if (remaining > 0L) {
            val formatted = MoneyFormatter.formatNonBreaking(remaining, _uiState.value.currency)
            emitEffect(
                GroupEffect.ShowMessage(
                    "Nhóm còn $formatted chưa tất toán nên chưa thể xóa. Bạn có thể Lưu trữ nhóm để giữ lại lịch sử.",
                ),
            )
            return
        }
        _uiState.update {
            it.copy(
                deleteConfirm = DeleteGroupConfirmState(
                    group = group,
                    remainingUnsettledDebt = remaining,
                ),
            )
        }
    }

    private fun confirmDeleteGroup() {
        val dialog = _uiState.value.deleteConfirm ?: return
        if (dialog.isDeleting) return
        _uiState.update { it.copy(deleteConfirm = dialog.copy(isDeleting = true)) }
        viewModelScope.launch {
            when (val result = groupRepository.deleteGroupIfSettled(dialog.group.id)) {
                GroupDeleteResult.Deleted -> {
                    selectedGroupId.value = null
                    _uiState.update {
                        it.copy(
                            deleteConfirm = null,
                            selectedGroupId = null,
                            selectedGroup = null,
                        )
                    }
                    emitEffect(GroupEffect.ShowMessage("Đã xóa nhóm \"${dialog.group.name}\""))
                }
                is GroupDeleteResult.BlockedUnsettledDebt -> {
                    val formatted = MoneyFormatter.formatNonBreaking(result.remainingUnsettled, _uiState.value.currency)
                    _uiState.update {
                        it.copy(
                            deleteConfirm = dialog.copy(
                                isDeleting = false,
                                errorMessage = "Nhóm vẫn còn $formatted chưa tất toán. Hãy tất toán hết hoặc Lưu trữ nhóm thay thế.",
                            ),
                        )
                    }
                }
                GroupDeleteResult.NotFound -> {
                    _uiState.update { it.copy(deleteConfirm = null) }
                }
            }
        }
    }

    private fun openExpenseComposer() {
        val group = _uiState.value.selectedGroup ?: return
        if (group.isArchived) {
            emitEffect(GroupEffect.ShowMessage("Nhóm đang lưu trữ. Hãy khôi phục để thêm khoản chi mới."))
            return
        }
        val activeMembers = group.members
            .filter { it.status == GroupMemberStatus.ACTIVE }
            .map { it.member }
        if (activeMembers.isEmpty()) {
            emitEffect(GroupEffect.ShowMessage("Nhóm chưa có thành viên. Hãy thêm thành viên trước khi ghi chi tiêu."))
            return
        }
        val defaultPayer = activeMembers.firstOrNull { it.isCurrentUser }?.id ?: activeMembers.first().id
        val participantIds = activeMembers.map { it.id }
        val evenPct = if (participantIds.isNotEmpty()) 100.0 / participantIds.size else 0.0
        val defaultPctMap = participantIds.associateWith { idx ->
            if (idx == participantIds.first()) {
                val others = (participantIds.size - 1) * ((evenPct * 100).roundToInt() / 100.0)
                formatPctInput(100.0 - others)
            } else {
                formatPctInput((evenPct * 100).roundToInt() / 100.0)
            }
        }

        val draft = ExpenseComposerState(
            groupId = group.id,
            payerMemberId = defaultPayer,
            splitMode = group.defaultSplitMode,
            participantIds = participantIds,
            percentageInputs = defaultPctMap,
            fixedInputs = participantIds.associateWith { "" },
            newItemAssigneeIds = participantIds,
        )
        _uiState.update {
            it.copy(expenseComposer = draft.copy(validation = evaluateComposerSplit(draft)))
        }
    }

    private fun toggleExpenseParticipant(memberId: Long) {
        updateComposerAndValidate {
            val activeMembers = _uiState.value.selectedGroup?.members
                ?.filter { it.status == GroupMemberStatus.ACTIVE }
                ?.map { it.member.id }
                .orEmpty()
            val nextSet = if (memberId in participantIds) {
                participantIds - memberId
            } else {
                activeMembers.filter { it == memberId || it in participantIds }
            }
            copy(
                participantIds = nextSet,
                hasInteracted = hasInteracted || amountInput.isNotBlank(),
                submitError = null,
            )
        }
    }

    private fun setExpenseAmount(amount: String) {
        updateComposerAndValidate {
            copy(
                amountInput = amount,
                hasExplicitAmount = amount.isNotEmpty(),
                hasInteracted = true,
                submitError = null,
            )
        }
    }

    private fun ExpenseComposerState.withLineItems(items: List<LineItemDraftInput>) = copy(
        lineItems = items,
        hasExplicitAmount = false,
        amountInput = if (items.isEmpty()) "" else items.sumOf { it.itemAmount }.toString(),
        submitError = null,
    )

    private fun addLineItemToComposer() {
        val composer = _uiState.value.expenseComposer ?: return
        val itemName = composer.newItemName.trim()
        val itemAmount = AmountPolicy.parsePositive(composer.newItemAmountInput)
        if (itemName.isEmpty()) {
            updateComposer { copy(submitError = "Nhập tên món", errorTrigger = errorTrigger + 1) }
            return
        }
        if (itemName.length > MAX_LINE_ITEM_NAME_LENGTH) {
            updateComposer {
                copy(
                    submitError = "Tên món tối đa $MAX_LINE_ITEM_NAME_LENGTH ký tự",
                    errorTrigger = errorTrigger + 1,
                )
            }
            return
        }
        if (itemAmount == null) {
            val maxLabel = MoneyFormatter.formatNonBreaking(ExpenseSplitCalculator.MAX_AMOUNT, _uiState.value.currency)
            updateComposer { copy(submitError = "Giá món phải lớn hơn 0 và không quá $maxLabel", errorTrigger = errorTrigger + 1) }
            return
        }
        if (composer.newItemAssigneeIds.isEmpty()) {
            updateComposer { copy(submitError = "Chọn ít nhất 1 người cho món này", errorTrigger = errorTrigger + 1) }
            return
        }
        val item = LineItemDraftInput(
            itemName = itemName,
            itemAmount = itemAmount,
            assignedMemberIds = composer.newItemAssigneeIds,
        )
        updateComposerAndValidate {
            withLineItems(lineItems + item).copy(
                newItemName = "",
                newItemAmountInput = "",
                hasInteracted = true,
            )
        }
    }

    private fun submitExpense() {
        val composer = _uiState.value.expenseComposer ?: return
        if (composer.isSaving) return
        val title = composer.title.trim()
        if (title.isEmpty()) {
            updateComposer { copy(hasInteracted = true, submitError = "Nhập tiêu đề khoản chi", errorTrigger = errorTrigger + 1) }
            return
        }
        if (title.length > 80) {
            updateComposer { copy(hasInteracted = true, submitError = "Tiêu đề khoản chi tối đa 80 ký tự", errorTrigger = errorTrigger + 1) }
            return
        }
        if (composer.note.length > MAX_GROUP_TEXT_LENGTH) {
            updateComposer {
                copy(
                    hasInteracted = true,
                    submitError = "Ghi chú khoản chi tối đa $MAX_GROUP_TEXT_LENGTH ký tự",
                    errorTrigger = errorTrigger + 1,
                )
            }
            return
        }
        if (composer.lineItems.any { it.itemName.length > MAX_LINE_ITEM_NAME_LENGTH }) {
            updateComposer {
                copy(
                    hasInteracted = true,
                    submitError = "Tên món tối đa $MAX_LINE_ITEM_NAME_LENGTH ký tự",
                    errorTrigger = errorTrigger + 1,
                )
            }
            return
        }
        val totalAmount = composer.amountInput.toLongOrNull() ?: 0L
        if (totalAmount !in ExpenseSplitCalculator.MIN_AMOUNT..ExpenseSplitCalculator.MAX_AMOUNT) {
            val currency = _uiState.value.currency
            val minLabel = MoneyFormatter.formatNonBreaking(ExpenseSplitCalculator.MIN_AMOUNT, currency)
            val maxLabel = MoneyFormatter.formatNonBreaking(ExpenseSplitCalculator.MAX_AMOUNT, currency)
            updateComposer { copy(hasInteracted = true, submitError = "Số tiền phải từ $minLabel đến $maxLabel", errorTrigger = errorTrigger + 1) }
            return
        }
        val validation = evaluateComposerSplit(composer)
        if (validation !is SplitCalculationResult.Valid) {
            val reason = (validation as SplitCalculationResult.Invalid).reason
            updateComposer { copy(hasInteracted = true, validation = validation, submitError = reason, errorTrigger = errorTrigger + 1) }
            return
        }

        updateComposer { copy(isSaving = true, submitError = null) }
        viewModelScope.launch {
            groupRepository.recordExpense(
                GroupExpenseDraft(
                    groupId = composer.groupId,
                    title = title,
                    payerMemberId = composer.payerMemberId,
                    totalAmount = totalAmount,
                    splitMode = composer.splitMode,
                    note = composer.note,
                    expenseAtMillis = composer.expenseAtMillis,
                    shares = validation.shares,
                    items = validation.items,
                ),
            ).onSuccess {
                _uiState.update { it.copy(expenseComposer = null) }
                emitEffect(GroupEffect.HapticConfirm(celebratory = false))
                emitEffect(
                    GroupEffect.ShowMessage(
                        "Đã lưu \"$title\" (${MoneyFormatter.formatNonBreaking(totalAmount, _uiState.value.currency)})",
                    ),
                )
            }.onFailure { err ->
                updateComposer {
                    copy(
                        isSaving = false,
                        submitError = err.message ?: "Không thể lưu khoản chi",
                        errorTrigger = errorTrigger + 1,
                    )
                }
            }
        }
    }

    private fun activeComposerMemberIds(composer: ExpenseComposerState): List<Long> {
        val activeIds = _uiState.value.selectedGroup?.members
            ?.filter { it.status == GroupMemberStatus.ACTIVE }
            ?.map { it.member.id }
            .orEmpty()
        return if (activeIds.isNotEmpty()) activeIds else composer.participantIds
    }

    private fun evaluateComposerSplit(composer: ExpenseComposerState): SplitCalculationResult {
        val total = composer.amountInput.toLongOrNull() ?: 0L
        val currency = _uiState.value.currency
        return when (composer.splitMode) {
            SplitMode.EQUAL -> ExpenseSplitCalculator.calculateEqual(
                totalAmount = total,
                payerMemberId = composer.payerMemberId,
                participantIds = composer.participantIds,
                currency = currency,
            )
            SplitMode.PERCENTAGE -> {
                val memberIds = activeComposerMemberIds(composer)
                val bpsEntries = memberIds.map { id ->
                    val raw = composer.percentageInputs[id].orEmpty().replace(',', '.').toDoubleOrNull() ?: 0.0
                    id to (raw * 100.0).roundToInt()
                }
                ExpenseSplitCalculator.calculatePercentage(
                    totalAmount = total,
                    payerMemberId = composer.payerMemberId,
                    percentageBpsByMember = bpsEntries,
                    currency = currency,
                )
            }
            SplitMode.FIXED -> {
                val memberIds = activeComposerMemberIds(composer)
                val fixedEntries = memberIds.map { id ->
                    id to (composer.fixedInputs[id]?.toLongOrNull() ?: 0L)
                }
                ExpenseSplitCalculator.calculateFixed(
                    totalAmount = total,
                    fixedAmountsByMember = fixedEntries,
                    currency = currency,
                )
            }
            SplitMode.BY_ITEM -> ExpenseSplitCalculator.calculateByItem(
                totalAmount = total,
                payerMemberId = composer.payerMemberId,
                items = composer.lineItems,
                participantOrder = activeComposerMemberIds(composer),
                currency = currency,
            )
        }
    }

    private fun openSettlementConfirm(intent: GroupIntent.OpenSettlementConfirm) {
        val group = _uiState.value.selectedGroup ?: return
        if (group.isArchived) {
            emitEffect(GroupEffect.ShowMessage("Nhóm đang lưu trữ. Hãy khôi phục để tất toán."))
            return
        }
        _uiState.update {
            it.copy(
                settlementConfirm = SettlementConfirmState(
                    groupId = group.id,
                    fromMember = intent.transfer.fromMember,
                    toMember = intent.transfer.toMember,
                    amountInput = intent.transfer.amount.toString(),
                ),
            )
        }
    }

    private fun submitSettlement() {
        val confirm = _uiState.value.settlementConfirm ?: return
        if (confirm.isSaving) return
        if (confirm.note.length > MAX_GROUP_TEXT_LENGTH) {
            _uiState.update {
                it.copy(
                    settlementConfirm = confirm.copy(
                        errorMessage = "Ghi chú tất toán tối đa $MAX_GROUP_TEXT_LENGTH ký tự",
                        errorTrigger = confirm.errorTrigger + 1,
                    ),
                )
            }
            return
        }
        val amount = AmountPolicy.parsePositive(confirm.amountInput)
        if (amount == null) {
            val currency = _uiState.value.currency
            val minLabel = MoneyFormatter.formatNonBreaking(ExpenseSplitCalculator.MIN_AMOUNT, currency)
            val maxLabel = MoneyFormatter.formatNonBreaking(ExpenseSplitCalculator.MAX_AMOUNT, currency)
            _uiState.update {
                it.copy(
                    settlementConfirm = confirm.copy(
                        errorMessage = "Số tiền tất toán phải từ $minLabel đến $maxLabel",
                        errorTrigger = confirm.errorTrigger + 1,
                    ),
                )
            }
            return
        }
        _uiState.update { it.copy(settlementConfirm = confirm.copy(isSaving = true, errorMessage = null)) }
        viewModelScope.launch {
            groupRepository.recordSettlement(
                DebtSettlementDraft(
                    groupId = confirm.groupId,
                    fromMemberId = confirm.fromMember.id,
                    toMemberId = confirm.toMember.id,
                    amount = amount,
                    note = confirm.note,
                ),
            ).onSuccess { settlementId ->
                val snapshot = latestSnapshot
                val reachedZeroDebt = if (snapshot != null) {
                    val recorded = DebtSettlement(
                        id = settlementId,
                        groupId = confirm.groupId,
                        fromMemberId = confirm.fromMember.id,
                        toMemberId = confirm.toMember.id,
                        amount = amount,
                        note = confirm.note,
                        settledAtMillis = System.currentTimeMillis(),
                    )
                    MinCashFlowOptimizer.computeBalances(
                        members = snapshot.group.members.map { it.member },
                        expenses = snapshot.expenses,
                        settlements = snapshot.settlements + recorded,
                    ).all { it.netBalance == 0L }
                } else {
                    (_uiState.value.remainingUnsettledDebt - amount) <= 0L
                }
                _uiState.update { it.copy(settlementConfirm = null) }
                emitEffect(GroupEffect.HapticConfirm(celebratory = reachedZeroDebt))
                emitEffect(
                    GroupEffect.ShowMessage(
                        "Đã ghi nhận ${confirm.fromMember.displayName} trả ${confirm.toMember.displayName} (${MoneyFormatter.formatNonBreaking(amount, _uiState.value.currency)})",
                    ),
                )
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        settlementConfirm = confirm.copy(
                            isSaving = false,
                            errorMessage = err.message ?: "Không thể ghi nhận tất toán",
                            errorTrigger = confirm.errorTrigger + 1,
                        ),
                    )
                }
            }
        }
    }

    private fun openTimelineDetail(event: GroupActivityEvent) {
        val snapshot = latestSnapshot ?: return
        val isArchived = snapshot.group.isArchived
        when (event.eventType) {
            GroupActivityType.EXPENSE -> {
                val expense = snapshot.expenses.firstOrNull { it.id == event.referenceId }
                if (expense == null) {
                    emitEffect(GroupEffect.ShowMessage("Không tìm thấy chi tiết khoản chi này"))
                    return
                }
                val reverted = expense?.isReverted ?: true
                _uiState.update {
                    it.copy(
                        timelineDetail = TimelineDetailState(
                            event = event,
                            expense = expense,
                            isReverted = reverted,
                            canSafeRevert = !reverted && !isArchived,
                        ),
                    )
                }
            }
            GroupActivityType.SETTLEMENT -> {
                val settlement = snapshot.settlements.firstOrNull { it.id == event.referenceId }
                val reverted = settlement?.isReverted ?: true
                _uiState.update {
                    it.copy(
                        timelineDetail = TimelineDetailState(
                            event = event,
                            expense = null,
                            settlement = settlement,
                            isReverted = reverted,
                            canSafeRevert = !reverted && !isArchived,
                        ),
                    )
                }
            }
            GroupActivityType.REVERT_EXPENSE, GroupActivityType.REVERT_SETTLEMENT -> {
                _uiState.update {
                    it.copy(
                        timelineDetail = TimelineDetailState(
                            event = event,
                            expense = null,
                            isReverted = true,
                            canSafeRevert = false,
                        ),
                    )
                }
            }
        }
    }

    private fun openExpenseDetail(expenseId: Long) {
        val event = latestSnapshot?.activityEvents?.firstOrNull {
            it.eventType == GroupActivityType.EXPENSE && it.referenceId == expenseId
        }
        if (event == null) {
            emitEffect(GroupEffect.ShowMessage("Không tìm thấy chi tiết khoản chi này"))
            return
        }
        openTimelineDetail(event)
    }

    private fun confirmSafeRevert() {
        val confirm = _uiState.value.safeRevertConfirm ?: return
        if (confirm.isReverting) return
        _uiState.update { it.copy(safeRevertConfirm = confirm.copy(isReverting = true, errorMessage = null)) }
        viewModelScope.launch {
            val result = try {
                when (confirm.event.eventType) {
                    GroupActivityType.EXPENSE -> groupRepository.safeRevertExpense(confirm.event.referenceId)
                    GroupActivityType.SETTLEMENT -> groupRepository.safeRevertSettlement(confirm.event.referenceId)
                    GroupActivityType.REVERT_EXPENSE, GroupActivityType.REVERT_SETTLEMENT ->
                        SafeRevertResult.AlreadyReverted
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _uiState.update {
                    it.copy(
                        safeRevertConfirm = confirm.copy(
                            isReverting = false,
                            errorMessage = error.message ?: "Không thể hoàn tác bản ghi này. Hãy thử lại.",
                        ),
                    )
                }
                return@launch
            }
            _uiState.update { it.copy(safeRevertConfirm = null, timelineDetail = null) }
            when (result) {
                is SafeRevertResult.Reverted -> {
                    emitEffect(GroupEffect.HapticConfirm(celebratory = false))
                    emitEffect(
                        GroupEffect.ShowMessage(
                            "Đã hoàn tác \"${confirm.event.title}\" và cập nhật lại số dư nhóm",
                        ),
                    )
                }
                SafeRevertResult.AlreadyReverted ->
                    emitEffect(GroupEffect.ShowMessage("Bản ghi này đã được hoàn tác trước đó"))
                SafeRevertResult.GroupArchived ->
                    emitEffect(GroupEffect.ShowMessage("Nhóm đang lưu trữ. Hãy khôi phục để hoàn tác."))
                SafeRevertResult.NotFound ->
                    emitEffect(GroupEffect.ShowMessage("Không tìm thấy bản ghi cần hoàn tác"))
            }
        }
    }

    private fun triggerExportReport() {
        val sheet = _uiState.value.exportSheet ?: return
        if (sheet.isExporting) return
        val snapshot = latestSnapshot ?: return
        _uiState.update { it.copy(exportSheet = sheet.copy(isExporting = true, errorMessage = null)) }
        viewModelScope.launch {
            try {
                val state = _uiState.value
                val doc = GroupSettlementReportBuilder.buildDocument(
                    snapshot = snapshot,
                    balances = state.memberBalances,
                    transfers = state.optimizedTransfers,
                    currency = state.currency,
                )
                val prefix = GroupSettlementReportBuilder.suggestedFileNamePrefix(snapshot.group.name)
                val file = reportExporter.exportToCacheFile(
                    document = doc,
                    format = sheet.selectedFormat,
                    fileNamePrefix = prefix,
                )
                _uiState.update { it.copy(exportSheet = null) }
                emitEffect(
                    GroupEffect.ShareExportFile(
                        file = file,
                        mimeType = sheet.selectedFormat.mimeType,
                        title = doc.title,
                    ),
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    val current = it.exportSheet ?: sheet
                    it.copy(
                        exportSheet = current.copy(
                            isExporting = false,
                            errorMessage = e.message ?: "Không thể xuất tệp báo cáo",
                            errorTrigger = current.errorTrigger + 1,
                        ),
                    )
                }
            }
        }
    }

    private fun summarizeGroup(
        group: ExpenseGroup,
        snapshot: GroupDetailSnapshot?,
    ): GroupHubSummary {
        if (snapshot == null) {
            return GroupHubSummary(
                group = group,
                activeExpenseCount = 0,
                totalSpend = 0L,
                remainingUnsettledDebt = 0L,
                settledRatio = 1f,
            )
        }
        val summary = GroupBalanceSummaryCalculator.calculate(snapshot)
        return GroupHubSummary(
            group = snapshot.group,
            activeExpenseCount = summary.activeExpenseCount,
            totalSpend = summary.activeSpend,
            remainingUnsettledDebt = summary.remainingUnsettledDebt,
            settledRatio = summary.completionRatio,
            currentUserNetBalance = summary.currentUserNetBalance,
        )
    }

    private fun computeTimelineTypeCounts(
        events: List<GroupActivityEvent>,
        memberId: Long?,
    ): Map<TimelineTypeFilter, Int> {
        val memberScoped = events.filter { event ->
            memberId == null ||
                event.actorMemberId == memberId ||
                memberId in event.involvedMemberIds
        }
        return TimelineTypeFilter.entries.associateWith { filter ->
            memberScoped.count { it.eventType.matchesFilter(filter) }
        }
    }

    private fun filterEvents(
        events: List<GroupActivityEvent>,
        memberId: Long?,
        typeFilter: TimelineTypeFilter,
    ): List<GroupActivityEvent> = events.filter { event ->
        val matchesMember = memberId == null ||
            event.actorMemberId == memberId ||
            memberId in event.involvedMemberIds
        matchesMember && event.eventType.matchesFilter(typeFilter)
    }

    private inline fun updateForm(transform: GroupFormState.() -> GroupFormState) {
        _uiState.update { state ->
            val current = state.groupForm ?: return@update state
            state.copy(groupForm = current.transform())
        }
    }

    private inline fun updateComposer(transform: ExpenseComposerState.() -> ExpenseComposerState) {
        _uiState.update { state ->
            val current = state.expenseComposer ?: return@update state
            state.copy(expenseComposer = current.transform())
        }
    }

    private inline fun updateComposerAndValidate(transform: ExpenseComposerState.() -> ExpenseComposerState) {
        _uiState.update { state ->
            val updated = (state.expenseComposer ?: return@update state).transform()
            state.copy(expenseComposer = updated.copy(validation = evaluateComposerSplit(updated)))
        }
    }

    private fun emitEffect(effect: GroupEffect) {
        viewModelScope.launch { _effects.send(effect) }
    }

    private fun formatPctInput(pct: Double): String {
        val rounded = (pct * 100.0).roundToInt() / 100.0
        return if (rounded % 1.0 == 0.0) rounded.toInt().toString() else rounded.toString()
    }

    companion object {
        const val MAX_GROUP_TEXT_LENGTH = 160
        const val MAX_LINE_ITEM_NAME_LENGTH = 60

        val AVATAR_PALETTE = listOf(
            0xFF0A6847L,
            0xFF285F75L,
            0xFFE08A00L,
            0xFF8B4513L,
            0xFF0F766EL,
            0xFF475569L,
            0xFFB45309L,
            0xFF15803DL,
        )
    }
}

private data class GroupDataBundle(
    val hubSummaries: List<GroupHubSummary>,
    val allMembers: List<GroupMember>,
    val detailSnapshot: GroupDetailSnapshot?,
    val currency: com.example.student_wallet.core.domain.model.CurrencyOption,
)
