package com.example.student_wallet.feature.group

import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.ExpenseGroup
import com.example.student_wallet.core.domain.model.GroupActivityEvent
import com.example.student_wallet.core.domain.model.GroupDetailSnapshot
import com.example.student_wallet.core.domain.model.GroupMember
import com.example.student_wallet.core.domain.model.GroupMemberStatus
import com.example.student_wallet.core.domain.model.SplitMode
import com.example.student_wallet.feature.group.domain.ExpenseSplitCalculator
import com.example.student_wallet.feature.group.domain.GroupBalanceSummaryCalculator
import com.example.student_wallet.feature.group.domain.MinCashFlowOptimizer
import com.example.student_wallet.feature.group.domain.SplitCalculationResult
import kotlin.math.roundToInt

internal data class GroupDataBundle(
    val hubSummaries: List<GroupHubSummary>,
    val allMembers: List<GroupMember>,
    val detailSnapshot: GroupDetailSnapshot?,
    val currency: CurrencyOption,
)

internal fun applyGroupDataBundle(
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
    val filteredTimeline = filterTimelineEvents(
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

internal fun summarizeGroupSnapshot(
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

internal fun computeTimelineTypeCounts(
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

internal fun filterTimelineEvents(
    events: List<GroupActivityEvent>,
    memberId: Long?,
    typeFilter: TimelineTypeFilter,
): List<GroupActivityEvent> = events.filter { event ->
    val matchesMember = memberId == null ||
        event.actorMemberId == memberId ||
        memberId in event.involvedMemberIds
    matchesMember && event.eventType.matchesFilter(typeFilter)
}

internal fun activeComposerMemberIds(
    selectedGroup: ExpenseGroup?,
    composer: ExpenseComposerState,
): List<Long> {
    val activeIds = selectedGroup?.members
        ?.filter { it.status == GroupMemberStatus.ACTIVE }
        ?.map { it.member.id }
        .orEmpty()
    return if (activeIds.isNotEmpty()) activeIds else composer.participantIds
}

internal fun evaluateComposerSplit(
    selectedGroup: ExpenseGroup?,
    currency: CurrencyOption,
    composer: ExpenseComposerState,
): SplitCalculationResult {
    val total = composer.amountInput.toLongOrNull() ?: 0L
    return when (composer.splitMode) {
        SplitMode.EQUAL -> ExpenseSplitCalculator.calculateEqual(
            totalAmount = total,
            payerMemberId = composer.payerMemberId,
            participantIds = composer.participantIds,
            currency = currency,
        )
        SplitMode.PERCENTAGE -> {
            val memberIds = activeComposerMemberIds(selectedGroup, composer)
            val bpsEntries = memberIds.map { id ->
                val raw = composer.percentageInputs[id].orEmpty().replace(',', '.').toDoubleOrNull() ?: 0.0
                val safeRaw = if (raw.isFinite()) raw.coerceIn(0.0, 1000.0) else 0.0
                id to (safeRaw * 100.0).roundToInt()
            }
            ExpenseSplitCalculator.calculatePercentage(
                totalAmount = total,
                payerMemberId = composer.payerMemberId,
                percentageBpsByMember = bpsEntries,
                currency = currency,
            )
        }
        SplitMode.FIXED -> {
            val memberIds = activeComposerMemberIds(selectedGroup, composer)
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
            participantOrder = activeComposerMemberIds(selectedGroup, composer),
            currency = currency,
        )
    }
}

internal fun formatPctInput(pct: Double): String {
    val rounded = (pct * 100.0).roundToInt() / 100.0
    return if (rounded % 1.0 == 0.0) rounded.toInt().toString() else rounded.toString()
}
