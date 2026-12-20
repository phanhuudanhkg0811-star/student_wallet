package com.example.student_wallet.feature.group.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FlightTakeoff
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.HomeWork
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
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
import com.example.student_wallet.core.domain.model.SplitMode
import com.example.student_wallet.core.ui.components.FinoraCard
import com.example.student_wallet.core.ui.motion.AnimatedEntrance
import com.example.student_wallet.core.ui.motion.AnimatedMetricText
import com.example.student_wallet.core.ui.motion.WalletMotion
import com.example.student_wallet.core.ui.theme.Student_walletTheme
import com.example.student_wallet.core.ui.theme.financeColors
import com.example.student_wallet.feature.group.GroupHubFilter
import com.example.student_wallet.feature.group.GroupHubSummary
import com.example.student_wallet.feature.group.GroupIntent
import com.example.student_wallet.feature.group.GroupUiState
import com.example.student_wallet.feature.group.R
import com.example.student_wallet.feature.group.ui.components.CleanProgressTrack
import com.example.student_wallet.feature.group.ui.components.GROUP_SCROLL_BOTTOM_CLEARANCE
import com.example.student_wallet.feature.group.ui.components.GroupEmptyState
import com.example.student_wallet.feature.group.ui.components.GroupErrorState
import com.example.student_wallet.feature.group.ui.components.GroupShimmerCard
import com.example.student_wallet.feature.group.ui.components.MemberAvatarStack
import com.example.student_wallet.feature.group.ui.components.SlidingSegmentedPill
import com.example.student_wallet.feature.group.ui.components.formatNonBreakingMoney
import com.example.student_wallet.feature.group.ui.components.localizedLabel
import kotlin.math.roundToInt

/**
 * Stitch G1: Group Hub screen — asymmetric Emerald hero, Active/Archived segmented filter,
 * staggered animated group cards, shimmer loading, and purposeful empty states.
 */
@Composable
fun GroupHubScreen(
    uiState: GroupUiState,
    onIntent: (GroupIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val visibleGroups = uiState.hubGroups.filter { summary ->
        when (uiState.hubFilter) {
            GroupHubFilter.ACTIVE -> !summary.group.isArchived
            GroupHubFilter.ARCHIVED -> summary.group.isArchived
        }
    }
    val activeCount = uiState.hubGroups.count { !it.group.isArchived }
    val archivedCount = uiState.hubGroups.count { it.group.isArchived }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(
            start = 16.dp,
            top = 14.dp,
            end = 16.dp,
            bottom = GROUP_SCROLL_BOTTOM_CLEARANCE,
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "hub_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.group_tab_title),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = stringResource(R.string.group_hero_eyebrow),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Button(
                    onClick = { onIntent(GroupIntent.OpenCreateGroupForm()) },
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.height(48.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.group_action_create_short),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                    )
                }
            }
        }

        item(key = "hub_hero") {
            AnimatedEntrance(index = 0) {
                GroupHubHeroCard(
                    totalActiveSpend = uiState.totalActiveSpend,
                    totalUserReceivable = uiState.totalUserReceivable,
                    totalUserPayable = uiState.totalUserPayable,
                    unsettledGroupCount = uiState.unsettledGroupCount,
                    activeGroupCount = activeCount,
                    currency = uiState.currency,
                )
            }
        }

        item(key = "hub_filter_row") {
            AnimatedEntrance(index = 1) {
                val activeLabel = "${stringResource(R.string.group_filter_active)} ($activeCount)"
                val archivedLabel = "${stringResource(R.string.group_filter_archived)} ($archivedCount)"
                SlidingSegmentedPill(
                    items = GroupHubFilter.entries,
                    selectedItem = uiState.hubFilter,
                    labelProvider = { filter ->
                        when (filter) {
                            GroupHubFilter.ACTIVE -> activeLabel
                            GroupHubFilter.ARCHIVED -> archivedLabel
                        }
                    },
                    onSelect = { onIntent(GroupIntent.SelectHubFilter(it)) },
                )
            }
        }

        if (uiState.loadError != null) {
            item(key = "hub_error") {
                GroupErrorState(
                    message = uiState.loadError,
                    onRetry = { onIntent(GroupIntent.RetryLoad) },
                )
            }
        } else if (uiState.isLoading) {
            items(count = 3, key = { "shimmer_$it" }) {
                GroupShimmerCard()
            }
        } else if (visibleGroups.isEmpty()) {
            item(key = "hub_empty_${uiState.hubFilter.name}") {
                AnimatedEntrance(index = 2) {
                    if (uiState.hubFilter == GroupHubFilter.ACTIVE) {
                        GroupEmptyState(
                            title = stringResource(R.string.group_empty_title),
                            subtitle = stringResource(R.string.group_empty_subtitle),
                            icon = Icons.Rounded.Groups,
                            actionLabel = stringResource(R.string.group_action_create),
                            onAction = { onIntent(GroupIntent.OpenCreateGroupForm()) },
                        )
                    } else {
                        GroupEmptyState(
                            title = stringResource(R.string.group_archived_empty_title),
                            subtitle = stringResource(R.string.group_archived_empty_subtitle),
                            icon = Icons.Rounded.Inventory2,
                        )
                    }
                }
            }
        } else {
            itemsIndexed(
                items = visibleGroups,
                key = { _, item -> item.group.id },
            ) { index, summary ->
                AnimatedEntrance(index = index + 2) {
                    GroupHubCard(
                        summary = summary,
                        currency = uiState.currency,
                        onClick = { onIntent(GroupIntent.OpenGroupDetail(summary.group.id)) },
                    )
                }
            }
        }
    }
}

