package com.example.student_wallet.feature.group.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.rememberLottieComposition
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.GroupExpense
import com.example.student_wallet.core.domain.model.GroupMemberStatus
import com.example.student_wallet.core.domain.model.MemberBalanceSummary
import com.example.student_wallet.core.domain.model.SettlementTransfer
import com.example.student_wallet.core.ui.components.FinoraCard
import com.example.student_wallet.core.ui.components.ThousandsGroupingVisualTransformation
import com.example.student_wallet.core.ui.motion.AnimatedEntrance
import com.example.student_wallet.core.ui.theme.Student_walletTheme
import com.example.student_wallet.core.ui.theme.financeColors
import com.example.student_wallet.feature.group.GroupIntent
import com.example.student_wallet.feature.group.GroupUiState
import com.example.student_wallet.feature.group.R
import com.example.student_wallet.feature.group.SettlementConfirmState
import com.example.student_wallet.feature.group.ui.components.DebtFlowConnector
import com.example.student_wallet.feature.group.ui.components.GROUP_SCROLL_BOTTOM_CLEARANCE
import com.example.student_wallet.feature.group.ui.components.GroupEmptyState
import com.example.student_wallet.feature.group.ui.components.GroupErrorBanner
import com.example.student_wallet.feature.group.ui.components.MemberAvatar
import com.example.student_wallet.feature.group.ui.components.formatMemberDisplayName
import com.example.student_wallet.feature.group.ui.components.formatNonBreakingMoney
import com.example.student_wallet.feature.group.ui.components.rememberReducedMotionEnabled
import com.example.student_wallet.feature.group.ui.components.sortedByBalancePosition
import kotlin.math.abs

/**
 * Optimized settlement tab (Feature 21 + Q2):
 * displays member net balances, `<= N - 1` optimal transfer suggestions, manual confirmation,
 * optional VietQR handoff to `:app`, and a celebratory Lottie card when 0 VND settled.
 */
