package com.example.student_wallet.feature.security.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.domain.backup.RecurringRestorePreview
import com.example.student_wallet.core.domain.model.ThemeMode
import com.example.student_wallet.core.ui.theme.financeColors
import com.example.student_wallet.feature.security.R
import com.example.student_wallet.feature.security.backup.BackupPreviewInfo
import com.example.student_wallet.feature.security.backup.WalletCrypto
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val backupTimestampFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")

@Composable
internal fun WalletRecoveryNotice(
    isBusy: Boolean,
    error: String?,
    onRetry: () -> Unit,
) {
    WalletSettingsCard {
        Text(
            text = stringResource(R.string.security_recovery_required_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.error,
        )
        Text(
            text = error ?: stringResource(R.string.security_recovery_required_message),
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            text = stringResource(R.string.security_recovery_ledger_restricted),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(
            onClick = onRetry,
            enabled = !isBusy,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            if (isBusy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.security_recovery_retry))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BackupCreateSheet(
    isBusy: Boolean,
    externalError: String?,
    onDismiss: () -> Unit,
    onSaveToDevice: (passphrase: String) -> Unit,
    onShareFile: (passphrase: String) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val resources = LocalResources.current
    var passphrase by remember { mutableStateOf("") }
    var confirmPassphrase by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var localError by remember { mutableStateOf<String?>(null) }

    val displayedError = externalError ?: localError

    fun validate(): String? {
        if (passphrase.length < WalletCrypto.MIN_PASSPHRASE_LENGTH) {
            localError = resources.getString(R.string.security_backup_pass_too_short, WalletCrypto.MIN_PASSPHRASE_LENGTH)
            return null
        }
        if (passphrase != confirmPassphrase) {
            localError = resources.getString(R.string.security_backup_pass_mismatch)
            return null
        }
        localError = null
        return passphrase
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = WalletSettingsSheetShape,
        containerColor = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(WalletSettingsSpacing),
        ) {
            WalletFeatureHero(
                label = stringResource(R.string.security_backup_create_hero_label),
                title = stringResource(R.string.security_backup_create_hero_title),
                description = stringResource(R.string.security_backup_create_hero_desc),
            ) {
                WalletHeroIcon(Icons.Outlined.Lock)
            }

            WalletSettingsCard {
                PassphraseField(
                    value = passphrase,
                    onValueChange = {
                        passphrase = it
                        localError = null
                    },
                    label = stringResource(R.string.security_backup_pass_label),
                    showPassword = showPassword,
                    onToggleVisibility = { showPassword = !showPassword },
                    enabled = !isBusy,
                )

                PassphraseField(
                    value = confirmPassphrase,
                    onValueChange = {
                        confirmPassphrase = it
                        localError = null
                    },
                    label = stringResource(R.string.security_backup_pass_confirm_label),
                    showPassword = showPassword,
                    onToggleVisibility = { showPassword = !showPassword },
                    enabled = !isBusy,
                )

                if (displayedError != null) {
                    Text(
                        text = displayedError,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = { validate()?.let(onSaveToDevice) },
                    enabled = !isBusy,
                    shape = WalletSettingsControlShape,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Download,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.security_save_file), maxLines = 1)
                }

                Button(
                    onClick = { validate()?.let(onShareFile) },
                    enabled = !isBusy,
                    shape = WalletSettingsControlShape,
                    modifier = Modifier.weight(1f),
                ) {
                    if (isBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Filled.Share,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.security_share_file), maxLines = 1)
                    }
                }
            }

            TextButton(
                onClick = onDismiss,
                enabled = !isBusy,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) {
                Text(stringResource(R.string.security_cancel))
            }
            Spacer(modifier = Modifier.height(6.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BackupRestoreSheet(
    fileName: String,
    preview: BackupPreviewInfo?,
    recurringRiskAcknowledged: Boolean,
    previewMismatchDetected: Boolean,
    isBusy: Boolean,
    externalError: String?,
    onDismiss: () -> Unit,
    onInspectWithPassphrase: (passphrase: String) -> Unit,
    onRecurringRiskAcknowledgedChange: (Boolean) -> Unit,
    onConfirmRestore: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val resources = LocalResources.current
    var passphrase by remember(fileName) { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var localError by remember(fileName) { mutableStateOf<String?>(null) }

    val displayedError = externalError ?: localError

    ModalBottomSheet(
        onDismissRequest = { if (!isBusy) onDismiss() },
        sheetState = sheetState,
        shape = WalletSettingsSheetShape,
        containerColor = MaterialTheme.colorScheme.background,
    ) {
        AnimatedContent(
            targetState = preview,
            transitionSpec = {
                (slideInHorizontally(tween(260)) { it / 3 } + fadeIn(tween(220)))
                    .togetherWith(slideOutHorizontally(tween(200)) { -it / 3 } + fadeOut(tween(160)))
            },
            label = "backupRestoreStep",
        ) { targetPreview ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(WalletSettingsSpacing),
            ) {
                if (targetPreview == null) {
                    WalletFeatureHero(
                        label = stringResource(R.string.security_backup_restore_step1_label),
                        title = stringResource(R.string.security_backup_restore_step1_title),
                        description = stringResource(R.string.security_backup_restore_step1_desc),
                    ) {
                        WalletHeroIcon(Icons.Outlined.Restore)
                    }
                    Text(
                        text = stringResource(R.string.security_backup_selected_file, fileName),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )

                    WalletSettingsCard {
                        PassphraseField(
                            value = passphrase,
                            onValueChange = {
                                passphrase = it
                                localError = null
                            },
                            label = stringResource(R.string.security_backup_restore_pass_label),
                            showPassword = showPassword,
                            onToggleVisibility = { showPassword = !showPassword },
                            enabled = !isBusy,
                        )

                        if (displayedError != null) {
                            Text(
                                text = displayedError,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = onDismiss,
                            enabled = !isBusy,
                            shape = WalletSettingsControlShape,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(stringResource(R.string.security_cancel))
                        }
                        Button(
                            onClick = {
                                if (passphrase.length < WalletCrypto.MIN_PASSPHRASE_LENGTH) {
                                    localError = resources.getString(
                                        R.string.security_backup_restore_pass_too_short,
                                        WalletCrypto.MIN_PASSPHRASE_LENGTH,
                                    )
                                } else {
                                    localError = null
                                    onInspectWithPassphrase(passphrase)
                                }
                            },
                            enabled = !isBusy,
                            shape = WalletSettingsControlShape,
                            modifier = Modifier.weight(1.4f),
                        ) {
                            if (isBusy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                            } else {
                                Text(stringResource(R.string.security_backup_inspect_btn), maxLines = 1)
                            }
                        }
                    }
                } else {
                    val finance = MaterialTheme.financeColors
                    val createdLabel = if (targetPreview.createdAtEpochMillis > 0L) {
                        Instant.ofEpochMilli(targetPreview.createdAtEpochMillis)
                            .atZone(ZoneId.systemDefault())
                            .format(backupTimestampFormatter)
                    } else {
                        stringResource(R.string.security_backup_unknown_time)
                    }

                    Text(
                        text = stringResource(R.string.security_backup_restore_step2_title),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground,
                    )

                    Surface(
                        shape = WalletSettingsControlShape,
                        color = finance.budgetOk.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, finance.budgetOk.copy(alpha = 0.25f)),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.VerifiedUser,
                                contentDescription = null,
                                tint = finance.budgetOk,
                            )
                            Column {
                                Text(
                                    text = stringResource(R.string.security_backup_verified_title),
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = finance.budgetOk,
                                )
                                Text(
                                    text = stringResource(
                                        R.string.security_backup_verified_checksum,
                                        targetPreview.checksumShortHex,
                                        targetPreview.dbVersion,
                                    ),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    if (previewMismatchDetected) {
                        Surface(
                            shape = WalletSettingsControlShape,
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.WarningAmber,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                )
                                Text(
                                    text = stringResource(R.string.security_backup_recurring_mismatch_warning),
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                )
                            }
                        }
                    }

                    Surface(
                        shape = WalletSettingsPanelShape,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            PreviewInfoRow(stringResource(R.string.security_backup_info_file), targetPreview.fileName)
                            PreviewInfoRow(stringResource(R.string.security_backup_info_created), createdLabel)
                            PreviewInfoRow(
                                stringResource(R.string.security_backup_info_transactions),
                                stringResource(R.string.security_backup_info_transactions_val, targetPreview.transactionCount),
                            )
                            PreviewInfoRow(
                                stringResource(R.string.security_backup_info_categories),
                                stringResource(R.string.security_backup_info_categories_val, targetPreview.categoryCount),
                            )
                            PreviewInfoRow(
                                stringResource(R.string.security_backup_info_receipts),
                                stringResource(R.string.security_backup_info_receipts_val, targetPreview.receiptCount),
                            )
                            PreviewInfoRow(
                                stringResource(R.string.security_backup_info_settings),
                                "${targetPreview.settings.currency.name} (${targetPreview.settings.currency.symbol}) · ${localizedThemeLabel(targetPreview.settings.themeMode)}",
                            )
                        }
                    }

                    RecurringRestorePreviewCard(
                        recurringPreview = targetPreview.recurringPreview,
                        riskAcknowledged = recurringRiskAcknowledged,
                        isBusy = isBusy,
                        onRiskAcknowledgedChange = onRecurringRiskAcknowledgedChange,
                    )

                    Surface(
                        shape = WalletSettingsControlShape,
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.WarningAmber,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                            )
                            Text(
                                text = stringResource(R.string.security_backup_restore_warning),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }

                    if (displayedError != null) {
                        Text(
                            text = displayedError,
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.error,
                        )
                    }

                    val canConfirm = !isBusy &&
                        !targetPreview.recurringPreview.isConfirmBlocked &&
                        (!targetPreview.recurringPreview.requiresAcknowledgment || recurringRiskAcknowledged)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = onDismiss,
                            enabled = !isBusy,
                            shape = WalletSettingsControlShape,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(stringResource(R.string.security_cancel))
                        }
                        Button(
                            onClick = onConfirmRestore,
                            enabled = canConfirm,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError,
                            ),
                            shape = WalletSettingsControlShape,
                            modifier = Modifier.weight(1.4f),
                        ) {
                            if (isBusy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onError,
                                )
                            } else {
                                Text(stringResource(R.string.security_backup_confirm_restore_btn), maxLines = 1)
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))
            }
        }
    }
}

@Composable
private fun PassphraseField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    showPassword: Boolean,
    onToggleVisibility: () -> Unit,
    enabled: Boolean,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        enabled = enabled,
        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        trailingIcon = {
            IconButton(onClick = onToggleVisibility) {
                Icon(
                    imageVector = if (showPassword) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                    contentDescription = stringResource(
                        if (showPassword) R.string.security_backup_hide_pass else R.string.security_backup_show_pass,
                    ),
                )
            }
        },
        shape = WalletSettingsControlShape,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun PreviewInfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun RecurringRestorePreviewCard(
    recurringPreview: RecurringRestorePreview,
    riskAcknowledged: Boolean,
    isBusy: Boolean,
    onRiskAcknowledgedChange: (Boolean) -> Unit,
) {
    val isErrorTone = recurringPreview is RecurringRestorePreview.InvalidPayload ||
        recurringPreview is RecurringRestorePreview.DestructiveZero
    val isWarningTone = recurringPreview is RecurringRestorePreview.Unavailable

    val containerColor = when {
        isErrorTone -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f)
        isWarningTone -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
        else -> MaterialTheme.colorScheme.surface
    }
    val borderColor = when {
        isErrorTone -> MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
        isWarningTone -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)
        else -> MaterialTheme.colorScheme.outlineVariant
    }
    val titleColor = when {
        isErrorTone -> MaterialTheme.colorScheme.error
        isWarningTone -> MaterialTheme.colorScheme.onSecondaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }

    val modeLabel = when (recurringPreview) {
        RecurringRestorePreview.Retain -> stringResource(R.string.security_backup_recurring_mode_retain)
        is RecurringRestorePreview.Replace -> stringResource(R.string.security_backup_recurring_mode_replace)
        is RecurringRestorePreview.DestructiveZero -> stringResource(R.string.security_backup_recurring_mode_destructive_zero)
        RecurringRestorePreview.Unavailable -> stringResource(R.string.security_backup_recurring_mode_unavailable)
        RecurringRestorePreview.InvalidPayload -> stringResource(R.string.security_backup_recurring_mode_invalid)
    }

    val bodyText = when (recurringPreview) {
        RecurringRestorePreview.Retain -> stringResource(R.string.security_backup_recurring_retain_desc)
        is RecurringRestorePreview.Replace -> if (recurringPreview.skippedCount == 0) {
            pluralStringResource(
                R.plurals.security_backup_recurring_replace_desc,
                recurringPreview.validCount,
                recurringPreview.validCount,
            )
        } else {
            pluralStringResource(
                R.plurals.security_backup_recurring_replace_skipped_desc,
                recurringPreview.validCount,
                recurringPreview.validCount,
                recurringPreview.skippedCount,
            )
        }
        is RecurringRestorePreview.DestructiveZero -> when (recurringPreview.reason) {
            RecurringRestorePreview.DestructiveZero.Reason.PRESENT_EMPTY ->
                stringResource(R.string.security_backup_recurring_empty_desc)
            RecurringRestorePreview.DestructiveZero.Reason.ALL_ORPHANED ->
                pluralStringResource(
                    R.plurals.security_backup_recurring_all_orphaned_desc,
                    recurringPreview.skippedCount,
                    recurringPreview.skippedCount,
                )
        }
        RecurringRestorePreview.Unavailable -> stringResource(R.string.security_backup_recurring_unavailable_desc)
        RecurringRestorePreview.InvalidPayload -> stringResource(R.string.security_backup_recurring_invalid_desc)
    }

    val acknowledgmentLabel = when (recurringPreview) {
        is RecurringRestorePreview.DestructiveZero ->
            stringResource(R.string.security_backup_recurring_ack_destructive_zero)
        RecurringRestorePreview.Unavailable ->
            stringResource(R.string.security_backup_recurring_ack_unavailable)
        else -> null
    }

    Surface(
        shape = WalletSettingsPanelShape,
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (isErrorTone || isWarningTone) {
                    Icon(
                        imageVector = if (recurringPreview is RecurringRestorePreview.InvalidPayload) {
                            Icons.Filled.ErrorOutline
                        } else {
                            Icons.Filled.WarningAmber
                        },
                        contentDescription = null,
                        tint = titleColor,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Text(
                    text = stringResource(R.string.security_backup_recurring_header, modeLabel),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = titleColor,
                )
            }
            Text(
                text = bodyText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (acknowledgmentLabel != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .toggleable(
                            value = riskAcknowledged,
                            enabled = !isBusy,
                            role = Role.Checkbox,
                            onValueChange = onRiskAcknowledgedChange,
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Checkbox(
                        checked = riskAcknowledged,
                        onCheckedChange = null,
                        enabled = !isBusy,
                    )
                    Text(
                        text = acknowledgmentLabel,
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
private fun localizedThemeLabel(mode: ThemeMode): String = when (mode) {
    ThemeMode.SYSTEM -> stringResource(R.string.security_theme_system)
    ThemeMode.LIGHT -> stringResource(R.string.security_theme_light)
    ThemeMode.DARK -> stringResource(R.string.security_theme_dark)
}
