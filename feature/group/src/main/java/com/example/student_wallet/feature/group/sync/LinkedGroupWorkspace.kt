package com.example.student_wallet.feature.group.sync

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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.ManageAccounts
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.account.LinkedAccountSession
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.GroupMember
import com.example.student_wallet.core.ui.components.FinoraCard
import com.example.student_wallet.core.ui.motion.AnimatedEntrance
import com.example.student_wallet.core.ui.motion.AnimatedMetricText
import com.example.student_wallet.core.ui.theme.financeColors
import com.example.student_wallet.feature.group.R
import com.example.student_wallet.feature.group.ui.components.CleanProgressTrack
import com.example.student_wallet.feature.group.ui.components.GROUP_SCROLL_BOTTOM_CLEARANCE
import com.example.student_wallet.feature.group.ui.components.GroupEmptyState
import com.example.student_wallet.feature.group.ui.components.MemberAvatar
import com.example.student_wallet.feature.group.ui.components.formatNonBreakingMoney
import kotlin.math.abs
import kotlin.math.roundToInt

private val LINKED_AVATAR_PALETTE = longArrayOf(
    0xFF0A6847L, // Deep Emerald
    0xFF285F75L, // Ocean Slate
    0xFFE08A00L, // Warm Amber
    0xFF0E7C66L, // Jade Teal
    0xFF2B6CB0L, // Cobalt Blue
    0xFFC05621L, // Terracotta
    0xFF3E6155L, // Forest Sage
    0xFF7B5B3AL, // Espresso Brown
)

internal fun linkedAvatarColorHex(userId: Long, displayName: String = ""): Long {
    val seed = abs(userId * 31L + displayName.hashCode().toLong())
    return LINKED_AVATAR_PALETTE[(seed % LINKED_AVATAR_PALETTE.size).toInt()]
}

internal fun linkedMemberToGroupMember(
    userId: Long,
    displayName: String,
    isCurrentUser: Boolean = false,
): GroupMember = GroupMember(
    id = userId,
    displayName = displayName,
    avatarColorHex = linkedAvatarColorHex(userId, displayName),
    isCurrentUser = isCurrentUser,
)

private val GroupSyncUiState.expenseDraftOwner: LinkedExpenseDraftOwner?
    get() = LinkedExpenseDraftOwner.from(session, selectedDetail?.group?.id)

internal fun revalidateActiveTransferSheet(
    active: LinkedTransferSuggestion?,
    detail: LinkedGroupDetail?,
    isStale: Boolean,
    isLoggedIn: Boolean,
    blockedPairs: Set<LinkedSettlementPairKey>,
): LinkedTransferSuggestion? {
    if (active == null || detail == null || isStale || !isLoggedIn) return null
    val matching = detail.suggestedTransfers.firstOrNull {
        it.fromUserId == active.fromUserId && it.toUserId == active.toUserId
    } ?: return null
    if (matching.pairKey(detail.group.id) in blockedPairs) return null
    if (matching.nextPaymentAmount <= 0L) return null
    if (matching.amount != active.amount || matching.nextPaymentAmount != active.nextPaymentAmount) {
        return null
    }
    return active
}

