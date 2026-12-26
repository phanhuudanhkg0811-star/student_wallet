package com.example.student_wallet.feature.group.sync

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
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.ManageAccounts
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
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
import com.example.student_wallet.feature.group.ui.components.DebtFlowConnector
import com.example.student_wallet.feature.group.ui.components.GROUP_SCROLL_BOTTOM_CLEARANCE
import com.example.student_wallet.feature.group.ui.components.GroupEmptyState
import com.example.student_wallet.feature.group.ui.components.GroupSettlementDial
import com.example.student_wallet.feature.group.ui.components.MemberAvatar
import com.example.student_wallet.feature.group.ui.components.SlidingSegmentedPill
import com.example.student_wallet.feature.group.ui.components.formatNonBreakingMoney
import com.example.student_wallet.feature.group.ui.components.rememberReducedMotionEnabled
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
    var showCreateDialog by remember { mutableStateOf(false) }
    var showJoinDialog by remember { mutableStateOf(false) }
    var showInviteQr by remember { mutableStateOf(false) }
    var showAddGuestDialog by remember { mutableStateOf(false) }
    var showAddExpenseSheet by remember { mutableStateOf(false) }
    var activePayTransfer by remember { mutableStateOf<LinkedTransferSuggestion?>(null) }
    var activeOfflineSettleTransfer by remember { mutableStateOf<LinkedTransferSuggestion?>(null) }
    var activeProofSettlement by remember { mutableStateOf<LinkedSettlement?>(null) }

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
                        text = err,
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
                    onBack = viewModel::closeGroupDetail,
                    onRefresh = viewModel::refreshCurrentDetail,
                    onShowInviteQr = { showInviteQr = true },
                    onAddOfflineGuest = { showAddGuestDialog = true },
                    onAddExpense = { showAddExpenseSheet = true },
                    onPayTransfer = { activePayTransfer = it },
                    onSettleOfflineTransfer = { activeOfflineSettleTransfer = it },
                    onRemindTransfer = { transfer ->
                        viewModel.remindDebtor(
                            groupId = detail.group.id,
                            toUserId = transfer.fromUserId,
                            toDisplayName = transfer.fromDisplayName,
                            amount = transfer.amount,
                        )
                    },
                    onInspectSettlement = { settlement ->
                        activeProofSettlement = settlement
                        viewModel.loadSettlementProof(detail.group.id, settlement.id)
                    },
                )
            }

            else -> {
                LinkedGroupsHubContent(
                    session = uiState.session,
                    groups = uiState.groups,
                    currency = uiState.currency,
                    isLoading = uiState.isLoading,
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
                    onShowLocalMessage(context.getString(R.string.group_sync_copied_hint, detail.group.inviteCode))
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

        if (showAddExpenseSheet && detail != null) {
            AddLinkedExpenseSheet(
                members = detail.members,
                currency = uiState.currency,
                isBusy = uiState.isLoading,
                onDismiss = { showAddExpenseSheet = false },
                onSubmit = { title, amount, payerUserId, participantIds, note ->
                    showAddExpenseSheet = false
                    viewModel.addSharedExpense(detail.group.id, title, amount, payerUserId, participantIds, note)
                },
            )
        }

        val payTransfer = activePayTransfer
        if (payTransfer != null && detail != null) {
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
                        amount = payTransfer.amount,
                        transferMemo = memo,
                        transactionRef = ref,
                        note = note,
                        proofImageBase64 = proofBase64,
                    )
                },
            )
        }

        val offlineTransfer = activeOfflineSettleTransfer
        if (offlineTransfer != null && detail != null) {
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
                        amount = offlineTransfer.amount,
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
        val settlementMeta = activeProofSettlement
        if (proof != null && detail != null) {
            ProofVerificationDialog(
                proof = proof,
                canConfirm = settlementMeta?.canConfirm == true,
                currency = uiState.currency,
                isBusy = uiState.isLoading,
                onConfirm = {
                    viewModel.confirmSettlement(detail.group.id, proof.id)
                    activeProofSettlement = null
                },
                onReject = { reason ->
                    viewModel.rejectSettlement(detail.group.id, proof.id, reason)
                    activeProofSettlement = null
                },
                onDismiss = {
                    viewModel.dismissProof()
                    activeProofSettlement = null
                },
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
        // Hub Header matching Offline GroupHubScreen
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

        // Emerald Hero Card matching Offline GroupHubHeroCard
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

        // Compact Account + VietQR + Join Code Strip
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

        // Join existing group via Invite Code / QR button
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

@Composable
private fun LinkedGroupDetailContent(
    detail: LinkedGroupDetail,
    currency: CurrencyOption,
    isLoading: Boolean,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onShowInviteQr: () -> Unit,
    onAddOfflineGuest: () -> Unit,
    onAddExpense: () -> Unit,
    onPayTransfer: (LinkedTransferSuggestion) -> Unit,
    onSettleOfflineTransfer: (LinkedTransferSuggestion) -> Unit,
    onRemindTransfer: (LinkedTransferSuggestion) -> Unit,
    onInspectSettlement: (LinkedSettlement) -> Unit,
) {
    var tab by rememberSaveable(detail.group.id) { mutableIntStateOf(0) }
    val finColors = MaterialTheme.financeColors
    val reducedMotion = rememberReducedMotionEnabled()

    val remainingDebt = remember(detail.suggestedTransfers) {
        detail.suggestedTransfers.sumOf { it.amount }
    }
    val confirmedTotal = remember(detail.settlements) {
        detail.settlements.filter { it.status == LinkedSettlementStatus.CONFIRMED }.sumOf { it.amount }
    }
    val completionRatio = remember(remainingDebt, confirmedTotal, detail.expenses.size) {
        when {
            detail.expenses.isEmpty() -> 1f
            remainingDebt <= 0L -> 1f
            confirmedTotal <= 0L -> 0f
            else -> (confirmedTotal.toFloat() / (confirmedTotal + remainingDebt).toFloat()).coerceIn(0f, 0.99f)
        }
    }
    val orderedMembers = remember(detail.members) {
        val creditors = detail.members.filter { it.netBalance > 0L }.sortedByDescending { it.netBalance }
        val debtors = detail.members.filter { it.netBalance < 0L }.sortedBy { it.netBalance }
        val settled = detail.members.filter { it.netBalance == 0L }.sortedBy { it.displayName.lowercase() }
        creditors + debtors + settled
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Top navigation bar matching Offline GroupDetailScreen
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
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null)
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

        // Sliding segmented pill tabs
        val hasPendingToConfirm = detail.settlements.any { it.canConfirm }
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
                        // Emerald Overview Hero Card with Settlement Dial (matching Offline GroupDetailScreen)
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
                                                        detail.expenses.size,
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

                        // Dual Quick Action Row (matching Offline GroupDetailScreen)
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

                        // Members Section Header + "+ Offline Guest"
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

                        // Members Balance Card (matching Offline MemberNetBalanceRow + fixed single-line badge!)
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

                        // Expenses Section
                        if (detail.expenses.isEmpty()) {
                            item(key = "detail_expenses_empty") {
                                GroupEmptyState(
                                    title = stringResource(R.string.group_overview_empty_title),
                                    subtitle = stringResource(R.string.group_overview_empty_subtitle),
                                    icon = Icons.AutoMirrored.Rounded.ReceiptLong,
                                    actionLabel = stringResource(R.string.group_action_add_expense),
                                    onAction = onAddExpense,
                                )
                            }
                        } else {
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
                    }

                    1 -> {
                        val pendingForMe = detail.settlements.filter { it.canConfirm }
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
                                FinoraCard(
                                    cornerRadius = 22.dp,
                                    contentPadding = PaddingValues(16.dp),
                                ) {
                                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                        // Reuse Offline DebtFlowConnector with animated halo avatars!
                                        DebtFlowConnector(
                                            fromMember = fromMember,
                                            toMember = toMember,
                                            amount = transfer.amount,
                                            currency = currency,
                                        )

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
                                            transfer.involvesOfflineMember -> {
                                                Button(
                                                    onClick = { onSettleOfflineTransfer(transfer) },
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .heightIn(min = 48.dp),
                                                    shape = RoundedCornerShape(16.dp),
                                                ) {
                                                    Icon(Icons.Rounded.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                                                    Spacer(Modifier.width(6.dp))
                                                    Text(stringResource(R.string.group_sync_offline_settle_btn))
                                                }
                                            }

                                            transfer.isCurrentUserDebtor -> {
                                                Button(
                                                    onClick = { onPayTransfer(transfer) },
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .heightIn(min = 48.dp),
                                                    shape = RoundedCornerShape(16.dp),
                                                ) {
                                                    Icon(Icons.Rounded.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                                                    Spacer(Modifier.width(6.dp))
                                                    Text(stringResource(R.string.group_sync_pay_vietqr_btn))
                                                }
                                            }

                                            transfer.isCurrentUserCreditor -> {
                                                OutlinedButton(
                                                    onClick = { onRemindTransfer(transfer) },
                                                    enabled = !isLoading,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .heightIn(min = 48.dp),
                                                    shape = RoundedCornerShape(16.dp),
                                                ) {
                                                    Icon(Icons.Rounded.NotificationsActive, contentDescription = null, modifier = Modifier.size(18.dp))
                                                    Spacer(Modifier.width(6.dp))
                                                    Text(stringResource(R.string.group_sync_remind_payment_btn))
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

                        if (detail.auditLogs.isNotEmpty()) {
                            item(key = "audit_heading") {
                                Text(
                                    text = stringResource(R.string.group_sync_audit_heading),
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onBackground,
                                    modifier = Modifier.padding(top = 6.dp),
                                )
                            }
                            item(key = "audit_list_card") {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(22.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(1.dp, finColors.cardBorder),
                                ) {
                                    Column(modifier = Modifier.fillMaxWidth()) {
                                        detail.auditLogs.forEachIndexed { idx, log ->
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
