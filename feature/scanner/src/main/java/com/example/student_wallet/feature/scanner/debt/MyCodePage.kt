package com.example.student_wallet.feature.scanner.debt

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.student_wallet.feature.scanner.R
import com.example.student_wallet.feature.scanner.common.form.AmountTransformation
import com.example.student_wallet.feature.scanner.common.form.TransactionDrafts
import com.example.student_wallet.feature.scanner.common.ui.ScannerAction
import kotlinx.coroutines.launch

@Composable
internal fun MoneyField(value: String, label: String, wrong: Boolean, onChange: (String) -> Unit) {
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
