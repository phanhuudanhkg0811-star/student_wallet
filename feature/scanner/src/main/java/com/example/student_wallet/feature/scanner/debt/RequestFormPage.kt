package com.example.student_wallet.feature.scanner.debt

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.feature.scanner.R
import com.example.student_wallet.feature.scanner.common.form.AmountTransformation
import com.example.student_wallet.feature.scanner.common.form.TransactionDrafts
import com.example.student_wallet.feature.scanner.common.ui.ScannerAction
import com.example.student_wallet.feature.scanner.debt.DebtForms.change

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
    accountReview: RequestAccountReview? = null,
    submitFocusRequester: FocusRequester? = null,
) {
    // Feed edits back in the same frame, even when the combined store flow is still catching up.
    var form by remember { mutableStateOf(initialForm) }
    fun edit(next: RequestForm) {
        if (isSaving) return
        form = next
        onIntent(DebtIntent.ChangeRequestForm(next))
    }

    val typing = rememberTextFieldState(initialForm.typing)
    // What happened to the names, said next to the list they are in.
    var added by rememberSaveable { mutableStateOf<String?>(null) }
    var known by rememberSaveable { mutableStateOf<String?>(null) }
    fun add(text: String, clear: Boolean, tell: Boolean = false) {
        if (isSaving) return
        val result = DebtForms.add(form, text)
        added = result.added.takeIf { tell && it.isNotEmpty() }?.joinToString()
        known = result.known.takeIf { it.isNotEmpty() }?.joinToString()
        if (clear) typing.clearText()
        edit(if (clear) result.form.copy(typing = "") else result.form)
    }

    // The keyboard hides the end of the list, so whoever just joined is scrolled into view.
    val newest = remember { BringIntoViewRequester() }
    var listed by remember { mutableIntStateOf(initialForm.people.size) }
    LaunchedEffect(form.people.size) {
        if (form.people.size > listed) {
            withFrameNanos { }
            newest.bringIntoView()
        }
        listed = form.people.size
    }

    val shares = DebtForms.shares(form)
    val colors = MaterialTheme.colorScheme
    Column(modifier) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            form.copiedFrom?.let { Note(stringResource(R.string.scanner_ask_copied_from, it.ifEmpty { stringResource(R.string.scanner_ask_other_group) })) }
            OutlinedTextField(
                value = form.content,
                onValueChange = { edit(form.copy(content = it.take(DebtForms.MAX_CONTENT_INPUT_LENGTH))) },
                label = { Text(stringResource(R.string.scanner_ask_reason_label)) },
                placeholder = { Text(stringResource(R.string.scanner_ask_reason_hint)) },
                isError = error == RequestError.EXTRA_CODE,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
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
                wrong = error == RequestError.INVALID_AMOUNT && (form.split || form.amountText.isNotEmpty()),
            ) { edit(form.copy(amountText = it)) }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        state = typing,
                        inputTransformation = InputTransformation {
                            if (length > NAMES_LENGTH) revertAllChanges() else form.copy(typing = toString()).let { if (it != form) edit(it) }
                        },
                        label = { Text(stringResource(R.string.scanner_ask_who_label)) },
                        placeholder = { Text(stringResource(R.string.scanner_ask_who_hint)) },
                        isError = error == RequestError.MISSING_DEBTOR,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                        onKeyboardAction = { close -> if (typing.text.isBlank()) close() else add(typing.text.toString(), clear = true) },
                        lineLimits = TextFieldLineLimits.SingleLine,
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        { add(typing.text.toString(), clear = true) }, Modifier.padding(top = 8.dp).heightIn(min = 56.dp),
                        enabled = !isSaving, shape = MaterialTheme.shapes.small,
                    ) { Text(stringResource(R.string.scanner_ask_add)) }
                }
                added?.let { Note(stringResource(R.string.scanner_ask_just_added, it)) }
                known?.let { Note(stringResource(R.string.scanner_ask_already_there, it), wrong = true) }
                if (form.people.isNotEmpty()) {
                    Surface(shape = MaterialTheme.shapes.large) {
                        Column {
                            shares.rows.forEachIndexed { index, row ->
                                if (index > 0) HorizontalDivider(color = colors.outlineVariant)
                                val place = if (index == shares.rows.lastIndex) Modifier.bringIntoViewRequester(newest) else Modifier
                                ShareRow(row, shares.each, place) { next -> edit(next(form)) }
                            }
                        }
                    }
                }
                if (form.people.isEmpty()) {
                    Text(
                        stringResource(R.string.scanner_ask_who_help), Modifier.padding(horizontal = 4.dp),
                        style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                    )
                }
                val offered = recent.filter { name -> form.people.none { it.name.equals(name, ignoreCase = true) } }
                if (offered.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        offered.forEach { name -> SuggestionChip({ add(name, clear = false) }, { Text("+ $name") }) }
                    }
                }
            }
            if (form.split) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .toggleable(form.includeMe, role = Role.Switch) { edit(form.copy(includeMe = it)) }.padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.scanner_ask_include_me), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Switch(checked = form.includeMe, onCheckedChange = null)
                }
            }
            if (form.people.isNotEmpty() && (shares.bill > 0 || shares.byCode > 0)) Totals(form, shares)
            RequestAccountReviewSection(
                accountReview = accountReview,
                fallbackAccount = account,
                isSaving = isSaving,
                onIntent = onIntent,
            )
        }
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            error?.let { Text(it.localizedMessage(), color = colors.error) }
            val codes = shares.rows.count { it.amount > 0 }
            val actionModifier = if (submitFocusRequester != null) {
                Modifier.focusRequester(submitFocusRequester)
            } else {
                Modifier
            }
            ScannerAction(
                label = if (codes > 1) stringResource(R.string.scanner_ask_create_many, codes) else stringResource(R.string.scanner_ask_create_one),
                modifier = actionModifier,
                enabled = !isSaving,
            ) {
                // A name still in the field joins the list first, where it can be seen before anything is created.
                if (form.typing.isNotBlank()) add(typing.text.toString(), clear = true, tell = true) else onIntent(DebtIntent.CreateRequest)
            }
        }
    }
}

