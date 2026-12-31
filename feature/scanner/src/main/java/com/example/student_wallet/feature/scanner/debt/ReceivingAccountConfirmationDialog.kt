package com.example.student_wallet.feature.scanner.debt

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.student_wallet.feature.scanner.R

/**
 * Explicit receiving-account confirmation dialog when valid scanner and Settings destinations
 * differ (ADR-008 QR-05..QR-07).
 *
 * - Neither option is preselected.
 * - Uses RadioButton + border + semantics (never color alone).
 * - TalkBack labels source, bank, and final digits without exposing the full account number.
 * - Single scrollable column keeps all actions reachable at large text scales.
 */
@Composable
internal fun ReceivingAccountConfirmationDialog(
    confirmation: AccountConfirmation,
    isSaving: Boolean,
    onSelect: (ReceivingAccountSource) -> Unit,
    onConfirm: (AccountConfirmationAction) -> Unit,
    onCancel: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Dialog(
        onDismissRequest = { if (!isSaving) onCancel() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 24.dp)
                .widthIn(max = 420.dp),
            shape = MaterialTheme.shapes.extraLarge,
            color = colors.surface,
            tonalElevation = 6.dp,
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(
                    text = stringResource(R.string.scanner_debt_confirm_account_title),
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.semantics { heading() },
                )

                if (confirmation.refreshedNotice) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { liveRegion = LiveRegionMode.Polite },
                        shape = MaterialTheme.shapes.small,
                        color = colors.errorContainer,
                    ) {
                        Text(
                            text = stringResource(R.string.scanner_debt_confirm_refreshed_notice),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onErrorContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        )
                    }
                }

                Text(
                    text = if (confirmation.requestCount > 1) {
                        stringResource(R.string.scanner_debt_confirm_batch_note, confirmation.requestCount)
                    } else {
                        stringResource(R.string.scanner_debt_confirm_single_note)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectableGroup(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ReceivingAccountChoiceCard(
                        sourceLabel = stringResource(R.string.scanner_debt_source_scanner),
                        account = confirmation.scannerAccount,
                        selected = confirmation.selected == ReceivingAccountSource.SCANNER,
                        enabled = !isSaving,
                        onSelect = { onSelect(ReceivingAccountSource.SCANNER) },
                    )
                    ReceivingAccountChoiceCard(
                        sourceLabel = stringResource(R.string.scanner_debt_source_settings),
                        account = confirmation.settingsAccount,
                        selected = confirmation.selected == ReceivingAccountSource.SETTINGS,
                        enabled = !isSaving,
                        onSelect = { onSelect(ReceivingAccountSource.SETTINGS) },
                    )
                }

                if (confirmation.selected == ReceivingAccountSource.SETTINGS) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.small,
                        color = colors.secondaryContainer,
                    ) {
                        Text(
                            text = stringResource(R.string.scanner_debt_confirm_replace_consequence),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        )
                    }
                }

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { onConfirm(AccountConfirmationAction.USE_ONCE) },
                        enabled = confirmation.selected != null && !isSaving,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.scanner_debt_confirm_use_once),
                            textAlign = TextAlign.Center,
                        )
                    }

                    if (confirmation.selected == ReceivingAccountSource.SETTINGS) {
                        OutlinedButton(
                            onClick = { onConfirm(AccountConfirmationAction.REPLACE_SCANNER_ACCOUNT) },
                            enabled = !isSaving,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.scanner_debt_confirm_replace_scanner),
                                textAlign = TextAlign.Center,
                            )
                        }
                    }

                    TextButton(
                        onClick = onCancel,
                        enabled = !isSaving,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.scanner_action_cancel),
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReceivingAccountChoiceCard(
    sourceLabel: String,
    account: ReceivingAccount,
    selected: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val bankName = account.localizedBankName()
    val masked = stringResource(
        R.string.scanner_debt_masked_account,
        ReceivingAccountResolver.finalDigits(account.accountNumber),
    )
    val summary = stringResource(R.string.scanner_debt_account_option_summary, sourceLabel, bankName, masked)
    val spoken = stringResource(
        R.string.scanner_debt_account_option_cd,
        sourceLabel,
        bankName,
        ReceivingAccountResolver.spokenFinalDigits(account.accountNumber),
    )

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(
                selected = selected,
                enabled = enabled,
                role = Role.RadioButton,
                onClick = onSelect,
            )
            .semantics(mergeDescendants = true) {
                contentDescription = spoken
            },
        shape = MaterialTheme.shapes.medium,
        color = if (selected) colors.primaryContainer.copy(alpha = 0.45f) else colors.surfaceVariant.copy(alpha = 0.4f),
        border = BorderStroke(
            width = if (selected) 2.dp else 1.dp,
            color = if (selected) colors.primary else colors.outline,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            RadioButton(
                selected = selected,
                onClick = null,
                enabled = enabled,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = summary,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = colors.onSurface,
                )
                if (account.holderName.isNotBlank()) {
                    Text(
                        text = account.holderName,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
