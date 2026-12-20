package com.example.student_wallet.feature.group.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.airbnb.lottie.compose.LottieConstants
import com.airbnb.lottie.compose.rememberLottieComposition
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.GroupMemberStatus
import com.example.student_wallet.core.domain.model.MemberBalanceSummary
import com.example.student_wallet.core.domain.model.SettlementTransfer
import com.example.student_wallet.core.ui.components.FinoraCard
import com.example.student_wallet.core.ui.motion.AnimatedEntrance
import com.example.student_wallet.core.ui.motion.shakeOnTrigger
import com.example.student_wallet.core.ui.theme.Student_walletTheme
import com.example.student_wallet.core.ui.theme.financeColors
import com.example.student_wallet.feature.group.GroupIntent
import com.example.student_wallet.feature.group.GroupUiState
import com.example.student_wallet.feature.group.R
import com.example.student_wallet.feature.group.SettlementConfirmState
import com.example.student_wallet.feature.group.ui.components.DebtFlowConnector
import com.example.student_wallet.feature.group.ui.components.GROUP_SCROLL_BOTTOM_CLEARANCE
import com.example.student_wallet.feature.group.ui.components.formatNonBreakingMoney
import com.example.student_wallet.feature.group.ui.components.rememberReducedMotionEnabled
import kotlin.math.abs

/**
 * Min-Cash Flow Settlement tab (Feature 21 + Q2):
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
    val maxAbsNetBalance = remember(uiState.memberBalances) {
        uiState.memberBalances.maxOfOrNull { abs(it.netBalance) } ?: 0L
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            top = 8.dp,
            end = 16.dp,
            bottom = GROUP_SCROLL_BOTTOM_CLEARANCE,
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp),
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
                    modifier = Modifier.height(48.dp),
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
                FinoraCard(
                    cornerRadius = 22.dp,
                    contentPadding = PaddingValues(vertical = 4.dp),
                ) {
                    uiState.memberBalances.forEachIndexed { idx, summary ->
                        MemberNetBalanceRow(
                            summary = summary,
                            currency = uiState.currency,
                            maxAbsNetBalance = maxAbsNetBalance,
                        )
                        if (idx < uiState.memberBalances.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                color = MaterialTheme.colorScheme.outlineVariant,
                            )
                        }
                    }
                }
            }
        }

        item(key = "settle_plan_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.group_settlement_plan_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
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
                                    modifier = Modifier.height(48.dp),
                                    shape = RoundedCornerShape(20.dp),
                                ) {
                                    Text(stringResource(R.string.group_action_add_member))
                                }
                            }
                        }
                    }
                }
            }

            uiState.optimizedTransfers.isEmpty() -> {
                item(key = "settle_all_settled_card") {
                    AllSettledCelebrationCard(
                        isArchived = group.isArchived,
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
                    AnimatedEntrance(index = 0) {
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
                                Text(
                                    text = stringResource(
                                        R.string.group_settlement_transfer_instruction,
                                        transfer.fromMember.displayName,
                                        transfer.toMember.displayName,
                                        formatNonBreakingMoney(transfer.amount, uiState.currency),
                                    ),
                                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Button(
                                        onClick = { onIntent(GroupIntent.OpenSettlementConfirm(transfer)) },
                                        enabled = !group.isArchived,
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
                                        enabled = !group.isArchived,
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

@Composable
private fun AllSettledCelebrationCard(
    isArchived: Boolean,
    onAddExpense: () -> Unit,
    onExport: () -> Unit,
) {
    val finColors = MaterialTheme.financeColors
    val reducedMotion = rememberReducedMotionEnabled()
    val borderAlpha = if (reducedMotion) {
        0.45f
    } else {
        val transition = rememberInfiniteTransition(label = "settledCardRing")
        val animated by transition.animateFloat(
            initialValue = 0.28f,
            targetValue = 0.58f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1600),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "settledBorderAlpha",
        )
        animated
    }
    val composition by rememberLottieComposition(LottieCompositionSpec.RawRes(R.raw.group_all_settled_lottie))

    FinoraCard(
        cornerRadius = 26.dp,
        containerColor = finColors.surfaceSubtle,
        borderColor = finColors.income.copy(alpha = borderAlpha),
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
                    iterations = if (reducedMotion) 1 else LottieConstants.IterateForever,
                    modifier = Modifier.size(116.dp),
                )
            }
            Text(
                text = stringResource(R.string.group_all_settled_title),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = stringResource(R.string.group_all_settled_subtitle),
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
                            .height(48.dp),
                        shape = RoundedCornerShape(18.dp),
                    ) {
                        Text(stringResource(R.string.group_action_add_expense))
                    }
                }
                OutlinedButton(
                    onClick = onExport,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    shape = RoundedCornerShape(18.dp),
                ) {
                    Text(stringResource(R.string.group_action_export))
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
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var optionalGmail by remember(state.groupId, state.fromMember.id, state.toMember.id) {
        mutableStateOf("")
    }
    ModalBottomSheet(
        onDismissRequest = { onIntent(GroupIntent.DismissSettlementConfirm) },
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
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

            OutlinedTextField(
                value = state.amountInput,
                onValueChange = { onIntent(GroupIntent.UpdateSettlementAmount(it)) },
                label = { Text(stringResource(R.string.group_settlement_amount_label, currency.symbol)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier
                    .fillMaxWidth()
                    .shakeOnTrigger(state.errorTrigger),
                shape = RoundedCornerShape(16.dp),
            )

            OutlinedTextField(
                value = state.note,
                onValueChange = { onIntent(GroupIntent.UpdateSettlementNote(it)) },
                label = { Text(stringResource(R.string.group_settlement_note_label)) },
                placeholder = { Text(stringResource(R.string.group_settlement_note_placeholder)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
            )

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

            AnimatedVisibility(visible = state.errorMessage != null) {
                state.errorMessage?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = { onIntent(GroupIntent.TriggerVietQrPayment) },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    shape = RoundedCornerShape(20.dp),
                ) {
                    Icon(Icons.Rounded.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.group_settlement_open_vietqr))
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
                        .height(48.dp),
                    shape = RoundedCornerShape(20.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                ) {
                    Text(
                        if (state.isSaving) {
                            stringResource(R.string.group_action_saving)
                        } else {
                            stringResource(R.string.group_settlement_confirm_button)
                        },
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
