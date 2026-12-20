package com.example.student_wallet.feature.group.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.GroupMember
import com.example.student_wallet.core.domain.model.SplitMode
import com.example.student_wallet.core.ui.components.FinoraCard
import com.example.student_wallet.core.ui.components.ThousandsGroupingVisualTransformation
import com.example.student_wallet.core.ui.locale.LocalAppLocale
import com.example.student_wallet.core.ui.motion.pressScaleClickable
import com.example.student_wallet.core.ui.motion.shakeOnTrigger
import com.example.student_wallet.core.ui.theme.Student_walletTheme
import com.example.student_wallet.core.ui.theme.financeColors
import com.example.student_wallet.feature.group.ExpenseComposerState
import com.example.student_wallet.feature.group.GroupIntent
import com.example.student_wallet.feature.group.R
import com.example.student_wallet.feature.group.domain.ExpenseSplitCalculator
import com.example.student_wallet.feature.group.domain.LineItemDraftInput
import com.example.student_wallet.feature.group.domain.SplitCalculationResult
import com.example.student_wallet.feature.group.ui.components.MemberAvatar
import com.example.student_wallet.feature.group.ui.components.SlidingSegmentedPill
import com.example.student_wallet.feature.group.ui.components.formatMemberDisplayName
import com.example.student_wallet.feature.group.ui.components.formatNonBreakingMoney
import com.example.student_wallet.feature.group.ui.components.localizedLabel
import com.example.student_wallet.feature.group.ui.components.rememberReducedMotionEnabled
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay

