package com.example.student_wallet.feature.group.sync

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.ui.components.FinoraCard
import com.example.student_wallet.core.ui.motion.AnimatedEntrance
import com.example.student_wallet.core.ui.motion.AnimatedMetricText
import com.example.student_wallet.core.ui.theme.financeColors
import com.example.student_wallet.feature.group.R
import com.example.student_wallet.feature.group.ui.components.DebtFlowConnector
import com.example.student_wallet.feature.group.ui.components.GROUP_SCROLL_BOTTOM_CLEARANCE
import com.example.student_wallet.feature.group.ui.components.GroupEmptyState
import com.example.student_wallet.feature.group.ui.components.GroupSettlementDial
import com.example.student_wallet.feature.group.ui.components.MemberAvatar
import com.example.student_wallet.feature.group.ui.components.SlidingSegmentedPill
import com.example.student_wallet.feature.group.ui.components.formatNonBreakingMoney
import com.example.student_wallet.feature.group.ui.components.rememberReducedMotionEnabled
import kotlin.math.roundToInt

@Composable
internal fun LinkedGroupDetailContent(
    detail: LinkedGroupDetail,
    currency: CurrencyOption,
    isLoading: Boolean,
    isStale: Boolean = false,
    blockedSettlementPairs: Set<LinkedSettlementPairKey> = emptySet(),
    loadingHistoryCollections: Set<LinkedHistoryCollection> = emptySet(),
    failedHistoryCollections: Map<LinkedHistoryCollection, GroupSyncMessage> = emptyMap(),
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onShowInviteQr: () -> Unit,
    onAddOfflineGuest: () -> Unit,
    onAddExpense: () -> Unit,
    onPayTransfer: (LinkedTransferSuggestion) -> Unit,
    onSettleOfflineTransfer: (LinkedTransferSuggestion) -> Unit,
    onRemindTransfer: (LinkedTransferSuggestion) -> Unit,
    onInspectSettlement: (LinkedSettlement) -> Unit,
    onLoadMoreHistory: (LinkedHistoryCollection) -> Unit = {},
    onRetryHistory: (LinkedHistoryCollection) -> Unit = {},
) {
    var tab by rememberSaveable(detail.group.id) { mutableIntStateOf(0) }
    val finColors = MaterialTheme.financeColors
    val reducedMotion = rememberReducedMotionEnabled()

    val remainingDebt = remember(detail.suggestedTransfers) {
        detail.suggestedTransfers.sumOf { it.amount }
    }
    val confirmedTotal = remember(detail) {
        detail.effectiveConfirmedSettlementTotal
    }
    val totalExpenseCount = remember(detail) {
        detail.effectiveExpenseCount
    }
    val pendingForMe = remember(detail) {
        detail.effectivePendingSettlementsForMe
    }
    val pendingCountForMe = remember(detail) {
        detail.effectivePendingCountForMe
    }
    val completionRatio = remember(remainingDebt, confirmedTotal, totalExpenseCount) {
        when {
            totalExpenseCount == 0 -> 1f
            remainingDebt <= 0L -> 1f
            confirmedTotal <= 0L -> 0f
            else -> (confirmedTotal.toFloat() / (confirmedTotal + remainingDebt).toFloat()).coerceIn(0f, 0.99f)
        }
    }
    val isCurrentUserAdmin = remember(detail.members) {
        detail.members.any { it.isCurrentUser && it.role.equals("ADMIN", ignoreCase = true) }
    }
    val orderedMembers = remember(detail.members) {
        val creditors = detail.members.filter { it.netBalance > 0L }.sortedByDescending { it.netBalance }
        val debtors = detail.members.filter { it.netBalance < 0L }.sortedBy { it.netBalance }
        val settled = detail.members.filter { it.netBalance == 0L }.sortedBy { it.displayName.lowercase() }
        creditors + debtors + settled
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.group_detail_back_cd),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = detail.group.name,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(
                        R.string.group_sync_detail_subtitle,
                        detail.group.inviteCode,
                        detail.members.size,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(
                onClick = onShowInviteQr,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(Icons.Rounded.QrCode2, contentDescription = stringResource(R.string.group_sync_invite_title))
            }
            IconButton(
                onClick = onRefresh,
                enabled = !isLoading,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(Icons.Rounded.Refresh, contentDescription = stringResource(R.string.group_sync_refresh))
            }
        }

        val hasPendingToConfirm = pendingCountForMe > 0 || pendingForMe.isNotEmpty()
        val hasUnsettled = detail.suggestedTransfers.isNotEmpty() || hasPendingToConfirm
        SlidingSegmentedPill(
            items = listOf(0, 1, 2),
            selectedItem = tab,
            labelProvider = { idx ->
                when (idx) {
                    0 -> stringResource(R.string.group_sync_tab_expenses)
                    1 -> stringResource(R.string.group_sync_tab_settle)
                    else -> stringResource(R.string.group_sync_tab_proofs)
                }
            },
            onSelect = { tab = it },
            badgeDotProvider = { idx -> idx == 1 && hasUnsettled },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        )

        AnimatedContent(
            targetState = tab,
            transitionSpec = {
                if (reducedMotion) {
                    fadeIn(tween(90)) togetherWith fadeOut(tween(90))
                } else {
                    val forward = targetState >= initialState
                    val shift = if (forward) 1 else -1
                    (slideInHorizontally(tween(200)) { w -> shift * w / 5 } + fadeIn(tween(200))) togetherWith
                        (slideOutHorizontally(tween(150)) { w -> -shift * w / 7 } + fadeOut(tween(140)))
                }
            },
            label = "linkedGroupTabSwitch",
            modifier = Modifier.weight(1f),
        ) { activeTab ->
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 8.dp,
                    bottom = GROUP_SCROLL_BOTTOM_CLEARANCE,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (activeTab) {
                    0 -> {
                        item(key = "detail_hero") {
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
                                                text = formatNonBreakingMoney(detail.group.totalSpend, currency),
                                                color = Color.White,
                                                style = MaterialTheme.typography.displaySmall.copy(fontFeatureSettings = "tnum"),
                                            )
                                            Text(
                                                text = if (remainingDebt > 0L) {
                                                    stringResource(
                                                        R.string.group_overview_unsettled_debt,
                                                        formatNonBreakingMoney(remainingDebt, currency),
                                                    )
                                                } else {
                                                    stringResource(
                                                        R.string.group_overview_settled_summary,
                                                        formatNonBreakingMoney(0L, currency),
                                                        totalExpenseCount,
                                                    )
                                                },
                                                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                                color = Color.White.copy(alpha = 0.88f),
                                            )
                                        }
                                        Spacer(Modifier.width(12.dp))
                                        GroupSettlementDial(
                                            progress = completionRatio,
                                            displayPercent = (completionRatio * 100f).roundToInt(),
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

                        item(key = "detail_quick_actions") {
                            AnimatedEntrance(index = 1) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Button(
                                        onClick = onAddExpense,
                                        shape = RoundedCornerShape(18.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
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
                                        onClick = { tab = 1 },
                                        shape = RoundedCornerShape(18.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp),
                                    ) {
                                        Icon(Icons.Rounded.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        if (detail.suggestedTransfers.isEmpty()) {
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
                                                        detail.suggestedTransfers.size,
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

                        item(key = "detail_members_header") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = stringResource(R.string.group_sync_members_heading, detail.members.size),
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onBackground,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                TextButton(
                                    onClick = onAddOfflineGuest,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                ) {
                                    Icon(Icons.Rounded.GroupAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = stringResource(R.string.group_sync_add_guest_short),
                                        style = MaterialTheme.typography.labelLarge,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                        }

                        item(key = "detail_members_card") {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(22.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, finColors.cardBorder),
                            ) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    orderedMembers.forEachIndexed { idx, member ->
                                        if (idx > 0) {
                                            HorizontalDivider(
                                                color = MaterialTheme.colorScheme.outlineVariant,
                                                modifier = Modifier.padding(horizontal = 16.dp),
                                            )
                                        }
                                        LinkedMemberBalanceRow(
                                            member = member,
                                            currency = currency,
                                        )
                                    }
                                }
                            }
                        }

                        if (detail.expenses.isEmpty() && totalExpenseCount == 0) {
                            item(key = "detail_expenses_empty") {
                                GroupEmptyState(
                                    title = stringResource(R.string.group_overview_empty_title),
                                    subtitle = stringResource(R.string.group_overview_empty_subtitle),
                                    icon = Icons.AutoMirrored.Rounded.ReceiptLong,
                                    actionLabel = stringResource(R.string.group_action_add_expense),
                                    onAction = onAddExpense,
                                )
                            }
                        } else if (detail.expenses.isNotEmpty()) {
                            item(key = "detail_expenses_header") {
                                Text(
                                    text = stringResource(R.string.group_overview_recent_expenses_title),
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onBackground,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                            }
                            items(detail.expenses, key = { "exp_${it.id}" }) { exp ->
                                val payerAvatar = remember(exp.payerUserId, exp.payerName) {
                                    linkedMemberToGroupMember(exp.payerUserId, exp.payerName)
                                }
                                FinoraCard(
                                    cornerRadius = 18.dp,
                                    contentPadding = PaddingValues(14.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        MemberAvatar(member = payerAvatar, size = 38.dp)
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(2.dp),
                                        ) {
                                            Text(
                                                text = exp.title,
                                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = "${exp.payerName} · ${formatSyncTimestamp(exp.createdAt)}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        Text(
                                            text = formatNonBreakingMoney(exp.totalAmount, currency),
                                            style = MaterialTheme.typography.titleSmall.copy(
                                                fontWeight = FontWeight.Bold,
                                                fontFeatureSettings = "tnum",
                                            ),
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                }
                            }
                        }
                        if (detail.historyPaging?.expensesNextCursor != null) {
                            item(key = "expenses_load_more") {
                                HistoryPageFooter(
                                    label = stringResource(R.string.group_sync_load_more_expenses),
                                    isLoading = LinkedHistoryCollection.EXPENSES in loadingHistoryCollections,
                                    error = failedHistoryCollections[LinkedHistoryCollection.EXPENSES],
                                    onLoadMore = { onLoadMoreHistory(LinkedHistoryCollection.EXPENSES) },
                                    onRetry = { onRetryHistory(LinkedHistoryCollection.EXPENSES) },
                                )
                            }
                        }
                    }

                    1 -> {
                        if (pendingForMe.isNotEmpty()) {
                            items(pendingForMe, key = { "pending_${it.id}" }) { st ->
                                val senderAvatar = remember(st.fromUserId, st.fromDisplayName) {
                                    linkedMemberToGroupMember(st.fromUserId, st.fromDisplayName)
                                }
                                Surface(
                                    shape = RoundedCornerShape(22.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        modifier = Modifier.padding(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            MemberAvatar(member = senderAvatar, size = 38.dp)
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = stringResource(
                                                        R.string.group_sync_incoming_confirm_title,
                                                        st.fromDisplayName,
                                                        formatNonBreakingMoney(st.amount, currency),
                                                    ),
                                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                )
                                                Text(
                                                    text = "${stringResource(R.string.group_sync_memo_display, st.transferMemo)} · #${st.verificationHash}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                        Button(
                                            onClick = { onInspectSettlement(st) },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 48.dp),
                                            shape = RoundedCornerShape(16.dp),
                                        ) {
                                            Icon(Icons.Rounded.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text(stringResource(R.string.group_sync_review_and_confirm_btn))
                                        }
                                    }
                                }
                            }
                        }
                        if (detail.historyPaging?.pendingForMeNextCursor != null) {
                            item(key = "pending_load_more") {
                                HistoryPageFooter(
                                    label = stringResource(R.string.group_sync_load_more_pending),
                                    isLoading = LinkedHistoryCollection.PENDING_FOR_ME in loadingHistoryCollections,
                                    error = failedHistoryCollections[LinkedHistoryCollection.PENDING_FOR_ME],
                                    onLoadMore = { onLoadMoreHistory(LinkedHistoryCollection.PENDING_FOR_ME) },
                                    onRetry = { onRetryHistory(LinkedHistoryCollection.PENDING_FOR_ME) },
                                )
                            }
                        }

                        if (detail.suggestedTransfers.isEmpty()) {
                            item(key = "settle_all_done") {
                                FinoraCard(cornerRadius = 22.dp, contentPadding = PaddingValues(20.dp)) {
                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Surface(
                                            shape = CircleShape,
                                            color = finColors.income.copy(alpha = 0.14f),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.CheckCircle,
                                                contentDescription = null,
                                                tint = finColors.income,
                                                modifier = Modifier
                                                    .padding(12.dp)
                                                    .size(30.dp),
                                            )
                                        }
                                        Text(
                                            text = stringResource(R.string.group_all_settled_title),
                                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                            textAlign = TextAlign.Center,
                                        )
                                    }
                                }
                            }
                        } else {
                            items(detail.suggestedTransfers, key = { "${it.fromUserId}_${it.toUserId}" }) { transfer ->
                                val fromMember = remember(transfer.fromUserId, transfer.fromDisplayName, transfer.isCurrentUserDebtor) {
                                    linkedMemberToGroupMember(
                                        userId = transfer.fromUserId,
                                        displayName = transfer.fromDisplayName,
                                        isCurrentUser = transfer.isCurrentUserDebtor,
                                    )
                                }
                                val toMember = remember(transfer.toUserId, transfer.toDisplayName, transfer.isCurrentUserCreditor) {
                                    linkedMemberToGroupMember(
                                        userId = transfer.toUserId,
                                        displayName = transfer.toDisplayName,
                                        isCurrentUser = transfer.isCurrentUserCreditor,
                                    )
                                }
                                val isBlocked = transfer.pairKey(detail.group.id) in blockedSettlementPairs
                                val paymentAmount = transfer.nextPaymentAmount
                                val canAct = paymentAmount > 0L && !isStale && !isBlocked
                                FinoraCard(
                                    cornerRadius = 22.dp,
                                    contentPadding = PaddingValues(16.dp),
                                ) {
                                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                        DebtFlowConnector(
                                            fromMember = fromMember,
                                            toMember = toMember,
                                            amount = transfer.amount,
                                            currency = currency,
                                        )

                                        if (transfer.isCappedInstallment) {
                                            InstallmentBreakdownCard(
                                                transfer = transfer,
                                                currency = currency,
                                            )
                                        }

                                        if (isBlocked) {
                                            Surface(
                                                shape = RoundedCornerShape(12.dp),
                                                color = finColors.budgetWarn.copy(alpha = 0.12f),
                                                border = BorderStroke(1.dp, finColors.budgetWarn.copy(alpha = 0.4f)),
                                                modifier = Modifier.fillMaxWidth(),
                                            ) {
                                                Text(
                                                    text = stringResource(R.string.group_sync_installment_pending_blocked),
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                )
                                            }
                                        }

                                        if (transfer.recipientBankProfile.isConfigured) {
                                            Surface(
                                                shape = RoundedCornerShape(12.dp),
                                                color = finColors.surfaceSubtle,
                                                border = BorderStroke(1.dp, finColors.cardBorder),
                                                modifier = Modifier.fillMaxWidth(),
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.AccountBalance,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.primary,
                                                        modifier = Modifier.size(16.dp),
                                                    )
                                                    Text(
                                                        text = "VietQR · ${transfer.recipientBankProfile.bankName} · ${transfer.recipientBankProfile.accountNumber}",
                                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                            }
                                        }

                                        when {
                                            canCurrentUserConfirmOfflineTransfer(transfer, isCurrentUserAdmin) -> {
                                                Button(
                                                    onClick = { onSettleOfflineTransfer(transfer) },
                                                    enabled = canAct,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .heightIn(min = 48.dp),
                                                    shape = RoundedCornerShape(16.dp),
                                                ) {
                                                    Icon(Icons.Rounded.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                                                    Spacer(Modifier.width(6.dp))
                                                    Text(
                                                        if (transfer.isCappedInstallment) {
                                                            stringResource(
                                                                R.string.group_sync_offline_settle_installment_btn,
                                                                formatNonBreakingMoney(paymentAmount, currency),
                                                            )
                                                        } else {
                                                            stringResource(R.string.group_sync_offline_settle_btn)
                                                        },
                                                    )
                                                }
                                            }

                                            transfer.isCurrentUserDebtor -> {
                                                Button(
                                                    onClick = { onPayTransfer(transfer) },
                                                    enabled = canAct,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .heightIn(min = 48.dp),
                                                    shape = RoundedCornerShape(16.dp),
                                                ) {
                                                    Icon(Icons.Rounded.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                                                    Spacer(Modifier.width(6.dp))
                                                    Text(
                                                        if (transfer.isCappedInstallment) {
                                                            stringResource(
                                                                R.string.group_sync_pay_vietqr_installment_btn,
                                                                formatNonBreakingMoney(paymentAmount, currency),
                                                            )
                                                        } else {
                                                            stringResource(R.string.group_sync_pay_vietqr_btn)
                                                        },
                                                    )
                                                }
                                            }

                                            transfer.isCurrentUserCreditor -> {
                                                OutlinedButton(
                                                    onClick = { onRemindTransfer(transfer) },
                                                    enabled = !isLoading && canAct,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .heightIn(min = 48.dp),
                                                    shape = RoundedCornerShape(16.dp),
                                                ) {
                                                    Icon(Icons.Rounded.NotificationsActive, contentDescription = null, modifier = Modifier.size(18.dp))
                                                    Spacer(Modifier.width(6.dp))
                                                    Text(
                                                        if (transfer.isCappedInstallment) {
                                                            stringResource(
                                                                R.string.group_sync_remind_installment_btn,
                                                                formatNonBreakingMoney(paymentAmount, currency),
                                                            )
                                                        } else {
                                                            stringResource(R.string.group_sync_remind_payment_btn)
                                                        },
                                                    )
                                                }
                                            }

                                            else -> {
                                                Text(
                                                    text = stringResource(
                                                        R.string.group_sync_waiting_online_payer,
                                                        transfer.fromDisplayName,
                                                    ),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    else -> {
                        if (detail.settlements.isEmpty()) {
                            item(key = "proofs_empty") {
                                GroupEmptyState(
                                    title = stringResource(R.string.group_sync_tab_proofs),
                                    subtitle = stringResource(R.string.group_sync_no_settlements),
                                    icon = Icons.Rounded.VerifiedUser,
                                )
                            }
                        } else {
                            items(detail.settlements, key = { "st_${it.id}" }) { st ->
                                val statusText = when (st.status) {
                                    LinkedSettlementStatus.CONFIRMED -> stringResource(R.string.group_sync_status_confirmed)
                                    LinkedSettlementStatus.PENDING_CONFIRMATION -> stringResource(R.string.group_sync_status_pending)
                                    LinkedSettlementStatus.REJECTED -> stringResource(R.string.group_sync_status_rejected)
                                }
                                val statusColor = when (st.status) {
                                    LinkedSettlementStatus.CONFIRMED -> finColors.income
                                    LinkedSettlementStatus.PENDING_CONFIRMATION -> finColors.budgetWarn
                                    LinkedSettlementStatus.REJECTED -> MaterialTheme.colorScheme.error
                                }
                                val statusBg = when (st.status) {
                                    LinkedSettlementStatus.CONFIRMED -> finColors.income.copy(alpha = 0.12f)
                                    LinkedSettlementStatus.PENDING_CONFIRMATION -> finColors.budgetWarn.copy(alpha = 0.14f)
                                    LinkedSettlementStatus.REJECTED -> MaterialTheme.colorScheme.errorContainer
                                }
                                val fromAvatar = remember(st.fromUserId, st.fromDisplayName) {
                                    linkedMemberToGroupMember(st.fromUserId, st.fromDisplayName)
                                }

                                FinoraCard(
                                    cornerRadius = 20.dp,
                                    contentPadding = PaddingValues(16.dp),
                                    onClick = { onInspectSettlement(st) },
                                ) {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        ) {
                                            MemberAvatar(member = fromAvatar, size = 36.dp)
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "${st.fromDisplayName} → ${st.toDisplayName}",
                                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Text(
                                                    text = formatSyncTimestamp(st.confirmedAt ?: st.submittedAt),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                            Surface(
                                                shape = RoundedCornerShape(99.dp),
                                                color = statusBg,
                                            ) {
                                                Text(
                                                    text = statusText,
                                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                    color = statusColor,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                )
                                            }
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = formatNonBreakingMoney(st.amount, currency),
                                                style = MaterialTheme.typography.titleMedium.copy(
                                                    fontWeight = FontWeight.ExtraBold,
                                                    fontFeatureSettings = "tnum",
                                                ),
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = finColors.surfaceSubtle,
                                            ) {
                                                Text(
                                                    text = "#${st.verificationHash.take(12)}",
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        fontWeight = FontWeight.SemiBold,
                                                        fontFeatureSettings = "tnum",
                                                    ),
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                )
                                            }
                                        }
                                        Text(
                                            text = stringResource(R.string.group_sync_tap_view_proof),
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                            }
                        }
                        if (detail.historyPaging?.settlementsNextCursor != null) {
                            item(key = "settlements_load_more") {
                                HistoryPageFooter(
                                    label = stringResource(R.string.group_sync_load_more_settlements),
                                    isLoading = LinkedHistoryCollection.SETTLEMENTS in loadingHistoryCollections,
                                    error = failedHistoryCollections[LinkedHistoryCollection.SETTLEMENTS],
                                    onLoadMore = { onLoadMoreHistory(LinkedHistoryCollection.SETTLEMENTS) },
                                    onRetry = { onRetryHistory(LinkedHistoryCollection.SETTLEMENTS) },
                                )
                            }
                        }

                        if (detail.auditLogs.isNotEmpty()) {
                            item(key = "audit_heading") {
                                Text(
                                    text = stringResource(R.string.group_sync_audit_heading),
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onBackground,
                                    modifier = Modifier.padding(top = 6.dp),
                                )
                            }
                            itemsIndexed(
                                items = detail.auditLogs,
                                key = { _, log -> "audit_${log.id}" },
                            ) { idx, log ->
                                val isFirst = idx == 0
                                val isLast = idx == detail.auditLogs.lastIndex
                                val rowShape = when {
                                    isFirst && isLast -> RoundedCornerShape(22.dp)
                                    isFirst -> RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
                                    isLast -> RoundedCornerShape(bottomStart = 22.dp, bottomEnd = 22.dp)
                                    else -> RoundedCornerShape(0.dp)
                                }
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = rowShape,
                                    color = MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(1.dp, finColors.cardBorder),
                                ) {
                                    Column(modifier = Modifier.fillMaxWidth()) {
                                        if (idx > 0) {
                                            HorizontalDivider(
                                                color = MaterialTheme.colorScheme.outlineVariant,
                                                modifier = Modifier.padding(horizontal = 16.dp),
                                            )
                                        }
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 16.dp, vertical = 12.dp),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            verticalAlignment = Alignment.Top,
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .padding(top = 5.dp)
                                                    .size(8.dp)
                                                    .clip(CircleShape)
                                                    .background(MaterialTheme.colorScheme.primary),
                                            )
                                            Column(
                                                modifier = Modifier.weight(1f),
                                                verticalArrangement = Arrangement.spacedBy(3.dp),
                                            ) {
                                                Text(
                                                    text = log.summary,
                                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                )
                                                val meta = buildString {
                                                    append(formatSyncTimestamp(log.createdAt))
                                                    if (log.verificationHash.isNotBlank()) {
                                                        append(" · #${log.verificationHash.take(12)}")
                                                    }
                                                }
                                                Text(
                                                    text = meta,
                                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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
        }
    }
}

@Composable
private fun LinkedMemberBalanceRow(
    member: LinkedGroupMember,
    currency: CurrencyOption,
) {
    val finColors = MaterialTheme.financeColors
    val avatarModel = remember(member.userId, member.displayName, member.isCurrentUser) {
        linkedMemberToGroupMember(member.userId, member.displayName, member.isCurrentUser)
    }
    val (balText, statusLabel, balColor) = when {
        member.netBalance > 0L -> Triple(
            "+${formatNonBreakingMoney(member.netBalance, currency)}",
            stringResource(R.string.group_balance_status_receivable),
            finColors.income,
        )
        member.netBalance < 0L -> Triple(
            "−${formatNonBreakingMoney(-member.netBalance, currency)}",
            stringResource(R.string.group_balance_status_payable),
            finColors.expense,
        )
        else -> Triple(
            formatNonBreakingMoney(0L, currency),
            stringResource(R.string.group_balance_status_settled),
            MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MemberAvatar(member = avatarModel, size = 38.dp)
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = if (member.isCurrentUser) {
                        stringResource(R.string.group_member_current_user_format, member.displayName)
                    } else {
                        member.displayName
                    },
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Surface(
                    shape = RoundedCornerShape(99.dp),
                    color = if (member.isGuest) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.primaryContainer
                    },
                ) {
                    Text(
                        text = stringResource(
                            if (member.isGuest) {
                                R.string.group_sync_member_badge_offline
                            } else {
                                R.string.group_sync_member_badge_online
                            },
                        ),
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = if (member.isGuest) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        },
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
            Text(
                text = when {
                    member.isGuest && member.contactEmail.isNotBlank() -> member.contactEmail
                    member.isGuest -> stringResource(R.string.group_sync_member_offline_hint)
                    member.bankProfile.isConfigured -> "VietQR · ${member.bankProfile.bankName}"
                    else -> member.email
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = balText,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum",
                ),
                color = balColor,
                maxLines = 1,
                softWrap = false,
            )
            Text(
                text = statusLabel,
                style = MaterialTheme.typography.labelSmall,
                color = balColor.copy(alpha = 0.85f),
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun HistoryPageFooter(
    label: String,
    isLoading: Boolean,
    error: GroupSyncMessage?,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
) {
    val resources = LocalResources.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (error != null) {
            Text(
                text = error.resolve(resources),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
            )
            OutlinedButton(
                onClick = onRetry,
                enabled = !isLoading,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) {
                Text(stringResource(R.string.group_sync_retry_load_more))
            }
        } else {
            OutlinedButton(
                onClick = onLoadMore,
                enabled = !isLoading,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) {
                if (isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.group_sync_loading_more))
                } else {
                    Text(label)
                }
            }
        }
    }
}

internal fun canCurrentUserConfirmOfflineTransfer(
    transfer: LinkedTransferSuggestion,
    isCurrentUserAdmin: Boolean,
): Boolean = transfer.involvesOfflineMember &&
    (isCurrentUserAdmin || transfer.isCurrentUserDebtor || transfer.isCurrentUserCreditor)
