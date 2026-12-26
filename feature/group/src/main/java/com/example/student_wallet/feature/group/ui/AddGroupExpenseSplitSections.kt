package com.example.student_wallet.feature.group.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.GroupMember
import com.example.student_wallet.core.domain.model.SplitMode
import com.example.student_wallet.core.ui.components.FinoraCard
import com.example.student_wallet.core.ui.components.ThousandsGroupingVisualTransformation
import com.example.student_wallet.core.ui.theme.Student_walletTheme
import com.example.student_wallet.feature.group.ExpenseComposerState
import com.example.student_wallet.feature.group.GroupIntent
import com.example.student_wallet.feature.group.R
import com.example.student_wallet.feature.group.domain.ExpenseSplitCalculator
import com.example.student_wallet.feature.group.domain.SplitCalculationResult
import com.example.student_wallet.feature.group.ui.components.MemberAvatar
import com.example.student_wallet.feature.group.ui.components.formatMemberDisplayName
import com.example.student_wallet.feature.group.ui.components.formatNonBreakingMoney

@Composable
internal fun EqualSplitSection(
    state: ExpenseComposerState,
    members: List<GroupMember>,
    validResult: SplitCalculationResult.Valid?,
    currency: CurrencyOption,
    onIntent: (GroupIntent) -> Unit,
) {
    val shareByMember = validResult?.shares?.associateBy { it.memberId }.orEmpty()
    FinoraCard(cornerRadius = 20.dp, contentPadding = PaddingValues(vertical = 4.dp)) {
        members.forEachIndexed { idx, member ->
            val checked = member.id in state.participantIds
            val share = shareByMember[member.id]
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onIntent(GroupIntent.ToggleExpenseParticipant(member.id)) }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Checkbox(
                    checked = checked,
                    onCheckedChange = { onIntent(GroupIntent.ToggleExpenseParticipant(member.id)) },
                )
                MemberAvatar(member = member, size = 32.dp)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = formatMemberDisplayName(member.displayName, member.isCurrentUser),
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (share != null && share.remainderDelta > 0L) {
                        Text(
                            text = stringResource(
                                R.string.group_composer_remainder_priority,
                                formatNonBreakingMoney(share.remainderDelta, currency),
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                Text(
                    text = if (checked && share != null) {
                        formatNonBreakingMoney(share.shareAmount, currency)
                    } else {
                        formatNonBreakingMoney(0L, currency)
                    },
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum",
                    ),
                    color = if (checked) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            if (idx < members.lastIndex) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
}

@Composable
internal fun PercentageSplitSection(
    state: ExpenseComposerState,
    members: List<GroupMember>,
    validResult: SplitCalculationResult.Valid?,
    currency: CurrencyOption,
    onIntent: (GroupIntent) -> Unit,
) {
    val shareByMember = validResult?.shares?.associateBy { it.memberId }.orEmpty()
    FinoraCard(cornerRadius = 20.dp, contentPadding = PaddingValues(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            members.forEachIndexed { idx, member ->
                val share = shareByMember[member.id]
                val pctFieldCd = stringResource(R.string.group_composer_percentage_input_cd, member.displayName)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    MemberAvatar(member = member, size = 32.dp)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (member.isCurrentUser) {
                                stringResource(R.string.group_member_you_suffix, member.displayName)
                            } else {
                                member.displayName
                            },
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (share != null) {
                            val remainderSuffix = if (share.remainderDelta > 0L) {
                                " (${stringResource(R.string.group_composer_remainder_priority, formatNonBreakingMoney(share.remainderDelta, currency))})"
                            } else {
                                ""
                            }
                            Text(
                                text = formatNonBreakingMoney(share.shareAmount, currency) + remainderSuffix,
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    val pctContentDesc = stringResource(
                        R.string.group_composer_cd_member_percentage,
                        member.displayName,
                    )
                    OutlinedTextField(
                        value = state.percentageInputs[member.id].orEmpty(),
                        onValueChange = { onIntent(GroupIntent.UpdatePercentageInput(member.id, it)) },
                        placeholder = { Text("0") },
                        suffix = { Text("%") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier
                            .width(108.dp)
                            .semantics {
                                contentDescription = pctContentDesc
                            },
                        shape = RoundedCornerShape(14.dp),
                    )
                }
                if (idx < members.lastIndex) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
    }
}

@Composable
internal fun FixedSplitSection(
    state: ExpenseComposerState,
    members: List<GroupMember>,
    currency: CurrencyOption,
    onIntent: (GroupIntent) -> Unit,
) {
    FinoraCard(cornerRadius = 20.dp, contentPadding = PaddingValues(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            members.forEachIndexed { idx, member ->
                val fixedFieldCd = stringResource(R.string.group_composer_fixed_input_cd, member.displayName)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    MemberAvatar(member = member, size = 32.dp)
                    Text(
                        text = formatMemberDisplayName(member.displayName, member.isCurrentUser),
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    val fixedContentDesc = stringResource(
                        R.string.group_composer_cd_member_amount,
                        member.displayName,
                    )
                    OutlinedTextField(
                        value = state.fixedInputs[member.id].orEmpty(),
                        onValueChange = { onIntent(GroupIntent.UpdateFixedAmountInput(member.id, it)) },
                        placeholder = { Text("0") },
                        suffix = { Text(currency.symbol) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        visualTransformation = ThousandsGroupingVisualTransformation(currency),
                        modifier = Modifier
                            .width(140.dp)
                            .semantics {
                                contentDescription = fixedContentDesc
                            },
                        shape = RoundedCornerShape(14.dp),
                    )
                }
                if (idx < members.lastIndex) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ByItemSplitSection(
    state: ExpenseComposerState,
    members: List<GroupMember>,
    validResult: SplitCalculationResult.Valid?,
    currency: CurrencyOption,
    onIntent: (GroupIntent) -> Unit,
) {
    val memberById = remember(members) { members.associateBy { it.id } }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        FinoraCard(cornerRadius = 20.dp, contentPadding = PaddingValues(14.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(R.string.group_composer_by_item_add_title),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = state.newItemName,
                        onValueChange = { onIntent(GroupIntent.UpdateNewLineItemName(it)) },
                        label = { Text(stringResource(R.string.group_composer_by_item_name_label)) },
                        placeholder = { Text(stringResource(R.string.group_composer_by_item_name_placeholder)) },
                        supportingText = { Text("${state.newItemName.length}/60") },
                        isError = state.newItemName.length > 60,
                        singleLine = true,
                        modifier = Modifier.weight(1.2f),
                        shape = RoundedCornerShape(14.dp),
                    )
                    OutlinedTextField(
                        value = state.newItemAmountInput,
                        onValueChange = { onIntent(GroupIntent.UpdateNewLineItemAmount(it)) },
                        label = { Text(stringResource(R.string.group_composer_item_price_label, currency.symbol)) },
                        placeholder = { Text(if (currency == CurrencyOption.VND) "50.000" else "20") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        visualTransformation = ThousandsGroupingVisualTransformation(currency),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                    )
                }
                Text(
                    text = stringResource(R.string.group_composer_by_item_assignees_prompt),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    members.forEach { member ->
                        val selected = member.id in state.newItemAssigneeIds
                        FilterChip(
                            selected = selected,
                            onClick = { onIntent(GroupIntent.ToggleNewLineItemAssignee(member.id)) },
                            label = {
                                Text(
                                    text = if (member.isCurrentUser) {
                                        stringResource(R.string.group_member_you_suffix, member.displayName)
                                    } else {
                                        member.displayName
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            modifier = Modifier.heightIn(min = 48.dp),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            ),
                        )
                    }
                }
                OutlinedButton(
                    onClick = { onIntent(GroupIntent.AddLineItemToComposer) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(18.dp),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.group_composer_by_item_add_button))
                }
            }
        }

        if (state.lineItems.isNotEmpty()) {
            FinoraCard(cornerRadius = 20.dp, contentPadding = PaddingValues(12.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.group_composer_by_item_list_title, state.lineItems.size),
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    )
                    state.lineItems.forEachIndexed { index, item ->
                        val names = item.assignedMemberIds.mapNotNull { memberById[it]?.displayName }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.itemName,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                )
                                Text(
                                    text = "${formatNonBreakingMoney(item.itemAmount, currency)} · ${names.joinToString(", ")}",
                                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(
                                onClick = { onIntent(GroupIntent.RemoveLineItemFromComposer(index)) },
                                modifier = Modifier.size(48.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = stringResource(R.string.group_composer_delete_item_cd, item.itemName),
                                    tint = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                        if (index < state.lineItems.lastIndex) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
        }

        if (validResult != null) {
            FinoraCard(cornerRadius = 20.dp, contentPadding = PaddingValues(14.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.group_composer_by_item_summary_title),
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    )
                    validResult.shares.forEach { share ->
                        val member = memberById[share.memberId]
                        if (member != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (member.isCurrentUser) {
                                            stringResource(R.string.group_member_you_suffix, member.displayName)
                                        } else {
                                            member.displayName
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                    if (share.remainderDelta > 0L) {
                                        Text(
                                            text = stringResource(
                                                R.string.group_composer_remainder_priority,
                                                formatNonBreakingMoney(share.remainderDelta, currency),
                                            ),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                                Text(
                                    text = formatNonBreakingMoney(share.shareAmount, currency),
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun previewComposerMembers(): List<GroupMember> = listOf(
    GroupMember(id = 1L, displayName = "Thái", avatarColorHex = 0xFF0A6847L, isCurrentUser = true),
    GroupMember(id = 2L, displayName = "Minh", avatarColorHex = 0xFF285F75L),
    GroupMember(id = 3L, displayName = "Lan", avatarColorHex = 0xFF8B5E3CL),
)

private fun previewComposerState(): ExpenseComposerState {
    val members = previewComposerMembers()
    val valid = ExpenseSplitCalculator.calculateEqual(
        totalAmount = 100_000L,
        payerMemberId = 1L,
        participantIds = members.map { it.id },
    )
    return ExpenseComposerState(
        groupId = 1L,
        title = "Tiền lẩu tối thứ 6",
        amountInput = "100000",
        payerMemberId = 1L,
        splitMode = SplitMode.EQUAL,
        participantIds = members.map { it.id },
        validation = valid,
    )
}

@Preview(showBackground = true)
@Composable
private fun AddGroupExpenseSheetLightPreview() {
    val members = previewComposerMembers()
    Student_walletTheme(darkTheme = false) {
        Surface {
            ExpenseComposerContent(
                state = ExpenseComposerState(
                    groupId = 1L,
                    payerMemberId = 1L,
                    participantIds = members.map { it.id },
                    hasInteracted = false,
                    isNoteExpanded = false,
                ),
                members = members,
                currency = CurrencyOption.VND,
                onIntent = {},
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun AddGroupExpenseSheetDarkPreview() {
    Student_walletTheme(darkTheme = true) {
        Surface {
            ExpenseComposerContent(
                state = previewComposerState().copy(hasInteracted = true),
                members = previewComposerMembers(),
                currency = CurrencyOption.VND,
                onIntent = {},
            )
        }
    }
}