@Composable
private fun GroupHubHeroCard(
    totalActiveSpend: Long,
    totalUserReceivable: Long,
    totalUserPayable: Long,
    unsettledGroupCount: Int,
    activeGroupCount: Int,
    currency: CurrencyOption,
) {
    val finColors = MaterialTheme.financeColors
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = Color.Transparent,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    brush = Brush.linearGradient(
                        colors = listOf(finColors.heroBannerStart, finColors.heroBannerEnd),
                    ),
                ),
        ) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val anchor = Offset(size.width * 0.88f, size.height * 0.16f)
                val radii = listOf(46.dp.toPx(), 78.dp.toPx(), 112.dp.toPx(), 148.dp.toPx())
                radii.forEachIndexed { idx, radius ->
                    drawCircle(
                        color = finColors.heroGlow.copy(alpha = 0.16f - idx * 0.03f),
                        radius = radius,
                        center = anchor,
                        style = Stroke(width = 1.25.dp.toPx()),
                    )
                }
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(finColors.heroGlow.copy(alpha = 0.18f), Color.Transparent),
                        center = anchor,
                        radius = 136.dp.toPx(),
                    ),
                    radius = 136.dp.toPx(),
                    center = anchor,
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.group_hero_active_title),
                        style = MaterialTheme.typography.labelLarge,
                        color = Color.White.copy(alpha = 0.86f),
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(finColors.heroPillBackground)
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.group_hero_active_count, activeGroupCount),
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White,
                        )
                    }
                }

                AnimatedMetricText(
                    text = formatNonBreakingMoney(totalActiveSpend, currency),
                    color = Color.White,
                    style = MaterialTheme.typography.displaySmall.copy(fontFeatureSettings = "tnum"),
                )

                AnimatedContent(
                    targetState = unsettledGroupCount,
                    transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(150)) },
                    label = "hubUnsettledBadge",
                ) { count ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = if (count > 0) Icons.Rounded.Groups else Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = finColors.heroGlow,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = if (count > 0) {
                                stringResource(R.string.group_hero_unsettled_summary, count)
                            } else {
                                stringResource(R.string.group_hero_all_settled)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.88f),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(2.dp))

                Text(
                    text = stringResource(R.string.group_hero_position_context),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.72f),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    HeroPositionPill(
                        label = stringResource(R.string.group_hero_receivable_label),
                        amountText = "+${formatNonBreakingMoney(totalUserReceivable, currency)}",
                        icon = Icons.Rounded.ArrowDownward,
                        accentColor = finColors.heroGlow,
                        modifier = Modifier.weight(1f),
                    )
                    HeroPositionPill(
                        label = stringResource(R.string.group_hero_payable_label),
                        amountText = formatNonBreakingMoney(totalUserPayable, currency),
                        icon = Icons.Rounded.ArrowUpward,
                        accentColor = finColors.budgetWarn,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroPositionPill(
    label: String,
    amountText: String,
    icon: ImageVector,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    val finColors = MaterialTheme.financeColors
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = finColors.heroPillBackground,
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f)),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.82f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            AnimatedMetricText(
                text = amountText,
                color = Color.White,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum",
                ),
            )
        }
    }
}

