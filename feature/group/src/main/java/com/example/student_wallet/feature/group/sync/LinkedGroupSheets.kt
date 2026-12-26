package com.example.student_wallet.feature.group.sync

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.account.BankProfile
import com.example.student_wallet.core.domain.payment.VietnamBanks
import com.example.student_wallet.core.ui.components.QrCodeImage
import com.example.student_wallet.core.ui.theme.financeColors
import com.example.student_wallet.feature.group.R
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val proofTimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")

internal fun copyToClipboard(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
}

internal fun formatSyncTimestamp(epochMillis: Long?): String {
    if (epochMillis == null || epochMillis <= 0L) return "—"
    return Instant.ofEpochMilli(epochMillis)
        .atZone(ZoneId.systemDefault())
        .format(proofTimeFormatter)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BankProfileSheet(
    currentName: String,
    currentProfile: BankProfile,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onSave: (displayName: String, profile: BankProfile) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var displayName by remember { mutableStateOf(currentName) }
    var selectedBank by remember {
        mutableStateOf(
            VietnamBanks.findByBin(currentProfile.bankBin) ?: VietnamBanks.all.first(),
        )
    }
    var accountNumber by remember { mutableStateOf(currentProfile.accountNumber) }
    var accountName by remember { mutableStateOf(currentProfile.accountName.ifBlank { currentName.uppercase() }) }
    var bankMenuExpanded by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.group_sync_bank_profile_title),
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            )
            Text(
                text = stringResource(R.string.group_sync_bank_profile_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = displayName,
                onValueChange = { displayName = it },
                label = { Text(stringResource(R.string.group_sync_display_name)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
            )
            ExposedDropdownMenuBox(
                expanded = bankMenuExpanded,
                onExpandedChange = { bankMenuExpanded = !bankMenuExpanded },
            ) {
                OutlinedTextField(
                    value = "${selectedBank.shortName} (${selectedBank.bin})",
                    onValueChange = {},
                    readOnly = true,
                    label = { Text(stringResource(R.string.group_sync_bank_label)) },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = bankMenuExpanded) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
                    shape = RoundedCornerShape(16.dp),
                )
                ExposedDropdownMenu(
                    expanded = bankMenuExpanded,
                    onDismissRequest = { bankMenuExpanded = false },
                    containerColor = MaterialTheme.colorScheme.surface,
                ) {
                    VietnamBanks.all.forEach { bank ->
                        DropdownMenuItem(
                            text = { Text("${bank.shortName} (${bank.bin})") },
                            onClick = {
                                selectedBank = bank
                                bankMenuExpanded = false
                            },
                        )
                    }
                }
            }
            OutlinedTextField(
                value = accountNumber,
                onValueChange = { accountNumber = it.filter { ch -> ch.isLetterOrDigit() }.take(19) },
                label = { Text(stringResource(R.string.group_sync_account_number)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
            )
            OutlinedTextField(
                value = accountName,
                onValueChange = { accountName = it.take(60) },
                label = { Text(stringResource(R.string.group_sync_account_name)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
            )
            Button(
                onClick = {
                    onSave(
                        displayName.trim(),
                        BankProfile(
                            bankBin = selectedBank.bin,
                            bankName = selectedBank.shortName,
                            accountNumber = accountNumber.trim(),
                            accountName = accountName.trim(),
                        ),
                    )
                },
                enabled = !isBusy && accountNumber.trim().length >= 4,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
                shape = RoundedCornerShape(18.dp),
            ) {
                Text(stringResource(R.string.group_sync_save_bank_profile))
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
internal fun InviteQrDialog(
    groupName: String,
    inviteCode: String,
    inviteQrPayload: String,
    onCopyCode: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shape = RoundedCornerShape(28.dp),
        title = {
            Text(
                text = stringResource(R.string.group_sync_invite_title),
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.group_sync_invite_desc, groupName),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = Color.White,
                    border = BorderStroke(1.dp, MaterialTheme.financeColors.cardBorder),
                ) {
                    QrCodeImage(
                        content = inviteQrPayload,
                        modifier = Modifier
                            .size(210.dp)
                            .padding(10.dp),
                        contentDescription = inviteCode,
                    )
                }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                ) {
                    Text(
                        text = inviteCode,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.ExtraBold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onCopyCode,
                shape = RoundedCornerShape(16.dp),
            ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.group_sync_copy_code))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.group_action_close))
            }
        },
    )
}

@Composable
internal fun CreateLinkedGroupDialog(
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onCreate: (name: String, description: String) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shape = RoundedCornerShape(28.dp),
        title = {
            Text(
                text = stringResource(R.string.group_sync_create_group_title),
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.group_form_name_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text(stringResource(R.string.group_form_description_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreate(name.trim(), description.trim()) },
                enabled = !isBusy && name.isNotBlank(),
                shape = RoundedCornerShape(16.dp),
            ) { Text(stringResource(R.string.group_action_create_short)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.group_action_cancel)) }
        },
    )
}

@Composable
internal fun JoinLinkedGroupDialog(
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onJoin: (code: String) -> Unit,
) {
    var code by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shape = RoundedCornerShape(28.dp),
        title = {
            Text(
                text = stringResource(R.string.group_sync_join_group_title),
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(R.string.group_sync_join_group_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it },
                    label = { Text(stringResource(R.string.group_sync_invite_code_label)) },
                    placeholder = { Text("SW-ABC123") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onJoin(code.trim()) },
                enabled = !isBusy && code.trim().length >= 4,
                shape = RoundedCornerShape(16.dp),
            ) { Text(stringResource(R.string.group_sync_join_action)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.group_action_cancel)) }
        },
    )
}

@Composable
internal fun AddOfflineGuestDialog(
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onAdd: (displayName: String, contactEmail: String) -> Unit,
) {
    var displayName by remember { mutableStateOf("") }
    var contactEmail by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shape = RoundedCornerShape(28.dp),
        title = {
            Text(
                text = stringResource(R.string.group_sync_add_guest_title),
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = stringResource(R.string.group_sync_add_guest_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = displayName,
                    onValueChange = { displayName = it.take(60) },
                    label = { Text(stringResource(R.string.group_form_member_name_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                )
                OutlinedTextField(
                    value = contactEmail,
                    onValueChange = { contactEmail = it.take(120) },
                    label = { Text(stringResource(R.string.group_settlement_gmail_label)) },
                    placeholder = { Text(stringResource(R.string.group_settlement_gmail_hint)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onAdd(displayName.trim(), contactEmail.trim()) },
                enabled = !isBusy && displayName.isNotBlank(),
                shape = RoundedCornerShape(16.dp),
            ) { Text(stringResource(R.string.group_action_add)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.group_action_cancel)) }
        },
    )
}
