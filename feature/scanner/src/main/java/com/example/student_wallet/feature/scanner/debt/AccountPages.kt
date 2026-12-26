package com.example.student_wallet.feature.scanner.debt

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.domain.payment.VietnamBank
import com.example.student_wallet.core.domain.payment.VietnamBanks
import com.example.student_wallet.feature.scanner.R
import com.example.student_wallet.feature.scanner.common.camera.CameraPermissionGate
import com.example.student_wallet.feature.scanner.qr.QrCameraScanner

/** The receiving account: read from the user's own code when possible, typed otherwise. */
@Composable
internal fun AccountPages(state: DebtUiState, form: AccountForm, onIntent: (DebtIntent) -> Unit, modifier: Modifier = Modifier) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) onIntent(DebtIntent.ReadAccountPicture(uri.toString()))
    }
    val pick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    val scan = { onIntent(DebtIntent.ShowAccountStep(AccountStep.SCAN)) }
    when (state.accountStep) {
        AccountStep.CHOOSE -> AccountWays(state.profileAccount, scan, pick, onIntent, modifier)
        AccountStep.SCAN -> AccountScanPage(state.accountNote, pick, onIntent, modifier)
        AccountStep.FORM -> androidx.compose.runtime.key(state.accountFill) {
            AccountFormPage(form, state.accountError, state.isSaving, onIntent, modifier, state.accountNote, scan, pick)
        }
    }
}

