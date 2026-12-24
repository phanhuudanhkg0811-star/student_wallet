package com.example.student_wallet.feature.group.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.GroupActivityEvent
import com.example.student_wallet.core.domain.model.GroupActivityType
import com.example.student_wallet.core.ui.components.FinoraCard
import com.example.student_wallet.core.ui.motion.WalletMotion
import com.example.student_wallet.core.ui.motion.rememberReducedMotionEnabled
import com.example.student_wallet.core.ui.theme.Student_walletTheme
import com.example.student_wallet.core.ui.theme.financeColors
import com.example.student_wallet.feature.group.GroupIntent
import com.example.student_wallet.feature.group.GroupUiState
import com.example.student_wallet.feature.group.R
import com.example.student_wallet.feature.group.SafeRevertConfirmState
import com.example.student_wallet.feature.group.TimelineDetailState
import com.example.student_wallet.feature.group.TimelineTypeFilter
import com.example.student_wallet.feature.group.ui.components.GROUP_SCROLL_BOTTOM_CLEARANCE
import com.example.student_wallet.feature.group.ui.components.GroupEmptyState
import com.example.student_wallet.feature.group.ui.components.GroupErrorBanner
import com.example.student_wallet.feature.group.ui.components.formatNonBreakingMoney
import com.example.student_wallet.feature.group.ui.components.localizedLabel
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val sameYearTimelineFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM · HH:mm")
private val fullYearTimelineFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy · HH:mm")

internal fun formatTimelineTimestamp(
    epochMillis: Long,
    currentYear: Int = LocalDate.now(ZoneId.systemDefault()).year,
    zoneId: ZoneId = ZoneId.systemDefault(),
): String {
    val zoned = Instant.ofEpochMilli(epochMillis).atZone(zoneId)
    val formatter = if (zoned.year == currentYear) sameYearTimelineFormatter else fullYearTimelineFormatter
    return zoned.format(formatter)
}

/**
 * Immutable group cash flow timeline tab with member & event-type filtering
 * plus atomic Safe Revert inspection (Feature 24).
 */
@Composable
fun GroupTimelineSection(
    uiState: GroupUiState,
    onIntent: (GroupIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val group = uiState.selectedGroup ?: return
    val memberById = remember(group.members) { group.members.associateBy { it.member.id } }
    val revertedExpenseRefs = remember(uiState.allExpenses) {
        uiState.allExpenses.filter { it.isReverted }.map { it.id }.toSet()
    }
    val currentYear = remember { LocalDate.now(ZoneId.systemDefault()).year }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            top = 8.dp,
            end = 16.dp,
            bottom = GROUP_SCROLL_BOTTOM_CLEARANCE,
        ),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "timeline_type_filters") {
            TimelineTypeFilterBar(
                selectedFilter = uiState.timelineTypeFilter,
                counts = uiState.timelineTypeCounts,
                onSelect = { onIntent(GroupIntent.SelectTimelineTypeFilter(it)) },
            )
        }

        item(key = "timeline_member_filters") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = uiState.timelineMemberFilterId == null,
                    onClick = { onIntent(GroupIntent.SelectTimelineMemberFilter(null)) },
                    label = {
                        Text(
                            text = stringResource(R.string.group_timeline_filter_all_members),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ),
                )
                group.members.forEach { membership ->
                    val m = membership.member
                    FilterChip(
                        selected = uiState.timelineMemberFilterId == m.id,
                        onClick = { onIntent(GroupIntent.SelectTimelineMemberFilter(m.id)) },
                        label = {
                            Text(
                                m.displayName,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 180.dp),
                            )
                        },
                        modifier = Modifier.heightIn(min = 48.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ),
                    )
                }
            }
        }

        if (uiState.filteredTimelineEvents.isEmpty()) {
            val hasActiveFilters = uiState.timelineTypeFilter != TimelineTypeFilter.ALL ||
                uiState.timelineMemberFilterId != null
            item(key = "timeline_empty_state") {
                GroupEmptyState(
                    icon = Icons.Rounded.History,
                    title = stringResource(
                        if (hasActiveFilters) R.string.group_timeline_filtered_empty_title
                        else R.string.group_timeline_empty_title,
                    ),
                    subtitle = stringResource(
                        if (hasActiveFilters) R.string.group_timeline_filtered_empty_subtitle
                        else R.string.group_timeline_empty_subtitle,
                    ),
                    actionLabel = if (hasActiveFilters) stringResource(R.string.group_action_clear_filters) else null,
                    onAction = if (hasActiveFilters) {
                        {
                            onIntent(GroupIntent.SelectTimelineTypeFilter(TimelineTypeFilter.ALL))
                            onIntent(GroupIntent.SelectTimelineMemberFilter(null))
                        }
                    } else {
                        null
                    },
                )
            }
        } else {
            val lastIndex = uiState.filteredTimelineEvents.lastIndex
            itemsIndexed(
                items = uiState.filteredTimelineEvents,
                key = { _, event -> "timeline_${event.id}" },
            ) { index, event ->
                val isMarkedReverted = (event.eventType == GroupActivityType.EXPENSE &&
                    event.referenceId in revertedExpenseRefs) ||
                    (event.eventType == GroupActivityType.SETTLEMENT &&
                        event.referenceId in uiState.revertedSettlementIds)
                val actorName = event.actorMemberId?.let { memberById[it]?.member?.displayName }
                TimelineRailItem(
                    event = event,
                    actorName = actorName,
                    isMarkedReverted = isMarkedReverted,
                    isFirst = index == 0,
                    isLast = index == lastIndex,
                    currency = uiState.currency,
                    timeLabel = formatTimelineTimestamp(
                        epochMillis = event.createdAtMillis,
                        currentYear = currentYear,
                    ),
                    onClick = { onIntent(GroupIntent.OpenTimelineDetail(event)) },
                    modifier = Modifier.animateItem(),
                )
            }
        }
    }
}