@Composable
private fun GroupHubCard(
    summary: GroupHubSummary,
    currency: CurrencyOption,
    onClick: () -> Unit,
) {
    val group = summary.group
    val activeMembers = group.members
        .filter { it.status == GroupMemberStatus.ACTIVE }
        .map { it.member }
    val typeIcon = when (group.groupType) {
        GroupType.ROOMMATE -> Icons.Rounded.HomeWork
        GroupType.TRAVEL -> Icons.Rounded.FlightTakeoff
        GroupType.CUSTOM -> Icons.Rounded.Groups
    }
    val progress by animateFloatAsState(
        targetValue = summary.settledRatio.coerceIn(0f, 1f),
        animationSpec = WalletMotion.SmoothSpring,
        label = "groupSettledProgress",
    )

    FinoraCard(
        cornerRadius = 22.dp,
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = typeIcon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(22.dp),
                )
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = group.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (group.isArchived) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Archive,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(11.dp),
                                )
                                Text(
                                    text = stringResource(R.string.group_badge_archived),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                Text(
                    text = stringResource(
                        R.string.group_hub_card_meta,
                        group.groupType.localizedLabel(),
                        activeMembers.size,
                        summary.activeExpenseCount,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            MemberAvatarStack(members = activeMembers)
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = formatNonBreakingMoney(summary.totalSpend, currency),
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum",
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                val debtText = if (summary.remainingUnsettledDebt > 0L) {
                    stringResource(
                        R.string.group_hub_card_remaining_debt,
                        formatNonBreakingMoney(summary.remainingUnsettledDebt, currency),
                    )
                } else {
                    stringResource(
                        R.string.group_hub_card_settled_zero,
                        formatNonBreakingMoney(0L, currency),
                    )
                }
                Text(
                    text = debtText,
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    color = if (summary.remainingUnsettledDebt > 0L) {
                        MaterialTheme.financeColors.budgetWarn
                    } else {
                        MaterialTheme.financeColors.income
                    },
                )
            }
        }

        val barColor = if (summary.remainingUnsettledDebt > 0L) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.financeColors.income
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CleanProgressTrack(
                progress = progress,
                barColor = barColor,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "${(progress * 100f).roundToInt()}%",
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum",
                ),
                color = barColor,
                maxLines = 1,
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun GroupHubScreenLightPreview() {
    Student_walletTheme(darkTheme = false) {
        GroupHubScreen(uiState = previewHubUiState(), onIntent = {})
    }
}

@Preview(showBackground = true)
@Composable
private fun GroupHubScreenDarkPreview() {
    Student_walletTheme(darkTheme = true) {
        GroupHubScreen(uiState = previewHubUiState(), onIntent = {})
    }
}

internal fun previewHubUiState(): GroupUiState {
    val thai = GroupMember(1L, "Anh Thái", 0xFF0A6847L, isCurrentUser = true)
    val minh = GroupMember(2L, "Minh", 0xFF285F75L)
    val huy = GroupMember(3L, "Nguyễn Thị Thanh Huyền", 0xFFE08A00L)
    val group = ExpenseGroup(
        id = 1L,
        name = "Trọ Linh Trung",
        groupType = GroupType.ROOMMATE,
        defaultSplitMode = SplitMode.EQUAL,
        adminMemberId = 1L,
        members = listOf(
            GroupMembership(1L, thai, GroupMemberRole.ADMIN, GroupMemberStatus.ACTIVE, 1L),
            GroupMembership(1L, minh, GroupMemberRole.MEMBER, GroupMemberStatus.ACTIVE, 1L),
            GroupMembership(1L, huy, GroupMemberRole.MEMBER, GroupMemberStatus.ACTIVE, 1L),
        ),
    )
    val tripGroup = ExpenseGroup(
        id = 2L,
        name = "Đà Lạt 2026",
        groupType = GroupType.TRAVEL,
        defaultSplitMode = SplitMode.BY_ITEM,
        adminMemberId = 2L,
        members = listOf(
            GroupMembership(2L, thai, GroupMemberRole.MEMBER, GroupMemberStatus.ACTIVE, 1L),
            GroupMembership(2L, minh, GroupMemberRole.ADMIN, GroupMemberStatus.ACTIVE, 1L),
        ),
    )
    return GroupUiState(
        isLoading = false,
        hubGroups = listOf(
            GroupHubSummary(
                group = group,
                activeExpenseCount = 6,
                totalSpend = 2_450_000L,
                remainingUnsettledDebt = 420_000L,
                settledRatio = 0.65f,
                currentUserNetBalance = 420_000L,
            ),
            GroupHubSummary(
                group = tripGroup,
                activeExpenseCount = 3,
                totalSpend = 1_180_000L,
                remainingUnsettledDebt = 85_000L,
                settledRatio = 0.85f,
                currentUserNetBalance = -85_000L,
            ),
        ),
        totalActiveSpend = 3_630_000L,
        unsettledGroupCount = 2,
        totalUserReceivable = 420_000L,
        totalUserPayable = 85_000L,
        allMembers = listOf(thai, minh, huy),
    )
}
