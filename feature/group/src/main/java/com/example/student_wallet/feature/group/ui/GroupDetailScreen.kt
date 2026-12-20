package com.example.student_wallet.feature.group.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PersonRemove
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.ExpenseGroup
import com.example.student_wallet.core.domain.model.GroupMember
import com.example.student_wallet.core.domain.model.GroupMemberRole
import com.example.student_wallet.core.domain.model.GroupMemberStatus
import com.example.student_wallet.core.domain.model.GroupMembership
import com.example.student_wallet.core.domain.model.GroupType
import com.example.student_wallet.core.domain.model.MemberBalanceSummary
import com.example.student_wallet.core.domain.model.SettlementTransfer
import com.example.student_wallet.core.domain.model.SplitMode
import com.example.student_wallet.core.ui.components.FinoraCard
import com.example.student_wallet.core.ui.motion.AnimatedEntrance
import com.example.student_wallet.core.ui.motion.AnimatedMetricText
import com.example.student_wallet.core.ui.motion.WalletMotion
import com.example.student_wallet.core.ui.theme.Student_walletTheme
import com.example.student_wallet.core.ui.theme.financeColors
import com.example.student_wallet.feature.group.ArchiveGroupConfirmState
import com.example.student_wallet.feature.group.DeleteGroupConfirmState
import com.example.student_wallet.feature.group.GroupDetailTab
import com.example.student_wallet.feature.group.GroupIntent
import com.example.student_wallet.feature.group.RemoveMemberConfirmState
import com.example.student_wallet.feature.group.GroupUiState
import com.example.student_wallet.feature.group.R
import com.example.student_wallet.feature.group.ui.components.GROUP_SCROLL_BOTTOM_CLEARANCE
import com.example.student_wallet.feature.group.ui.components.GroupEmptyState
import com.example.student_wallet.feature.group.ui.components.GroupErrorBanner
import com.example.student_wallet.feature.group.ui.components.GroupSettlementDial
import com.example.student_wallet.feature.group.ui.components.MemberAvatar
import com.example.student_wallet.feature.group.ui.components.SlidingSegmentedPill
import com.example.student_wallet.feature.group.ui.components.formatMemberDisplayName
import com.example.student_wallet.feature.group.ui.components.formatNonBreakingMoney
import com.example.student_wallet.feature.group.ui.components.localizedLabel
import com.example.student_wallet.feature.group.ui.components.rememberReducedMotionEnabled
import com.example.student_wallet.feature.group.ui.components.sortedByBalancePosition
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Stitch G2: Group Detail Dashboard hosting Overview, Settle (G4), Timeline (G5a),
 * and N-N Members management with Emerald hero banner + AnimatedCircularScoreRing.
 */
