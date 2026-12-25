package com.example.student_wallet.feature.group.sync

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.ManageAccounts
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.account.LinkedAccountSession
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.ui.components.FinoraCard
import com.example.student_wallet.core.ui.theme.financeColors
import com.example.student_wallet.feature.group.R
import com.example.student_wallet.feature.group.ui.components.GROUP_SCROLL_BOTTOM_CLEARANCE
import com.example.student_wallet.feature.group.ui.components.SlidingSegmentedPill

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

    Column(modifier = modifier.fillMaxSize()) {
        if (uiState.isLoading) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        uiState.errorMessage?.let { err ->
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                shape = RoundedCornerShape(12.dp),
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
 * Clean, single-action prompt when the user visits Linked (Online) groups without signing in yet.
 * Sign-in and Personal Profile live centrally in Settings -> Account.
 */
@Composable
private fun LinkedSignInRequiredContent(
    onOpenAccountSettings: () -> Unit,
) {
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
            FinoraCard(cornerRadius = 22.dp, contentPadding = PaddingValues(20.dp)) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ManageAccounts,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier
                                .padding(14.dp)
                                .size(34.dp),
                        )
                    }
                    Text(
                        text = stringResource(R.string.group_sync_signin_required_title),
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = stringResource(R.string.group_sync_signin_required_desc),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Button(
                        onClick = onOpenAccountSettings,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp),
                        shape = RoundedCornerShape(16.dp),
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
        item {
            FinoraCard(
                cornerRadius = 20.dp,
                contentPadding = PaddingValues(14.dp),
                onClick = onOpenAccountSettings,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = user.displayName,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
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
                                        )
                                    }
                                }
                            }
                            Text(
                                text = user.personalProfile.schoolName
                                    .takeIf { it.isNotBlank() }
                                    ?.let { "${user.email} · $it" }
                                    ?: user.email,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(onClick = onRefresh, enabled = !isLoading) {
                            Icon(Icons.Rounded.Refresh, contentDescription = stringResource(R.string.group_sync_refresh))
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (user.bankProfile.isConfigured) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                        } else {
                            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onOpenAccountSettings),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Rounded.AccountBalance, null, modifier = Modifier.size(18.dp))
                            Text(
                                text = if (user.bankProfile.isConfigured) {
                                    "${user.bankProfile.bankName} · ${user.bankProfile.accountNumber}"
                                } else {
                                    stringResource(R.string.group_sync_setup_bank_prompt)
                                },
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                            )
                            Text(
                                text = stringResource(R.string.group_sync_edit_short),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = onCreateGroup,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.group_sync_create_short), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = onJoinGroup,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Icon(Icons.Rounded.GroupAdd, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.group_sync_join_short), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        if (groups.isEmpty()) {
            item {
                FinoraCard(cornerRadius = 20.dp, contentPadding = PaddingValues(18.dp)) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            Icons.Rounded.Link,
                            null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(34.dp),
                        )
                        Text(
                            text = stringResource(R.string.group_sync_empty_title),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        )
                        Text(
                            text = stringResource(R.string.group_sync_empty_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        } else {
            items(groups, key = { it.id }) { group ->
                FinoraCard(
                    cornerRadius = 20.dp,
                    contentPadding = PaddingValues(14.dp),
                    onClick = { onOpenGroup(group.id) },
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = group.name,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                modifier = Modifier.weight(1f),
                            )
                            Surface(
                                shape = RoundedCornerShape(99.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                            ) {
                                Text(
                                    text = group.inviteCode,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                )
                            }
                        }
                        Text(
                            text = stringResource(
                                R.string.group_sync_card_meta,
                                group.memberCount,
                                MoneyFormatter.format(group.totalSpend, currency),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val balanceText = when {
                                group.currentUserNetBalance > 0L -> stringResource(
                                    R.string.group_sync_you_receive,
                                    MoneyFormatter.format(group.currentUserNetBalance, currency),
                                )
                                group.currentUserNetBalance < 0L -> stringResource(
                                    R.string.group_sync_you_owe,
                                    MoneyFormatter.format(-group.currentUserNetBalance, currency),
                                )
                                else -> stringResource(R.string.group_hero_all_settled)
                            }
                            val balanceColor = when {
                                group.currentUserNetBalance > 0L -> finColors.income
                                group.currentUserNetBalance < 0L -> finColors.expense
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                            Text(
                                text = balanceText,
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = balanceColor,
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

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = detail.group.name,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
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
                )
            }
            IconButton(onClick = onShowInviteQr) {
                Icon(Icons.Rounded.QrCode2, contentDescription = stringResource(R.string.group_sync_invite_title))
            }
            IconButton(onClick = onRefresh, enabled = !isLoading) {
                Icon(Icons.Rounded.Refresh, contentDescription = stringResource(R.string.group_sync_refresh))
            }
        }

        Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
            val hasPendingToConfirm = detail.settlements.any { it.canConfirm }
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
                badgeDotProvider = { idx -> idx == 1 && hasPendingToConfirm },
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 6.dp,
                bottom = GROUP_SCROLL_BOTTOM_CLEARANCE,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (tab) {
                0 -> {
                    item {
                        Button(
                            onClick = onAddExpense,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                            shape = RoundedCornerShape(16.dp),
                        ) {
                            Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.group_action_add_expense))
                        }
                    }
                    item {
                        FinoraCard(cornerRadius = 18.dp, contentPadding = PaddingValues(14.dp)) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = stringResource(R.string.group_sync_members_heading, detail.members.size),
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    )
                                    TextButton(onClick = onAddOfflineGuest) {
                                        Icon(Icons.Rounded.GroupAdd, null, Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(stringResource(R.string.group_sync_add_guest_short))
                                    }
                                }
                                detail.members.forEach { member ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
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
                                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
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
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        val balColor = when {
                                            member.netBalance > 0L -> finColors.income
                                            member.netBalance < 0L -> finColors.expense
                                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                        Text(
                                            text = MoneyFormatter.formatSigned(
                                                kotlin.math.abs(member.netBalance),
                                                member.netBalance >= 0L,
                                                currency,
                                            ),
                                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                            color = balColor,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    items(detail.expenses, key = { it.id }) { exp ->
                        FinoraCard(cornerRadius = 18.dp, contentPadding = PaddingValues(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(exp.title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                                    Text(
                                        text = "${exp.payerName} · ${formatSyncTimestamp(exp.createdAt)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Text(
                                    text = MoneyFormatter.format(exp.totalAmount, currency),
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.ExtraBold),
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }

                1 -> {
                    val pendingForMe = detail.settlements.filter { it.canConfirm }
                    if (pendingForMe.isNotEmpty()) {
                        items(pendingForMe, key = { "pending_${it.id}" }) { st ->
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = stringResource(
                                            R.string.group_sync_incoming_confirm_title,
                                            st.fromDisplayName,
                                            MoneyFormatter.format(st.amount, currency),
                                        ),
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    )
                                    Text(
                                        text = "${stringResource(R.string.group_sync_memo_display, st.transferMemo)} · #${st.verificationHash}",
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                    Button(
                                        onClick = { onInspectSettlement(st) },
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(14.dp),
                                    ) {
                                        Icon(Icons.Rounded.VerifiedUser, null, Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(stringResource(R.string.group_sync_review_and_confirm_btn))
                                    }
                                }
                            }
                        }
                    }

                    if (detail.suggestedTransfers.isEmpty()) {
                        item {
                            FinoraCard(cornerRadius = 18.dp, contentPadding = PaddingValues(18.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(Icons.Rounded.CheckCircle, null, tint = finColors.income)
                                    Text(
                                        text = stringResource(R.string.group_all_settled_title),
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    )
                                }
                            }
                        }
                    } else {
                        items(detail.suggestedTransfers, key = { "${it.fromUserId}_${it.toUserId}" }) { transfer ->
                            FinoraCard(cornerRadius = 18.dp, contentPadding = PaddingValues(14.dp)) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = "${transfer.fromDisplayName} → ${transfer.toDisplayName}",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    )
                                    Text(
                                        text = MoneyFormatter.format(transfer.amount, currency),
                                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
                                        color = if (transfer.isCurrentUserDebtor) finColors.expense else finColors.income,
                                    )
                                    if (transfer.recipientBankProfile.isConfigured) {
                                        Text(
                                            text = "VietQR: ${transfer.recipientBankProfile.bankName} · ${transfer.recipientBankProfile.accountNumber}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    when {
                                        transfer.involvesOfflineMember -> {
                                            Button(
                                                onClick = { onSettleOfflineTransfer(transfer) },
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(46.dp),
                                                shape = RoundedCornerShape(14.dp),
                                            ) {
                                                Icon(Icons.Rounded.QrCode2, null, Modifier.size(18.dp))
                                                Spacer(Modifier.width(6.dp))
                                                Text(stringResource(R.string.group_sync_offline_settle_btn))
                                            }
                                        }

                                        transfer.isCurrentUserDebtor -> {
                                            Button(
                                                onClick = { onPayTransfer(transfer) },
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(46.dp),
                                                shape = RoundedCornerShape(14.dp),
                                            ) {
                                                Icon(Icons.Rounded.QrCode2, null, Modifier.size(18.dp))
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
                                                    .height(44.dp),
                                                shape = RoundedCornerShape(14.dp),
                                            ) {
                                                Icon(Icons.Rounded.NotificationsActive, null, Modifier.size(18.dp))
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
                        item {
                            FinoraCard(cornerRadius = 18.dp, contentPadding = PaddingValues(16.dp)) {
                                Text(
                                    text = stringResource(R.string.group_sync_no_settlements),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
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
                            FinoraCard(
                                cornerRadius = 18.dp,
                                contentPadding = PaddingValues(14.dp),
                                onClick = { onInspectSettlement(st) },
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = "${st.fromDisplayName} → ${st.toDisplayName}",
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                            modifier = Modifier.weight(1f),
                                        )
                                        Text(
                                            text = statusText,
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                            color = statusColor,
                                        )
                                    }
                                    Text(
                                        text = MoneyFormatter.format(st.amount, currency),
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                                    )
                                    Text(
                                        text = "${stringResource(R.string.group_sync_proof_hash, st.verificationHash)} · ${formatSyncTimestamp(st.confirmedAt ?: st.submittedAt)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        text = stringResource(R.string.group_sync_tap_view_proof),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                        }
                    }

                    if (detail.auditLogs.isNotEmpty()) {
                        item {
                            Text(
                                text = stringResource(R.string.group_sync_audit_heading),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                        items(detail.auditLogs, key = { "audit_${it.id}" }) { log ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(log.summary, style = MaterialTheme.typography.bodySmall)
                                    val meta = buildString {
                                        append(formatSyncTimestamp(log.createdAt))
                                        if (log.verificationHash.isNotBlank()) append(" · #${log.verificationHash}")
                                    }
                                    Text(
                                        text = meta,
                                        style = MaterialTheme.typography.labelSmall,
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
