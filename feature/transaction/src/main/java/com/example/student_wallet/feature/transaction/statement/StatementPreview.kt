package com.example.student_wallet.feature.transaction.statement

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.ui.locale.localizedCategoryName
import com.example.student_wallet.core.ui.theme.financeColors
import com.example.student_wallet.feature.transaction.R
import com.example.student_wallet.feature.transaction.ui.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal const val PAGE_SIZE = 5

internal enum class PreviewFilter(val title: Int) {
    ALL(R.string.transaction_all),
    DUPLICATES(R.string.transaction_import_suspects),
    ERRORS(R.string.transaction_import_errors),
}

@Composable
internal fun ImportTotals(
    rows: List<PreviewRow>, overrides: Set<Int>, currency: CurrencyOption, enabled: Boolean, pick: () -> Unit,
) {
    val (income, expense) = remember(rows, overrides) {
        var credit = 0L
        var debit = 0L
        for (row in rows) {
            val tx = row.transaction ?: continue
            if (row.issue != null && row.number !in overrides) continue
            if (tx.type == TransactionType.INCOME) credit += tx.amount else debit += tx.amount
        }
        credit to debit
    }
    LedgerHero {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.transaction_import_totals),
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.transaction_import_file_rows, rows.size),
                    style = MaterialTheme.typography.bodySmall)
            }
            FilledTonalButton(onClick = pick, enabled = enabled, contentPadding = PaddingValues(horizontal = 12.dp)) {
                Text(stringResource(R.string.transaction_import_replace))
            }
        }
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (isIncome in listOf(true, false)) {
                val tint = if (isIncome) LedgerColors.Mint else LedgerColors.Apricot
                Column {
                    Text(stringResource(if (isIncome) R.string.transaction_income else R.string.transaction_expense),
                        style = MaterialTheme.typography.labelLarge)
                    val total = if (isIncome) income else expense
                    Text(MoneyFormatter.format(total, currency), Modifier.horizontalScroll(rememberScrollState()),
                        maxLines = 1, color = tint, style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold)
                }
            }
        }
    }
}

@Composable
internal fun PreviewPager(page: Int, pages: Int, onPage: (Int) -> Unit) {
    var jump by remember(pages) { mutableStateOf(false) }
    if (jump) {
        var input by remember { mutableStateOf("") }
        val target = input.toIntOrNull() ?: 0
        val confirm = {
            if (target in 1..pages) {
                jump = false
                onPage(target - 1)
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(input, { input = it.filter(Char::isDigit).take(pages.toString().length) },
                modifier = Modifier.weight(1f),
                label = { Text(stringResource(R.string.transaction_import_range, pages)) },
                isError = input.isNotEmpty() && target !in 1..pages, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { confirm() }))
            TextButton(enabled = target in 1..pages, onClick = confirm) { Text(stringResource(R.string.transaction_confirm)) }
            IconButton(onClick = { jump = false }) {
                Icon(Icons.Outlined.Close, stringResource(R.string.transaction_cancel))
            }
        }
        return
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween) {
        IconButton(onClick = { onPage(page - 1) }, enabled = page > 0) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(R.string.transaction_import_prev))
        }
        TextButton(onClick = { jump = true }, modifier = Modifier.weight(1f)) {
            Text(stringResource(R.string.transaction_import_page, page + 1, pages))
            Icon(Icons.Outlined.ExpandMore, null)
        }
        IconButton(onClick = { onPage(page + 1) }, enabled = page + 1 < pages) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.transaction_import_next))
        }
    }
}

private val dateFormat = DateTimeFormatter.ofPattern("dd/MM/yyyy")
private val timeFormat = DateTimeFormatter.ofPattern("HH:mm:ss")