@Composable
fun GroupDetailScreen(
    uiState: GroupUiState,
    onIntent: (GroupIntent) -> Unit,
    modifier: Modifier = Modifier,
    isAppLocked: Boolean = false,
) {
    val group = uiState.selectedGroup ?: return
    var menuExpanded by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        // Top navigation & local admin overflow menu
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = { onIntent(GroupIntent.NavigateBackToHub) },
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.group_cd_back_to_hub),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = group.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(
                        R.string.group_detail_header_subtitle,
                        group.groupType.localizedLabel(),
                        group.defaultSplitMode.localizedLabel(),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(
                onClick = { onIntent(GroupIntent.OpenExportSheet) },
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.FileUpload,
                    contentDescription = stringResource(R.string.group_action_export),
                )
            }
            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = stringResource(R.string.group_cd_options_menu),
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                ) {
                    if (!group.isArchived) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.group_menu_edit_group)) },
                            leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onIntent(GroupIntent.OpenCreateGroupForm(group.id))
                            },
                        )
                    }
                    DropdownMenuItem(
                        text = {
                            Text(
                                stringResource(
                                    if (group.isArchived) R.string.group_menu_unarchive_group
                                    else R.string.group_menu_archive_group,
                                ),
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = if (group.isArchived) Icons.Rounded.Unarchive else Icons.Rounded.Archive,
                                contentDescription = null,
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onIntent(GroupIntent.RequestArchiveGroup(!group.isArchived))
                        },
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = stringResource(R.string.group_menu_delete_group),
                                color = MaterialTheme.colorScheme.error,
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onIntent(GroupIntent.RequestDeleteGroup)
                        },
                    )
                }
            }
        }

        if (group.isArchived) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Archive,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = stringResource(R.string.group_archived_banner),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = { onIntent(GroupIntent.RequestArchiveGroup(false)) },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.group_action_unarchive))
                    }
                }
            }
        }

        // Sliding segmented pill tabs (Overview / Settle / Timeline / Members)
        SlidingSegmentedPill(
            items = GroupDetailTab.entries,
            selectedItem = uiState.selectedTab,
            labelProvider = { it.localizedLabel() },
            onSelect = { onIntent(GroupIntent.SelectDetailTab(it)) },
            badgeDotProvider = { it == GroupDetailTab.SETTLE && uiState.optimizedTransfers.isNotEmpty() },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )

        val reducedMotion = rememberReducedMotionEnabled()
        AnimatedContent(
            targetState = uiState.selectedTab,
            transitionSpec = {
                if (reducedMotion) {
                    fadeIn(tween(90)) togetherWith fadeOut(tween(90))
                } else {
                    val forward = targetState.ordinal >= initialState.ordinal
                    val enterShift = if (forward) 1 else -1
                    (slideInHorizontally(tween(210)) { fullWidth -> enterShift * fullWidth / 5 } + fadeIn(tween(210))) togetherWith
                        (slideOutHorizontally(tween(160)) { fullWidth -> -enterShift * fullWidth / 7 } + fadeOut(tween(140)))
                }
            },
            label = "groupDetailTabSwitch",
            modifier = Modifier.weight(1f),
        ) { tab ->
            when (tab) {
                GroupDetailTab.OVERVIEW -> GroupOverviewTab(uiState = uiState, onIntent = onIntent)
                GroupDetailTab.SETTLE -> GroupSettlementSection(uiState = uiState, onIntent = onIntent)
                GroupDetailTab.TIMELINE -> GroupTimelineSection(uiState = uiState, onIntent = onIntent)
                GroupDetailTab.MEMBERS -> GroupMembersTab(uiState = uiState, onIntent = onIntent)
            }
        }
    }

    if (!isAppLocked) {
        uiState.archiveConfirm?.let { dialog ->
            ArchiveGroupDialog(state = dialog, currency = uiState.currency, onIntent = onIntent)
        }
        uiState.deleteConfirm?.let { dialog ->
            DeleteGroupDialog(state = dialog, currency = uiState.currency, onIntent = onIntent)
        }
        uiState.removeMemberConfirm?.let { dialog ->
            RemoveMemberDialog(
                state = dialog,
                onIntent = onIntent,
                currency = uiState.currency,
            )
        }
    }
}

