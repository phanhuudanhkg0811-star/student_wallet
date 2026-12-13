package com.example.student_wallet.feature.group.ui

import androidx.compose.animation.AnimatedContent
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
import com.example.student_wallet.core.ui.theme.Student_walletTheme
import com.example.student_wallet.core.ui.theme.financeColors
import com.example.student_wallet.feature.group.ArchiveGroupConfirmState
import com.example.student_wallet.feature.group.DeleteGroupConfirmState
import com.example.student_wallet.feature.group.GroupDetailTab
import com.example.student_wallet.feature.group.GroupIntent
import com.example.student_wallet.feature.group.GroupUiState
import com.example.student_wallet.feature.group.R
import com.example.student_wallet.feature.group.ui.components.GROUP_SCROLL_BOTTOM_CLEARANCE
import com.example.student_wallet.feature.group.ui.components.GroupEmptyState
import com.example.student_wallet.feature.group.ui.components.GroupSettlementDial
import com.example.student_wallet.feature.group.ui.components.MemberAvatar
import com.example.student_wallet.feature.group.ui.components.SlidingSegmentedPill
import com.example.student_wallet.feature.group.ui.components.formatNonBreakingMoney
import com.example.student_wallet.feature.group.ui.components.rememberReducedMotionEnabled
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
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = { onIntent(GroupIntent.NavigateBackToHub) },
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Quay lại danh sách nhóm",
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
                    text = "${group.groupType.displayLabel} · Mặc định: ${group.defaultSplitMode.displayLabel}",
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
                    Icon(Icons.Rounded.MoreVert, contentDescription = "Tùy chọn nhóm")
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                ) {
                    if (!group.isArchived) {
                        DropdownMenuItem(
                            text = { Text("Sửa tên & quy tắc chia") },
                            leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onIntent(GroupIntent.OpenCreateGroupForm(group.id))
                            },
                        )
                    }
                    DropdownMenuItem(
                        text = {
                            Text(if (group.isArchived) "Khôi phục nhóm" else "Lưu trữ nhóm (chỉ đọc)")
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
                                text = "Xóa vĩnh viễn nhóm",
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
                        modifier = Modifier.height(48.dp),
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
            labelProvider = { it.label },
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
            DeleteGroupDialog(state = dialog, onIntent = onIntent)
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
    val maxAbsNetBalance = remember(uiState.memberBalances) {
        uiState.memberBalances.maxOfOrNull { abs(it.netBalance) } ?: 0L
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            top = 8.dp,
            end = 16.dp,
            bottom = GROUP_SCROLL_BOTTOM_CLEARANCE,
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp),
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
                                text = "Tổng chi tiêu nhóm",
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
                                    "Chưa tất toán: ${formatNonBreakingMoney(uiState.remainingUnsettledDebt, uiState.currency)}"
                                } else {
                                    "Đã cân bằng 0\u00A0đ · ${uiState.activeExpenses.size} khoản chi"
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
                            subtitle = "Tất toán",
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
                    Button(
                        onClick = { onIntent(GroupIntent.OpenExpenseComposer) },
                        enabled = !group.isArchived,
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
                                text = "Đã cân bằng",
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
                text = "Vị thế số dư thành viên",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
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
                    uiState.memberBalances.forEachIndexed { idx, summary ->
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
                    title = "Chưa có khoản chi nhóm nào",
                    subtitle = "Nhấn \"Thêm khoản chi\" để chia tiền theo 4 chế độ và tự động tính Min-Cash Flow.",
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
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Khoản chi gần đây",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    TextButton(
                        onClick = { onIntent(GroupIntent.SelectDetailTab(GroupDetailTab.TIMELINE)) },
                        modifier = Modifier.height(48.dp),
                    ) {
                        Text("Xem tất cả")
                    }
                }
            }

            items(
                items = uiState.activeExpenses.take(4),
                key = { "recent_exp_${it.id}" },
            ) { expense ->
                val payerName = group.members.firstOrNull { it.member.id == expense.payerMemberId }
                    ?.member?.displayName ?: "Thành viên"
                FinoraCard(
                    cornerRadius = 18.dp,
                    contentPadding = PaddingValues(14.dp),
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
                                text = "$payerName trả · ${expense.splitMode.displayLabel} · ${expense.shares.size} người",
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
            pillLabel = "Được nhận"
            statusColor = finColors.income
        }
        summary.netBalance < 0L -> {
            netFormatted = formatNonBreakingMoney(summary.netBalance, currency)
            pillLabel = "Cần trả"
            statusColor = finColors.expense
        }
        else -> {
            netFormatted = formatNonBreakingMoney(0L, currency)
            pillLabel = "Cân bằng"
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
                    text = if (summary.member.isCurrentUser) "${summary.member.displayName} (Tôi)" else summary.member.displayName,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "Chi ${formatNonBreakingMoney(summary.totalPaid, currency)} · Phần ${formatNonBreakingMoney(summary.totalOwed, currency)}",
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp),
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
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (summary.netBalance == 0L) trackBg else statusColor.copy(alpha = 0.13f),
                ) {
                    Text(
                        text = pillLabel,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = statusColor,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
            }
        }

        if (maxAbsNetBalance > 0L) {
            val fraction = (abs(summary.netBalance).toFloat() / maxAbsNetBalance.toFloat()).coerceIn(0f, 1f)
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
    val balanceByMember = uiState.memberBalances.associateBy { it.member.id }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            top = 10.dp,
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
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                ) {
                    Icon(Icons.Rounded.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Thêm hoặc liên kết thành viên (N-N)")
                }
            }
        }

        items(
            items = group.members,
            key = { "member_${it.member.id}" },
        ) { membership ->
            val net = balanceByMember[membership.member.id]?.netBalance ?: 0L
            val isFormer = membership.status == GroupMemberStatus.FORMER
            FinoraCard(
                cornerRadius = 18.dp,
                contentPadding = PaddingValues(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    MemberAvatar(member = membership.member, size = 42.dp)
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = if (membership.member.isCurrentUser) {
                                    "${membership.member.displayName} (Tôi)"
                                } else {
                                    membership.member.displayName
                                },
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            if (membership.role == GroupMemberRole.ADMIN) {
                                MemberTagBadge("Quản trị", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
                            }
                            if (isFormer) {
                                MemberTagBadge("Thành viên cũ", MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Text(
                            text = "Số dư ròng: ${formatNonBreakingMoney(net, uiState.currency)}",
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (!group.isArchived && !isFormer) {
                        IconButton(
                            onClick = { onIntent(GroupIntent.RemoveMemberFromGroup(membership.member.id)) },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PersonRemove,
                                contentDescription = "Gỡ thành viên",
                                tint = if (net == 0L) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.outline,
                            )
                        }
                    }
                }
            }
        }
    }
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
        onDismissRequest = { onIntent(GroupIntent.DismissArchiveConfirm) },
        title = {
            Text(if (state.targetArchived) "Lưu trữ nhóm?" else "Khôi phục nhóm?")
        },
        text = {
            val warning = if (state.targetArchived && state.remainingUnsettledDebt > 0L) {
                "Nhóm vẫn còn dư nợ chưa tất toán (${formatNonBreakingMoney(state.remainingUnsettledDebt, currency)}). Sau khi lưu trữ, nhóm chuyển sang chế độ chỉ đọc."
            } else if (state.targetArchived) {
                "Nhóm sẽ được chuyển sang danh sách Đã lưu trữ ở chế độ chỉ đọc."
            } else {
                "Nhóm sẽ trở lại trạng thái hoạt động bình thường."
            }
            Text(warning)
        },
        confirmButton = {
            Button(
                onClick = { onIntent(GroupIntent.ConfirmArchiveGroup) },
                enabled = !state.isSubmitting,
                modifier = Modifier.height(48.dp),
            ) {
                Text(if (state.targetArchived) "Lưu trữ" else "Khôi phục")
            }
        },
        dismissButton = {
            TextButton(
                onClick = { onIntent(GroupIntent.DismissArchiveConfirm) },
                modifier = Modifier.height(48.dp),
            ) {
                Text("Hủy")
            }
        },
    )
}

@Composable
private fun DeleteGroupDialog(
    state: DeleteGroupConfirmState,
    onIntent: (GroupIntent) -> Unit,
) {
    AlertDialog(
        onDismissRequest = { onIntent(GroupIntent.DismissDeleteConfirm) },
        title = { Text("Xóa vĩnh viễn nhóm?") },
        text = {
            Text(
                "Nhóm \"${state.group.name}\" đã cân bằng 0 đ. Toàn bộ lịch sử chi tiêu và tất toán trong nhóm sẽ bị xóa khỏi thiết bị (hồ sơ thành viên ở các nhóm khác vẫn giữ nguyên).",
            )
        },
        confirmButton = {
            Button(
                onClick = { onIntent(GroupIntent.ConfirmDeleteGroup) },
                enabled = !state.isDeleting,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
                modifier = Modifier.height(48.dp),
            ) {
                Text("Xóa nhóm")
            }
        },
        dismissButton = {
            TextButton(
                onClick = { onIntent(GroupIntent.DismissDeleteConfirm) },
                modifier = Modifier.height(48.dp),
            ) {
                Text("Hủy")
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