@Composable
private fun TimelineTypeFilterBar(
    selectedFilter: TimelineTypeFilter,
    counts: Map<TimelineTypeFilter, Int>,
    onSelect: (TimelineTypeFilter) -> Unit,
) {
    val finColors = MaterialTheme.financeColors
    val reducedMotion = rememberReducedMotionEnabled()
    val fontScale = LocalDensity.current.fontScale
    val filters = TimelineTypeFilter.entries

    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val useSingleRow = maxWidth > 360.dp && fontScale < 1.3f
        if (useSingleRow) {
            val selectedIndex = filters.indexOf(selectedFilter).coerceAtLeast(0)
            val animatedIndex by animateFloatAsState(
                targetValue = selectedIndex.toFloat(),
                animationSpec = if (reducedMotion) snap() else WalletMotion.SnappySpring,
                label = "timelineFilterPillIndex",
            )
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(4.dp),
                ) {
                    val slotWidth = maxWidth / filters.size
                    val density = LocalDensity.current
                    val pillOffsetPx = with(density) { (slotWidth * animatedIndex).toPx().roundToInt() }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface,
                            shadowElevation = 1.dp,
                            modifier = Modifier
                                .offset { IntOffset(pillOffsetPx, 0) }
                                .width(slotWidth)
                                .fillMaxHeight(),
                        ) {}
                        Row(modifier = Modifier.fillMaxWidth()) {
                        filters.forEach { filter ->
                            val selected = filter == selectedFilter
                            val count = counts[filter] ?: 0
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { onSelect(filter) }
                                    .padding(horizontal = 4.dp, vertical = 6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Text(
                                    text = stringResource(filter.labelRes),
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    ),
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "$count",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                    }
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                filters.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        pair.forEach { filter ->
                            val selected = filter == selectedFilter
                            val count = counts[filter] ?: 0
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surface
                                },
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) MaterialTheme.colorScheme.primary else finColors.cardBorder,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { onSelect(filter) },
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center,
                                ) {
                                    Text(
                                        text = "${stringResource(filter.labelRes)} ($count)",
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            fontFeatureSettings = "tnum",
                                        ),
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TimelineRailItem(
    event: GroupActivityEvent,
    actorName: String?,
    isMarkedReverted: Boolean,
    isFirst: Boolean,
    isLast: Boolean,
    currency: CurrencyOption,
    timeLabel: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val finColors = MaterialTheme.financeColors
    val dotColor: Color
    val typeBadge: String
    val nodeIcon: ImageVector
    when (event.eventType) {
        GroupActivityType.EXPENSE -> {
            dotColor = finColors.expense
            typeBadge = stringResource(R.string.group_timeline_badge_expense)
            nodeIcon = Icons.AutoMirrored.Rounded.ReceiptLong
        }
        GroupActivityType.SETTLEMENT -> {
            dotColor = finColors.income
            typeBadge = stringResource(R.string.group_timeline_badge_settlement)
            nodeIcon = Icons.Rounded.CheckCircle
        }
        GroupActivityType.REVERT_EXPENSE -> {
            dotColor = finColors.budgetWarn
            typeBadge = stringResource(R.string.group_timeline_badge_revert_expense)
            nodeIcon = Icons.AutoMirrored.Rounded.Undo
        }
        GroupActivityType.REVERT_SETTLEMENT -> {
            dotColor = finColors.budgetWarn
            typeBadge = stringResource(R.string.group_timeline_badge_revert_settlement)
            nodeIcon = Icons.AutoMirrored.Rounded.Undo
        }
    }
    val railColor = MaterialTheme.colorScheme.outlineVariant

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .width(30.dp)
                .fillMaxHeight(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val centerX = size.width / 2f
                val nodeCenterY = 28.dp.toPx()
                val nodeRadius = 14.dp.toPx()
                val strokePx = 2.dp.toPx()

                if (!isFirst) {
                    val topEnd = (nodeCenterY - nodeRadius - 2.dp.toPx()).coerceAtLeast(0f)
                    if (topEnd > 0f) {
                        drawLine(
                            color = railColor,
                            start = Offset(centerX, 0f),
                            end = Offset(centerX, topEnd),
                            strokeWidth = strokePx,
                            cap = StrokeCap.Round,
                        )
                    }
                }
                if (!isLast) {
                    val bottomStart = (nodeCenterY + nodeRadius + 2.dp.toPx()).coerceAtMost(size.height)
                    if (bottomStart < size.height) {
                        drawLine(
                            color = railColor,
                            start = Offset(centerX, bottomStart),
                            end = Offset(centerX, size.height),
                            strokeWidth = strokePx,
                            cap = StrokeCap.Round,
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .padding(top = 14.dp)
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(dotColor.copy(alpha = 0.14f))
                    .border(1.5.dp, dotColor.copy(alpha = 0.72f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = nodeIcon,
                    contentDescription = null,
                    tint = dotColor,
                    modifier = Modifier.size(15.dp),
                )
            }
        }

        FinoraCard(
            modifier = Modifier
                .weight(1f)
                .alpha(if (isMarkedReverted) 0.65f else 1f),
            cornerRadius = 20.dp,
            contentPadding = PaddingValues(14.dp),
            onClick = onClick,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = dotColor.copy(alpha = 0.14f),
                        ) {
                            Text(
                                text = typeBadge,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = dotColor,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                        if (isMarkedReverted) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                            ) {
                                Text(
                                    text = stringResource(R.string.group_timeline_badge_reverted),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }
                        Text(
                            text = timeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            softWrap = false,
                        )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = event.title,
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontWeight = FontWeight.Bold,
                                textDecoration = if (isMarkedReverted) TextDecoration.LineThrough else TextDecoration.None,
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (actorName != null) {
                            Text(
                                text = stringResource(R.string.group_timeline_actor_prefix, actorName),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = formatNonBreakingMoney(event.amount, currency),
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum",
                            textDecoration = if (isMarkedReverted) TextDecoration.LineThrough else TextDecoration.None,
                        ),
                        color = dotColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        softWrap = false,
                        modifier = Modifier.widthIn(max = 132.dp),
                    )
                }
            }
        }
    }
}

/** Detail breakdown modal sheet for a timeline activity entry with Safe Revert action. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimelineDetailSheet(
    state: TimelineDetailState,
    currency: CurrencyOption,
    memberNames: Map<Long, String>,
    onIntent: (GroupIntent) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = { onIntent(GroupIntent.DismissTimelineDetail) },
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .imePadding()
                .navigationBarsPadding()
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = state.event.title,
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = stringResource(
                    R.string.group_timeline_detail_amount,
                    formatNonBreakingMoney(state.event.amount, currency),
                ),
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum",
                ),
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            state.expense?.let { expense ->
                val payer = memberNames[expense.payerMemberId] ?: stringResource(R.string.group_member_fallback)
                Text(
                    text = stringResource(
                        R.string.group_timeline_detail_expense_meta,
                        payer,
                        expense.splitMode.localizedLabel(),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (expense.note.isNotBlank()) {
                    Text(
                        text = stringResource(R.string.group_timeline_detail_note, expense.note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                FinoraCard(cornerRadius = 18.dp, contentPadding = PaddingValues(12.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = stringResource(R.string.group_timeline_detail_shares_title),
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        )
                        expense.shares.forEachIndexed { idx, share ->
                            val memberLabel = memberNames[share.memberId]
                                ?: stringResource(R.string.group_member_short_id_fallback, share.memberId)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = memberLabel,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = formatNonBreakingMoney(share.shareAmount, currency),
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                            if (idx < expense.shares.lastIndex) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            }
                        }
                    }
                }
            }

            state.settlement?.let { settlement ->
                val fallbackMember = stringResource(R.string.group_member_fallback)
                val fromName = memberNames[settlement.fromMemberId] ?: fallbackMember
                val toName = memberNames[settlement.toMemberId] ?: fallbackMember
                Text(
                    text = stringResource(R.string.group_timeline_detail_settlement_flow, fromName, toName),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (settlement.note.isNotBlank()) {
                    Text(
                        text = stringResource(R.string.group_timeline_detail_note, settlement.note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (state.isReverted) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.group_timeline_detail_reverted_notice),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            if (state.canSafeRevert) {
                OutlinedButton(
                    onClick = { onIntent(GroupIntent.RequestSafeRevert(state.event)) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(20.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.55f)),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.group_action_safe_revert))
                }
            }
        }
    }
}

/** Explicit confirmation dialog explaining immutable audit Safe Revert semantics. */
@Composable
fun SafeRevertConfirmDialog(
    state: SafeRevertConfirmState,
    currency: CurrencyOption,
    onIntent: (GroupIntent) -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!state.isReverting) onIntent(GroupIntent.DismissSafeRevert) },
        title = { Text(stringResource(R.string.group_safe_revert_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(
                        R.string.group_safe_revert_dialog_message,
                        state.event.title,
                        formatNonBreakingMoney(state.event.amount, currency),
                    ),
                )
                GroupErrorBanner(message = state.errorMessage)
            }
        },
        confirmButton = {
            Button(
                onClick = { onIntent(GroupIntent.ConfirmSafeRevert) },
                enabled = !state.isReverting,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(
                    stringResource(
                        if (state.isReverting) R.string.group_safe_revert_in_progress
                        else R.string.group_safe_revert_confirm,
                    ),
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = { onIntent(GroupIntent.DismissSafeRevert) },
                enabled = !state.isReverting,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.group_safe_revert_keep))
            }
        },
    )
}

