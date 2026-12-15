package com.example.student_wallet.feature.assistant.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.ui.components.MoneyText
import com.example.student_wallet.core.ui.components.TransactionRow
import com.example.student_wallet.core.ui.theme.financeColors
import com.example.student_wallet.feature.assistant.domain.answer.AnswerCard
import com.example.student_wallet.feature.assistant.domain.answer.CategoryShare
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun AnswerCardView(
    card: AnswerCard,
    currency: CurrencyOption,
    isDraftSaved: Boolean,
    onOpenDraft: (Transaction) -> Unit,
    modifier: Modifier = Modifier,
) {
    CardSurface(modifier) {
        when (card) {
            is AnswerCard.Summary -> SummaryCard(card, currency)
            is AnswerCard.CategoryBreakdown -> CategoryBreakdownCard(card, currency)
            is AnswerCard.TransactionList -> TransactionListCard(card, currency)
            is AnswerCard.Comparison -> ComparisonCard(card, currency)
            is AnswerCard.DraftTransaction -> DraftCard(card.draft, currency, isDraftSaved) { onOpenDraft(card.draft) }
        }
    }
}

@Composable
private fun CardSurface(modifier: Modifier, content: @Composable () -> Unit) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        shadowElevation = 1.dp,
    ) {
        Column(modifier = Modifier.padding(14.dp)) { content() }
    }
}

@Composable
private fun CardTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun SummaryCard(card: AnswerCard.Summary, currency: CurrencyOption) {
    CardTitle(card.title)
    MoneyText(
        amount = card.amount,
        currency = currency,
        style = MaterialTheme.typography.headlineSmall,
        modifier = Modifier.padding(top = 4.dp),
    )
    card.subtitle?.let {
        Text(
            text = it,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

@Composable
private fun CategoryBreakdownCard(card: AnswerCard.CategoryBreakdown, currency: CurrencyOption) {
    CardTitle(card.title)
    if (card.items.isEmpty()) {
        Text(
            text = "Chưa có dữ liệu.",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(top = 6.dp),
        )
        return
    }
    Column(
        modifier = Modifier.padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        card.items.forEach { CategoryShareRow(it, currency) }
    }
}

@Composable
private fun CategoryShareRow(item: CategoryShare, currency: CurrencyOption) {
    val ratio = item.ratio.coerceIn(0f, 1f)
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text = item.emoji, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = item.name,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp),
            )
            Text(
                text = MoneyFormatter.format(item.amount, currency),
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            )
            Text(
                text = "${(ratio * 100).roundToInt()}%",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
        Box(
            modifier = Modifier
                .padding(top = 4.dp)
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(ratio)
                    .clip(RoundedCornerShape(4.dp))
                    .background(MaterialTheme.colorScheme.primary),
            )
        }
    }
}

@Composable
private fun TransactionListCard(card: AnswerCard.TransactionList, currency: CurrencyOption) {
    CardTitle(card.title)
    if (card.items.isEmpty()) {
        Text(
            text = "Chưa có giao dịch nào.",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(top = 6.dp),
        )
        return
    }
    card.items.forEachIndexed { index, tx ->
        TransactionRow(
            emoji = tx.categoryEmoji,
            title = tx.note.ifBlank { tx.categoryName },
            subtitle = "${tx.categoryName} · ${formatDate(tx.timestampEpochMillis)}",
            amount = tx.amount,
            isIncome = tx.type == TransactionType.INCOME,
            currency = currency,
        )
        if (index < card.items.lastIndex) {
            HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
        }
    }
}

@Composable
private fun ComparisonCard(card: AnswerCard.Comparison, currency: CurrencyOption) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        ComparisonValue(card.currentLabel, card.currentAmount, currency, Modifier.weight(1f))
        ComparisonValue(card.previousLabel, card.previousAmount, currency, Modifier.weight(1f))
    }
    val delta = card.deltaPercent
    val increased = card.currentAmount > card.previousAmount
    val (label, color) = when {
        delta == null -> "Chưa có dữ liệu kỳ trước" to MaterialTheme.colorScheme.onSurfaceVariant
        card.currentAmount == card.previousAmount -> "Không đổi" to MaterialTheme.colorScheme.onSurfaceVariant
        increased -> "Tăng ${formatPercent(delta)}" to MaterialTheme.financeColors.expense
        else -> "Giảm ${formatPercent(delta)}" to MaterialTheme.financeColors.income
    }
    Surface(
        shape = RoundedCornerShape(50),
        color = color.copy(alpha = 0.12f),
        contentColor = color,
        modifier = Modifier.padding(top = 10.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (delta != null && card.currentAmount != card.previousAmount) {
                Icon(
                    imageVector = if (increased) Icons.AutoMirrored.Filled.TrendingUp else Icons.AutoMirrored.Filled.TrendingDown,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
            }
            Text(text = label, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold))
        }
    }
}

@Composable
private fun ComparisonValue(label: String, amount: Long, currency: CurrencyOption, modifier: Modifier) {
    Column(modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        MoneyText(
            amount = amount,
            currency = currency,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

@Composable
private fun DraftCard(draft: Transaction, currency: CurrencyOption, isSaved: Boolean, onOpen: () -> Unit) {
    val kind = if (draft.type == TransactionType.INCOME) "Khoản thu" else "Khoản chi"
    CardTitle(if (isSaved) "$kind đã lưu" else "$kind chờ xác nhận")
    TransactionRow(
        emoji = draft.categoryEmoji.ifBlank { "🧾" },
        title = draft.note.ifBlank { draft.categoryName.ifBlank { "Giao dịch mới" } },
        subtitle = "${draft.categoryName.ifBlank { "Chưa chọn danh mục" }} · ${paymentLabel(draft.paymentMethod)}",
        amount = draft.amount,
        isIncome = draft.type == TransactionType.INCOME,
        currency = currency,
    )
    if (isSaved) {
        OutlinedButton(onClick = {}, enabled = false, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
            Text("Đã lưu", modifier = Modifier.padding(start = 6.dp))
        }
    } else {
        FilledTonalButton(onClick = onOpen, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Filled.EditNote, contentDescription = null, modifier = Modifier.size(18.dp))
            Text("Xem & lưu", modifier = Modifier.padding(start = 6.dp))
        }
    }
}

internal fun paymentLabel(method: PaymentMethod): String = when (method) {
    PaymentMethod.CASH -> "Tiền mặt"
    PaymentMethod.BANK_TRANSFER -> "Chuyển khoản"
    PaymentMethod.MOMO -> "MoMo"
    PaymentMethod.OTHER -> "Khác"
}

private val DATE_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")
private val ZONE: ZoneId = ZoneId.of("Asia/Ho_Chi_Minh")

internal fun formatDate(epochMillis: Long): String =
    Instant.ofEpochMilli(epochMillis).atZone(ZONE).format(DATE_FORMATTER)

private fun formatPercent(value: Double): String {
    val rounded = (abs(value) * 10).roundToInt() / 10.0
    val text = if (rounded % 1.0 == 0.0) rounded.toInt().toString() else rounded.toString().replace('.', ',')
    return "$text%"
}
