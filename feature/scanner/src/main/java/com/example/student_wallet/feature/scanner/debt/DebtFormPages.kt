package com.example.student_wallet.feature.scanner.debt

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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.payment.VietQrBuilder
import com.example.student_wallet.core.domain.payment.VietnamBank
import com.example.student_wallet.core.domain.payment.VietnamBanks

@Composable
internal fun AccountFormPage(
    form: AccountForm,
    error: AccountError?,
    isSaving: Boolean,
    onIntent: (DebtIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showBanks by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        OutlinedButton(onClick = { showBanks = true }, modifier = Modifier.fillMaxWidth()) {
            val bank = form.bankBin?.let(VietnamBanks::findByBin)
            Text(bank?.let { "Ngân hàng: ${it.shortName}" } ?: "Chọn ngân hàng")
        }

        OutlinedTextField(
            value = form.accountNumber,
            onValueChange = {
                onIntent(
                    DebtIntent.ChangeAccountForm(
                        form.copy(accountNumber = DebtForms.sanitizeAccountNumber(it)),
                    ),
                )
            },
            label = { Text("Số tài khoản") },
            isError = error == AccountError.INVALID_ACCOUNT_NUMBER,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        OutlinedTextField(
            value = form.holderName,
            onValueChange = {
                onIntent(
                    DebtIntent.ChangeAccountForm(
                        form.copy(holderName = it.take(DebtForms.MAX_NAME_INPUT_LENGTH)),
                    ),
                )
            },
            label = { Text("Tên chủ tài khoản") },
            supportingText = {
                val qrName = DebtForms.qrName(form.holderName)
                if (qrName.isNotEmpty()) Text("Trong mã QR: $qrName")
            },
            isError = error == AccountError.MISSING_HOLDER_NAME,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        Text(
            text = "Các yêu cầu đã tạo vẫn giữ thông tin tài khoản tại thời điểm tạo.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        error?.let { Text(it.message, color = MaterialTheme.colorScheme.error) }

        Button(
            onClick = { onIntent(DebtIntent.SaveAccount) },
            enabled = !isSaving,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Lưu tài khoản") }
    }

    if (showBanks) {
        BankPickerDialog(
            onPick = { bank ->
                onIntent(DebtIntent.ChangeAccountForm(form.copy(bankBin = bank.bin)))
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
        confirmButton = { TextButton(onClick = onDismiss) { Text("Đóng") } },
        title = { Text("Chọn ngân hàng") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Tìm ngân hàng") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (banks.isEmpty()) Text("Không tìm thấy ngân hàng.")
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
    form: RequestForm,
    account: ReceivingAccount?,
    error: RequestError?,
    isSaving: Boolean,
    onIntent: (DebtIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        account?.let {
            Text(
                text = "Nhận vào ${it.bankName} · ${it.accountNumber} · ${it.holderName}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        OutlinedTextField(
            value = form.debtorName,
            onValueChange = {
                onIntent(
                    DebtIntent.ChangeRequestForm(
                        form.copy(debtorName = it.take(DebtForms.MAX_NAME_INPUT_LENGTH)),
                    ),
                )
            },
            label = { Text("Tên người nợ") },
            isError = error == RequestError.MISSING_DEBTOR,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        OutlinedTextField(
            value = form.amountText,
            onValueChange = {
                onIntent(
                    DebtIntent.ChangeRequestForm(
                        form.copy(amountText = DebtForms.sanitizeAmountText(it)),
                    ),
                )
            },
            label = { Text("Số tiền (đ)") },
            supportingText = {
                DebtForms.parseAmount(form.amountText)?.let { Text(MoneyFormatter.format(it)) }
            },
            isError = error == RequestError.INVALID_AMOUNT,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        OutlinedTextField(
            value = form.content,
            onValueChange = {
                onIntent(
                    DebtIntent.ChangeRequestForm(
                        form.copy(content = it.take(DebtForms.MAX_CONTENT_INPUT_LENGTH)),
                    ),
                )
            },
            label = { Text("Nội dung chuyển khoản") },
            supportingText = {
                val qrContent = DebtForms.qrContent(form.content)
                Text(
                    when {
                        qrContent.isEmpty() -> "Mã QR sẽ không kèm nội dung chuyển khoản."
                        else -> {
                            val cut = if (DebtForms.isContentShortened(form.content)) {
                                ", đã cắt bớt"
                            } else {
                                ""
                            }
                            "Trong mã QR: $qrContent " +
                                "(${qrContent.length}/${VietQrBuilder.MAX_CONTENT_LENGTH}$cut)"
                        }
                    },
                )
            },
            modifier = Modifier.fillMaxWidth(),
        )

        error?.let { Text(it.message, color = MaterialTheme.colorScheme.error) }

        Button(
            onClick = { onIntent(DebtIntent.CreateRequest) },
            enabled = !isSaving,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Tạo mã VietQR") }
    }
}
