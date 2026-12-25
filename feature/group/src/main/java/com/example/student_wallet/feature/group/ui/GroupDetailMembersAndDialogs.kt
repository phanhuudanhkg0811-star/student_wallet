package com.example.student_wallet.feature.group.ui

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PersonRemove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.GroupMemberRole
import com.example.student_wallet.core.domain.model.GroupMemberStatus
import com.example.student_wallet.core.ui.theme.financeColors
import com.example.student_wallet.feature.group.ArchiveGroupConfirmState
import com.example.student_wallet.feature.group.DeleteGroupConfirmState
import com.example.student_wallet.feature.group.GroupDetailTab
import com.example.student_wallet.feature.group.GroupIntent
import com.example.student_wallet.feature.group.GroupUiState
import com.example.student_wallet.feature.group.R
import com.example.student_wallet.feature.group.RemoveMemberConfirmState
import com.example.student_wallet.feature.group.ui.components.GROUP_SCROLL_BOTTOM_CLEARANCE
import com.example.student_wallet.feature.group.ui.components.GroupErrorBanner
import com.example.student_wallet.feature.group.ui.components.MemberAvatar
import com.example.student_wallet.feature.group.ui.components.formatNonBreakingMoney
import kotlin.math.abs

@Composable
internal fun GroupMembersTab(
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
internal fun ArchiveGroupDialog(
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
internal fun DeleteGroupDialog(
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
