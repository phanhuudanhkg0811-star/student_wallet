package com.example.student_wallet.feature.group.sync

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.account.BankProfile
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.payment.VietQrBuilder
import com.example.student_wallet.core.domain.payment.VietQrRequest
import com.example.student_wallet.core.domain.payment.VietnamBanks
import com.example.student_wallet.core.ui.components.QrCodeImage
import com.example.student_wallet.core.ui.components.ThousandsGroupingVisualTransformation
import com.example.student_wallet.core.ui.motion.pressScaleClickable
import com.example.student_wallet.core.ui.theme.financeColors
import com.example.student_wallet.feature.group.R
import com.example.student_wallet.feature.group.ui.components.MemberAvatar
import com.example.student_wallet.feature.group.ui.components.formatNonBreakingMoney
import com.example.student_wallet.feature.group.ui.components.rememberReducedMotionEnabled
import com.example.student_wallet.feature.group.ui.quickAmountPresetsFor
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

/**
 * Online Linked Expense Composer styled identically to Offline AddGroupExpenseSheet:
 * Hero numeric amount card with quick presets (50k/100k/200k/500k), avatar payer pills,
 * live equal-split member checklist, and sticky bottom save action bar.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddLinkedExpenseSheet(
    members: List<LinkedGroupMember>,
    currency: CurrencyOption,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onSubmit: (title: String, amount: Long, payerUserId: Long?, participantIds: List<Long>, note: String) -> Unit,
) {
    val finColors = MaterialTheme.financeColors
    val reducedMotion = rememberReducedMotionEnabled()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var title by remember { mutableStateOf("") }
    var amountInput by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var noteExpanded by remember { mutableStateOf(false) }
    var payerUserId by remember(members) {
        mutableStateOf(members.firstOrNull { it.isCurrentUser }?.userId ?: members.firstOrNull()?.userId)
    }
    var selectedIds by remember(members) { mutableStateOf(members.map { it.userId }.toSet()) }

    val parsedAmount = amountInput.filter(Char::isDigit).toLongOrNull() ?: 0L
    val presetAmounts = remember(currency) { quickAmountPresetsFor(currency) }

    // Live per-member equal split calculation matching server rounding
    val liveShares = remember(parsedAmount, selectedIds, members) {
        val participants = members.filter { it.userId in selectedIds }
        if (parsedAmount <= 0L || participants.isEmpty()) {
            emptyMap()
        } else {
            val base = parsedAmount / participants.size
            var remainder = parsedAmount - base * participants.size
            buildMap {
                participants.forEach { m ->
                    val extra = if (remainder > 0L) {
                        remainder--
                        1L
                    } else {
                        0L
                    }
                    put(m.userId, base + extra)
                }
            }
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
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.group_action_add_expense),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                )

                // Hero Amount Input Card + Quick Presets (identical to Offline AddGroupExpenseSheet)
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = finColors.surfaceSubtle,
                    border = BorderStroke(1.dp, finColors.cardBorder),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BasicTextField(
                                value = amountInput,
                                onValueChange = { amountInput = it.filter(Char::isDigit).take(9) },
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
                                    .weight(1f, fill = false),
                                decorationBox = { innerTextField ->
                                    Box(contentAlignment = Alignment.Center) {
                                        if (amountInput.isEmpty()) {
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
                            val colorSpec = if (reducedMotion) snap() else tween<Color>(180)
                            presetAmounts.forEach { (presetValue, presetLabel) ->
                                val selected = parsedAmount == presetValue
                                val chipBg by animateColorAsState(
                                    targetValue = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                                    animationSpec = colorSpec,
                                    label = "linkedPresetBg",
                                )
                                val chipBorder by animateColorAsState(
                                    targetValue = if (selected) MaterialTheme.colorScheme.primary else finColors.cardBorder,
                                    animationSpec = colorSpec,
                                    label = "linkedPresetBorder",
                                )
                                val chipText by animateColorAsState(
                                    targetValue = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    animationSpec = colorSpec,
                                    label = "linkedPresetText",
                                )
                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 46.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .pressScaleClickable(onClick = { amountInput = presetValue.toString() }),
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

                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(120) },
                    label = { Text(stringResource(R.string.group_composer_title_label)) },
                    placeholder = { Text(stringResource(R.string.group_composer_title_placeholder)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                )

                // Compact expandable Note pill (matching Offline AddGroupExpenseSheet)
                val noteActive = noteExpanded || note.isNotBlank()
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 46.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .pressScaleClickable(onClick = { noteExpanded = !noteExpanded }),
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
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.EditNote,
                            contentDescription = null,
                            tint = if (noteActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = if (note.isNotBlank()) {
                                stringResource(R.string.group_composer_edit_note)
                            } else {
                                stringResource(R.string.group_composer_add_note)
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = if (noteActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                        )
                    }
                }

                AnimatedVisibility(visible = noteExpanded || note.isNotBlank()) {
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it.take(200) },
                        label = { Text(stringResource(R.string.group_settlement_note_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                    )
                }

                // Paid By Horizontal Avatar Pills (matching Offline AddGroupExpenseSheet!)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.group_sync_payer_label),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        members.forEach { member ->
                            val isPayer = payerUserId == member.userId
                            val avatar = remember(member.userId, member.displayName, member.isCurrentUser) {
                                linkedMemberToGroupMember(member.userId, member.displayName, member.isCurrentUser)
                            }
                            Surface(
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(18.dp))
                                    .pressScaleClickable(onClick = { payerUserId = member.userId }),
                                shape = RoundedCornerShape(18.dp),
                                color = if (isPayer) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                                },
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
                                    MemberAvatar(member = avatar, size = 26.dp)
                                    Text(
                                        text = if (member.isCurrentUser) {
                                            stringResource(R.string.group_member_current_user_format, member.displayName)
                                        } else {
                                            member.displayName
                                        },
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

                // Equal Split Member Checklist Card with live calculated amounts (matching Offline!)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.group_sync_split_members_label),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, finColors.cardBorder),
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            members.forEachIndexed { idx, member ->
                                if (idx > 0) {
                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outlineVariant,
                                        modifier = Modifier.padding(horizontal = 14.dp),
                                    )
                                }
                                val checked = member.userId in selectedIds
                                val share = liveShares[member.userId] ?: 0L
                                val avatar = remember(member.userId, member.displayName, member.isCurrentUser) {
                                    linkedMemberToGroupMember(member.userId, member.displayName, member.isCurrentUser)
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            selectedIds = if (checked && selectedIds.size > 1) {
                                                selectedIds - member.userId
                                            } else {
                                                selectedIds + member.userId
                                            }
                                        }
                                        .padding(horizontal = 10.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Checkbox(
                                        checked = checked,
                                        onCheckedChange = { isChecked ->
                                            selectedIds = if (!isChecked && selectedIds.size > 1) {
                                                selectedIds - member.userId
                                            } else {
                                                selectedIds + member.userId
                                            }
                                        },
                                    )
                                    MemberAvatar(member = avatar, size = 34.dp)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Text(
                                                text = member.displayName,
                                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false),
                                            )
                                            Surface(
                                                shape = RoundedCornerShape(99.dp),
                                                color = if (member.isGuest) {
                                                    MaterialTheme.colorScheme.secondaryContainer
                                                } else {
                                                    MaterialTheme.colorScheme.primaryContainer
                                                },
                                            ) {
                                                Text(
                                                    text = stringResource(
                                                        if (member.isGuest) {
                                                            R.string.group_sync_member_badge_offline
                                                        } else {
                                                            R.string.group_sync_member_badge_online
                                                        },
                                                    ),
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                    color = if (member.isGuest) {
                                                        MaterialTheme.colorScheme.onSecondaryContainer
                                                    } else {
                                                        MaterialTheme.colorScheme.onPrimaryContainer
                                                    },
                                                    maxLines = 1,
                                                    softWrap = false,
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        text = formatNonBreakingMoney(share, currency),
                                        style = MaterialTheme.typography.titleSmall.copy(
                                            fontWeight = FontWeight.Bold,
                                            fontFeatureSettings = "tnum",
                                        ),
                                        color = if (checked && share > 0L) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Sticky Bottom Save Bar (never buried behind keyboard)
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, finColors.cardBorder),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                ) {
                    Button(
                        onClick = {
                            onSubmit(title.trim(), parsedAmount, payerUserId, selectedIds.toList(), note.trim())
                        },
                        enabled = !isBusy && title.isNotBlank() && parsedAmount > 0L && selectedIds.isNotEmpty(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        shape = RoundedCornerShape(20.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.group_sync_save_shared_expense),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        )
                    }
                }
            }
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
    val finColors = MaterialTheme.financeColors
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
                .imePadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.group_sync_pay_vietqr_title),
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            )
            Text(
                text = stringResource(
                    R.string.group_sync_pay_vietqr_subtitle,
                    transfer.toDisplayName,
                    formatNonBreakingMoney(transfer.amount, currency),
                ),
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = "tnum",
                ),
                color = MaterialTheme.colorScheme.primary,
            )

            if (qrPayload != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = finColors.surfaceSubtle,
                    border = BorderStroke(1.dp, finColors.cardBorder),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = Color.White,
                            border = BorderStroke(1.dp, finColors.cardBorder),
                        ) {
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
                                shape = RoundedCornerShape(14.dp),
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.group_sync_copy_account))
                            }
                            OutlinedButton(
                                onClick = {
                                    copyToClipboard(context, "Memo", transfer.suggestedMemo)
                                    copiedFeedback = transfer.suggestedMemo
                                },
                                shape = RoundedCornerShape(14.dp),
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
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
                    shape = RoundedCornerShape(16.dp),
                    color = finColors.surfaceSubtle,
                    border = BorderStroke(1.dp, finColors.cardBorder),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.AccountBalance, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text(
                            text = stringResource(R.string.group_sync_recipient_no_bank, transfer.toDisplayName),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                shape = RoundedCornerShape(16.dp),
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
                shape = RoundedCornerShape(16.dp),
            )
            OutlinedTextField(
                value = note,
                onValueChange = { note = it.take(200) },
                label = { Text(stringResource(R.string.group_settlement_note_label)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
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
                shape = RoundedCornerShape(18.dp),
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
    val finColors = MaterialTheme.financeColors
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
                .imePadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.group_sync_offline_settle_title),
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            )
            Text(
                text = "${transfer.fromDisplayName} → ${transfer.toDisplayName} · ${formatNonBreakingMoney(transfer.amount, currency)}",
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = "tnum",
                ),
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
                    shape = RoundedCornerShape(20.dp),
                    color = finColors.surfaceSubtle,
                    border = BorderStroke(1.dp, finColors.cardBorder),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = Color.White,
                            border = BorderStroke(1.dp, finColors.cardBorder),
                        ) {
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
                                shape = RoundedCornerShape(14.dp),
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.group_sync_copy_account))
                            }
                            OutlinedButton(
                                onClick = {
                                    copyToClipboard(context, "Memo", transfer.suggestedMemo)
                                    copiedFeedback = transfer.suggestedMemo
                                },
                                shape = RoundedCornerShape(14.dp),
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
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
                    shape = RoundedCornerShape(16.dp),
                    color = finColors.surfaceSubtle,
                    border = BorderStroke(1.dp, finColors.cardBorder),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.AccountBalance, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text(
                            text = stringResource(R.string.group_sync_recipient_no_bank, transfer.toDisplayName),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                shape = RoundedCornerShape(16.dp),
            )

            OutlinedButton(
                onClick = {
                    photoPicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                shape = RoundedCornerShape(16.dp),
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
                shape = RoundedCornerShape(16.dp),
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
                shape = RoundedCornerShape(18.dp),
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
    val finColors = MaterialTheme.financeColors
    var rejectReason by remember { mutableStateOf("") }
    var showRejectField by remember { mutableStateOf(false) }
    val bitmap = remember(proof.proofImageBase64) {
        ProofImageEncoder.decodeBase64ToImageBitmap(proof.proofImageBase64)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shape = RoundedCornerShape(28.dp),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.VerifiedUser,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier
                            .padding(8.dp)
                            .size(20.dp),
                    )
                }
                Text(
                    text = stringResource(R.string.group_sync_proof_dialog_title),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = finColors.surfaceSubtle,
                    border = BorderStroke(1.dp, finColors.cardBorder),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = formatNonBreakingMoney(proof.amount, currency),
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontWeight = FontWeight.ExtraBold,
                                fontFeatureSettings = "tnum",
                            ),
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                        ) {
                            Text(
                                text = stringResource(R.string.group_sync_proof_hash, proof.verificationHash),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                        Text(
                            text = stringResource(R.string.group_sync_proof_submitted_at, formatSyncTimestamp(proof.submittedAt)),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (proof.confirmedAt != null) {
                            Text(
                                text = stringResource(R.string.group_sync_proof_confirmed_at, formatSyncTimestamp(proof.confirmedAt)),
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                color = finColors.income,
                            )
                        }
                        if (proof.transferMemo.isNotBlank()) {
                            Text(
                                text = stringResource(R.string.group_sync_memo_display, proof.transferMemo),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        if (proof.transactionRef.isNotBlank()) {
                            Text(
                                text = "${stringResource(R.string.group_sync_tx_ref_short)}: ${proof.transactionRef}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        if (proof.rejectReason.isNotBlank()) {
                            Text(
                                text = proof.rejectReason,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }

                if (bitmap != null) {
                    Image(
                        bitmap = bitmap,
                        contentDescription = stringResource(R.string.group_sync_receipt_attached),
                        contentScale = ContentScale.FillWidth,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .clip(RoundedCornerShape(16.dp)),
                    )
                } else {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                    ) {
                        Text(
                            text = stringResource(R.string.group_sync_no_receipt_image),
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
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
                        shape = RoundedCornerShape(16.dp),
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
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    ) { Text(stringResource(R.string.group_sync_reject_confirm_btn)) }
                } else {
                    Button(
                        onClick = onConfirm,
                        enabled = !isBusy,
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        Text(stringResource(R.string.group_sync_confirm_received_btn))
                    }
                }
            } else {
                Button(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(16.dp),
                ) { Text(stringResource(R.string.group_action_close)) }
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