@Composable
private fun AccountWays(
    profile: ReceivingAccount?, onScan: () -> Unit, onPick: () -> Unit, onIntent: (DebtIntent) -> Unit, modifier: Modifier,
) = Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    Text(stringResource(R.string.scanner_ask_account_intro), Modifier.padding(horizontal = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
    Way(Icons.Filled.QrCodeScanner, R.string.scanner_ask_scan_mine, stringResource(R.string.scanner_ask_scan_mine_text), onScan)
    Way(Icons.Filled.Image, R.string.scanner_ask_pick_qr, stringResource(R.string.scanner_ask_pick_qr_text), onPick)
    if (profile != null) {
        Way(
            Icons.Filled.Person, R.string.scanner_ask_from_profile,
            "${profile.localizedBankName()} · ${com.example.student_wallet.feature.scanner.common.ui.maskedAccount(profile.accountNumber)}",
        ) { onIntent(DebtIntent.UseProfileAccount) }
    }
    Way(Icons.Filled.Edit, R.string.scanner_ask_by_hand, stringResource(R.string.scanner_ask_by_hand_text)) {
        onIntent(DebtIntent.ShowAccountStep(AccountStep.FORM))
    }
}

@Composable
private fun Way(icon: ImageVector, title: Int, text: String, onClick: () -> Unit) = Surface(shape = MaterialTheme.shapes.medium) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Column {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun AccountScanPage(note: AccountNote?, onPick: () -> Unit, onIntent: (DebtIntent) -> Unit, modifier: Modifier) = Column(modifier) {
    CameraPermissionGate(rationale = stringResource(R.string.scanner_ask_scan_mine_text), modifier = Modifier.weight(1f)) {
        QrCameraScanner(
            onFrameScanned = { onIntent(DebtIntent.ReadAccountCodes(it)) }, onFrameFailed = {}, modifier = Modifier.weight(1f).fillMaxWidth(),
        )
    }
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val wrong = note == AccountNote.NOT_AN_ACCOUNT
        Text(
            stringResource(if (wrong) R.string.scanner_ask_not_account else R.string.scanner_ask_scan_hint),
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = if (wrong) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        )
        OutlinedButton(onPick, Modifier.fillMaxWidth().heightIn(min = 50.dp)) { Text(stringResource(R.string.scanner_ask_pick_qr)) }
    }
}

@Composable
internal fun AccountFormPage(
    initialForm: AccountForm,
    error: AccountError?,
    isSaving: Boolean,
    onIntent: (DebtIntent) -> Unit,
    modifier: Modifier = Modifier,
    note: AccountNote? = null,
    onScan: () -> Unit = {},
    onPick: () -> Unit = {},
) {
    // Feed edits back in the same frame, even when the combined store flow is still catching up.
    var form by remember { mutableStateOf(initialForm) }
    fun edit(next: AccountForm) {
        if (isSaving) return
        form = next
        onIntent(DebtIntent.ChangeAccountForm(next))
    }

    var showBanks by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (note != null) {
            Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.primaryContainer) {
                Text(
                    stringResource(if (note == AccountNote.NAME_MISSING) R.string.scanner_ask_read_no_name else R.string.scanner_ask_read_ok),
                    Modifier.padding(horizontal = 14.dp, vertical = 11.dp), style = MaterialTheme.typography.bodyMedium,
                )
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onScan, Modifier.weight(1f).heightIn(min = 48.dp), !isSaving) { Text(stringResource(R.string.scanner_ask_scan_short)) }
                OutlinedButton(onPick, Modifier.weight(1f).heightIn(min = 48.dp), !isSaving) { Text(stringResource(R.string.scanner_ask_pick_qr)) }
            }
        }
        OutlinedButton(onClick = { showBanks = true }, modifier = Modifier.fillMaxWidth()) {
            val bank = form.bankBin?.let(VietnamBanks::findByBin)
            Text(
                bank?.let { stringResource(R.string.scanner_debt_bank_selected, it.shortName) }
                    ?: stringResource(R.string.scanner_debt_choose_bank),
            )
        }

        OutlinedTextField(
            value = form.accountNumber,
            onValueChange = {
                edit(form.copy(accountNumber = DebtForms.sanitizeAccountNumber(it)))
            },
            label = { Text(stringResource(R.string.scanner_field_account_number)) },
            supportingText = {
                if (form.accountNumber.length > DebtForms.MAX_ACCOUNT_LENGTH) {
                    Text(stringResource(R.string.scanner_debt_account_max_length, DebtForms.MAX_ACCOUNT_LENGTH))
                }
            },
            isError = error == AccountError.INVALID_ACCOUNT_NUMBER || form.accountNumber.length > DebtForms.MAX_ACCOUNT_LENGTH,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        OutlinedTextField(
            value = form.holderName,
            onValueChange = {
                edit(form.copy(holderName = it.take(DebtForms.MAX_NAME_INPUT_LENGTH)))
            },
            label = { Text(stringResource(R.string.scanner_debt_holder_name_label)) },
            supportingText = {
                val qrName = DebtForms.qrName(form.holderName)
                if (qrName.isNotEmpty()) Text(stringResource(R.string.scanner_debt_in_qr_preview, qrName))
            },
            isError = error == AccountError.MISSING_HOLDER_NAME,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        Text(
            text = stringResource(R.string.scanner_debt_account_edit_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        error?.let { Text(it.localizedMessage(), color = MaterialTheme.colorScheme.error) }

        Button(
            onClick = { onIntent(DebtIntent.SaveAccount) },
            enabled = !isSaving,
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.scanner_debt_save_account)) }
    }

    if (showBanks) {
        BankPickerDialog(
            onPick = { bank ->
                edit(form.copy(bankBin = bank.bin))
                showBanks = false
            },
            onDismiss = { showBanks = false },
        )
    }
}

@Composable
private fun BankPickerDialog(onPick: (VietnamBank) -> Unit, onDismiss: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val banks = VietnamBanks.all.filter {
        it.shortName.contains(query.trim(), ignoreCase = true) || it.bin.startsWith(query.trim())
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.scanner_action_close)) } },
        title = { Text(stringResource(R.string.scanner_debt_choose_bank)) },
        containerColor = MaterialTheme.colorScheme.surface,
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text(stringResource(R.string.scanner_debt_search_bank)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (banks.isEmpty()) Text(stringResource(R.string.scanner_debt_bank_not_found))
                LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                    items(banks, key = { it.bin }) { bank ->
                        Text(
                            text = bank.shortName,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPick(bank) }
                                .padding(vertical = 14.dp),
                        )
                    }
                }
            }
        },
    )
}

@Composable
private fun AccountError.localizedMessage(): String = when (this) {
    AccountError.MISSING_BANK -> stringResource(R.string.scanner_debt_error_missing_bank)
    AccountError.INVALID_ACCOUNT_NUMBER -> stringResource(R.string.scanner_debt_error_invalid_account)
    AccountError.MISSING_HOLDER_NAME -> stringResource(R.string.scanner_debt_error_missing_holder)
}
