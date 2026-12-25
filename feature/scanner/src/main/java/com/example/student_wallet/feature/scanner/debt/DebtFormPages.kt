package com.example.student_wallet.feature.scanner.debt

import androidx.compose.foundation.layout.Row
import kotlinx.coroutines.launch
import com.example.student_wallet.feature.scanner.common.ui.ScannerCard
import com.example.student_wallet.feature.scanner.common.ui.ScannerAction
import com.example.student_wallet.core.domain.format.MoneyFormatter
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.Icon
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RequestFormPage(
    initialForm: RequestForm,
    account: ReceivingAccount?,
    error: RequestError?,
    isSaving: Boolean,
    onIntent: (DebtIntent) -> Unit,
    modifier: Modifier = Modifier,
    recent: List<String> = emptyList(),
) {
    // Feed edits back in the same frame, even when the combined store flow is still catching up.
    var form by remember { mutableStateOf(initialForm) }
    fun edit(next: RequestForm) {
        if (isSaving) return
        form = next
        onIntent(DebtIntent.ChangeRequestForm(next))
    }

    val typing = rememberTextFieldState(initialForm.debtorName)
    fun finish(next: RequestForm) {
        if (isSaving) return
        typing.setTextAndPlaceCursorAtEnd(next.debtorName)
        edit(next)
    }

    val people = DebtForms.people(form)
    Column(modifier) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                listOf(true to R.string.scanner_ask_split_total, false to R.string.scanner_ask_split_each)
                    .forEachIndexed { index, (split, label) ->
                        SegmentedButton(
                            selected = form.split == split,
                            onClick = { edit(form.copy(split = split)) },
                            shape = SegmentedButtonDefaults.itemShape(index, 2),
                            icon = {},
                        ) { Text(stringResource(label), maxLines = 2, textAlign = TextAlign.Center) }
                    }
            }
            MoneyField(
                value = form.amountText,
                label = stringResource(if (form.split) R.string.scanner_ask_total_label else R.string.scanner_ask_each_label),
                wrong = error == RequestError.INVALID_AMOUNT,
            ) { edit(form.copy(amountText = it)) }
            OutlinedTextField(
                value = form.content,
                onValueChange = { edit(form.copy(content = it.take(DebtForms.MAX_CONTENT_INPUT_LENGTH))) },
                label = { Text(stringResource(R.string.scanner_ask_reason_label)) },
                placeholder = { Text(stringResource(R.string.scanner_ask_reason_hint)) },
                isError = error == RequestError.EXTRA_CODE,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            if (form.names.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    form.names.forEach { name ->
                        val remove = stringResource(R.string.scanner_ask_remove_person, name)
                        InputChip(
                            selected = true,
                            onClick = { edit(form.copy(names = form.names - name)) },
                            label = { Text(name) },
                            trailingIcon = { Icon(Icons.Filled.Close, remove, Modifier.size(18.dp)) },
                        )
                    }
                }
            }
            OutlinedTextField(
                state = typing,
                // Finished names leave the field within the same key press, so fast typing loses no letter.
                inputTransformation = {
                    val next = DebtForms.typeName(form, toString())
                    if (next.debtorName != toString()) replace(0, length, next.debtorName)
                    if (next != form) edit(next)
                },
                label = { Text(stringResource(R.string.scanner_ask_who_label)) },
                placeholder = { Text(stringResource(R.string.scanner_ask_who_hint)) },
                isError = error == RequestError.MISSING_DEBTOR,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                onKeyboardAction = { close ->
                    if (form.debtorName.isBlank()) close() else finish(DebtForms.typeName(form, form.debtorName + ","))
                },
                lineLimits = TextFieldLineLimits.SingleLine,
                modifier = Modifier.fillMaxWidth(),
            )
            val offered = recent.filter { name -> people.none { it.equals(name, ignoreCase = true) } }
            if (offered.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    offered.forEach { name -> SuggestionChip({ finish(DebtForms.pickName(form, name)) }, { Text("+ $name") }) }
                }
            }
            if (form.split) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .toggleable(form.includeMe, role = Role.Switch) { edit(form.copy(includeMe = it)) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.scanner_ask_include_me), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Switch(checked = form.includeMe, onCheckedChange = null)
                }
            }
            DebtForms.shares(form)?.let { SharesCard(people, it, form.includeMe) }
            account?.let {
                Text(
                    stringResource(
                        R.string.scanner_debt_receiving_into, it.localizedBankName(),
                        com.example.student_wallet.feature.scanner.common.ui.maskedAccount(it.accountNumber), it.holderName,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            error?.let { Text(it.localizedMessage(), color = MaterialTheme.colorScheme.error) }
            ScannerAction(
                if (people.size > 1) stringResource(R.string.scanner_ask_create_many, people.size) else stringResource(R.string.scanner_ask_create_one),
                !isSaving,
            ) { onIntent(DebtIntent.CreateRequest) }
        }
    }
}

