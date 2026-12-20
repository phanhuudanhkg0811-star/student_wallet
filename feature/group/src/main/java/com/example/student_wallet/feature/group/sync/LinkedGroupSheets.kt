package com.example.student_wallet.feature.group.sync

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.account.BankProfile
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.payment.VietQrBuilder
import com.example.student_wallet.core.domain.payment.VietQrRequest
import com.example.student_wallet.core.domain.payment.VietnamBanks
import com.example.student_wallet.core.ui.components.QrCodeImage
import com.example.student_wallet.feature.group.R
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.group_sync_bank_profile_title),
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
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
                shape = RoundedCornerShape(14.dp),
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
                    shape = RoundedCornerShape(14.dp),
                )
                ExposedDropdownMenu(
                    expanded = bankMenuExpanded,
                    onDismissRequest = { bankMenuExpanded = false },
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
                shape = RoundedCornerShape(14.dp),
            )
            OutlinedTextField(
                value = accountName,
                onValueChange = { accountName = it.take(60) },
                label = { Text(stringResource(R.string.group_sync_account_name)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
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
                    .height(48.dp),
                shape = RoundedCornerShape(16.dp),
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
        title = {
            Text(
                text = stringResource(R.string.group_sync_invite_title),
                fontWeight = FontWeight.Bold,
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
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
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
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                ) {
                    Text(
                        text = inviteCode,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = onCopyCode) {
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
        title = { Text(stringResource(R.string.group_sync_create_group_title), fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.group_form_name_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text(stringResource(R.string.group_form_description_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreate(name.trim(), description.trim()) },
                enabled = !isBusy && name.isNotBlank(),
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
        title = { Text(stringResource(R.string.group_sync_join_group_title), fontWeight = FontWeight.Bold) },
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
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onJoin(code.trim()) },
                enabled = !isBusy && code.trim().length >= 4,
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
        title = { Text(stringResource(R.string.group_sync_add_guest_title), fontWeight = FontWeight.Bold) },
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
                )
                OutlinedTextField(
                    value = contactEmail,
                    onValueChange = { contactEmail = it.take(120) },
                    label = { Text(stringResource(R.string.group_settlement_gmail_label)) },
                    placeholder = { Text(stringResource(R.string.group_settlement_gmail_hint)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onAdd(displayName.trim(), contactEmail.trim()) },
                enabled = !isBusy && displayName.isNotBlank(),
            ) { Text(stringResource(R.string.group_action_add)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.group_action_cancel)) }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun AddLinkedExpenseSheet(
    members: List<LinkedGroupMember>,
    currency: CurrencyOption,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (title: String, amount: Long, payerUserId: Long?, participantIds: List<Long>, note: String) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var title by remember { mutableStateOf("") }
    var amountInput by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var payerUserId by remember(members) {
        mutableStateOf(members.firstOrNull { it.isCurrentUser }?.userId ?: members.firstOrNull()?.userId)
    }
    var selectedIds by remember(members) { mutableStateOf(members.map { it.userId }.toSet()) }

    val parsedAmount = amountInput.filter(Char::isDigit).toLongOrNull() ?: 0L

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.group_action_add_expense),
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
            )
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text(stringResource(R.string.group_composer_title_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
            )
            OutlinedTextField(
                value = amountInput,
                onValueChange = { amountInput = it.filter(Char::isDigit).take(9) },
                label = { Text(stringResource(R.string.group_settlement_amount_label, currency.symbol)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
            )
            Text(
                text = stringResource(R.string.group_sync_payer_label),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                members.forEach { member ->
                    FilterChip(
                        selected = payerUserId == member.userId,
                        onClick = { payerUserId = member.userId },
                        label = { Text(member.displayName) },
                    )
                }
            }
            Text(
                text = stringResource(R.string.group_sync_split_members_label),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                members.forEach { member ->
                    val checked = member.userId in selectedIds
                    FilterChip(
                        selected = checked,
                        onClick = {
                            selectedIds = if (checked && selectedIds.size > 1) {
                                selectedIds - member.userId
                            } else {
                                selectedIds + member.userId
                            }
                        },
                        label = { Text(member.displayName) },
                    )
                }
            }
            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text(stringResource(R.string.group_settlement_note_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
            )
            Button(
                onClick = { onSubmit(title.trim(), parsedAmount, payerUserId, selectedIds.toList(), note.trim()) },
                enabled = !isBusy && title.isNotBlank() && parsedAmount > 0L && selectedIds.isNotEmpty(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(16.dp),
            ) {
                Text(stringResource(R.string.group_sync_save_shared_expense))
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LinkedVietQrPaySheet(
    transfer: LinkedTransferSuggestion,
    currency: CurrencyOption,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onSubmitTransfer: (
        transferMemo: String,
        transactionRef: String,
        note: String,
        proofImageBase64: String,
    ) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var transactionRef by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var proofBase64 by remember { mutableStateOf("") }
    var copiedFeedback by remember { mutableStateOf<String?>(null) }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val encoded = withContext(Dispatchers.IO) {
                    ProofImageEncoder.encodeUriToBase64(context, uri)
                }
                if (encoded != null) {
                    proofBase64 = encoded
                }
            }
        }
    }

    val bank = transfer.recipientBankProfile
    val qrPayload = remember(bank, transfer.amount, transfer.suggestedMemo) {
        if (!bank.isConfigured) {
            null
        } else {
            runCatching {
                VietQrBuilder.build(
                    VietQrRequest(
                        bankBin = bank.bankBin,
                        accountNumber = bank.accountNumber,
                        amount = transfer.amount,
                        content = transfer.suggestedMemo,
                        accountName = bank.accountName,
                    ),
                )
            }.getOrNull()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.group_sync_pay_vietqr_title),
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
            )
            Text(
                text = stringResource(
                    R.string.group_sync_pay_vietqr_subtitle,
                    transfer.toDisplayName,
                    MoneyFormatter.format(transfer.amount, currency),
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
            )

            if (qrPayload != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Surface(shape = RoundedCornerShape(14.dp)) {
                            QrCodeImage(
                                content = qrPayload,
                                modifier = Modifier
                                    .size(210.dp)
                                    .padding(8.dp),
                                contentDescription = "VietQR",
                            )
                        }
                        Text(
                            text = "${bank.bankName} · ${bank.accountNumber}",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        )
                        if (bank.accountName.isNotBlank()) {
                            Text(
                                text = bank.accountName,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = stringResource(R.string.group_sync_memo_display, transfer.suggestedMemo),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    copyToClipboard(context, "Account", bank.accountNumber)
                                    copiedFeedback = bank.accountNumber
                                },
                            ) {
                                Icon(Icons.Rounded.ContentCopy, null, Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.group_sync_copy_account))
                            }
                            OutlinedButton(
                                onClick = {
                                    copyToClipboard(context, "Memo", transfer.suggestedMemo)
                                    copiedFeedback = transfer.suggestedMemo
                                },
                            ) {
                                Icon(Icons.Rounded.ContentCopy, null, Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.group_sync_copy_memo))
                            }
                        }
                        copiedFeedback?.let {
                            Text(
                                text = stringResource(R.string.group_sync_copied_hint, it),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            } else {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.AccountBalance, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                        Text(
                            text = stringResource(R.string.group_sync_recipient_no_bank, transfer.toDisplayName),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
            }

            OutlinedButton(
                onClick = {
                    photoPicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                    )
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
            ) {
                Icon(
                    imageVector = if (proofBase64.isNotBlank()) Icons.Rounded.CheckCircle else Icons.Rounded.Image,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(
                        if (proofBase64.isNotBlank()) R.string.group_sync_receipt_attached else R.string.group_sync_attach_receipt,
                    ),
                )
            }

            OutlinedTextField(
                value = transactionRef,
                onValueChange = { transactionRef = it.take(80) },
                label = { Text(stringResource(R.string.group_sync_tx_ref_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
            )
            OutlinedTextField(
                value = note,
                onValueChange = { note = it.take(200) },
                label = { Text(stringResource(R.string.group_settlement_note_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
            )
            Text(
                text = stringResource(R.string.group_sync_push_auto_hint, transfer.toDisplayName),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Button(
                onClick = {
                    onSubmitTransfer(
                        transfer.suggestedMemo,
                        transactionRef.trim(),
                        note.trim(),
                        proofBase64,
                    )
                },
                enabled = !isBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
                shape = RoundedCornerShape(16.dp),
            ) {
                Text(stringResource(R.string.group_sync_submit_transferred_btn))
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

/**
 * On-the-spot VietQR display & instant confirmation sheet for Offline (Guest) members
 * inside a linked group — no app install/login needed for them, plus optional Gmail receipt.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun OfflineMemberSettleSheet(
    transfer: LinkedTransferSuggestion,
    currency: CurrencyOption,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onConfirmOnSpot: (
        transferMemo: String,
        transactionRef: String,
        note: String,
        proofImageBase64: String,
        notifyEmail: String,
    ) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var notifyEmail by remember(transfer.guestContactEmail) { mutableStateOf(transfer.guestContactEmail) }
    var note by remember { mutableStateOf("") }
    var proofBase64 by remember { mutableStateOf("") }
    var copiedFeedback by remember { mutableStateOf<String?>(null) }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val encoded = withContext(Dispatchers.IO) {
                    ProofImageEncoder.encodeUriToBase64(context, uri)
                }
                if (encoded != null) {
                    proofBase64 = encoded
                }
            }
        }
    }

    val bank = transfer.recipientBankProfile
    val qrPayload = remember(bank, transfer.amount, transfer.suggestedMemo) {
        if (!bank.isConfigured) {
            null
        } else {
            runCatching {
                VietQrBuilder.build(
                    VietQrRequest(
                        bankBin = bank.bankBin,
                        accountNumber = bank.accountNumber,
                        amount = transfer.amount,
                        content = transfer.suggestedMemo,
                        accountName = bank.accountName,
                    ),
                )
            }.getOrNull()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.group_sync_offline_settle_title),
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
            )
            Text(
                text = "${transfer.fromDisplayName} → ${transfer.toDisplayName} · ${MoneyFormatter.format(transfer.amount, currency)}",
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = stringResource(R.string.group_sync_offline_settle_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (qrPayload != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Surface(shape = RoundedCornerShape(14.dp)) {
                            QrCodeImage(
                                content = qrPayload,
                                modifier = Modifier
                                    .size(210.dp)
                                    .padding(8.dp),
                                contentDescription = "VietQR",
                            )
                        }
                        Text(
                            text = "${bank.bankName} · ${bank.accountNumber}",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        )
                        if (bank.accountName.isNotBlank()) {
                            Text(
                                text = bank.accountName,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            text = stringResource(R.string.group_sync_memo_display, transfer.suggestedMemo),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    copyToClipboard(context, "Account", bank.accountNumber)
                                    copiedFeedback = bank.accountNumber
                                },
                            ) {
                                Icon(Icons.Rounded.ContentCopy, null, Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.group_sync_copy_account))
                            }
                            OutlinedButton(
                                onClick = {
                                    copyToClipboard(context, "Memo", transfer.suggestedMemo)
                                    copiedFeedback = transfer.suggestedMemo
                                },
                            ) {
                                Icon(Icons.Rounded.ContentCopy, null, Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.group_sync_copy_memo))
                            }
                        }
                        copiedFeedback?.let {
                            Text(
                                text = stringResource(R.string.group_sync_copied_hint, it),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            } else {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.AccountBalance, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                        Text(
                            text = stringResource(R.string.group_sync_recipient_no_bank, transfer.toDisplayName),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
            }

            OutlinedTextField(
                value = notifyEmail,
                onValueChange = { notifyEmail = it.take(120) },
                label = { Text(stringResource(R.string.group_settlement_gmail_label)) },
                placeholder = { Text(stringResource(R.string.group_settlement_gmail_hint)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
            )

            OutlinedButton(
                onClick = {
                    photoPicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                    )
                },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
            ) {
                Icon(
                    imageVector = if (proofBase64.isNotBlank()) Icons.Rounded.CheckCircle else Icons.Rounded.Image,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(
                        if (proofBase64.isNotBlank()) R.string.group_sync_receipt_attached else R.string.group_sync_attach_receipt,
                    ),
                )
            }

            OutlinedTextField(
                value = note,
                onValueChange = { note = it.take(200) },
                label = { Text(stringResource(R.string.group_settlement_note_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
            )

            Button(
                onClick = {
                    onConfirmOnSpot(
                        transfer.suggestedMemo,
                        "",
                        note.trim(),
                        proofBase64,
                        notifyEmail.trim(),
                    )
                },
                enabled = !isBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
                shape = RoundedCornerShape(16.dp),
            ) {
                Text(stringResource(R.string.group_sync_offline_settle_confirm_btn))
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
internal fun ProofVerificationDialog(
    proof: LinkedSettlementProof,
    canConfirm: Boolean,
    currency: CurrencyOption,
    isBusy: Boolean,
    onConfirm: () -> Unit,
    onReject: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var rejectReason by remember { mutableStateOf("") }
    var showRejectField by remember { mutableStateOf(false) }
    val bitmap = remember(proof.proofImageBase64) {
        ProofImageEncoder.decodeBase64ToImageBitmap(proof.proofImageBase64)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.VerifiedUser, null, tint = MaterialTheme.colorScheme.primary)
                Text(stringResource(R.string.group_sync_proof_dialog_title), fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = MoneyFormatter.format(proof.amount, currency),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = stringResource(R.string.group_sync_proof_hash, proof.verificationHash),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = stringResource(R.string.group_sync_proof_submitted_at, formatSyncTimestamp(proof.submittedAt)),
                    style = MaterialTheme.typography.bodySmall,
                )
                if (proof.confirmedAt != null) {
                    Text(
                        text = stringResource(R.string.group_sync_proof_confirmed_at, formatSyncTimestamp(proof.confirmedAt)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                if (proof.transferMemo.isNotBlank()) {
                    Text(
                        text = stringResource(R.string.group_sync_memo_display, proof.transferMemo),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (proof.transactionRef.isNotBlank()) {
                    Text(
                        text = "${stringResource(R.string.group_sync_tx_ref_short)}: ${proof.transactionRef}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (proof.rejectReason.isNotBlank()) {
                    Text(
                        text = proof.rejectReason,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap,
                        contentDescription = stringResource(R.string.group_sync_receipt_attached),
                        contentScale = ContentScale.FillWidth,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .clip(RoundedCornerShape(12.dp)),
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(10.dp))
                            .padding(12.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.group_sync_no_receipt_image),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (canConfirm && showRejectField) {
                    OutlinedTextField(
                        value = rejectReason,
                        onValueChange = { rejectReason = it },
                        label = { Text(stringResource(R.string.group_sync_reject_reason_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            if (canConfirm) {
                if (showRejectField) {
                    Button(
                        onClick = { onReject(rejectReason.trim()) },
                        enabled = !isBusy && rejectReason.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    ) { Text(stringResource(R.string.group_sync_reject_confirm_btn)) }
                } else {
                    Button(onClick = onConfirm, enabled = !isBusy) {
                        Text(stringResource(R.string.group_sync_confirm_received_btn))
                    }
                }
            } else {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.group_action_close)) }
            }
        },
        dismissButton = {
            if (canConfirm && !showRejectField) {
                TextButton(onClick = { showRejectField = true }, enabled = !isBusy) {
                    Text(
                        stringResource(R.string.group_sync_reject_btn),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            } else if (canConfirm) {
                TextButton(onClick = { showRejectField = false }) {
                    Text(stringResource(R.string.group_action_cancel))
                }
            }
        },
    )
}