@Composable
fun GroupSettlementSection(
    uiState: GroupUiState,
    onIntent: (GroupIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val group = uiState.selectedGroup ?: return
    val activeMemberCount = group.members.count { it.status == GroupMemberStatus.ACTIVE }
    val finColors = MaterialTheme.financeColors

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            top = 8.dp,
            end = 16.dp,
            bottom = GROUP_SCROLL_BOTTOM_CLEARANCE,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "settle_balances_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.group_settlement_balances_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                OutlinedButton(
                    onClick = { onIntent(GroupIntent.OpenExportSheet) },
                    modifier = Modifier.heightIn(min = 48.dp),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Icon(Icons.Rounded.Description, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.group_action_export), style = MaterialTheme.typography.labelLarge)
                }
            }
        }

        if (uiState.memberBalances.isNotEmpty()) {
            item(key = "settle_balances_card") {
                MemberBalanceSummaryBanner(
                    groupId = group.id,
                    balances = uiState.memberBalances,
                    currency = uiState.currency,
                )
            }
        }

        item(key = "settle_plan_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.group_settlement_plan_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.weight(1f),
                )
                if (uiState.optimizedTransfers.isNotEmpty()) {
                    val optimalCount = uiState.optimizedTransfers.size
                    val insightLabel = if (uiState.rawDebtPairCount > optimalCount) {
                        stringResource(
                            R.string.group_settlement_reduction_pill,
                            uiState.rawDebtPairCount,
                            optimalCount,
                        )
                    } else {
                        stringResource(R.string.group_settlement_optimal_pill, optimalCount)
                    }
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = insightLabel,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                }
            }
        }

        when {
            activeMemberCount < 2 -> {
                item(key = "settle_need_more_members") {
                    FinoraCard(cornerRadius = 24.dp, contentPadding = PaddingValues(18.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = stringResource(R.string.group_single_member_title),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            )
                            Text(
                                text = stringResource(R.string.group_single_member_notice),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (!group.isArchived) {
                                Button(
                                    onClick = { onIntent(GroupIntent.OpenAddMemberSheet) },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                    shape = RoundedCornerShape(20.dp),
                                ) {
                                    Text(stringResource(R.string.group_action_add_member))
                                }
                            }
                        }
                    }
                }
            }

            uiState.activeExpenses.isEmpty() -> {
                item(key = "settle_no_expenses_card") {
                    GroupEmptyState(
                        title = stringResource(R.string.group_settlement_empty_title),
                        subtitle = stringResource(R.string.group_settlement_empty_subtitle),
                        icon = Icons.AutoMirrored.Rounded.ReceiptLong,
                        actionLabel = if (!group.isArchived) stringResource(R.string.group_action_add_expense) else null,
                        onAction = if (!group.isArchived) {
                            { onIntent(GroupIntent.OpenExpenseComposer) }
                        } else {
                            null
                        },
                    )
                }
            }

            uiState.optimizedTransfers.isEmpty() -> {
                item(key = "settle_all_settled_card") {
                    AllSettledCelebrationCard(
                        isArchived = group.isArchived,
                        currency = uiState.currency,
                        onAddExpense = { onIntent(GroupIntent.OpenExpenseComposer) },
                        onExport = { onIntent(GroupIntent.OpenExportSheet) },
                    )
                }
            }

            else -> {
                items(
                    items = uiState.optimizedTransfers,
                    key = { transfer -> "transfer_${transfer.fromMember.id}_${transfer.toMember.id}" },
                ) { transfer ->
                    AnimatedEntrance(index = 0, modifier = Modifier.animateItem()) {
                        FinoraCard(
                            cornerRadius = 24.dp,
                            contentPadding = PaddingValues(16.dp),
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                DebtFlowConnector(
                                    fromMember = transfer.fromMember,
                                    toMember = transfer.toMember,
                                    amount = transfer.amount,
                                    currency = uiState.currency,
                                )
                                if (group.isArchived) {
                                    Text(
                                        text = stringResource(R.string.group_archived_readonly_hint),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                } else {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Button(
                                            onClick = { onIntent(GroupIntent.OpenSettlementConfirm(transfer)) },
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp),
                                            contentPadding = PaddingValues(
                                                horizontal = 10.dp,
                                                vertical = 8.dp,
                                            ),
                                            shape = RoundedCornerShape(18.dp),
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = finColors.income,
                                                contentColor = MaterialTheme.colorScheme.onPrimary,
                                            ),
                                        ) {
                                            Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text(
                                                text = stringResource(R.string.group_action_mark_paid),
                                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        OutlinedButton(
                                            onClick = { onIntent(GroupIntent.TriggerVietQrPayment) },
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp),
                                            contentPadding = PaddingValues(
                                                horizontal = 10.dp,
                                                vertical = 8.dp,
                                            ),
                                            shape = RoundedCornerShape(18.dp),
                                        ) {
                                            Icon(Icons.Rounded.QrCode2, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text(
                                                text = stringResource(R.string.group_action_pay_vietqr),
                                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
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

@Composable
private fun AllSettledCelebrationCard(
    isArchived: Boolean,
    currency: CurrencyOption,
    onAddExpense: () -> Unit,
    onExport: () -> Unit,
) {
    val finColors = MaterialTheme.financeColors
    val composition by rememberLottieComposition(LottieCompositionSpec.RawRes(R.raw.group_all_settled_lottie))

    FinoraCard(
        cornerRadius = 26.dp,
        containerColor = finColors.surfaceSubtle,
        borderColor = finColors.income.copy(alpha = 0.45f),
        contentPadding = PaddingValues(20.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier.size(126.dp),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(finColors.income.copy(alpha = 0.18f), Color.Transparent),
                        ),
                    )
                }
                LottieAnimation(
                    composition = composition,
                    iterations = 1,
                    modifier = Modifier.size(116.dp),
                )
            }
            Text(
                text = stringResource(R.string.group_all_settled_title),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = stringResource(
                    R.string.group_all_settled_subtitle,
                    formatNonBreakingMoney(0L, currency),
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!isArchived) {
                    Button(
                        onClick = onAddExpense,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                        shape = RoundedCornerShape(18.dp),
                    ) {
                        Text(stringResource(R.string.group_action_add_expense))
                    }
                }
                OutlinedButton(
                    onClick = onExport,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(18.dp),
                ) {
                    Text(stringResource(R.string.group_action_export))
                }
            }
        }
    }
}

@Composable
private fun MemberBalanceSummaryBanner(
    groupId: Long,
    balances: List<MemberBalanceSummary>,
    currency: CurrencyOption,
) {
    val finColors = MaterialTheme.financeColors
    val ordered = remember(balances) { balances.sortedByBalancePosition() }
    var isExpanded by remember(groupId) { mutableStateOf(false) }
    val showToggle = ordered.size > 5
    val visibleBalances = if (showToggle && !isExpanded) ordered.take(5) else ordered

    FinoraCard(
        cornerRadius = 22.dp,
        contentPadding = PaddingValues(16.dp),
        containerColor = MaterialTheme.colorScheme.surface,
        borderColor = finColors.cardBorder,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            visibleBalances.forEach { summary ->
                val amountColor = when {
                    summary.netBalance > 0L -> finColors.income
                    summary.netBalance < 0L -> finColors.expense
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                val formattedAmount = when {
                    summary.netBalance > 0L -> "+${formatNonBreakingMoney(summary.netBalance, currency)}"
                    else -> formatNonBreakingMoney(summary.netBalance, currency)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    MemberAvatar(member = summary.member, size = 28.dp)
                    Text(
                        text = formatMemberDisplayName(summary.member.displayName, summary.member.isCurrentUser),
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = formattedAmount,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = amountColor,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }

            if (showToggle) {
                TextButton(
                    onClick = { isExpanded = !isExpanded },
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .heightIn(min = 48.dp),
                ) {
                    Text(
                        text = if (isExpanded) {
                            stringResource(R.string.group_balance_collapse)
                        } else {
                            stringResource(R.string.group_balance_expand_all, ordered.size)
                        },
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    )
                }
            }
        }
    }
}

/** Manual full/partial settlement confirmation modal sheet (Feature 21 + Q2 + optional Gmail receipt). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettlementConfirmSheet(
    state: SettlementConfirmState,
    currency: CurrencyOption,
    onIntent: (GroupIntent) -> Unit,
    onNotifyOfflineEmail: (String) -> Unit = {},
) {
    var showDiscardDialog by remember { mutableStateOf(false) }
    var optionalGmail by remember(state.groupId, state.fromMember.id, state.toMember.id) {
        mutableStateOf("")
    }
    val hasUnsaved by rememberUpdatedState(state.hasUnsavedChanges || optionalGmail.isNotBlank())
    val isSaving by rememberUpdatedState(state.isSaving)
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { target ->
            when {
                target == SheetValue.Hidden && isSaving -> false
                target == SheetValue.Hidden && hasUnsaved -> {
                    showDiscardDialog = true
                    false
                }
                else -> true
            }
        },
    )
    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            title = { Text(stringResource(R.string.group_discard_title)) },
            text = { Text(stringResource(R.string.group_discard_message)) },
            dismissButton = {
                TextButton(
                    onClick = { showDiscardDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.group_discard_continue)) }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDiscardDialog = false
                        onIntent(GroupIntent.DismissSettlementConfirm)
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.group_discard_confirm)) }
            },
        )
    }
    ModalBottomSheet(
        onDismissRequest = {
            when {
                state.isSaving -> Unit
                state.hasUnsavedChanges -> showDiscardDialog = true
                else -> onIntent(GroupIntent.DismissSettlementConfirm)
            }
        },
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = stringResource(R.string.group_settlement_confirm_title),
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = stringResource(
                    R.string.group_settlement_confirm_subtitle,
                    state.fromMember.displayName,
                    state.toMember.displayName,
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            GroupErrorBanner(
                message = state.errorMessage,
                errorTrigger = state.errorTrigger,
            )

            OutlinedTextField(
                value = state.amountInput,
                onValueChange = { onIntent(GroupIntent.UpdateSettlementAmount(it)) },
                label = { Text(stringResource(R.string.group_settlement_amount_label, currency.symbol)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                visualTransformation = ThousandsGroupingVisualTransformation(currency),
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
            )

            OutlinedTextField(
                value = state.note,
                onValueChange = { onIntent(GroupIntent.UpdateSettlementNote(it)) },
                label = { Text(stringResource(R.string.group_settlement_note_label)) },
                placeholder = { Text(stringResource(R.string.group_settlement_note_placeholder)) },
                supportingText = { Text("${state.note.length}/160") },
                isError = state.note.length > 160,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
            )

            if (state.canSyncToPersonalLedger) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            text = stringResource(R.string.group_settlement_sync_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(
                                if (state.fromMember.isCurrentUser) {
                                    R.string.group_settlement_sync_expense_hint
                                } else {
                                    R.string.group_settlement_sync_income_hint
                                },
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    androidx.compose.material3.Switch(
                        checked = state.syncToPersonalLedger,
                        onCheckedChange = { onIntent(GroupIntent.ToggleSettlementSyncToLedger(it)) },
                        enabled = !state.isSaving,
                    )
                }
            }

            OutlinedTextField(
                value = optionalGmail,
                onValueChange = { optionalGmail = it.take(120) },
                label = { Text(stringResource(R.string.group_settlement_gmail_label)) },
                placeholder = { Text(stringResource(R.string.group_settlement_gmail_hint)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = { onIntent(GroupIntent.TriggerVietQrPayment) },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(20.dp),
                ) {
                    Icon(Icons.Rounded.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.group_settlement_open_vietqr),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Button(
                    onClick = {
                        val parsedAmount = state.amountInput.filter(Char::isDigit).toLongOrNull() ?: 0L
                        val trimmedEmail = optionalGmail.trim()
                        if (parsedAmount > 0L && trimmedEmail.isNotBlank()) {
                            onNotifyOfflineEmail(trimmedEmail)
                        }
                        onIntent(GroupIntent.SubmitSettlementConfirm)
                    },
                    enabled = !state.isSaving,
                    modifier = Modifier
                        .weight(1.2f)
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(20.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                ) {
                    Text(
                        text = stringResource(
                            if (state.isSaving) R.string.group_action_saving
                            else R.string.group_settlement_confirm_button,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

private fun previewSettlementState(settled: Boolean): GroupUiState {
    val base = previewHubUiState()
    val group = base.hubGroups.first().group
    val m1 = group.members[0].member
    val m2 = group.members[1].member
    val m3 = group.members[2].member
    return base.copy(
        selectedGroupId = group.id,
        selectedGroup = group,
        activeExpenses = listOf(
            GroupExpense(
                id = 1L,
                groupId = group.id,
                title = "Tiền điện tháng 12",
                payerMemberId = m1.id,
                totalAmount = 1_500_000L,
                splitMode = com.example.student_wallet.core.domain.model.SplitMode.EQUAL,
                expenseAtMillis = 1L,
                createdAtMillis = 1L,
                shares = emptyList(),
            ),
        ),
        rawDebtPairCount = if (settled) 0 else 4,
        memberBalances = listOf(
            MemberBalanceSummary(m1, 1_500_000L, 1_000_000L, 0L, 0L, if (settled) 0L else 500_000L),
            MemberBalanceSummary(m2, 200_000L, 500_000L, 0L, 0L, if (settled) 0L else -300_000L),
            MemberBalanceSummary(m3, 300_000L, 500_000L, 0L, 0L, if (settled) 0L else -200_000L),
        ),
        optimizedTransfers = if (settled) {
            emptyList()
        } else {
            listOf(
                SettlementTransfer(m2, m1, 300_000L),
                SettlementTransfer(m3, m1, 200_000L),
            )
        },
    )
}

@Preview(showBackground = true)
@Composable
private fun GroupSettlementSectionLightPreview() {
    Student_walletTheme(darkTheme = false) {
        GroupSettlementSection(uiState = previewSettlementState(settled = false), onIntent = {})
    }
}

@Preview(showBackground = true)
@Composable
private fun GroupSettlementSectionDarkPreview() {
    Student_walletTheme(darkTheme = true) {
        GroupSettlementSection(uiState = previewSettlementState(settled = true), onIntent = {})
    }
}
