package com.example.student_wallet.feature.transaction.search

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.ui.theme.financeColors
import com.example.student_wallet.feature.transaction.R
import com.example.student_wallet.feature.transaction.ui.MoneyText

internal fun List<String>.withQuery(text: String): List<String> {
    val term = text.trim().take(120)
    return if (term.isBlank()) this else (listOf(term) + filterNot { it.equals(term, ignoreCase = true) }).take(6)
}

@Composable
internal fun DayMarker(label: String, entries: List<Transaction>, currency: CurrencyOption) {
    val net = remember(entries) {
        entries.sumOf { if (it.type == TransactionType.INCOME) it.amount else -it.amount }
    }
    val amount = if (net == 0L) MoneyFormatter.format(net, currency)
        else MoneyFormatter.formatSigned(net, net > 0, currency)
    val caption = stringResource(R.string.transaction_day_change)
    val color = when {
        net == 0L -> MaterialTheme.colorScheme.onSurfaceVariant
        net > 0 -> MaterialTheme.financeColors.income
        else -> MaterialTheme.financeColors.expense
    }
    Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp)
        .clearAndSetSemantics { heading(); contentDescription = "$label, $caption $amount" },
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(9.dp).background(color, CircleShape))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
        Box(Modifier.weight(1f, fill = false)) {
            MoneyText(amount, color = color, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
internal fun SwipeActions(
    modifier: Modifier, enabled: Boolean, edit: () -> Unit, requestDelete: () -> Unit,
    content: @Composable () -> Unit,
) {
    if (!enabled) {
        Box(modifier) { content() }
        return
    }
    val swipe = rememberSwipeToDismissBoxState()
    val editLabel = stringResource(R.string.transaction_edit)
    val deleteLabel = stringResource(R.string.transaction_delete)
    val scope = rememberCoroutineScope()
    SwipeToDismissBox(
        state = swipe, modifier = modifier.semantics {
            customActions = listOf(
                CustomAccessibilityAction(editLabel) { edit(); true },
                CustomAccessibilityAction(deleteLabel) { requestDelete(); true },
            )
        },
        backgroundContent = {
            val remove = swipe.dismissDirection == SwipeToDismissBoxValue.EndToStart
            val colors = MaterialTheme.colorScheme
            Row(Modifier.fillMaxSize().clip(MaterialTheme.shapes.medium)
                .background(if (remove) colors.errorContainer else colors.primaryContainer)
                .padding(horizontal = 16.dp).clearAndSetSemantics {},
                horizontalArrangement = if (remove) Arrangement.End else Arrangement.Start,
                verticalAlignment = Alignment.CenterVertically) {
                Icon(if (remove) Icons.Outlined.Delete else Icons.Outlined.Edit, null,
                    tint = if (remove) colors.onErrorContainer else colors.onPrimaryContainer)
            }
        },
        onDismiss = { direction ->
            scope.launch { swipe.reset() }
            if (direction == SwipeToDismissBoxValue.StartToEnd) edit()
            else if (direction == SwipeToDismissBoxValue.EndToStart) requestDelete()
        },
    ) { content() }
}