@Composable
private fun MoneyField(value: String, label: String, wrong: Boolean, onChange: (String) -> Unit) {
    val invalid = value.isNotEmpty() && DebtForms.parseAmount(value) == null
    OutlinedTextField(
        value = value,
        onValueChange = { onChange(DebtForms.sanitizeAmountText(it)) },
        label = { Text(label) },
        visualTransformation = if (value.all(Char::isDigit)) AmountTransformation
        else androidx.compose.ui.text.input.VisualTransformation.None,
        supportingText = if (invalid) ({ Text(RequestError.INVALID_AMOUNT.localizedMessage()) }) else null,
        isError = wrong || invalid,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        textStyle = MaterialTheme.typography.headlineSmall,
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
}

/** Says who pays what before anything is created. */
@Composable
private fun SharesCard(people: List<String>, shares: Shares, includeMe: Boolean) {
    Text(stringResource(R.string.scanner_ask_will_collect), style = MaterialTheme.typography.titleSmall)
    ScannerCard {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
            people.forEach { ShareRow(it, shares.each, MaterialTheme.colorScheme.onSurface) }
            if (shares.mine > 0) {
                ShareRow(
                    stringResource(if (includeMe) R.string.scanner_ask_my_share else R.string.scanner_ask_odd),
                    shares.mine, MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ShareRow(name: String, amount: Long, color: Color) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(name, Modifier.weight(1f), color = color)
        Text(MoneyFormatter.format(amount), color = color, style = MaterialTheme.typography.titleSmall)
    }
}

/** Works without a name or an amount, for someone standing next to the user. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MyCodePage(
    account: ReceivingAccount,
    initial: MyCode,
    busy: Boolean,
    onIntent: (DebtIntent) -> Unit,
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var code by remember { mutableStateOf(initial) }
    // Recording the money clears the amount for the next person.
    LaunchedEffect(initial) { code = initial }
    fun edit(next: MyCode) {
        code = next
        onIntent(DebtIntent.ChangeMyCode(next))
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val amount = DebtForms.parseAmount(code.amountText)
    val payload = remember(account, amount) { DebtForms.payload(account, MyCode(amount?.toString().orEmpty())) }
    val label = stringResource(R.string.scanner_ask_my_name)
    val title = stringResource(R.string.scanner_ask_more)
    val failed = stringResource(R.string.scanner_ask_failed)
    val card = payload?.let { account.payCard(code, it) }
    Column(modifier) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (card == null) Text(stringResource(R.string.scanner_debt_qr_error), color = MaterialTheme.colorScheme.error)
            else PayCardView(card)
            MoneyField(code.amountText, stringResource(R.string.scanner_ask_my_amount), wrong = false) { edit(MyCode(it)) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(20, 50, 100, 200).forEach { thousands ->
                    val value = (thousands * 1000).toString()
                    FilterChip(code.amountText == value, { edit(MyCode(if (code.amountText == value) "" else value)) }, { Text("${thousands}k") })
                }
            }
        }
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (amount != null) {
                val records = amount <= TransactionDrafts.MAX_AMOUNT
                ScannerAction(
                    stringResource(if (records) R.string.scanner_ask_received_record else R.string.scanner_ask_received_only), !busy,
                ) { onIntent(DebtIntent.ReceiveMyCode(label)) }
            }
            OutlinedButton(
                onClick = {
                    if (card != null) scope.launch {
                        val text = listOf(card.title.takeIf { amount != null }, card.bank, card.holder).filterNotNull().joinToString("\n")
                        if (!CardSharing(context).send(card, text, null, title)) onMessage(failed)
                    }
                },
                enabled = card != null,
                modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
            ) { Text(stringResource(R.string.scanner_ask_my_send)) }
        }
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
