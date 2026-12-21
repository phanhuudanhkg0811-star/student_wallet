package com.example.student_wallet.feature.group.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.GroupMember
import com.example.student_wallet.core.domain.model.SplitMode
import com.example.student_wallet.core.ui.components.FinoraCard
import com.example.student_wallet.core.ui.components.ThousandsGroupingVisualTransformation
import com.example.student_wallet.core.ui.locale.LocalAppLocale
import com.example.student_wallet.core.ui.motion.pressScaleClickable
import com.example.student_wallet.core.ui.theme.Student_walletTheme
import com.example.student_wallet.core.ui.theme.financeColors
import com.example.student_wallet.feature.group.ExpenseComposerState
import com.example.student_wallet.feature.group.GroupIntent
import com.example.student_wallet.feature.group.R
import com.example.student_wallet.feature.group.domain.ExpenseSplitCalculator
import com.example.student_wallet.feature.group.domain.LineItemDraftInput
import com.example.student_wallet.feature.group.domain.SplitCalculationResult
import com.example.student_wallet.feature.group.ui.components.GroupErrorBanner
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

/** Whole-unit quick-select amount presets tailored to the active display currency. */
internal fun quickAmountPresetsFor(currency: CurrencyOption): List<Pair<Long, String>> = when (currency) {
    CurrencyOption.VND -> listOf(
        50_000L to "50k",
        100_000L to "100k",
        200_000L to "200k",
        500_000L to "500k",
    )
    CurrencyOption.USD -> listOf(
        5L to "$5",
        10L to "$10",
        20L to "$20",
        50L to "$50",
    )
    CurrencyOption.EUR -> listOf(
        5L to "€5",
        10L to "€10",
        20L to "€20",
        50L to "€50",
    )
}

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
            title = { Text(stringResource(R.string.group_composer_discard_title)) },
            text = { Text(stringResource(R.string.group_composer_discard_message)) },
            dismissButton = {
                TextButton(
                    onClick = { showDiscardDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp),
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
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.group_composer_discard_confirm))
                }
            },
        )
    }

    ModalBottomSheet(
        onDismissRequest = {
            when {
                state.isSaving -> Unit
                state.hasUnsavedChanges -> showDiscardDialog = true
                else -> onIntent(GroupIntent.DismissExpenseComposer)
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
    val presetAmounts = remember(currency) { quickAmountPresetsFor(currency) }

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
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.group_action_select))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDatePicker = false },
                    modifier = Modifier.heightIn(min = 48.dp),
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
    val activeErrorMessage = when {
        state.submitError != null -> state.submitError
        !isUntouchedBlank && invalidResult != null -> invalidResult.reason
        else -> null
    }
    val neutralPrompt = if (state.splitMode == SplitMode.BY_ITEM) {
        stringResource(R.string.group_composer_by_item_neutral_prompt)
    } else {
        stringResource(R.string.group_composer_neutral_prompt)
    }
    val zeroMoney = formatNonBreakingMoney(0L, currency)
    val readyStatusText = stringResource(R.string.group_composer_ready_to_save, zeroMoney)
    val needsTitleStatusText = stringResource(R.string.group_composer_needs_title, zeroMoney)
    val validationAnnouncement = when {
        activeErrorMessage != null -> activeErrorMessage
        isUntouchedBlank -> null
        isReadyToSave && state.hasInteracted -> readyStatusText
        needsTitleToSave && state.hasInteracted -> needsTitleStatusText
        else -> null
    }
    var settledValidationAnnouncement by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(validationAnnouncement) {
        delay(500)
        settledValidationAnnouncement = validationAnnouncement
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .imePadding()
            .navigationBarsPadding(),
    ) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .weight(1f, fill = false)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = stringResource(R.string.group_action_add_expense),
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
        )

        // Unified top error banner on errors; calm neutral/ready banner otherwise
        if (activeErrorMessage != null) {
            GroupErrorBanner(
                message = activeErrorMessage,
                errorTrigger = state.errorTrigger,
            )
        } else {
            val bannerContainerColor = if (isReadyToSave) {
                finColors.income.copy(alpha = 0.12f)
            } else {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f)
            }
            val bannerBorderColor = if (isReadyToSave) {
                finColors.income.copy(alpha = 0.35f)
            } else {
                finColors.cardBorder
            }
            val bannerTint = if (isReadyToSave) {
                finColors.income
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            }
            val bannerIcon = if (isReadyToSave) Icons.Rounded.CheckCircle else Icons.Rounded.Info
            Surface(
                modifier = Modifier.fillMaxWidth(),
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
                    Text(
                        text = when {
                            isReadyToSave -> readyStatusText
                            needsTitleToSave -> needsTitleStatusText
                            else -> neutralPrompt
                        },
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = if (isUntouchedBlank || needsTitleToSave) FontWeight.Medium else FontWeight.Bold,
                        ),
                        color = bannerTint,
                        modifier = Modifier
                            .weight(1f)
                            .semantics {
                                contentDescription = settledValidationAnnouncement ?: neutralPrompt
                                if (settledValidationAnnouncement != null) {
                                    liveRegion = LiveRegionMode.Polite
                                }
                            },
                    )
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
                                .semantics {
                                    contentDescription = totalAmountCd
                                    stateDescription = formatNonBreakingMoney(typedAmount ?: 0L, currency)
                                },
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
                        val colorSpec = if (reducedMotion) snap() else tween<androidx.compose.ui.graphics.Color>(180)
                        presetAmounts.forEach { (presetValue, presetLabel) ->
                            val selected = typedAmount == presetValue
                            val chipBg by animateColorAsState(
                                targetValue = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                                animationSpec = colorSpec,
                                label = "presetChipBg",
                            )
                            val chipBorder by animateColorAsState(
                                targetValue = if (selected) MaterialTheme.colorScheme.primary else finColors.cardBorder,
                                animationSpec = colorSpec,
                                label = "presetChipBorder",
                            )
                            val chipText by animateColorAsState(
                                targetValue = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                animationSpec = colorSpec,
                                label = "presetChipText",
                            )
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .pressScaleClickable(onClick = { onIntent(GroupIntent.ApplyExpenseAmountPreset(presetValue)) }),
                                shape = RoundedCornerShape(14.dp),
                                color = chipBg,
                                border = BorderStroke(1.dp, chipBorder),
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 10.dp),
                                ) {
                                    Text(
                                        text = presetLabel,
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                                            fontFeatureSettings = "tnum",
                                        ),
                                        color = chipText,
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
            isError = state.title.length > 80,
            supportingText = if (state.title.length > 60) {
                { Text("${state.title.length}/80") }
            } else {
                null
            },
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
                    .heightIn(min = 48.dp)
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
                    .heightIn(min = 48.dp)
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
                supportingText = { Text("${state.note.length}/160") },
                isError = state.note.length > 160,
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
                            .heightIn(min = 48.dp)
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

    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            val footerStatus = when {
                activeErrorMessage != null -> activeErrorMessage
                needsTitleToSave -> stringResource(R.string.group_composer_missing_title_hint)
                isReadyToSave -> readyStatusText
                else -> null
            }
            if (footerStatus != null) {
                Text(
                    text = footerStatus,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = if (activeErrorMessage != null || isReadyToSave) {
                            FontWeight.SemiBold
                        } else {
                            FontWeight.Medium
                        },
                    ),
                    color = when {
                        activeErrorMessage != null -> finColors.expense
                        isReadyToSave -> finColors.income
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Button(
                onClick = { onIntent(GroupIntent.SubmitExpenseComposer) },
                enabled = !state.isSaving && validResult != null && state.title.isNotBlank(),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp),
                shape = RoundedCornerShape(22.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
            ) {
                Text(
                    text = stringResource(
                        if (state.isSaving) R.string.group_action_saving
                        else R.string.group_composer_save,
                    ),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                )
            }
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
private fun FixedSplitSection(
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
private fun ByItemSplitSection(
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