@Composable
internal fun StatementRow(
    row: PreviewRow,
    currency: CurrencyOption,
    zone: ZoneId,
    kept: Boolean,
    enabled: Boolean,
    categories: List<Category>,
    toggle: (Int) -> Unit,
    chooseCategory: (Int, Long) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val tx = row.transaction
    val issue = row.issue
    val duplicate = issue == Issue.DUPLICATE
    val tint = when {
        issue == null -> colors.onSurfaceVariant
        kept -> colors.primary
        !duplicate -> colors.error
        colors.surface.luminance() < .5f -> LedgerColors.Apricot
        else -> MaterialTheme.financeColors.budgetWarn
    }
    var expanded by remember(row) { mutableStateOf(false) }
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (issue == null) colors.surface else tint.copy(alpha = .06f),
        border = BorderStroke(1.dp, if (issue == null) MaterialTheme.financeColors.cardBorder else tint.copy(alpha = .35f)),
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.transaction_import_row, row.number),
                    style = MaterialTheme.typography.labelMedium, color = tint)
                if (tx != null) {
                    Text(Instant.ofEpochMilli(tx.timestampEpochMillis).atZone(zone).format(dateFormat),
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
            }
            if (tx != null) {
                val categoryDisplay = localizedCategoryName(tx.categoryName)
                val income = tx.type == TransactionType.INCOME
                val amount = MoneyFormatter.formatSigned(tx.amount, income, currency)
                val tone = if (income) colors.primary else MaterialTheme.financeColors.expense
                Column(Modifier.fillMaxWidth().clickable { expanded = !expanded }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(tx.note.ifBlank { categoryDisplay }, Modifier.weight(1f),
                            maxLines = if (expanded) Int.MAX_VALUE else 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            stringResource(R.string.transaction_import_details), tint = colors.onSurfaceVariant)
                    }
                    Text(amount, Modifier.horizontalScroll(rememberScrollState()), maxLines = 1,
                        style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold, color = tone)
                    if (tx.note.isNotBlank()) {
                        Text("${tx.categoryEmoji} $categoryDisplay",
                            maxLines = if (expanded) Int.MAX_VALUE else 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                    if (expanded) {
                        val time = Instant.ofEpochMilli(tx.timestampEpochMillis).atZone(zone).format(timeFormat)
                        Text("$time · ${tx.paymentMethod.label()}", style = MaterialTheme.typography.bodyMedium)
                    }
                }
                var categoryMenu by remember(row.number) { mutableStateOf(false) }
                val categoryLabel = stringResource(R.string.transaction_import_category_selector, categoryDisplay)
                Box {
                    TextButton(
                        onClick = { categoryMenu = true },
                        enabled = enabled,
                        modifier = Modifier.semantics { contentDescription = categoryLabel },
                    ) { Text(stringResource(R.string.transaction_import_category, tx.categoryEmoji, categoryDisplay)) }
                    DropdownMenu(expanded = categoryMenu, onDismissRequest = { categoryMenu = false }) {
                        categories.filter { it.type == tx.type }.forEach { category ->
                            DropdownMenuItem(
                                text = { Text("${category.emoji} ${localizedCategoryName(category.name)}") },
                                onClick = {
                                    categoryMenu = false
                                    chooseCategory(row.number, category.id)
                                },
                            )
                        }
                    }
                }
                if (tx.timestampEpochMillis > System.currentTimeMillis()) {
                    Text(stringResource(R.string.transaction_future), color = colors.tertiary,
                        style = MaterialTheme.typography.bodySmall)
                }
            }
            if (issue != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(when {
                        kept -> Icons.Outlined.CheckCircle
                        duplicate -> Icons.Outlined.ContentCopy
                        else -> Icons.Outlined.ErrorOutline
                    }, null, Modifier.size(18.dp), tint = tint)
                    Text(stringResource(when (issue) {
                        Issue.NOTE -> R.string.transaction_import_long_note
                        Issue.DATE -> R.string.transaction_import_bad_date
                        Issue.AMOUNT -> R.string.transaction_amount_out_of_range
                        Issue.CATEGORY -> R.string.transaction_category_required
                        Issue.DUPLICATE -> if (row.transfer) R.string.plan_possible_transfer else R.string.transaction_import_duplicate
                    }), Modifier.weight(1f), color = tint, style = MaterialTheme.typography.labelLarge)
                }
                if (duplicate) {
                    FilterChip(selected = kept, enabled = enabled, onClick = { toggle(row.number) },
                        leadingIcon = if (kept) ({ Icon(Icons.Outlined.Check, null, Modifier.size(18.dp)) }) else null,
                        label = { Text(stringResource(R.string.transaction_import_keep)) })
                }
            }
        }
    }
}
