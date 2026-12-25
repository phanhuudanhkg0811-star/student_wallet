package com.example.student_wallet.feature.assistant.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.automirrored.outlined.ListAlt
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.PieChart
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.graphicsLayer
import com.example.student_wallet.feature.assistant.AppDestination
import com.example.student_wallet.feature.assistant.AppPlace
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
import androidx.compose.ui.res.stringResource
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
import com.example.student_wallet.core.ui.locale.localizedCategoryName
import com.example.student_wallet.core.ui.theme.financeColors
import com.example.student_wallet.feature.assistant.R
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
    /** The reply is about advice, so the figures behind it stay folded until asked for. */
    secondary: Boolean = false,
    send: (com.example.student_wallet.feature.assistant.ui.AssistantUiIntent) -> Unit = {},
) {
    if (card is AnswerCard.OpenPlace) {
        PlaceButton(card.destination, modifier) { send(com.example.student_wallet.feature.assistant.ui.AssistantUiIntent.OpenPlace(card.destination)) }
        return
    }
    CardSurface(modifier) {
        when (card) {
            is AnswerCard.OpenPlace -> Unit
            is AnswerCard.Evidence -> EvidenceCard(card, currency)
            is AnswerCard.Batch -> BatchCard(messageId, card.rows, currency, busy, motion, draftActionModifier, send)
            is AnswerCard.Analysis -> AnalysisCard(card, currency, folded = secondary)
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
                Text(
                    stringResource(R.string.assistant_card_record_first_expense),
                    modifier = Modifier.padding(start = 6.dp),
                )
            }
            is AnswerCard.CategoryBreakdown -> CategoryBreakdownCard(card, currency)
            is AnswerCard.TransactionList -> TransactionListCard(card, currency, motion, onOpenDraft)
            is AnswerCard.Comparison -> ComparisonCard(card, currency)
            is AnswerCard.DraftTransaction -> {
                DraftCard(card.draft, currency, motion, draftActionModifier) { onOpenDraft(card.draft) }
                if (card.draft.id == 0L) CancelDraftButton(!busy) { send(com.example.student_wallet.feature.assistant.ui.AssistantUiIntent.CancelDraft(messageId)) }
            }
        }
    }
}

@Composable
private fun PlaceButton(destination: AppDestination, modifier: Modifier, onClick: () -> Unit) {
    val (label, icon) = when (destination.place) {
        AppPlace.SCANNER -> R.string.assistant_place_scanner to Icons.Outlined.DocumentScanner
        AppPlace.RECEIPT_CAPTURE -> R.string.assistant_place_receipt to Icons.Outlined.ReceiptLong
        AppPlace.QR_SCAN -> R.string.assistant_place_qr to Icons.Outlined.QrCodeScanner
        AppPlace.RECEIPT_LIBRARY -> R.string.assistant_place_library to Icons.Outlined.PhotoLibrary
        AppPlace.PAYMENT_REQUEST -> R.string.assistant_place_payment to Icons.Outlined.QrCode2
        AppPlace.BUDGET -> R.string.assistant_place_budget to Icons.Outlined.PieChart
        AppPlace.GROUP -> R.string.assistant_place_group to Icons.Outlined.Groups
        AppPlace.TRANSACTIONS -> R.string.assistant_place_transactions to Icons.AutoMirrored.Outlined.ListAlt
    }
    FilledTonalButton(onClick = onClick, modifier = modifier.heightIn(min = 48.dp)) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Text(stringResource(label), Modifier.padding(start = 6.dp))
    }
}

