package com.example.student_wallet.feature.transaction.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.ui.motion.AnimatedEntrance
import com.example.student_wallet.feature.transaction.R
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TransactionDetails(
    transaction: Transaction,
    currency: CurrencyOption,
    busy: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.background,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            SheetHeading(stringResource(R.string.transaction_details), !busy, onDismiss)
            LedgerHero {
                CategoryBadge(transaction.categoryEmoji, onHero = true)
                Text(transaction.note.ifBlank { transaction.categoryName }, style = MaterialTheme.typography.titleMedium)
                Text(MoneyFormatter.formatSigned(transaction.amount, transaction.type == TransactionType.INCOME, currency),
                    style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.ExtraBold)
            }
            AnimatedEntrance(index = 1) {
                LedgerPanel {
                    DetailRow(Icons.Outlined.ShoppingBag, stringResource(R.string.transaction_category), transaction.categoryName)
                    HorizontalDivider()
                    val date = Instant.ofEpochMilli(transaction.timestampEpochMillis).atZone(ZoneId.systemDefault())
                    DetailRow(Icons.Outlined.CalendarToday, stringResource(R.string.transaction_time),
                        date.format(DateTimeFormatter.ofPattern("dd/MM/yyyy · HH:mm")))
                    HorizontalDivider()
                    DetailRow(Icons.Outlined.AccountBalanceWallet, stringResource(R.string.transaction_payment),
                        transaction.paymentMethod.label())
                    if (transaction.receiptImagePath != null) {
                        HorizontalDivider()
                        Text(stringResource(R.string.transaction_receipt_attached), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            FilledTonalButton(onClick = onEdit, enabled = !busy, shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)) {
                Icon(Icons.Outlined.Edit, null, Modifier.size(19.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.transaction_edit))
            }
            TextButton(onClick = onDelete, enabled = !busy, modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                Icon(Icons.Outlined.DeleteOutline, null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.transaction_delete))
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun DetailRow(icon: ImageVector, label: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(value, Modifier.weight(1.5f), textAlign = TextAlign.End, style = MaterialTheme.typography.titleSmall)
    }
}
