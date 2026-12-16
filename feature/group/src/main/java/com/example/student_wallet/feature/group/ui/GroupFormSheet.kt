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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.domain.model.GroupType
import com.example.student_wallet.core.domain.model.SplitMode
import com.example.student_wallet.core.ui.motion.shakeOnTrigger
import com.example.student_wallet.core.ui.theme.financeColors
import com.example.student_wallet.feature.group.AddMemberSheetState
import com.example.student_wallet.feature.group.GroupFormState
import com.example.student_wallet.feature.group.GroupIntent
import com.example.student_wallet.feature.group.GroupViewModel
import com.example.student_wallet.feature.group.R
import com.example.student_wallet.feature.group.ui.components.MemberAvatar

/** Create / Edit Group modal bottom sheet with N-N reusable member selection & inline creation. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun GroupFormSheet(
    formState: GroupFormState,
    onIntent: (GroupIntent) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = { onIntent(GroupIntent.DismissGroupForm) },
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = if (formState.editingGroupId == null) {
                    stringResource(R.string.group_action_create)
                } else {
                    "Chỉnh sửa thông tin nhóm"
                },
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )

            OutlinedTextField(
                value = formState.name,
                onValueChange = { onIntent(GroupIntent.UpdateGroupName(it)) },
                label = { Text("Tên nhóm") },
                placeholder = { Text("VD: Trọ Linh Trung, Đà Lạt 2026...") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            Text(
                text = "Phân loại nhóm",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                GroupType.entries.forEach { type ->
                    val selected = formState.groupType == type
                    FilterChip(
                        selected = selected,
                        onClick = { onIntent(GroupIntent.UpdateGroupType(type)) },
                        label = { Text(type.displayLabel) },
                        modifier = Modifier.height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ),
                    )
                }
            }

            Text(
                text = "Chế độ chia mặc định",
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
                        label = { Text(mode.displayLabel) },
                        modifier = Modifier.height(48.dp),
                        shape = RoundedCornerShape(14.dp),
                    )
                }
            }

            OutlinedTextField(
                value = formState.description,
                onValueChange = { onIntent(GroupIntent.UpdateGroupDescription(it)) },
                label = { Text("Mô tả ngắn (tuỳ chọn)") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            if (formState.editingGroupId == null) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text(
                    text = "Thành viên nhóm (hỗ trợ dùng lại N-N)",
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
                                    Text(if (sel.isCurrentUser) "${sel.displayName} (Tôi)" else sel.displayName)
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
                                modifier = Modifier.height(48.dp),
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
                            text = "Thêm thành viên mới",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedTextField(
                                value = formState.newMemberName,
                                onValueChange = { onIntent(GroupIntent.UpdateNewMemberName(it)) },
                                label = { Text("Tên thành viên") },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedButton(
                                onClick = { onIntent(GroupIntent.AddInlineNewMemberToForm) },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.height(52.dp),
                            ) {
                                Icon(Icons.Rounded.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Thêm")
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
                                .height(48.dp)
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
                                text = "Đánh dấu là tài khoản của tôi (Quản trị nhóm)",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }

            if (formState.validationError != null) {
                Text(
                    text = formState.validationError,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.shakeOnTrigger(formState.errorTrigger),
                )
            }

            Button(
                onClick = { onIntent(GroupIntent.SubmitGroupForm) },
                enabled = !formState.isSaving,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .shakeOnTrigger(formState.errorTrigger),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
            ) {
                Text(
                    text = if (formState.editingGroupId == null) "Lưu và mở nhóm" else "Lưu thay đổi",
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
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = { onIntent(GroupIntent.DismissAddMemberSheet) },
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = "Thêm thành viên vào nhóm",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )

            if (sheetStateData.existingUnlinkedMembers.isNotEmpty()) {
                Text(
                    text = "Chọn nhanh từ các nhóm khác (N-N)",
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
                            onClick = { onIntent(GroupIntent.LinkExistingMemberToGroup(member.id)) },
                            label = { Text(member.displayName) },
                            leadingIcon = { MemberAvatar(member = member, size = 22.dp) },
                            modifier = Modifier.height(48.dp),
                            shape = RoundedCornerShape(14.dp),
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }

            OutlinedTextField(
                value = sheetStateData.newMemberName,
                onValueChange = { onIntent(GroupIntent.UpdateAddMemberName(it)) },
                label = { Text("Hoặc tạo thành viên mới") },
                placeholder = { Text("Nhập tên thành viên...") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            ColorSwatchRow(
                selectedColorHex = sheetStateData.newMemberColorHex,
                onSelect = { onIntent(GroupIntent.UpdateAddMemberColor(it)) },
            )

            if (sheetStateData.errorMessage != null) {
                Text(
                    text = sheetStateData.errorMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.shakeOnTrigger(sheetStateData.errorTrigger),
                )
            }

            Button(
                onClick = { onIntent(GroupIntent.SubmitNewMemberToGroup) },
                enabled = !sheetStateData.isSaving,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
            ) {
                Text("Thêm thành viên", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun ColorSwatchRow(
    selectedColorHex: Long,
    onSelect: (Long) -> Unit,
) {
    val colorNames = listOf("xanh l??", "xanh d????ng", "h??? ph??ch", "n??u", "xanh ng???c", "x??m xanh", "cam", "xanh l??")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        GroupViewModel.AVATAR_PALETTE.forEachIndexed { index, hex ->
            val selected = hex == selectedColorHex
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .semantics {
                        contentDescription = "M??u ${colorNames[index]}"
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
