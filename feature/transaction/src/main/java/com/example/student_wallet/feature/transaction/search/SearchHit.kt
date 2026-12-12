package com.example.student_wallet.feature.transaction.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.ui.components.MoneyText
import com.example.student_wallet.feature.transaction.R
import com.example.student_wallet.feature.transaction.ui.label

@Composable
internal fun SearchHit(row: Transaction, currency: CurrencyOption, tokens: List<String>, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val marker = SpanStyle(color = colors.onTertiaryContainer, background = colors.tertiaryContainer)
    fun highlighted(text: String) = buildAnnotatedString {
        append(text)
        SearchWords.matches(text, tokens).forEach { addStyle(marker, it.first, it.last + 1) }
    }
    Row(
        Modifier.fillMaxWidth().clickable(onClickLabel = stringResource(R.string.transaction_details), onClick = onClick)
            .padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(row.categoryEmoji, style = MaterialTheme.typography.titleLarge)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (row.note.isNotBlank()) {
                Text(remember(row.note, tokens, marker) { highlighted(row.note) }, style = MaterialTheme.typography.bodyMedium)
            }
            val method = row.paymentMethod.label()
            Text(remember(row.categoryName, method, tokens, marker) {
                buildAnnotatedString {
                    append(highlighted(row.categoryName))
                    append(" · $method")
                }
            }, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            MoneyText(row.amount, currency = currency, isIncome = row.type == TransactionType.INCOME,
                style = MaterialTheme.typography.titleSmall)
        }
    }
}