@Composable
private fun RequestAccountReviewSection(
    accountReview: RequestAccountReview?,
    fallbackAccount: ReceivingAccount?,
    isSaving: Boolean,
    onIntent: (DebtIntent) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    when (accountReview) {
        null -> fallbackAccount?.let {
            Text(
                stringResource(
                    R.string.scanner_debt_receiving_into,
                    it.localizedBankName(),
                    com.example.student_wallet.feature.scanner.common.ui.maskedAccount(it.accountNumber),
                    it.holderName,
                ),
                Modifier.padding(horizontal = 4.dp),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
        RequestAccountReview.CheckingProfile -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Note(stringResource(R.string.scanner_debt_review_checking_profile))
            if (fallbackAccount == null) {
                TextButton(
                    onClick = { onIntent(DebtIntent.EditAccount) },
                    enabled = !isSaving,
                ) { Text(stringResource(R.string.scanner_debt_review_setup_scanner_action)) }
            }
        }
        is RequestAccountReview.ProfileLookupFailed -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Note(stringResource(R.string.scanner_debt_review_profile_failed), wrong = true)
            if (accountReview.scannerInvalid != null) {
                Text(
                    stringResource(R.string.scanner_debt_review_invalid_scanner),
                    Modifier.padding(horizontal = 4.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.error,
                )
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(
                    onClick = { onIntent(DebtIntent.RetryProfileLookup) },
                    enabled = !isSaving,
                ) { Text(stringResource(R.string.scanner_action_retry)) }
                TextButton(
                    onClick = { onIntent(DebtIntent.EditAccount) },
                    enabled = !isSaving,
                ) { Text(stringResource(R.string.scanner_debt_review_setup_scanner_action)) }
            }
        }
        is RequestAccountReview.SetupRequired -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Note(stringResource(R.string.scanner_debt_review_setup_required), wrong = true)
            if (accountReview.scannerInvalid != null) {
                Text(
                    stringResource(R.string.scanner_debt_review_invalid_scanner),
                    Modifier.padding(horizontal = 4.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.error,
                )
            }
            if (accountReview.settingsInvalid != null) {
                Text(
                    stringResource(R.string.scanner_debt_review_invalid_settings),
                    Modifier.padding(horizontal = 4.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.error,
                )
            }
            TextButton(
                onClick = { onIntent(DebtIntent.EditAccount) },
                enabled = !isSaving,
            ) { Text(stringResource(R.string.scanner_debt_review_setup_scanner_action)) }
        }
        is RequestAccountReview.Ready -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val masked = stringResource(
                R.string.scanner_debt_masked_account,
                ReceivingAccountResolver.finalDigits(accountReview.account.accountNumber),
            )
            if (accountReview.source == ReceivingAccountSource.SETTINGS) {
                Note(
                    stringResource(
                        R.string.scanner_debt_review_settings_active,
                        stringResource(R.string.scanner_debt_source_settings),
                        accountReview.account.localizedBankName(),
                        masked,
                        accountReview.account.holderName,
                    ),
                )
                TextButton(
                    onClick = { onIntent(DebtIntent.EditAccount) },
                    enabled = !isSaving,
                ) { Text(stringResource(R.string.scanner_debt_review_setup_scanner_action)) }
            } else {
                Text(
                    stringResource(
                        R.string.scanner_debt_receiving_into,
                        accountReview.account.localizedBankName(),
                        masked,
                        accountReview.account.holderName,
                    ),
                    Modifier.padding(horizontal = 4.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
            if (accountReview.scannerInvalid != null) {
                Text(
                    stringResource(R.string.scanner_debt_review_invalid_scanner),
                    Modifier.padding(horizontal = 4.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.error,
                )
            }
            if (accountReview.settingsInvalid != null) {
                Text(
                    stringResource(R.string.scanner_debt_review_invalid_settings),
                    Modifier.padding(horizontal = 4.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.error,
                )
            }
        }
        is RequestAccountReview.Mismatch -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                stringResource(R.string.scanner_debt_review_mismatch_hint),
                Modifier.padding(horizontal = 4.dp),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Note(text: String, wrong: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Surface(
        Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        shape = MaterialTheme.shapes.small,
        color = if (wrong) colors.errorContainer else colors.primaryContainer,
    ) { Text(text, Modifier.padding(horizontal = 14.dp, vertical = 11.dp), style = MaterialTheme.typography.bodyMedium) }
}

/** One person with an amount that can always be changed, and why it differs from the others. */
@Composable
private fun ShareRow(row: Share, each: Long, modifier: Modifier, onChange: ((RequestForm) -> RequestForm) -> Unit) {
    val payer = row.payer
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    fun set(amount: Long) = onChange { DebtForms.setAmount(it, payer.name, amount) }
    Column(modifier.padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(payer.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            AmountStepper(row.amount, payer.name, onChange = ::set)
            IconButton({ onChange { form -> form.copy(people = form.people.filterNot { it.name == payer.name }) } }, Modifier.width(44.dp)) {
                Icon(Icons.Filled.Close, stringResource(R.string.scanner_ask_remove_person, payer.name), Modifier.size(18.dp), tint = quiet)
            }
        }
        val note = when {
            payer.before != null && payer.before != row.amount ->
                Triple(R.string.scanner_ask_last_time, MoneyFormatter.format(payer.before), R.string.scanner_ask_like_last)
            payer.before == null && row.change != 0L -> Triple(
                if (row.change < 0) R.string.scanner_ask_less_than else R.string.scanner_ask_more_than,
                MoneyFormatter.format(kotlin.math.abs(row.change)), R.string.scanner_ask_reset,
            )
            else -> null
        }
        if (note != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (payer.before != null) stringResource(note.first, note.second) else stringResource(note.first, note.second, MoneyFormatter.format(each)),
                    Modifier.weight(1f), color = quiet, style = MaterialTheme.typography.bodyMedium,
                )
                TextButton({
                    onChange { form -> form.change(payer.name) { it.copy(amount = it.before, inCash = false) } }
                }) { Text(stringResource(note.third)) }
            }
        }
        if (row.change < 0 && -row.change <= TransactionDrafts.MAX_AMOUNT) {
            CashCheck(payer.inCash, stringResource(R.string.scanner_ask_cash_check, MoneyFormatter.format(-row.change))) { paid ->
                onChange { form -> form.change(payer.name) { it.copy(inCash = paid) } }
            }
        }
    }
}

@Composable
internal fun CashCheck(checked: Boolean, label: String, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 44.dp).toggleable(checked, role = Role.Checkbox, onValueChange = onChange),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(10.dp),
) {
    Checkbox(checked, onCheckedChange = null)
    Text(label, style = MaterialTheme.typography.bodyMedium)
}

/** Buttons for small changes, typing for everything else. */
@Composable
internal fun AmountStepper(amount: Long, name: String, modifier: Modifier = Modifier, onChange: (Long) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val label = stringResource(R.string.scanner_ask_amount_of, name)
    Surface(modifier, shape = MaterialTheme.shapes.small, color = colors.background) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton({ onChange((amount - DebtForms.STEP).coerceAtLeast(0)) }, Modifier.width(40.dp), enabled = amount > 0) {
                Icon(Icons.Filled.Remove, stringResource(R.string.scanner_ask_less_cd, name), Modifier.size(18.dp), tint = colors.primary)
            }
            BasicTextField(
                value = amount.toString(),
                onValueChange = { onChange(it.filter { char -> char in '0'..'9' }.take(MAX_DIGITS).toLongOrNull() ?: 0) },
                modifier = Modifier.weight(1f, fill = false).widthForAmount().semantics { contentDescription = label },
                textStyle = MaterialTheme.typography.titleMedium.copy(color = colors.onSurface, textAlign = TextAlign.Center, fontWeight = FontWeight.SemiBold),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                visualTransformation = AmountTransformation,
                cursorBrush = SolidColor(colors.primary),
                singleLine = true,
            )
            IconButton({ onChange(amount + DebtForms.STEP) }, Modifier.width(40.dp)) {
                Icon(Icons.Filled.Add, stringResource(R.string.scanner_ask_more_cd, name), Modifier.size(18.dp), tint = colors.primary)
            }
        }
    }
}

private fun Modifier.widthForAmount() = width(96.dp).padding(vertical = 12.dp)

/** The bill stays as it was, so what is not asked for has its own line. */
@Composable
private fun Totals(form: RequestForm, shares: Shares) = Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    @Composable
    fun line(label: Int, amount: Long) = Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(label), Modifier.weight(1f), color = quiet)
        Text(MoneyFormatter.format(amount), color = quiet)
    }
    if (form.split) {
        line(R.string.scanner_ask_sum_bill, shares.bill)
        if (shares.mine > 0) line(if (form.includeMe) R.string.scanner_ask_my_share else R.string.scanner_ask_odd, shares.mine)
    }
    if (shares.cash > 0) line(R.string.scanner_ask_sum_cash, shares.cash)
    if (form.split && shares.outside != 0L) {
        line(if (shares.outside < 0) R.string.scanner_ask_sum_less else R.string.scanner_ask_sum_more, kotlin.math.abs(shares.outside))
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.scanner_ask_sum_codes), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Text(MoneyFormatter.format(shares.byCode), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun RequestError.localizedMessage(): String = when (this) {
    RequestError.MISSING_DEBTOR -> stringResource(R.string.scanner_debt_error_missing_debtor)
    RequestError.INVALID_AMOUNT -> stringResource(R.string.scanner_debt_error_invalid_amount)
    RequestError.EXTRA_CODE, RequestError.UNFINISHED_NAME -> message
}

private const val NAMES_LENGTH = 300
private const val MAX_DIGITS = 12

/** Changes one person after the code was made. */
@Composable
internal fun EditSheet(request: RepaymentRequest, onSave: (DebtIntent.Edit) -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit) {
    var name by rememberSaveable(request.id) { mutableStateOf(request.debtorName) }
    var amount by rememberSaveable(request.id) { mutableStateOf(request.amount) }
    var cash by rememberSaveable(request.id) { mutableStateOf(false) }
    val less = request.amount - amount
    AskBottomSheet(onDismiss) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SheetTitle(stringResource(R.string.scanner_ask_edit_title, request.debtorName), Modifier)
            Text(stringResource(R.string.scanner_ask_edit_text, request.debtorName), color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(
                name, { name = it.take(DebtForms.MAX_NAME_INPUT_LENGTH) }, Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.scanner_ask_name)) }, singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.scanner_ask_still_owes), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                AmountStepper(amount, request.debtorName) { amount = it }
            }
            if (less in 1..TransactionDrafts.MAX_AMOUNT) {
                CashCheck(cash, stringResource(R.string.scanner_ask_cash_check, MoneyFormatter.format(less))) { cash = it }
            }
            if (less != 0L && request.wasAsked) {
                Text(stringResource(R.string.scanner_ask_edit_sent), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            ScannerAction(stringResource(R.string.scanner_ask_save_change), name.isNotBlank() && (amount > 0 || cash && less > 0)) {
                onSave(DebtIntent.Edit(request.id, name, amount, cash && less > 0))
            }
            TextButton(onDelete, Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.scanner_ask_delete_one), color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
internal fun AddPeopleSheet(group: DebtGroup, onAdd: (DebtIntent.AddPeople) -> Unit, onDismiss: () -> Unit) {
    var names by rememberSaveable(group.key) { mutableStateOf("") }
    var amount by rememberSaveable(group.key) { mutableStateOf(group.requests.first().amount.toString()) }
    AskBottomSheet(onDismiss) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SheetTitle(stringResource(R.string.scanner_ask_add_to_group), Modifier)
            OutlinedTextField(
                names, { names = it.take(NAMES_LENGTH) }, Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.scanner_ask_who_label)) }, placeholder = { Text(stringResource(R.string.scanner_ask_who_hint)) },
                singleLine = true, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
            )
            MoneyField(amount, stringResource(R.string.scanner_ask_each_pays), wrong = false) { amount = it }
            val each = DebtForms.parseAmount(amount)
            ScannerAction(stringResource(R.string.scanner_ask_add), each != null && DebtForms.splitNames(names).isNotEmpty()) {
                onAdd(DebtIntent.AddPeople(group.key, names, each ?: 0))
            }
        }
    }
}