@Composable
internal fun LinkedGroupWorkspace(
    uiState: GroupSyncUiState,
    viewModel: GroupSyncViewModel,
    isAppLocked: Boolean,
    onOpenAccountSettings: () -> Unit,
    onShowLocalMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    var showCreateDialog by remember { mutableStateOf(false) }
    var showJoinDialog by remember { mutableStateOf(false) }
    var showInviteQr by remember { mutableStateOf(false) }
    var showAddGuestDialog by remember { mutableStateOf(false) }
    val expenseOwner = uiState.expenseDraftOwner
    var expenseDraft by remember { mutableStateOf<LinkedExpenseDraft?>(null) }
    var showNotificationInbox by remember { mutableStateOf(false) }
    var activePayTransfer by remember { mutableStateOf<LinkedTransferSuggestion?>(null) }
    var activeOfflineSettleTransfer by remember { mutableStateOf<LinkedTransferSuggestion?>(null) }

    DisposableEffect(expenseOwner) {
        onDispose { if (expenseDraft?.owner == expenseOwner) expenseDraft = null }
    }

    LaunchedEffect(
        uiState.selectedDetail,
        uiState.selectedDetailStale,
        uiState.session.isLoggedIn,
        uiState.blockedSettlementPairs,
    ) {
        activePayTransfer = revalidateActiveTransferSheet(
            active = activePayTransfer,
            detail = uiState.selectedDetail,
            isStale = uiState.selectedDetailStale,
            isLoggedIn = uiState.session.isLoggedIn,
            blockedPairs = uiState.blockedSettlementPairs,
        )
        activeOfflineSettleTransfer = revalidateActiveTransferSheet(
            active = activeOfflineSettleTransfer,
            detail = uiState.selectedDetail,
            isStale = uiState.selectedDetailStale,
            isLoggedIn = uiState.session.isLoggedIn,
            blockedPairs = uiState.blockedSettlementPairs,
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        if (uiState.isLoading) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
        }
        if (uiState.pendingOutboxCount > 0) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
            ) {
                Text(
                    text = stringResource(R.string.group_sync_outbox_pending, uiState.pendingOutboxCount),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }
        uiState.terminalOutboxErrors.forEach { entry ->
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.errorContainer,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (entry.lastError == OUTBOX_ERROR_MISSING_PROOF) {
                            stringResource(R.string.group_sync_outbox_missing_proof)
                        } else {
                            entry.lastError.orEmpty().ifBlank { stringResource(R.string.group_sync_connect_error) }
                        },
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                    TextButton(onClick = { viewModel.retryOutboxEntry(entry.mutationId) }) {
                        Text(stringResource(R.string.group_sync_outbox_retry))
                    }
                    TextButton(onClick = { viewModel.dismissOutboxEntry(entry.mutationId) }) {
                        Text(stringResource(R.string.group_sync_outbox_dismiss))
                    }
                }
            }
        }
        uiState.errorMessage?.let { err ->
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.errorContainer,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = err.resolve(androidx.compose.ui.platform.LocalResources.current),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                    TextButton(onClick = viewModel::clearError) {
                        Text(stringResource(R.string.group_action_close))
                    }
                }
            }
        }

        val detail = uiState.selectedDetail
        when {
            !uiState.session.isLoggedIn -> {
                LinkedSignInRequiredContent(
                    onOpenAccountSettings = onOpenAccountSettings,
                )
            }

            detail != null -> {
                LinkedGroupDetailContent(
                    detail = detail,
                    currency = uiState.currency,
                    isLoading = uiState.isLoading,
                    isStale = uiState.selectedDetailStale,
                    blockedSettlementPairs = uiState.blockedSettlementPairs,
                    loadingHistoryCollections = uiState.loadingHistoryCollections,
                    failedHistoryCollections = uiState.failedHistoryCollections,
                    onBack = viewModel::closeGroupDetail,
                    onRefresh = viewModel::refreshCurrentDetail,
                    onShowInviteQr = { showInviteQr = true },
                    onAddOfflineGuest = { showAddGuestDialog = true },
                    onAddExpense = {
                        if (expenseOwner != null && expenseOwner == viewModel.uiState.value.expenseDraftOwner) {
                            expenseDraft = LinkedExpenseDraft(expenseOwner)
                        }
                    },
                    onPayTransfer = { transfer ->
                        if (
                            !uiState.selectedDetailStale &&
                            transfer.nextPaymentAmount > 0L &&
                            transfer.pairKey(detail.group.id) !in uiState.blockedSettlementPairs
                        ) {
                            activePayTransfer = transfer
                        }
                    },
                    onSettleOfflineTransfer = { transfer ->
                        if (
                            !uiState.selectedDetailStale &&
                            transfer.nextPaymentAmount > 0L &&
                            transfer.pairKey(detail.group.id) !in uiState.blockedSettlementPairs
                        ) {
                            activeOfflineSettleTransfer = transfer
                        }
                    },
                    onRemindTransfer = { transfer ->
                        if (
                            !uiState.selectedDetailStale &&
                            transfer.nextPaymentAmount > 0L &&
                            transfer.pairKey(detail.group.id) !in uiState.blockedSettlementPairs
                        ) {
                            viewModel.remindDebtor(
                                groupId = detail.group.id,
                                toUserId = transfer.fromUserId,
                                toDisplayName = transfer.fromDisplayName,
                                amount = transfer.nextPaymentAmount,
                            )
                        }
                    },
                    onInspectSettlement = { settlement ->
                        viewModel.loadSettlementProof(detail.group.id, settlement.id)
                    },
                    onLoadMoreHistory = viewModel::loadNextHistoryPage,
                    onRetryHistory = viewModel::retryHistoryPage,
                )
            }

            else -> {
                LinkedGroupsHubContent(
                    session = uiState.session,
                    groups = uiState.groups,
                    currency = uiState.currency,
                    isLoading = uiState.isLoading,
                    unreadNotificationCount = uiState.unreadNotificationCount,
                    onOpenNotifications = {
                        showNotificationInbox = true
                        viewModel.refreshNotifications()
                    },
                    onRefresh = viewModel::refreshGroups,
                    onOpenAccountSettings = onOpenAccountSettings,
                    onCreateGroup = { showCreateDialog = true },
                    onJoinGroup = { showJoinDialog = true },
                    onOpenGroup = viewModel::openGroupDetail,
                )
            }
        }
    }

    if (!isAppLocked) {
        if (showCreateDialog) {
            CreateLinkedGroupDialog(
                isBusy = uiState.isLoading,
                onDismiss = { showCreateDialog = false },
                onCreate = { name, desc ->
                    showCreateDialog = false
                    viewModel.createLinkedGroup(name, desc)
                },
            )
        }

        if (showJoinDialog) {
            JoinLinkedGroupDialog(
                isBusy = uiState.isLoading,
                onDismiss = { showJoinDialog = false },
                onJoin = { code ->
                    showJoinDialog = false
                    viewModel.joinLinkedGroup(code)
                },
            )
        }

        val detail = uiState.selectedDetail
        if (showInviteQr && detail != null) {
            InviteQrDialog(
                groupName = detail.group.name,
                inviteCode = detail.group.inviteCode,
                inviteQrPayload = detail.group.inviteQrPayload,
                onCopyCode = {
                    copyToClipboard(context, "InviteCode", detail.group.inviteCode)
                    onShowLocalMessage(resources.getString(R.string.group_sync_copied_hint, detail.group.inviteCode))
                },
                onDismiss = { showInviteQr = false },
            )
        }

        if (showAddGuestDialog && detail != null) {
            AddOfflineGuestDialog(
                isBusy = uiState.isLoading,
                onDismiss = { showAddGuestDialog = false },
                onAdd = { name, contactEmail ->
                    showAddGuestDialog = false
                    viewModel.addOfflineGuestMember(detail.group.id, name, contactEmail)
                },
            )
        }

        val draft = expenseDraft?.forOwner(expenseOwner)
        if (draft != null && detail != null) {
            key(draft.owner, draft) {
                AddLinkedExpenseSheet(
                    members = detail.members,
                    currency = uiState.currency,
                    isBusy = uiState.isLoading,
                    onDismiss = { if (expenseDraft === draft) expenseDraft = null },
                    onSubmit = submit@{ title, amount, payerUserId, participantIds, note ->
                        if (expenseDraft !== draft || draft.forOwner(viewModel.uiState.value.expenseDraftOwner) == null) {
                            return@submit
                        }
                        if (viewModel.addSharedExpense(draft.owner, title, amount, payerUserId, participantIds, note)) {
                            expenseDraft = null
                        }
                    },
                )
            }
        }

        val payTransfer = activePayTransfer
        if (
            payTransfer != null &&
            detail != null &&
            !uiState.selectedDetailStale &&
            payTransfer.nextPaymentAmount > 0L &&
            payTransfer.pairKey(detail.group.id) !in uiState.blockedSettlementPairs
        ) {
            LinkedVietQrPaySheet(
                transfer = payTransfer,
                currency = uiState.currency,
                isBusy = uiState.isLoading,
                onDismiss = { activePayTransfer = null },
                onSubmitTransfer = { memo, ref, note, proofBase64 ->
                    activePayTransfer = null
                    viewModel.submitSettlement(
                        groupId = detail.group.id,
                        toUserId = payTransfer.toUserId,
                        amount = payTransfer.nextPaymentAmount,
                        transferMemo = memo,
                        transactionRef = ref,
                        note = note,
                        proofImageBase64 = proofBase64,
                    )
                },
            )
        }

        val offlineTransfer = activeOfflineSettleTransfer
        if (
            offlineTransfer != null &&
            detail != null &&
            !uiState.selectedDetailStale &&
            offlineTransfer.nextPaymentAmount > 0L &&
            offlineTransfer.pairKey(detail.group.id) !in uiState.blockedSettlementPairs
        ) {
            OfflineMemberSettleSheet(
                transfer = offlineTransfer,
                currency = uiState.currency,
                isBusy = uiState.isLoading,
                onDismiss = { activeOfflineSettleTransfer = null },
                onConfirmOnSpot = { memo, ref, note, proofBase64, notifyEmail ->
                    activeOfflineSettleTransfer = null
                    viewModel.confirmOfflineMemberSettlement(
                        groupId = detail.group.id,
                        groupName = detail.group.name,
                        fromUserId = offlineTransfer.fromUserId,
                        fromName = offlineTransfer.fromDisplayName,
                        toUserId = offlineTransfer.toUserId,
                        toName = offlineTransfer.toDisplayName,
                        amount = offlineTransfer.nextPaymentAmount,
                        transferMemo = memo,
                        transactionRef = ref,
                        note = note,
                        proofImageBase64 = proofBase64,
                        notifyEmail = notifyEmail,
                    )
                },
            )
        }

        val proof = uiState.activeProof
        if (proof != null && detail != null) {
            val matchingSettlement = detail.findSettlementById(proof.id)
            val canConfirmProof = !uiState.selectedDetailStale &&
                matchingSettlement?.canConfirm == true &&
                matchingSettlement.status == LinkedSettlementStatus.PENDING_CONFIRMATION &&
                proof.status == LinkedSettlementStatus.PENDING_CONFIRMATION
            ProofVerificationDialog(
                proof = proof,
                canConfirm = canConfirmProof,
                currency = uiState.currency,
                isBusy = uiState.isLoading,
                onConfirm = {
                    if (canConfirmProof) viewModel.confirmSettlement(detail.group.id, proof.id)
                },
                onReject = { reason ->
                    if (canConfirmProof) viewModel.rejectSettlement(detail.group.id, proof.id, reason)
                },
                onDismiss = { viewModel.dismissProof() },
            )
        }

        if (showNotificationInbox) {
            LinkedNotificationInboxSheet(
                notifications = uiState.notifications,
                unreadCount = uiState.unreadNotificationCount,
                nextCursor = uiState.notificationsNextCursor,
                isLoadingOlder = uiState.isLoadingOlderNotifications,
                loadOlderError = uiState.loadOlderNotificationsError,
                hasLoadedOlderPages = uiState.hasLoadedOlderNotifications,
                onDismiss = { showNotificationInbox = false },
                onMarkAllRead = viewModel::markAllNotificationsRead,
                onClickItem = viewModel::openNotification,
                onLoadOlder = viewModel::loadOlderNotifications,
                onRetryLoadOlder = viewModel::retryLoadOlderNotifications,
            )
        }
    }
}