@Composable
private fun GroupOverviewTab(
    uiState: GroupUiState,
    onIntent: (GroupIntent) -> Unit,
) {
    val group = uiState.selectedGroup ?: return
    val finColors = MaterialTheme.financeColors
    val orderedBalances = remember(uiState.memberBalances) {
        uiState.memberBalances.sortedByBalancePosition()
    }
    val maxAbsNetBalance = remember(orderedBalances) {
        orderedBalances.maxOfOrNull { abs(it.netBalance) } ?: 0L
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            top = 8.dp,
            end = 16.dp,
            bottom = GROUP_SCROLL_BOTTOM_CLEARANCE,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "overview_hero") {
            AnimatedEntrance(index = 0) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(28.dp),
                    color = Color.Transparent,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(finColors.heroBannerStart, finColors.heroBannerEnd),
                                ),
                            )
                            .drawBehind {
                                val sheenCenter = Offset(size.width * 0.84f, size.height * 0.24f)
                                val sheenRadius = size.width * 0.56f
                                drawCircle(
                                    brush = Brush.radialGradient(
                                        colors = listOf(finColors.heroGlow.copy(alpha = 0.16f), Color.Transparent),
                                        center = sheenCenter,
                                        radius = sheenRadius,
                                    ),
                                    radius = sheenRadius,
                                    center = sheenCenter,
                                )
                            }
                            .padding(20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.group_overview_total_spend_label),
                                style = MaterialTheme.typography.labelLarge,
                                color = Color.White.copy(alpha = 0.85f),
                            )
                            AnimatedMetricText(
                                text = formatNonBreakingMoney(uiState.totalGroupSpend, uiState.currency),
                                color = Color.White,
                                style = MaterialTheme.typography.displaySmall.copy(fontFeatureSettings = "tnum"),
                            )
                            Text(
                                text = if (uiState.remainingUnsettledDebt > 0L) {
                                    stringResource(
                                        R.string.group_overview_unsettled_debt,
                                        formatNonBreakingMoney(uiState.remainingUnsettledDebt, uiState.currency),
                                    )
                                } else {
                                    stringResource(
                                        R.string.group_overview_settled_summary,
                                        formatNonBreakingMoney(0L, uiState.currency),
                                        uiState.activeExpenses.size,
                                    )
                                },
                                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                color = Color.White.copy(alpha = 0.88f),
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        GroupSettlementDial(
                            progress = uiState.settlementCompletionRatio,
                            displayPercent = (uiState.settlementCompletionRatio * 100f).roundToInt(),
                            size = 80.dp,
                            strokeWidth = 7.5.dp,
                            activeColor = finColors.heroGlow,
                            trackColor = Color.White.copy(alpha = 0.18f),
                            textColor = Color.White,
                            subtitle = stringResource(R.string.group_dial_subtitle_settled),
                        )
                    }
                }
            }
        }

        item(key = "overview_quick_actions") {
            AnimatedEntrance(index = 1) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (!group.isArchived) {
                        Button(
                            onClick = { onIntent(GroupIntent.OpenExpenseComposer) },
                            shape = RoundedCornerShape(18.dp),
                            contentPadding = PaddingValues(
                                horizontal = 10.dp,
                                vertical = 8.dp,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp),
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.group_action_add_expense),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = { onIntent(GroupIntent.SelectDetailTab(GroupDetailTab.SETTLE)) },
                        shape = RoundedCornerShape(18.dp),
                        contentPadding = PaddingValues(
                            horizontal = 10.dp,
                            vertical = 8.dp,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Rounded.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        if (uiState.optimizedTransfers.isEmpty()) {
                            Text(
                                text = stringResource(R.string.group_action_settled_balanced),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        } else {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Text(
                                    text = stringResource(
                                        R.string.group_action_settle_count,
                                        uiState.optimizedTransfers.size,
                                    ),
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(finColors.budgetWarn),
                                )
                            }
                        }
                    }
                }
            }
        }

        item(key = "overview_balances_header") {
            Text(
                text = stringResource(R.string.group_overview_member_balances_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(top = 8.dp),
            )
        }

        item(key = "overview_balances_list") {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, finColors.cardBorder),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    orderedBalances.forEachIndexed { idx, summary ->
                        if (idx > 0) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant,
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                        }
                        MemberNetBalanceRow(
                            summary = summary,
                            currency = uiState.currency,
                            maxAbsNetBalance = maxAbsNetBalance,
                        )
                    }
                }
            }
        }

        if (uiState.activeExpenses.isEmpty()) {
            item(key = "overview_empty") {
                GroupEmptyState(
                    title = stringResource(R.string.group_overview_empty_title),
                    subtitle = stringResource(R.string.group_overview_empty_subtitle),
                    icon = Icons.AutoMirrored.Rounded.ReceiptLong,
                    actionLabel = if (!group.isArchived) stringResource(R.string.group_action_add_expense) else null,
                    onAction = if (!group.isArchived) {
                        { onIntent(GroupIntent.OpenExpenseComposer) }
                    } else {
                        null
                    },
                )
            }
        } else {
            item(key = "overview_recent_header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.group_overview_recent_expenses_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    TextButton(
                        onClick = { onIntent(GroupIntent.SelectDetailTab(GroupDetailTab.TIMELINE)) },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(stringResource(R.string.group_action_view_all))
                    }
                }
            }

            items(
                items = uiState.activeExpenses.take(4),
                key = { "recent_exp_${it.id}" },
            ) { expense ->
                val payerName = group.members.firstOrNull { it.member.id == expense.payerMemberId }
                    ?.member?.displayName ?: stringResource(R.string.group_member_fallback)
                FinoraCard(
                    cornerRadius = 18.dp,
                    contentPadding = PaddingValues(14.dp),
                    onClick = { onIntent(GroupIntent.OpenExpenseDetail(expense.id)) },
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = expense.title,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = stringResource(
                                    R.string.group_recent_expense_meta,
                                    payerName,
                                    expense.splitMode.localizedLabel(),
                                    expense.shares.size,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = formatNonBreakingMoney(expense.totalAmount, uiState.currency),
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontFeatureSettings = "tnum",
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun MemberNetBalanceRow(
    summary: MemberBalanceSummary,
    currency: CurrencyOption,
    maxAbsNetBalance: Long = 0L,
) {
    val finColors = MaterialTheme.financeColors
    val netFormatted: String
    val pillLabel: String
    val statusColor: Color
    when {
        summary.netBalance > 0L -> {
            netFormatted = "+${formatNonBreakingMoney(summary.netBalance, currency)}"
            pillLabel = stringResource(R.string.group_balance_status_receivable)
            statusColor = finColors.income
        }
        summary.netBalance < 0L -> {
            netFormatted = formatNonBreakingMoney(summary.netBalance, currency)
            pillLabel = stringResource(R.string.group_balance_status_payable)
            statusColor = finColors.expense
        }
        else -> {
            netFormatted = formatNonBreakingMoney(0L, currency)
            pillLabel = stringResource(R.string.group_balance_status_settled)
            statusColor = MaterialTheme.colorScheme.onSurfaceVariant
        }
    }
    val trackBg = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f)
    val zeroTickColor = MaterialTheme.colorScheme.outlineVariant

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MemberAvatar(member = summary.member, size = 38.dp)
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = formatMemberDisplayName(summary.member.displayName, summary.member.isCurrentUser),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(
                        R.string.group_member_balance_detail,
                        formatNonBreakingMoney(summary.totalPaid, currency),
                        formatNonBreakingMoney(summary.totalOwed, currency),
                    ),
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = netFormatted,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum",
                    ),
                    color = statusColor,
                    maxLines = 1,
                    softWrap = false,
                )
                Text(
                    text = pillLabel,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                    color = statusColor.copy(alpha = 0.88f),
                    maxLines = 1,
                )
            }
        }

        if (maxAbsNetBalance > 0L) {
            val targetFraction = (abs(summary.netBalance).toFloat() / maxAbsNetBalance.toFloat()).coerceIn(0f, 1f)
            val reducedMotion = rememberReducedMotionEnabled()
            val fraction by animateFloatAsState(
                targetValue = targetFraction,
                animationSpec = if (reducedMotion) snap() else WalletMotion.SmoothSpring,
                label = "memberBalanceFraction",
            )
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp),
            ) {
                val corner = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                drawRoundRect(
                    color = trackBg,
                    cornerRadius = corner,
                )
                val centerX = size.width / 2f
                val halfWidth = centerX
                if (summary.netBalance > 0L && fraction > 0f) {
                    val fillW = (halfWidth * fraction).coerceAtLeast(3.dp.toPx())
                    drawRoundRect(
                        color = finColors.income,
                        topLeft = Offset(centerX, 0f),
                        size = Size(fillW, size.height),
                        cornerRadius = corner,
                    )
                } else if (summary.netBalance < 0L && fraction > 0f) {
                    val fillW = (halfWidth * fraction).coerceAtLeast(3.dp.toPx())
                    drawRoundRect(
                        color = finColors.expense,
                        topLeft = Offset((centerX - fillW).coerceAtLeast(0f), 0f),
                        size = Size(fillW, size.height),
                        cornerRadius = corner,
                    )
                }
                drawLine(
                    color = zeroTickColor,
                    start = Offset(centerX, 0f),
                    end = Offset(centerX, size.height),
                    strokeWidth = 1.2.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }
        }
    }
}

