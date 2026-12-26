package com.example.student_wallet.feature.group.sync

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.ManageAccounts
import androidx.compose.material.icons.rounded.Refresh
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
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
    var showAddExpenseSheet by remember { mutableStateOf(false) }
    var activePayTransfer by remember { mutableStateOf<LinkedTransferSuggestion?>(null) }
    var activeOfflineSettleTransfer by remember { mutableStateOf<LinkedTransferSuggestion?>(null) }

    Column(modifier = modifier.fillMaxSize()) {
        if (uiState.isLoading) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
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
                        text = entry.lastError.orEmpty().ifBlank { stringResource(R.string.group_sync_connect_error) },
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
                shape = RoundedCornerShape(12.dp),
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
        if (proof != null && detail != null) {
            val matchingSettlement = detail.settlements.firstOrNull { it.id == proof.id }
            ProofVerificationDialog(
                proof = proof,
                canConfirm = matchingSettlement?.canConfirm == true &&
                    proof.status == LinkedSettlementStatus.PENDING_CONFIRMATION,
                currency = uiState.currency,
                isBusy = uiState.isLoading,
                onConfirm = { viewModel.confirmSettlement(detail.group.id, proof.id) },
                onReject = { reason -> viewModel.rejectSettlement(detail.group.id, proof.id, reason) },
                onDismiss = { viewModel.dismissProof() },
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