private fun previewTimelineState(): GroupUiState {
    val base = previewHubUiState()
    val group = base.hubGroups.first().group
    val events = listOf(
        GroupActivityEvent(
            id = 1L,
            groupId = group.id,
            eventType = GroupActivityType.EXPENSE,
            referenceId = 10L,
            actorMemberId = 1L,
            involvedMemberIds = listOf(1L, 2L, 3L),
            title = "Tiền điện tháng 12",
            amount = 900_000L,
            createdAtMillis = 1_765_000_000_000L,
        ),
        GroupActivityEvent(
            id = 2L,
            groupId = group.id,
            eventType = GroupActivityType.SETTLEMENT,
            referenceId = 20L,
            actorMemberId = 2L,
            involvedMemberIds = listOf(2L, 1L),
            title = "Minh trả Thái",
            amount = 300_000L,
            createdAtMillis = 1_765_010_000_000L,
        ),
        GroupActivityEvent(
            id = 3L,
            groupId = group.id,
            eventType = GroupActivityType.REVERT_EXPENSE,
            referenceId = 11L,
            actorMemberId = 1L,
            involvedMemberIds = listOf(1L, 2L),
            title = "Hoàn tác: Tiền nước gõ nhầm",
            amount = 180_000L,
            createdAtMillis = 1_765_020_000_000L,
        ),
    )
    val counts = mapOf(
        TimelineTypeFilter.ALL to 3,
        TimelineTypeFilter.EXPENSE to 1,
        TimelineTypeFilter.SETTLEMENT to 1,
        TimelineTypeFilter.REVERT to 1,
    )
    return base.copy(
        selectedGroupId = group.id,
        selectedGroup = group,
        timelineTypeCounts = counts,
        filteredTimelineEvents = events,
    )
}

@Preview(showBackground = true)
@Composable
private fun GroupTimelineSectionLightPreview() {
    Student_walletTheme(darkTheme = false) {
        GroupTimelineSection(uiState = previewTimelineState(), onIntent = {})
    }
}

@Preview(showBackground = true)
@Composable
private fun GroupTimelineSectionDarkPreview() {
    val state = previewTimelineState()
    Student_walletTheme(darkTheme = true) {
        GroupTimelineSection(
            uiState = state.copy(
                timelineTypeFilter = TimelineTypeFilter.REVERT,
                filteredTimelineEvents = listOf(state.filteredTimelineEvents.last()),
            ),
            onIntent = {},
        )
    }
}