@Composable
private fun GroupMembersTab(
    uiState: GroupUiState,
    onIntent: (GroupIntent) -> Unit,
) {
    val group = uiState.selectedGroup ?: return
    val balanceByMember = remember(uiState.memberBalances) { uiState.memberBalances.associateBy { it.member.id } }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            top = 12.dp,
            end = 16.dp,
            bottom = GROUP_SCROLL_BOTTOM_CLEARANCE,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (!group.isArchived) {
            item(key = "members_add_btn") {
                OutlinedButton(
                    onClick = { onIntent(GroupIntent.OpenAddMemberSheet) },
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.primary,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp),
                ) {
                    Icon(Icons.Rounded.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.group_members_add_or_link),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }

        item(key = "members_list_card") {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.financeColors.cardBorder),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    group.members.forEachIndexed { idx, membership ->
                        if (idx > 0) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant,
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                        }
                        val net = balanceByMember[membership.member.id]?.netBalance ?: 0L
                        val isFormer = membership.status == GroupMemberStatus.FORMER
                        val balanceLabel = when {
                            net > 0L -> stringResource(
                                R.string.group_members_balance_receivable,
                                "+${formatNonBreakingMoney(net, uiState.currency)}",
                            )
                            net < 0L -> stringResource(
                                R.string.group_members_balance_payable,
                                formatNonBreakingMoney(abs(net), uiState.currency),
                            )
                            else -> stringResource(R.string.group_members_balance_settled)
                        }
                        val netColor = when {
                            net > 0L -> MaterialTheme.financeColors.income
                            net < 0L -> MaterialTheme.financeColors.expense
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        val adminRoleLabel = stringResource(R.string.group_members_role_admin)
                        val formerStatusLabel = stringResource(R.string.group_members_status_former)
                        val memberTitle = if (membership.member.isCurrentUser) {
                            stringResource(R.string.group_member_you_suffix, membership.member.displayName)
                        } else {
                            membership.member.displayName
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            MemberAvatar(member = membership.member, size = 40.dp)
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .semantics(mergeDescendants = true) {
                                        contentDescription = buildString {
                                            append(memberTitle)
                                            if (membership.role == GroupMemberRole.ADMIN) {
                                                append(", ")
                                                append(adminRoleLabel)
                                            }
                                            if (isFormer) {
                                                append(", ")
                                                append(formerStatusLabel)
                                            }
                                            append(", ")
                                            append(balanceLabel)
                                        }
                                    },
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = memberTitle,
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    if (membership.role == GroupMemberRole.ADMIN) {
                                        MemberTagBadge(
                                            adminRoleLabel,
                                            MaterialTheme.colorScheme.primaryContainer,
                                            MaterialTheme.colorScheme.onPrimaryContainer,
                                        )
                                    }
                                    if (isFormer) {
                                        MemberTagBadge(
                                            formerStatusLabel,
                                            MaterialTheme.colorScheme.surfaceVariant,
                                            MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                Text(
                                    text = balanceLabel,
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontWeight = if (net != 0L) FontWeight.SemiBold else FontWeight.Normal,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    color = netColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (net != 0L && !group.isArchived && !isFormer) {
                                    Text(
                                        text = stringResource(R.string.group_members_settle_before_remove),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (!group.isArchived && !isFormer) {
                                val removeCd = if (net == 0L) {
                                    stringResource(R.string.group_members_remove_cd, membership.member.displayName)
                                } else {
                                    stringResource(
                                        R.string.group_members_remove_blocked_cd,
                                        membership.member.displayName,
                                        balanceLabel,
                                    )
                                }
                                IconButton(
                                    onClick = { onIntent(GroupIntent.RequestRemoveMember(membership.member.id)) },
                                    modifier = Modifier.size(48.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.PersonRemove,
                                        contentDescription = removeCd,
                                        tint = if (net == 0L) {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        } else {
                                            MaterialTheme.colorScheme.error.copy(alpha = 0.5f)
                                        },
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
fun RemoveMemberDialog(
    state: RemoveMemberConfirmState,
    onIntent: (GroupIntent) -> Unit,
    currency: CurrencyOption = CurrencyOption.VND,
) {
    val blockedBalance = state.blockedUnsettledBalance
    if (blockedBalance != null) {
        val formattedBalance = formatNonBreakingMoney(kotlin.math.abs(blockedBalance), currency)
        AlertDialog(
            onDismissRequest = { onIntent(GroupIntent.DismissRemoveMemberConfirm) },
            title = { Text(stringResource(R.string.group_remove_member_blocked_title)) },
            text = {
                Text(
                    stringResource(
                        if (blockedBalance > 0L) {
                            R.string.group_remove_member_blocked_receivable_message
                        } else {
                            R.string.group_remove_member_blocked_payable_message
                        },
                        state.displayName,
                        formattedBalance,
                    ),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onIntent(GroupIntent.DismissRemoveMemberConfirm)
                        onIntent(GroupIntent.SelectDetailTab(GroupDetailTab.SETTLE))
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.group_remove_member_go_settle))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { onIntent(GroupIntent.DismissRemoveMemberConfirm) },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.group_remove_member_blocked_dismiss))
                }
            },
        )
        return
    }
    AlertDialog(
        onDismissRequest = { if (!state.isSubmitting) onIntent(GroupIntent.DismissRemoveMemberConfirm) },
        title = { Text(stringResource(R.string.group_remove_member_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.group_remove_member_message, state.displayName))
                GroupErrorBanner(message = state.errorMessage)
            }
        },
        confirmButton = {
            Button(
                onClick = { onIntent(GroupIntent.ConfirmRemoveMember) },
                enabled = !state.isSubmitting,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(
                    if (state.isSubmitting) stringResource(R.string.group_remove_member_loading)
                    else stringResource(R.string.group_remove_member_confirm),
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = { onIntent(GroupIntent.DismissRemoveMemberConfirm) },
                enabled = !state.isSubmitting,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.group_action_cancel))
            }
        },
    )
}

@Composable
private fun MemberTagBadge(
    label: String,
    bgColor: Color,
    fgColor: Color,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bgColor)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = fgColor,
        )
    }
}

@Composable
private fun ArchiveGroupDialog(
    state: ArchiveGroupConfirmState,
    currency: CurrencyOption,
    onIntent: (GroupIntent) -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!state.isSubmitting) onIntent(GroupIntent.DismissArchiveConfirm) },
        title = {
            Text(
                stringResource(
                    if (state.targetArchived) R.string.group_archive_dialog_title
                    else R.string.group_unarchive_dialog_title,
                ),
            )
        },
        text = {
            val warning = when {
                state.targetArchived && state.remainingUnsettledDebt > 0L -> stringResource(
                    R.string.group_archive_dialog_message_with_debt,
                    formatNonBreakingMoney(state.remainingUnsettledDebt, currency),
                )
                state.targetArchived -> stringResource(R.string.group_archive_dialog_message)
                else -> stringResource(R.string.group_unarchive_dialog_message)
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(warning)
                GroupErrorBanner(message = state.errorMessage)
            }
        },
        confirmButton = {
            Button(
                onClick = { onIntent(GroupIntent.ConfirmArchiveGroup) },
                enabled = !state.isSubmitting,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(
                    stringResource(
                        when {
                            state.isSubmitting && state.targetArchived -> R.string.group_archive_loading
                            state.isSubmitting -> R.string.group_unarchive_loading
                            state.targetArchived -> R.string.group_action_archive
                            else -> R.string.group_action_unarchive
                        },
                    ),
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = { onIntent(GroupIntent.DismissArchiveConfirm) },
                enabled = !state.isSubmitting,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.group_action_cancel))
            }
        },
    )
}

