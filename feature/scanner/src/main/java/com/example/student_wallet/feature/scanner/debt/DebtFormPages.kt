package com.example.student_wallet.feature.scanner.debt

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Switch
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.Alignment
import com.example.student_wallet.feature.scanner.common.form.TransactionDrafts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.domain.payment.VietnamBank
import com.example.student_wallet.core.domain.payment.VietnamBanks
import com.example.student_wallet.feature.scanner.R
import com.example.student_wallet.feature.scanner.common.form.AmountTransformation

@Composable
internal fun AccountFormPage(
    initialForm: AccountForm,
    error: AccountError?,
    isSaving: Boolean,
    onIntent: (DebtIntent) -> Unit,
    modifier: Modifier = Modifier,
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
internal fun RequestFormPage(
    initialForm: RequestForm,
    account: ReceivingAccount?,
    error: RequestError?,
    isSaving: Boolean,
    onIntent: (DebtIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Feed edits back in the same frame, even when the combined store flow is still catching up.
    var form by remember { mutableStateOf(initialForm) }
    fun edit(next: RequestForm) {
        if (isSaving) return
        form = next
        onIntent(DebtIntent.ChangeRequestForm(next))
    }

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        account?.let {
            Text(
                text = stringResource(
                    R.string.scanner_debt_receiving_into,
                    it.localizedBankName(),
                    com.example.student_wallet.feature.scanner.common.ui.maskedAccount(it.accountNumber),
                    it.holderName,
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        OutlinedTextField(
            value = form.debtorName,
            onValueChange = {
                edit(form.copy(debtorName = it.take(DebtForms.MAX_NAME_INPUT_LENGTH)))
            },
            label = { Text(stringResource(R.string.scanner_debt_debtor_name_label)) },
            isError = error == RequestError.MISSING_DEBTOR,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        OutlinedTextField(
            value = form.amountText,
            onValueChange = {
                edit(form.copy(amountText = DebtForms.sanitizeAmountText(it)))
            },
            label = { Text(stringResource(R.string.scanner_debt_amount_label)) },
            visualTransformation = if (form.amountText.all(Char::isDigit)) AmountTransformation
            else androidx.compose.ui.text.input.VisualTransformation.None,
            supportingText = {
                if (form.amountText.isNotEmpty() && DebtForms.parseAmount(form.amountText) == null) {
                    Text(RequestError.INVALID_AMOUNT.localizedMessage())
                }
            },
            isError = error == RequestError.INVALID_AMOUNT ||
                (form.amountText.isNotEmpty() && DebtForms.parseAmount(form.amountText) == null),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(50, 100, 200, 500).forEach { thousands ->
                val value = (thousands * 1000).toString()
                FilterChip(
                    selected = form.amountText == value,
                    onClick = { edit(form.copy(amountText = value)) },
                    label = { Text("${thousands}k") },
                )
            }
        }
        OutlinedTextField(
            value = form.content,
            onValueChange = {
                edit(form.copy(content = it.take(DebtForms.MAX_CONTENT_INPUT_LENGTH)))
            },
            label = { Text(stringResource(R.string.scanner_debt_transfer_content_label)) },
            supportingText = {
                val preview = DebtForms.notePreview(form.content)
                Text(if (preview.isEmpty()) "QR tự thêm mã đối chiếu riêng."
                    else "Trong QR gồm mã đối chiếu và “$preview”. Ví giữ nguyên ghi chú.")
            },
            modifier = Modifier.fillMaxWidth(),
        )
        val eligible = (DebtForms.parseAmount(form.amountText) ?: 0L) <= TransactionDrafts.MAX_AMOUNT
        val record = eligible && form.recordInWallet
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(record, enabled = eligible, role = Role.Switch) {
                edit(form.copy(recordInWallet = it))
            },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.scanner_debt_record_in_wallet), style = MaterialTheme.typography.titleMedium)
                Text(if (eligible) "Chỉ ghi khi bạn xác nhận đã nhận tiền." else "Vượt hạn mức ghi vào Ví.",
                    style = MaterialTheme.typography.bodySmall)
            }
            Switch(checked = record, enabled = eligible, onCheckedChange = null)
        }

        error?.let { Text(it.localizedMessage(), color = MaterialTheme.colorScheme.error) }

        Button(
            onClick = { onIntent(DebtIntent.CreateRequest) },
            enabled = !isSaving,
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.scanner_debt_create_qr)) }
    }
}

@Composable
private fun AccountError.localizedMessage(): String = when (this) {
    AccountError.MISSING_BANK -> stringResource(R.string.scanner_debt_error_missing_bank)
    AccountError.INVALID_ACCOUNT_NUMBER -> stringResource(R.string.scanner_debt_error_invalid_account)
    AccountError.MISSING_HOLDER_NAME -> stringResource(R.string.scanner_debt_error_missing_holder)
}

@Composable
private fun RequestError.localizedMessage(): String = when (this) {
    RequestError.MISSING_DEBTOR -> stringResource(R.string.scanner_debt_error_missing_debtor)
    RequestError.INVALID_AMOUNT -> stringResource(R.string.scanner_debt_error_invalid_amount)
    RequestError.EXTRA_CODE -> message
}
