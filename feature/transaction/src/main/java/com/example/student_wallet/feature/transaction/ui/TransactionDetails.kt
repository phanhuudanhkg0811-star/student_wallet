package com.example.student_wallet.feature.transaction.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.ui.locale.localizedCategoryName
import com.example.student_wallet.core.ui.motion.AnimatedEntrance
import com.example.student_wallet.feature.transaction.R
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
internal fun TransactionDetails(
    transaction: Transaction,
    currency: CurrencyOption,
    busy: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
    onCreateSimilar: () -> Unit,
    originY: Float = .5f,
    categoryColorHex: Long? = null,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val reveal = remember(transaction.id) { Animatable(0f) }
        LaunchedEffect(reveal) { reveal.animateTo(1f, tween(320)) }
        Column(
            Modifier.fillMaxSize().graphicsLayer {
                transformOrigin = TransformOrigin(.18f, originY)
                scaleX = .84f + .16f * reveal.value
                scaleY = .65f + .35f * reveal.value
                alpha = reveal.value
            }.background(MaterialTheme.colorScheme.background)
                .verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            val categoryDisplay = localizedCategoryName(transaction.categoryName)
            SheetHeading(stringResource(R.string.transaction_details), !busy, onDismiss)
            LedgerHero {
                Row(
                    Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CategoryBadge(transaction.categoryEmoji, onHero = true, colorHex = categoryColorHex)
                    Spacer(Modifier.weight(1f))
                    Text(
                        transaction.type.label(),
                        Modifier.background(if (transaction.type == TransactionType.INCOME) LedgerColors.Mint else LedgerColors.Apricot, CircleShape)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        color = LedgerColors.Ink, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
                    )
                }
                Text(transaction.note.ifBlank { categoryDisplay }, style = MaterialTheme.typography.titleMedium)
                Text(MoneyFormatter.formatSigned(transaction.amount, transaction.type == TransactionType.INCOME, currency),
                    modifier = Modifier.horizontalScroll(rememberScrollState()), maxLines = 1,
                    style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.ExtraBold,
                    color = if (transaction.type == TransactionType.INCOME) LedgerColors.Mint else LedgerColors.Apricot)
            }
            AnimatedEntrance(index = 1) {
                LedgerPanel {
                    LocalWallets.current.find { it.id == transaction.walletId }?.let {
                        DetailRow(Icons.Outlined.AccountBalanceWallet, stringResource(R.string.transaction_wallet), it.label())
                        HorizontalDivider()
                    }
                    DetailRow(Icons.Outlined.ShoppingBag, stringResource(R.string.transaction_category), categoryDisplay)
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
            if (transaction.isWalletFee) {
                Text(stringResource(R.string.transaction_wallet_fee_help))
                return@Column
            }
            Button(onClick = onEdit, enabled = !busy, shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)) {
                Icon(Icons.Outlined.Edit, null, Modifier.size(19.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.transaction_edit))
            }
            FilledTonalButton(onClick = onCreateSimilar, enabled = !busy, shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)) {
                Icon(Icons.Outlined.ContentCopy, null, Modifier.size(19.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.transaction_create_similar))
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
        Icon(icon, null, Modifier.size(32.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape)
            .padding(6.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Text(value, Modifier.weight(1.5f), textAlign = TextAlign.End, style = MaterialTheme.typography.titleSmall)
    }
}
