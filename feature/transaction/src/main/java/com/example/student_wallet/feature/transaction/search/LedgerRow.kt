package com.example.student_wallet.feature.transaction.search

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.ui.locale.localizedCategoryName
import com.example.student_wallet.feature.transaction.R
import com.example.student_wallet.feature.transaction.ui.CategoryBadge
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val timeFormat = DateTimeFormatter.ofPattern("HH:mm")

@Composable
internal fun LedgerRow(
    row: Transaction,
    currency: CurrencyOption,
    tokens: List<String>,
    first: Boolean,
    last: Boolean,
    modifier: Modifier = Modifier,
    categoryColorHex: Long? = null,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val marker = SpanStyle(color = colors.onTertiaryContainer, background = colors.tertiaryContainer)
    fun highlighted(text: String) = buildAnnotatedString {
        append(text)
        if (tokens.isNotEmpty()) SearchWords.matches(text, tokens).forEach { addStyle(marker, it.first, it.last + 1) }
    }
    val top = if (first) 14.dp else 0.dp
    val bottom = if (last) 14.dp else 0.dp
    val shape = RoundedCornerShape(top, top, bottom, bottom)
    val income = row.type == TransactionType.INCOME
    val amount = remember(row.amount, income, currency) { MoneyFormatter.formatSigned(row.amount, income, currency) }
    val ink = if (income) colors.primary else colors.onSurface
    val time = timeFormat.format(Instant.ofEpochMilli(row.timestampEpochMillis).atZone(ZoneId.systemDefault()))
    val largeFont = LocalDensity.current.fontScale > 1.25f
    val stacked = largeFont || amount.length > 13
    Row(
        modifier.fillMaxWidth().clip(shape).background(colors.outlineVariant)
            .padding(horizontal = 1.dp).padding(top = if (first) 1.dp else 0.dp, bottom = if (last) 1.dp else 0.dp)
            .clip(shape).background(colors.surface)
            .drawBehind {
                if (!first) drawLine(colors.outlineVariant, Offset(58.dp.toPx(), 0f), Offset(size.width, 0f), 1.dp.toPx())
            }
            .clickable(onClickLabel = stringResource(R.string.transaction_details), onClick = onClick)
            .padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CategoryBadge(row.categoryEmoji, colorHex = categoryColorHex)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            val categoryDisplay = localizedCategoryName(row.categoryName)
            val title = row.note.ifBlank { categoryDisplay }
            Text(remember(title, tokens, marker) { highlighted(title) }, style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold)
            Text(remember(categoryDisplay, time, tokens, marker) {
                buildAnnotatedString {
                    append(highlighted(categoryDisplay))
                    append(" · $time")
                }
            }, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            if (stacked) Text(amount, color = ink, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        }
        if (!stacked) Text(amount, color = ink, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
    }
}
