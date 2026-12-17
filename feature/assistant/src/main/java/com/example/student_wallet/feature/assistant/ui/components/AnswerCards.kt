package com.example.student_wallet.feature.assistant.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
    onOpenDraft: (Transaction) -> Unit,
    onStartExpense: (String?) -> Unit,
    modifier: Modifier = Modifier,
    draftActionModifier: Modifier = Modifier,
    messageId: String = "",
    busy: Boolean = false,
    motion: Boolean = true,
    send: (com.example.student_wallet.feature.assistant.ui.AssistantUiIntent) -> Unit = {},
) {
    CardSurface(modifier) {
        when (card) {
            is AnswerCard.Evidence -> EvidenceCard(card, currency)
            is AnswerCard.Batch -> BatchCard(messageId, card.rows, currency, busy, motion, draftActionModifier, send)
            is AnswerCard.Analysis -> AnalysisCard(card, currency)
            is AnswerCard.Plan -> PlanCard(messageId, card.preview, currency, busy, send)
            is AnswerCard.Choices -> card.options.forEach { choice ->
                OutlinedButton(onClick = { send(com.example.student_wallet.feature.assistant.ui.AssistantUiIntent.SuggestionClicked(choice)) }) {
                    Text(choice)
                }
            }
            is AnswerCard.Summary -> SummaryCard(card, currency)
            is AnswerCard.RecordFirstExpense -> FilledTonalButton(
                onClick = { onStartExpense(card.categoryName) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Text("Ghi khoản đầu tiên", modifier = Modifier.padding(start = 6.dp))
            }
            is AnswerCard.CategoryBreakdown -> CategoryBreakdownCard(card, currency)
            is AnswerCard.TransactionList -> TransactionListCard(card, currency, onOpenDraft)
            is AnswerCard.Comparison -> ComparisonCard(card, currency)
            is AnswerCard.DraftTransaction -> DraftCard(card.draft, currency, draftActionModifier) { onOpenDraft(card.draft) }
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
    MoneyText(
        amount = card.amount,
        currency = currency,
        style = MaterialTheme.typography.headlineMedium,
    )
    Text(card.category, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.titleMedium)
    Text(
        "${card.period} · ${card.transactionCount} giao dịch",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 3.dp),
    )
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
private fun TransactionListCard(card: AnswerCard.TransactionList, currency: CurrencyOption, open: (Transaction) -> Unit) {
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
        if (tx.id > 0) TextButton(onClick = { open(tx) }) { Text("Mở giao dịch") }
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
private fun DraftCard(draft: Transaction, currency: CurrencyOption, modifier: Modifier, onOpen: () -> Unit) {
    val isSaved = draft.id > 0
    val kind = if (draft.type == TransactionType.INCOME) "Khoản thu" else "Khoản chi"
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (isSaved) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(17.dp))
                CardTitle("Đã ghi vào sổ")
            }
        } else {
            CardTitle("$kind chờ xác nhận")
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            if (draft.amount > 0) {
                MoneyText(draft.amount, currency = currency, style = MaterialTheme.typography.headlineSmall)
            } else {
                Text("Chưa nhập số tiền", style = MaterialTheme.typography.titleMedium)
            }
            Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            ) {
                Text(
                    draft.categoryName.ifBlank { "Chưa chọn danh mục" },
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
        if (draft.note.isNotBlank()) Text(draft.note, style = MaterialTheme.typography.bodyMedium)
        Text("${formatDate(draft.timestampEpochMillis)} · ${paymentLabel(draft.paymentMethod)}",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (isSaved) {
            OutlinedButton(onClick = onOpen, modifier = modifier.fillMaxWidth()) {
                Text("Mở giao dịch")
            }
        } else {
            Button(onClick = onOpen, modifier = modifier.fillMaxWidth()) {
                Icon(Icons.Filled.EditNote, contentDescription = null, modifier = Modifier.size(18.dp))
                Text("Kiểm tra & lưu", modifier = Modifier.padding(start = 6.dp))
            }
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