@Composable
private fun DeleteGroupDialog(
    state: DeleteGroupConfirmState,
    currency: CurrencyOption,
    onIntent: (GroupIntent) -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!state.isDeleting) onIntent(GroupIntent.DismissDeleteConfirm) },
        title = { Text(stringResource(R.string.group_delete_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.group_delete_dialog_message, state.group.name))
                GroupErrorBanner(message = state.errorMessage)
            }
        },
        confirmButton = {
            Button(
                onClick = { onIntent(GroupIntent.ConfirmDeleteGroup) },
                enabled = !state.isDeleting,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(
                    stringResource(
                        if (state.isDeleting) R.string.group_delete_loading
                        else R.string.group_action_delete_group,
                    ),
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = { onIntent(GroupIntent.DismissDeleteConfirm) },
                enabled = !state.isDeleting,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.group_action_cancel))
            }
        },
    )
}

@Preview(showBackground = true)
@Composable
private fun GroupDetailScreenLightPreview() {
    val hubPreview = previewHubUiState()
    val firstGroup = hubPreview.hubGroups.first().group
    val m0 = firstGroup.members[0].member
    val m1 = firstGroup.members[1].member
    val m2 = firstGroup.members[2].member
    Student_walletTheme(darkTheme = false) {
        GroupDetailScreen(
            uiState = hubPreview.copy(
                selectedGroupId = firstGroup.id,
                selectedGroup = firstGroup,
                totalGroupSpend = 2_450_000L,
                remainingUnsettledDebt = 420_000L,
                settlementCompletionRatio = 0.72f,
                optimizedTransfers = listOf(SettlementTransfer(m1, m0, 210_000L), SettlementTransfer(m2, m0, 210_000L)),
                memberBalances = listOf(
                    MemberBalanceSummary(m0, 1_500_000L, 1_080_000L, 0L, 0L, 420_000L),
                    MemberBalanceSummary(m1, 475_000L, 685_000L, 0L, 0L, -210_000L),
                    MemberBalanceSummary(m2, 475_000L, 685_000L, 0L, 0L, -210_000L),
                ),
            ),
            onIntent = {},
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun GroupDetailScreenDarkPreview() {
    val hubPreview = previewHubUiState()
    val firstGroup = hubPreview.hubGroups.first().group
    val m0 = firstGroup.members[0].member
    val m1 = firstGroup.members[1].member
    val m2 = firstGroup.members[2].member
    Student_walletTheme(darkTheme = true) {
        GroupDetailScreen(
            uiState = hubPreview.copy(
                selectedGroupId = firstGroup.id,
                selectedGroup = firstGroup,
                totalGroupSpend = 999_000_000L,
                remainingUnsettledDebt = 333_000_000L,
                settlementCompletionRatio = 0.67f,
                optimizedTransfers = listOf(SettlementTransfer(m2, m0, 333_000_000L)),
                memberBalances = listOf(
                    MemberBalanceSummary(m0, 999_000_000L, 666_000_000L, 0L, 0L, 333_000_000L),
                    MemberBalanceSummary(m1, 0L, 0L, 0L, 0L, 0L),
                    MemberBalanceSummary(m2, 0L, 333_000_000L, 0L, 0L, -333_000_000L),
                ),
            ),
            onIntent = {},
        )
    }
}
