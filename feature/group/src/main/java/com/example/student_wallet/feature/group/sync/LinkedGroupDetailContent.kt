package com.example.student_wallet.feature.group.sync

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.ui.components.FinoraCard
import com.example.student_wallet.core.ui.theme.financeColors
import com.example.student_wallet.feature.group.R
import com.example.student_wallet.feature.group.ui.components.GROUP_SCROLL_BOTTOM_CLEARANCE
import com.example.student_wallet.feature.group.ui.components.SlidingSegmentedPill

@Composable
internal fun LinkedGroupDetailContent(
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
