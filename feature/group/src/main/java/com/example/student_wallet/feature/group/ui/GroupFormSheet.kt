package com.example.student_wallet.feature.group.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.domain.model.GroupType
import com.example.student_wallet.core.domain.model.SplitMode
import com.example.student_wallet.core.ui.theme.financeColors
import com.example.student_wallet.feature.group.AddMemberSheetState
import com.example.student_wallet.feature.group.GroupFormState
import com.example.student_wallet.feature.group.GroupIntent
import com.example.student_wallet.feature.group.GroupViewModel
import com.example.student_wallet.feature.group.R
import com.example.student_wallet.feature.group.ui.components.GroupErrorBanner
import com.example.student_wallet.feature.group.ui.components.MemberAvatar
import com.example.student_wallet.feature.group.ui.components.formatMemberDisplayName
import com.example.student_wallet.feature.group.ui.components.localizedLabel

/** Create / Edit Group modal bottom sheet with reusable member selection and inline creation. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun GroupFormSheet(
    formState: GroupFormState,
    onIntent: (GroupIntent) -> Unit,
) {
    var showDiscardDialog by androidx.compose.runtime.remember { mutableStateOf(false) }
    val hasUnsaved by rememberUpdatedState(formState.hasUnsavedChanges)
    val isSaving by rememberUpdatedState(formState.isSaving)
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
                        onIntent(GroupIntent.DismissGroupForm)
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
                formState.isSaving -> Unit
                formState.hasUnsavedChanges -> showDiscardDialog = true
                else -> onIntent(GroupIntent.DismissGroupForm)
            }
        },
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .imePadding()
                .navigationBarsPadding()
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = if (formState.editingGroupId == null) {
                    stringResource(R.string.group_action_create)
                } else {
                    stringResource(R.string.group_form_edit_title)
                },
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )

            GroupErrorBanner(
                message = formState.validationError,
                errorTrigger = formState.errorTrigger,
            )

            val groupNameError = formState.validationError?.takeIf { it.contains("Tên nhóm") }
            OutlinedTextField(
                value = formState.name,
                onValueChange = { onIntent(GroupIntent.UpdateGroupName(it)) },
                label = { Text(stringResource(R.string.group_form_name_label)) },
                placeholder = { Text(stringResource(R.string.group_form_name_placeholder)) },
                isError = groupNameError != null,
                supportingText = groupNameError?.let { msg -> { Text(msg) } },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            Text(
                text = stringResource(R.string.group_form_type_label),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                GroupType.entries.forEach { type ->
                    val selected = formState.groupType == type
                    FilterChip(
                        selected = selected,
                        onClick = { onIntent(GroupIntent.UpdateGroupType(type)) },
                        label = { Text(type.localizedLabel(), maxLines = 1) },
                        modifier = Modifier.heightIn(min = 48.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ),
                    )
                }
            }

            Text(
                text = stringResource(R.string.group_form_default_split_label),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SplitMode.entries.forEach { mode ->
                    FilterChip(
                        selected = formState.defaultSplitMode == mode,
                        onClick = { onIntent(GroupIntent.UpdateDefaultSplitMode(mode)) },
                        label = { Text(mode.localizedLabel()) },
                        modifier = Modifier.heightIn(min = 48.dp),
                        shape = RoundedCornerShape(14.dp),
                    )
                }
            }

            OutlinedTextField(
                value = formState.description,
                onValueChange = { onIntent(GroupIntent.UpdateGroupDescription(it)) },
                label = { Text(stringResource(R.string.group_form_description_label)) },
                supportingText = { Text("${formState.description.length}/160") },
                isError = formState.description.length > 160,
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            if (formState.editingGroupId == null) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text(
                    text = stringResource(R.string.group_form_members_section_title),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                )

                if (formState.memberSelections.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        formState.memberSelections.forEach { sel ->
                            FilterChip(
                                selected = sel.isSelected,
                                onClick = { onIntent(GroupIntent.ToggleFormMember(sel.memberId)) },
                                label = {
                                    Text(
                                        text = formatMemberDisplayName(sel.displayName, sel.isCurrentUser),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                leadingIcon = {
                                    Box(
                                        modifier = Modifier
                                            .size(18.dp)
                                            .clip(CircleShape)
                                            .background(Color(sel.avatarColorHex)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (sel.isSelected) {
                                            Icon(
                                                imageVector = Icons.Rounded.Check,
                                                contentDescription = null,
                                                tint = Color.White,
                                                modifier = Modifier.size(12.dp),
                                            )
                                        }
                                    }
                                },
                                modifier = Modifier.heightIn(min = 48.dp),
                                shape = RoundedCornerShape(14.dp),
                            )
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.financeColors.surfaceSubtle,
                    border = BorderStroke(1.dp, MaterialTheme.financeColors.cardBorder),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.group_form_new_member_title),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            val newMemberError = formState.validationError?.takeIf {
                                it.contains("thành viên", ignoreCase = true)
                            }
                            OutlinedTextField(
                                value = formState.newMemberName,
                                onValueChange = { onIntent(GroupIntent.UpdateNewMemberName(it)) },
                                label = { Text(stringResource(R.string.group_form_member_name_label)) },
                                supportingText = {
                                    Text(newMemberError ?: "${formState.newMemberName.length}/40")
                                },
                                isError = formState.newMemberName.length > 40 || newMemberError != null,
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedButton(
                                onClick = { onIntent(GroupIntent.AddInlineNewMemberToForm) },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.heightIn(min = 52.dp),
                            ) {
                                Icon(Icons.Rounded.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.group_action_add))
                            }
                        }

                        ColorSwatchRow(
                            selectedColorHex = formState.newMemberColorHex,
                            onSelect = { onIntent(GroupIntent.UpdateNewMemberColor(it)) },
                        )

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    onIntent(GroupIntent.ToggleNewMemberCurrentUser(!formState.newMemberIsCurrentUser))
                                },
                        ) {
                            Checkbox(
                                checked = formState.newMemberIsCurrentUser,
                                onCheckedChange = { onIntent(GroupIntent.ToggleNewMemberCurrentUser(it)) },
                            )
                            Text(
                                text = stringResource(R.string.group_form_mark_current_user),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }

            Button(
                onClick = { onIntent(GroupIntent.SubmitGroupForm) },
                enabled = !formState.isSaving,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
            ) {
                Text(
                    text = stringResource(
                        when {
                            formState.isSaving -> R.string.group_action_saving
                            formState.editingGroupId == null -> R.string.group_form_submit_create
                            else -> R.string.group_form_submit_edit
                        },
                    ),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AddMemberSheet(
    sheetStateData: AddMemberSheetState,
    onIntent: (GroupIntent) -> Unit,
) {
    var showDiscardDialog by androidx.compose.runtime.remember { mutableStateOf(false) }
    val hasUnsaved by rememberUpdatedState(sheetStateData.hasUnsavedChanges)
    val isSaving by rememberUpdatedState(sheetStateData.isSaving)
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
                        onIntent(GroupIntent.DismissAddMemberSheet)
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
                sheetStateData.isSaving -> Unit
                sheetStateData.hasUnsavedChanges -> showDiscardDialog = true
                else -> onIntent(GroupIntent.DismissAddMemberSheet)
            }
        },
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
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
                text = stringResource(R.string.group_add_member_title),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )

            GroupErrorBanner(
                message = sheetStateData.errorMessage,
                errorTrigger = sheetStateData.errorTrigger,
            )

            if (sheetStateData.existingUnlinkedMembers.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.group_add_member_quick_pick),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    sheetStateData.existingUnlinkedMembers.forEach { member ->
                        FilterChip(
                            selected = false,
                            enabled = !sheetStateData.isSaving,
                            onClick = { onIntent(GroupIntent.LinkExistingMemberToGroup(member.id)) },
                            label = {
                                Text(
                                    text = member.displayName,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            leadingIcon = { MemberAvatar(member = member, size = 22.dp) },
                            modifier = Modifier.heightIn(min = 48.dp),
                            shape = RoundedCornerShape(14.dp),
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }

            OutlinedTextField(
                value = sheetStateData.newMemberName,
                onValueChange = { onIntent(GroupIntent.UpdateAddMemberName(it)) },
                label = {
                    Text(
                        stringResource(
                            if (sheetStateData.existingUnlinkedMembers.isNotEmpty()) {
                                R.string.group_add_member_create_label
                            } else {
                                R.string.group_member_new_label
                            },
                        ),
                    )
                },
                placeholder = { Text(stringResource(R.string.group_add_member_name_placeholder)) },
                supportingText = { Text("${sheetStateData.newMemberName.length}/40") },
                isError = sheetStateData.newMemberName.length > 40,
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            ColorSwatchRow(
                selectedColorHex = sheetStateData.newMemberColorHex,
                onSelect = { onIntent(GroupIntent.UpdateAddMemberColor(it)) },
            )

            Button(
                onClick = { onIntent(GroupIntent.SubmitNewMemberToGroup) },
                enabled = !sheetStateData.isSaving,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp),
            ) {
                Text(
                    text = stringResource(
                        if (sheetStateData.isSaving) R.string.group_members_adding
                        else R.string.group_action_add_member,
                    ),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

@Composable
private fun ColorSwatchRow(
    selectedColorHex: Long,
    onSelect: (Long) -> Unit,
) {
    val colorNames = listOf(
        stringResource(R.string.group_color_emerald),
        stringResource(R.string.group_color_blue),
        stringResource(R.string.group_color_amber),
        stringResource(R.string.group_color_brown),
        stringResource(R.string.group_color_teal),
        stringResource(R.string.group_color_slate),
        stringResource(R.string.group_color_orange),
        stringResource(R.string.group_color_forest),
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        GroupViewModel.AVATAR_PALETTE.forEachIndexed { index, hex ->
            val selected = hex == selectedColorHex
            val colorLabel = colorNames.getOrElse(index) { colorNames.first() }
            val swatchCd = stringResource(R.string.group_color_swatch_cd, colorLabel)
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .semantics {
                        contentDescription = swatchCd
                        this.selected = selected
                    }
                    .clickable(role = Role.RadioButton) { onSelect(hex) },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Color(hex))
                        .let { m ->
                            if (selected) m.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else m
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (selected) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }
    }
}