/** Marking money as received, or taking that back, is easy to do by accident in a list. */
@Composable
internal fun ReceiveDialog(request: RepaymentRequest, records: Boolean, onConfirm: (stopAsking: Boolean) -> Unit, onDismiss: () -> Unit) {
    var stop by rememberSaveable(request.id) { mutableStateOf(false) }
    val amount = MoneyFormatter.format(request.amount)
    val inWallet = if (request.isPaid) request.walletTransactionId != null
        else records && request.recordInWallet && request.amount <= TransactionDrafts.MAX_AMOUNT
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(
                if (request.isPaid) stringResource(R.string.scanner_ask_unpaid_title, request.debtorName)
                else stringResource(R.string.scanner_ask_confirm_title, amount, request.debtorName),
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    when {
                        !inWallet -> stringResource(R.string.scanner_ask_confirm_text_only)
                        request.isPaid -> stringResource(R.string.scanner_ask_unpaid_text, amount)
                        else -> stringResource(R.string.scanner_ask_confirm_text, amount)
                    },
                )
                CashCheck(stop, stringResource(R.string.scanner_ask_stop_asking)) { stop = it }
            }
        },
        confirmButton = {
            Button({ onConfirm(stop) }) {
                Text(stringResource(if (request.isPaid) R.string.scanner_ask_unpaid_confirm else R.string.scanner_ask_received))
            }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.scanner_action_cancel)) } },
    )
}