/** Pops in once per saved entry, also after scrolling away and back. */
@Composable
internal fun SavedTick(id: Long, motion: Boolean) {
    var played by rememberSaveable(id) { mutableStateOf(false) }
    val size = remember(id) { Animatable(if (motion && !played) 0.2f else 1f) }
    LaunchedEffect(id) {
        if (motion && !played) size.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMedium)) else size.snapTo(1f)
        played = true
    }
    Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.size(20.dp).graphicsLayer {
            scaleX = size.value
            scaleY = size.value
        })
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
    val displayCategory = when (card.category) {
        "Tổng chi" -> stringResource(R.string.assistant_summary_total_expense)
        "Tổng thu" -> stringResource(R.string.assistant_summary_total_income)
        else -> localizedCategoryName(card.category)
    }
    Text(displayCategory, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.titleMedium)
    Text(
        stringResource(R.string.assistant_card_summary_period_count, card.period, card.transactionCount),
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
            text = stringResource(R.string.assistant_card_no_data),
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
                text = localizedCategoryName(item.name),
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
private fun TransactionListCard(card: AnswerCard.TransactionList, currency: CurrencyOption, motion: Boolean, open: (Transaction) -> Unit) {
    if (card.title == "Đã ghi vào sổ") {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SavedTick(card.items.firstOrNull()?.id ?: 0, motion)
            CardTitle(stringResource(R.string.assistant_draft_card_saved))
        }
    } else CardTitle(card.title)
    if (card.items.isEmpty()) {
        Text(
            text = stringResource(R.string.assistant_card_no_transactions),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(top = 6.dp),
        )
        return
    }
    card.items.forEachIndexed { index, tx ->
        val displayCategory = localizedCategoryName(tx.categoryName)
        TransactionRow(
            emoji = tx.categoryEmoji,
            title = tx.note.ifBlank { displayCategory },
            subtitle = "$displayCategory · ${formatDate(tx.timestampEpochMillis)}",
            amount = tx.amount,
            isIncome = tx.type == TransactionType.INCOME,
            currency = currency,
        )
        if (tx.id > 0) {
            TextButton(onClick = { open(tx) }) {
                Text(stringResource(R.string.assistant_card_open_transaction))
            }
        }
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
        delta == null -> stringResource(R.string.assistant_card_comparison_no_previous) to MaterialTheme.colorScheme.onSurfaceVariant
        card.currentAmount == card.previousAmount -> stringResource(R.string.assistant_card_comparison_unchanged) to MaterialTheme.colorScheme.onSurfaceVariant
        increased -> stringResource(R.string.assistant_card_comparison_increased, formatPercent(delta)) to MaterialTheme.financeColors.expense
        else -> stringResource(R.string.assistant_card_comparison_decreased, formatPercent(delta)) to MaterialTheme.financeColors.income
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
private fun DraftCard(draft: Transaction, currency: CurrencyOption, motion: Boolean, modifier: Modifier, onOpen: () -> Unit) {
    val isSaved = draft.id > 0
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (isSaved) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SavedTick(draft.id, motion)
                CardTitle(stringResource(R.string.assistant_draft_card_saved))
            }
        } else {
            CardTitle(
                if (draft.type == TransactionType.INCOME) {
                    stringResource(R.string.assistant_draft_card_pending_income)
                } else {
                    stringResource(R.string.assistant_draft_card_pending_expense)
                },
            )
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            if (draft.amount > 0) {
                MoneyText(draft.amount, currency = currency, style = MaterialTheme.typography.headlineSmall)
            } else {
                Text(
                    stringResource(R.string.assistant_draft_card_missing_amount),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            ) {
                Text(
                    if (draft.categoryName.isBlank()) {
                        stringResource(R.string.assistant_draft_card_missing_category)
                    } else {
                        localizedCategoryName(draft.categoryName)
                    },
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
                Text(stringResource(R.string.assistant_card_open_transaction))
            }
        } else {
            Button(onClick = onOpen, modifier = modifier.fillMaxWidth()) {
                Icon(Icons.Filled.EditNote, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(
                    stringResource(R.string.assistant_draft_card_review_and_save),
                    modifier = Modifier.padding(start = 6.dp),
                )
            }
        }
    }
}

@Composable
internal fun paymentLabel(method: PaymentMethod): String = when (method) {
    PaymentMethod.CASH -> stringResource(R.string.assistant_payment_cash)
    PaymentMethod.BANK_TRANSFER -> stringResource(R.string.assistant_payment_bank_transfer)
    PaymentMethod.MOMO -> stringResource(R.string.assistant_payment_momo)
    PaymentMethod.OTHER -> stringResource(R.string.assistant_payment_other)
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