/**
 * Clean sign-in prompt when visiting Linked (Online) groups without signing in yet.
 */
@Composable
private fun LinkedSignInRequiredContent(
    onOpenAccountSettings: () -> Unit,
) {
    val finColors = MaterialTheme.financeColors
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 12.dp,
            bottom = GROUP_SCROLL_BOTTOM_CLEARANCE,
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(28.dp),
                color = Color.Transparent,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.linearGradient(
                                colors = listOf(finColors.heroBannerStart, finColors.heroBannerEnd),
                            ),
                        ),
                ) {
                    Canvas(modifier = Modifier.matchParentSize()) {
                        val anchor = Offset(size.width * 0.88f, size.height * 0.16f)
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(finColors.heroGlow.copy(alpha = 0.22f), Color.Transparent),
                                center = anchor,
                                radius = 148.dp.toPx(),
                            ),
                            radius = 148.dp.toPx(),
                            center = anchor,
                        )
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = finColors.heroPillBackground,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ManageAccounts,
                                contentDescription = null,
                                tint = finColors.heroGlow,
                                modifier = Modifier
                                    .padding(14.dp)
                                    .size(34.dp),
                            )
                        }
                        Text(
                            text = stringResource(R.string.group_sync_signin_required_title),
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = Color.White,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = stringResource(R.string.group_sync_signin_required_desc),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.86f),
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(4.dp))
                        Button(
                            onClick = onOpenAccountSettings,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp),
                            shape = RoundedCornerShape(20.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color.White,
                                contentColor = finColors.heroBannerStart,
                            ),
                        ) {
                            Icon(Icons.Rounded.AccountCircle, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.group_sync_go_to_settings_login),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LinkedGroupsHubContent(
    session: LinkedAccountSession,
    groups: List<LinkedGroupSummary>,
    currency: CurrencyOption,
    isLoading: Boolean,
    unreadNotificationCount: Int,
    onOpenNotifications: () -> Unit,
    onRefresh: () -> Unit,
    onOpenAccountSettings: () -> Unit,
    onCreateGroup: () -> Unit,
    onJoinGroup: () -> Unit,
    onOpenGroup: (Long) -> Unit,
) {
    val user = session.user ?: return
    val finColors = MaterialTheme.financeColors

    val totalSpend = remember(groups) { groups.sumOf { it.totalSpend } }
    val totalReceivable = remember(groups) {
        groups.filter { it.currentUserNetBalance > 0L }.sumOf { it.currentUserNetBalance }
    }
    val totalPayable = remember(groups) {
        groups.filter { it.currentUserNetBalance < 0L }.sumOf { -it.currentUserNetBalance }
    }
    val unsettledGroupCount = remember(groups) {
        groups.count { it.suggestedTransferCount > 0 || it.pendingConfirmationsForMe > 0 }
    }
    val currentUserAvatar = remember(user.id, user.displayName) {
        linkedMemberToGroupMember(user.id, user.displayName, isCurrentUser = true)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 12.dp,
            bottom = GROUP_SCROLL_BOTTOM_CLEARANCE,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "linked_hub_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.group_tab_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                IconButton(
                    onClick = onOpenNotifications,
                    modifier = Modifier.size(48.dp),
                ) {
                    BadgedBox(
                        badge = {
                            if (unreadNotificationCount > 0) {
                                Badge {
                                    Text(if (unreadNotificationCount > 99) "99+" else unreadNotificationCount.toString())
                                }
                            }
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Notifications,
                            contentDescription = stringResource(R.string.group_sync_inbox_open_cd),
                        )
                    }
                }
                Spacer(Modifier.width(4.dp))
                Button(
                    onClick = onCreateGroup,
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.heightIn(min = 48.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.group_action_create_short),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                    )
                }
            }
        }

        item(key = "linked_hub_hero") {
            AnimatedEntrance(index = 0) {
                LinkedHubHeroCard(
                    totalSpend = totalSpend,
                    totalReceivable = totalReceivable,
                    totalPayable = totalPayable,
                    unsettledGroupCount = unsettledGroupCount,
                    currency = currency,
                )
            }
        }

        item(key = "linked_hub_account_strip") {
            AnimatedEntrance(index = 1) {
                FinoraCard(
                    cornerRadius = 22.dp,
                    contentPadding = PaddingValues(14.dp),
                    onClick = onOpenAccountSettings,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        MemberAvatar(member = currentUserAvatar, size = 40.dp)
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = user.displayName,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                if (user.authProvider == "google") {
                                    Surface(
                                        shape = RoundedCornerShape(99.dp),
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                    ) {
                                        Text(
                                            text = "Google",
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                }
                            }
                            Text(
                                text = if (user.bankProfile.isConfigured) {
                                    "VietQR · ${user.bankProfile.bankName} · ${user.bankProfile.accountNumber}"
                                } else {
                                    stringResource(R.string.group_sync_setup_bank_prompt)
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (user.bankProfile.isConfigured) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(onClick = onRefresh, enabled = !isLoading) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = stringResource(R.string.group_sync_refresh),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        item(key = "linked_hub_join_btn") {
            AnimatedEntrance(index = 2) {
                OutlinedButton(
                    onClick = onJoinGroup,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, finColors.cardBorder),
                ) {
                    Icon(Icons.Rounded.GroupAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.group_sync_join_group_title),
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        if (groups.isEmpty()) {
            item(key = "linked_hub_empty") {
                AnimatedEntrance(index = 3) {
                    GroupEmptyState(
                        title = stringResource(R.string.group_sync_empty_title),
                        subtitle = stringResource(R.string.group_sync_empty_desc),
                        icon = Icons.Rounded.Link,
                        actionLabel = stringResource(R.string.group_sync_create_group_title),
                        onAction = onCreateGroup,
                    )
                }
            }
        } else {
            itemsIndexed(groups, key = { _, g -> g.id }) { index, group ->
                AnimatedEntrance(index = index + 3) {
                    LinkedGroupHubCard(
                        group = group,
                        currency = currency,
                        onClick = { onOpenGroup(group.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun LinkedHubHeroCard(
    totalSpend: Long,
    totalReceivable: Long,
    totalPayable: Long,
    unsettledGroupCount: Int,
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
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(finColors.heroGlow.copy(alpha = 0.22f), Color.Transparent),
                        center = anchor,
                        radius = 148.dp.toPx(),
                    ),
                    radius = 148.dp.toPx(),
                    center = anchor,
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringResource(R.string.group_hero_active_title),
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White.copy(alpha = 0.86f),
                )
                AnimatedMetricText(
                    text = formatNonBreakingMoney(totalSpend, currency),
                    color = Color.White,
                    style = MaterialTheme.typography.displaySmall.copy(fontFeatureSettings = "tnum"),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = if (unsettledGroupCount > 0) Icons.Rounded.Groups else Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = finColors.heroGlow,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = if (unsettledGroupCount > 0) {
                            stringResource(R.string.group_hero_unsettled_summary, unsettledGroupCount)
                        } else {
                            stringResource(R.string.group_hero_all_settled)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.88f),
                    )
                }

                Spacer(modifier = Modifier.height(2.dp))

                Text(
                    text = stringResource(R.string.group_hero_position_context),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.72f),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LinkedHeroPositionPill(
                        label = stringResource(R.string.group_hero_receivable_label),
                        amountText = if (totalReceivable > 0L) {
                            "+${formatNonBreakingMoney(totalReceivable, currency)}"
                        } else {
                            formatNonBreakingMoney(0L, currency)
                        },
                        icon = Icons.Rounded.ArrowDownward,
                        accentColor = finColors.heroGlow,
                        modifier = Modifier.weight(1f),
                    )
                    LinkedHeroPositionPill(
                        label = stringResource(R.string.group_hero_payable_label),
                        amountText = if (totalPayable > 0L) {
                            "−${formatNonBreakingMoney(totalPayable, currency)}"
                        } else {
                            formatNonBreakingMoney(0L, currency)
                        },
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
private fun LinkedHeroPositionPill(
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
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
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
private fun LinkedGroupHubCard(
    group: LinkedGroupSummary,
    currency: CurrencyOption,
    onClick: () -> Unit,
) {
    val finColors = MaterialTheme.financeColors
    val isSettled = group.suggestedTransferCount == 0 && group.pendingConfirmationsForMe == 0
    val progress = when {
        isSettled -> 1f
        group.totalSpend <= 0L -> 1f
        else -> (1f - (abs(group.currentUserNetBalance).toFloat() / group.totalSpend.toFloat())).coerceIn(0.15f, 0.92f)
    }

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
                    imageVector = Icons.Rounded.Groups,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(22.dp),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = group.name,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                    ) {
                        Text(
                            text = group.inviteCode,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontFeatureSettings = "tnum",
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
                Text(
                    text = stringResource(
                        R.string.group_sync_card_meta,
                        group.memberCount,
                        formatNonBreakingMoney(group.totalSpend, currency),
                    ),
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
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
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val balanceText = when {
                group.currentUserNetBalance > 0L -> stringResource(
                    R.string.group_sync_you_receive,
                    formatNonBreakingMoney(group.currentUserNetBalance, currency),
                )
                group.currentUserNetBalance < 0L -> stringResource(
                    R.string.group_sync_you_owe,
                    formatNonBreakingMoney(-group.currentUserNetBalance, currency),
                )
                else -> stringResource(R.string.group_action_settled_balanced)
            }
            val balanceColor = when {
                group.currentUserNetBalance > 0L -> finColors.income
                group.currentUserNetBalance < 0L -> finColors.expense
                else -> finColors.income
            }
            Text(
                text = balanceText,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum",
                ),
                color = balanceColor,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (group.pendingConfirmationsForMe > 0) {
                Surface(
                    shape = RoundedCornerShape(99.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                ) {
                    Text(
                        text = stringResource(
                            R.string.group_sync_pending_badge,
                            group.pendingConfirmationsForMe,
                        ),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }

        val barColor = if (isSettled) finColors.income else MaterialTheme.colorScheme.primary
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
                softWrap = false,
            )
        }
    }
}