/**
 * 4-mode expense composer modal bottom sheet (Feature 20):
 * Equal, Percentage, Fixed amount, and By-Item, with sticky `0 VND` discrepancy check.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddGroupExpenseSheet(
    state: ExpenseComposerState,
    members: List<GroupMember>,
    currency: CurrencyOption,
    onIntent: (GroupIntent) -> Unit,
) {
    var showDiscardDialog by remember { mutableStateOf(false) }
    val hasUnsaved by rememberUpdatedState(state.hasUnsavedChanges)
    val isSaving by rememberUpdatedState(state.isSaving)
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { target ->
            if (target == SheetValue.Hidden && hasUnsaved && !isSaving) {
                showDiscardDialog = true
                false
            } else {
                true
            }
        },
    )

    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            title = { Text(stringResource(R.string.group_composer_discard_title)) },
            text = { Text(stringResource(R.string.group_composer_discard_message)) },
            dismissButton = {
                TextButton(
                    onClick = { showDiscardDialog = false },
                    modifier = Modifier.height(48.dp),
                ) {
                    Text(stringResource(R.string.group_composer_discard_keep_editing))
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDiscardDialog = false
                        onIntent(GroupIntent.DismissExpenseComposer)
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.height(48.dp),
                ) {
                    Text(stringResource(R.string.group_composer_discard_confirm))
                }
            },
        )
    }

    ModalBottomSheet(
        onDismissRequest = {
            if (state.hasUnsavedChanges && !state.isSaving) {
                showDiscardDialog = true
            } else {
                onIntent(GroupIntent.DismissExpenseComposer)
            }
        },
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        ExpenseComposerContent(
            state = state,
            members = members,
            currency = currency,
            onIntent = onIntent,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ExpenseComposerContent(
    state: ExpenseComposerState,
    members: List<GroupMember>,
    currency: CurrencyOption,
    onIntent: (GroupIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val finColors = MaterialTheme.financeColors
    val validResult = state.validation as? SplitCalculationResult.Valid
    val invalidResult = state.validation as? SplitCalculationResult.Invalid
    val appLocale = LocalAppLocale.current
    val reducedMotion = rememberReducedMotionEnabled()
    var showDatePicker by remember { mutableStateOf(false) }
    val dateFormatter = remember(appLocale) { DateTimeFormatter.ofPattern("dd/MM/yyyy", appLocale) }
    val selectedLocalDate = remember(state.expenseAtMillis) {
        Instant.ofEpochMilli(state.expenseAtMillis)
            .atZone(ZoneId.systemDefault())
            .toLocalDate()
    }
    val dateChipLabel = if (selectedLocalDate == LocalDate.now()) {
        stringResource(R.string.group_composer_today)
    } else {
        selectedLocalDate.format(dateFormatter)
    }
    val isUntouchedBlank = !state.hasInteracted &&
        state.submitError == null &&
        ((state.splitMode != SplitMode.BY_ITEM && state.amountInput.isBlank()) ||
            (state.splitMode == SplitMode.BY_ITEM && state.lineItems.isEmpty()))
    val presetAmounts = remember {
        listOf(
            50_000L to "50k",
            100_000L to "100k",
            200_000L to "200k",
            500_000L to "500k",
        )
    }

    if (showDatePicker) {
        val datePickerState = rememberDatePickerState(initialSelectedDateMillis = state.expenseAtMillis)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { onIntent(GroupIntent.UpdateExpenseDate(it)) }
                        showDatePicker = false
                    },
                    modifier = Modifier.height(48.dp),
                ) {
                    Text(stringResource(R.string.group_action_select))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDatePicker = false },
                    modifier = Modifier.height(48.dp),
                ) {
                    Text(stringResource(R.string.group_action_cancel))
                }
            },
        ) {
            DatePicker(state = datePickerState)
        }
    }

    val isSplitBalanced = validResult != null && state.submitError == null
    val isReadyToSave = isSplitBalanced && state.title.isNotBlank()
    val needsTitleToSave = isSplitBalanced && state.title.isBlank()
    val neutralPrompt = if (state.splitMode == SplitMode.BY_ITEM) {
        stringResource(R.string.group_composer_by_item_neutral_prompt)
    } else {
        stringResource(R.string.group_composer_neutral_prompt)
    }
    val zeroMoney = formatNonBreakingMoney(0L, currency)
    val readyToSaveText = stringResource(R.string.group_composer_ready_to_save, zeroMoney)
    val needsTitleText = stringResource(R.string.group_composer_needs_title, zeroMoney)
    val discrepancyAmountText = invalidResult?.takeIf { it.discrepancyAmount != 0L }?.let {
        stringResource(
            R.string.group_composer_discrepancy_amount,
            formatNonBreakingMoney(it.discrepancyAmount, currency),
        )
    }
    val discrepancyPercentText = invalidResult?.takeIf { it.discrepancyAmount == 0L && it.remainingBps != 0 }?.let {
        stringResource(
            R.string.group_composer_discrepancy_percent,
            String.format(appLocale, "%.2f%%", it.remainingBps / 100.0),
        )
    }
    val validationAnnouncement = when {
        state.submitError != null -> state.submitError
        isUntouchedBlank -> null
        invalidResult != null -> when {
            discrepancyAmountText != null -> "${invalidResult.reason}. $discrepancyAmountText"
            discrepancyPercentText != null -> "${invalidResult.reason}. $discrepancyPercentText"
            else -> invalidResult.reason
        }
        isReadyToSave && state.hasInteracted -> readyToSaveText
        needsTitleToSave && state.hasInteracted -> needsTitleText
        else -> null
    }
    var settledValidationAnnouncement by remember { mutableStateOf<String?>(null) }
    val view = LocalView.current
    LaunchedEffect(validationAnnouncement) {
        delay(500)
        settledValidationAnnouncement = validationAnnouncement
        validationAnnouncement?.let(view::announceForAccessibility)
    }

    Box(modifier = modifier) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = stringResource(R.string.group_action_add_expense),
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
        )

        // Calm 3-state live reconciliation banner
        val bannerContainerColor = when {
            isReadyToSave -> finColors.income.copy(alpha = 0.12f)
            isUntouchedBlank || needsTitleToSave -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f)
            else -> finColors.expense.copy(alpha = 0.12f)
        }
        val bannerBorderColor = when {
            isReadyToSave -> finColors.income.copy(alpha = 0.35f)
            isUntouchedBlank || needsTitleToSave -> finColors.cardBorder
            else -> finColors.expense.copy(alpha = 0.35f)
        }
        val bannerTint = when {
            isReadyToSave -> finColors.income
            isUntouchedBlank || needsTitleToSave -> MaterialTheme.colorScheme.onSurfaceVariant
            else -> finColors.expense
        }
        val bannerIcon = when {
            isReadyToSave -> Icons.Rounded.CheckCircle
            isUntouchedBlank || needsTitleToSave -> Icons.Rounded.Info
            else -> Icons.Rounded.ErrorOutline
        }
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .shakeOnTrigger(state.errorTrigger),
            shape = RoundedCornerShape(16.dp),
            color = bannerContainerColor,
            border = BorderStroke(1.dp, bannerBorderColor),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = bannerIcon,
                    contentDescription = null,
                    tint = bannerTint,
                    modifier = Modifier.size(18.dp),
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .semantics {
                            contentDescription = settledValidationAnnouncement ?: neutralPrompt
                            if (settledValidationAnnouncement != null) {
                                liveRegion = LiveRegionMode.Polite
                            }
                        },
                ) {
                    Text(
                        text = when {
                            isReadyToSave -> readyToSaveText
                            needsTitleToSave -> needsTitleText
                            isUntouchedBlank -> neutralPrompt
                            else -> state.submitError ?: invalidResult?.reason ?: neutralPrompt
                        },
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = if (isUntouchedBlank || needsTitleToSave) FontWeight.Medium else FontWeight.Bold,
                        ),
                        color = bannerTint,
                    )
                    if (!isUntouchedBlank && discrepancyAmountText != null) {
                        Text(
                            text = discrepancyAmountText,
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = finColors.expense,
                        )
                    } else if (!isUntouchedBlank && discrepancyPercentText != null) {
                        Text(
                            text = discrepancyPercentText,
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = finColors.expense,
                        )
                    }
                }
            }
        }

        if (state.splitMode != SplitMode.BY_ITEM) {
            val typedAmount = state.amountInput.toLongOrNull()
            val totalAmountCd = stringResource(R.string.group_composer_cd_total_amount)
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = finColors.surfaceSubtle,
                border = BorderStroke(1.dp, finColors.cardBorder),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BasicTextField(
                            value = state.amountInput,
                            onValueChange = { onIntent(GroupIntent.UpdateExpenseAmount(it)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            visualTransformation = ThousandsGroupingVisualTransformation(currency),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            textStyle = MaterialTheme.typography.headlineMedium.copy(
                                fontWeight = FontWeight.ExtraBold,
                                fontFeatureSettings = "tnum",
                                color = MaterialTheme.colorScheme.onSurface,
                                textAlign = TextAlign.Center,
                            ),
                            modifier = Modifier
                                .widthIn(min = 48.dp)
                                .weight(1f, fill = false)
                                .semantics { contentDescription = totalAmountCd },
                            decorationBox = { innerTextField ->
                                Box(contentAlignment = Alignment.Center) {
                                    if (state.amountInput.isEmpty()) {
                                        Text(
                                            text = "0",
                                            style = MaterialTheme.typography.headlineMedium.copy(
                                                fontWeight = FontWeight.ExtraBold,
                                                fontFeatureSettings = "tnum",
                                            ),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                                        )
                                    }
                                    innerTextField()
                                }
                            },
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = currency.symbol,
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        presetAmounts.forEach { (presetValue, presetLabel) ->
                            val selected = typedAmount == presetValue
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .pressScaleClickable(onClick = { onIntent(GroupIntent.ApplyExpenseAmountPreset(presetValue)) }),
                                shape = RoundedCornerShape(14.dp),
                                color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) MaterialTheme.colorScheme.primary else finColors.cardBorder,
                                ),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = presetLabel,
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                                            fontFeatureSettings = "tnum",
                                        ),
                                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else {
            val totalFromItems = state.lineItems.sumOf { it.itemAmount }
            FinoraCard(
                cornerRadius = 16.dp,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.group_composer_by_item_total_label, state.lineItems.size),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = formatNonBreakingMoney(totalFromItems, currency),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }

        OutlinedTextField(
            value = state.title,
            onValueChange = { onIntent(GroupIntent.UpdateExpenseTitle(it)) },
            label = { Text(stringResource(R.string.group_composer_title_label)) },
            placeholder = { Text(stringResource(R.string.group_composer_title_placeholder)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
        )

        // Inline Date & Expandable Note action chip row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .pressScaleClickable(onClick = { showDatePicker = true }),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                border = BorderStroke(1.dp, finColors.cardBorder),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CalendarToday,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = dateChipLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            val noteActive = state.isNoteExpanded || state.note.isNotBlank()
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .pressScaleClickable(onClick = { onIntent(GroupIntent.ToggleExpenseNoteExpanded) }),
                shape = RoundedCornerShape(14.dp),
                color = if (noteActive) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
                } else {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                },
                border = BorderStroke(
                    1.dp,
                    if (noteActive) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f) else finColors.cardBorder,
                ),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.EditNote,
                        contentDescription = null,
                        tint = if (noteActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = if (state.note.isNotBlank()) {
                            stringResource(R.string.group_composer_edit_note)
                        } else {
                            stringResource(R.string.group_composer_add_note)
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = if (noteActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        AnimatedVisibility(visible = state.isNoteExpanded || state.note.isNotBlank()) {
            OutlinedTextField(
                value = state.note,
                onValueChange = { onIntent(GroupIntent.UpdateExpenseNote(it)) },
                label = { Text(stringResource(R.string.group_composer_note_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
            )
        }

        // Payer selector
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = stringResource(
                    R.string.group_composer_payer_label,
                    formatNonBreakingMoney(1L, currency),
                ),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                members.forEach { member ->
                    val isPayer = member.id == state.payerMemberId
                    Surface(
                        modifier = Modifier
                            .height(48.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .pressScaleClickable(onClick = { onIntent(GroupIntent.SelectExpensePayer(member.id)) }),
                        shape = RoundedCornerShape(18.dp),
                        color = if (isPayer) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        border = BorderStroke(
                            1.dp,
                            if (isPayer) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        ),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            MemberAvatar(member = member, size = 26.dp)
                            Text(
                                text = formatMemberDisplayName(member.displayName, member.isCurrentUser),
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = if (isPayer) FontWeight.Bold else FontWeight.Medium,
                                ),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }

        // Sliding 4-mode switcher visible in initial viewport
        SlidingSegmentedPill(
            items = SplitMode.entries,
            selectedItem = state.splitMode,
            labelProvider = { mode -> mode.localizedLabel() },
            onSelect = { onIntent(GroupIntent.SelectExpenseSplitMode(it)) },
        )

        AnimatedContent(
            targetState = state.splitMode,
            transitionSpec = {
                if (reducedMotion) {
                    fadeIn(tween(90)) togetherWith fadeOut(tween(90))
                } else {
                    val forward = targetState.ordinal >= initialState.ordinal
                    val shift = if (forward) 1 else -1
                    (slideInHorizontally(tween(200)) { fullWidth -> shift * fullWidth / 5 } + fadeIn(tween(200))) togetherWith
                        (slideOutHorizontally(tween(150)) { fullWidth -> -shift * fullWidth / 7 } + fadeOut(tween(140)))
                }
            },
            label = "split_mode_body",
        ) { mode ->
            when (mode) {
                SplitMode.EQUAL -> EqualSplitSection(
                    state = state,
                    members = members,
                    validResult = validResult,
                    currency = currency,
                    onIntent = onIntent,
                )
                SplitMode.PERCENTAGE -> PercentageSplitSection(
                    state = state,
                    members = members,
                    validResult = validResult,
                    currency = currency,
                    onIntent = onIntent,
                )
                SplitMode.FIXED -> FixedSplitSection(
                    state = state,
                    members = members,
                    currency = currency,
                    onIntent = onIntent,
                )
                SplitMode.BY_ITEM -> ByItemSplitSection(
                    state = state,
                    members = members,
                    validResult = validResult,
                    currency = currency,
                    onIntent = onIntent,
                )
            }
        }

        AnimatedVisibility(visible = state.submitError != null) {
            state.submitError?.let { errorText ->
                Text(
                    text = errorText,
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }

        Button(
            onClick = { onIntent(GroupIntent.SubmitExpenseComposer) },
            enabled = !state.isSaving && validResult != null && state.title.isNotBlank(),
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp),
            shape = RoundedCornerShape(22.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
        ) {
            Text(
                text = if (state.isSaving) {
                    stringResource(R.string.group_action_saving)
                } else {
                    stringResource(R.string.group_composer_save)
                },
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            )
        }
    }
    }
}

@Composable
private fun EqualSplitSection(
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
private fun PercentageSplitSection(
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    MemberAvatar(member = member, size = 32.dp)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = member.displayName,
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        )
                        if (share != null) {
                            val remainderSuffix = if (share.remainderDelta > 0L) {
                                " (+${formatNonBreakingMoney(share.remainderDelta, currency)})"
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
private fun FixedSplitSection(
    state: ExpenseComposerState,
    members: List<GroupMember>,
    currency: CurrencyOption,
    onIntent: (GroupIntent) -> Unit,
) {
    FinoraCard(cornerRadius = 20.dp, contentPadding = PaddingValues(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            members.forEachIndexed { idx, member ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    MemberAvatar(member = member, size = 32.dp)
                    Text(
                        text = formatMemberDisplayName(member.displayName, member.isCurrentUser),
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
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
private fun ByItemSplitSection(
    state: ExpenseComposerState,
    members: List<GroupMember>,
    validResult: SplitCalculationResult.Valid?,
    currency: CurrencyOption,
    onIntent: (GroupIntent) -> Unit,
) {
    val memberById = members.associateBy { it.id }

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
                        singleLine = true,
                        modifier = Modifier.weight(1.2f),
                        shape = RoundedCornerShape(14.dp),
                    )
                    OutlinedTextField(
                        value = state.newItemAmountInput,
                        onValueChange = { onIntent(GroupIntent.UpdateNewLineItemAmount(it)) },
                        label = { Text(stringResource(R.string.group_composer_by_item_price_label)) },
                        placeholder = { Text("240000") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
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
                            label = { Text(member.displayName) },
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
                        .height(48.dp),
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
                                    contentDescription = stringResource(R.string.group_composer_cd_remove_item),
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
                                        text = member.displayName,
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
