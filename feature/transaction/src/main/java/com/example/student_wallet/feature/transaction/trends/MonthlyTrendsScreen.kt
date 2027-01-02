package com.example.student_wallet.feature.transaction.trends

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.NorthEast
import androidx.compose.material.icons.outlined.Savings
import androidx.compose.material.icons.outlined.SouthWest
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.ui.locale.LocalAppLocale
import com.example.student_wallet.core.ui.motion.WalletMotion
import com.example.student_wallet.core.ui.theme.financeColors
import com.example.student_wallet.feature.transaction.R
import com.example.student_wallet.feature.transaction.ui.LedgerLoading
import com.example.student_wallet.feature.transaction.ui.LedgerFailure
import com.example.student_wallet.feature.transaction.ui.LedgerAmount
import com.example.student_wallet.feature.transaction.ui.LedgerColors
import com.example.student_wallet.feature.transaction.ui.LedgerHero
import com.example.student_wallet.feature.transaction.ui.LedgerPanel
import com.example.student_wallet.feature.transaction.ui.SheetHeading
import com.example.student_wallet.feature.transaction.ui.WalletFilter
import java.math.BigDecimal
import java.text.NumberFormat
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun MonthlyTrendsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MonthlyTrendsViewModel = koinViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var tab by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableIntStateOf(0) }
    val walletId by viewModel.walletId.collectAsStateWithLifecycle()
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            SheetHeading(stringResource(when (tab) {
                1 -> R.string.plan_compare
                2 -> R.string.plan_forecast
                else -> R.string.transaction_trends_title
            }), onBack = onBack)
        }
        item { WalletFilter(walletId) { viewModel.walletId.value = it } }
        item {
            com.example.student_wallet.feature.transaction.ui.LedgerSegments(listOf(stringResource(R.string.plan_month),
                stringResource(R.string.plan_compare), stringResource(R.string.plan_future)), tab) { tab = it }
        }
        if (tab != 0) item { PlanningPanel(walletId, state.currency, tab) }
        else when {
            state.isLoading -> item { LedgerLoading() }
            state.loadFailed -> item { LedgerFailure(viewModel::retry) }
            else -> state.comparison?.let { comparison ->
                item {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = viewModel::previousMonth, enabled = state.canGoBack) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(R.string.transaction_trends_previous))
                        }
                        AnimatedContent(comparison.month, Modifier.weight(1f),
                            transitionSpec = { WalletMotion.rollingNumberTransition() }, label = "month") { month ->
                            Text(month.label(), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleLarge)
                        }
                        IconButton(onClick = viewModel::nextMonth, enabled = state.canGoForward) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.transaction_trends_next))
                        }
                    }
                    if (comparison.month != state.currentMonth) {
                        TextButton(onClick = viewModel::currentMonth) { Text(stringResource(R.string.transaction_trends_current_month)) }
                    }
                }
                item { ExpenseChart(state.bars, comparison, state.currency, viewModel::selectBar) }
                item { MonthlySummary(comparison, state.currency) }
                if (comparison.current.count > 0 || comparison.previous.count > 0) {
                    item { MonthlyBreakdown(comparison, state.currency, state.currentMonth) }
                }
            }
        }
    }
}

@Composable
internal fun MonthlySummary(comparison: MonthlyComparison, currency: CurrencyOption) {
    val totals = comparison.current
    if (totals.count == 0) {
        Text(stringResource(R.string.transaction_trends_empty), style = MaterialTheme.typography.bodyLarge)
        return
    }
    val rate = totals.savingsRate
    val previousRate = comparison.previous.savingsRate
    val accent = if (totals.net < 0) LedgerColors.Apricot else LedgerColors.Mint
    LedgerHero {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Outlined.AutoAwesome, null, Modifier.size(18.dp), tint = accent)
                Text(stringResource(when {
                    totals.net < 0 -> R.string.transaction_trends_deficit
                    totals.net > 0 -> R.string.transaction_trends_surplus
                    else -> R.string.transaction_trends_balanced
                }), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            Text(stringResource(R.string.transaction_trends_record_count, totals.count),
                Modifier.background(Color.White.copy(alpha = .12f), CircleShape)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                style = MaterialTheme.typography.labelMedium)
        }
        AnimatedContent(MoneyFormatter.format(totals.net, currency),
            transitionSpec = { WalletMotion.rollingNumberTransition() }, label = "net") {
            Text(it, Modifier.horizontalScroll(rememberScrollState()), maxLines = 1, color = accent,
                style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold)
        }
        HorizontalDivider(Modifier.padding(vertical = 6.dp), color = Color.White.copy(alpha = .22f))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.transaction_trends_savings_rate), style = MaterialTheme.typography.labelLarge)
                if (rate != null) {
                    Text(stringResource(R.string.transaction_trends_percent, rate.label()),
                        Modifier.horizontalScroll(rememberScrollState()), maxLines = 1, color = accent,
                        style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                } else {
                    Text(stringResource(R.string.transaction_trends_no_income), style = MaterialTheme.typography.bodyMedium)
                }
                if (previousRate != null) {
                    Text(stringResource(R.string.transaction_trends_previous_value,
                        stringResource(R.string.transaction_trends_percent, previousRate.label())),
                        style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = .84f))
                }
            }
            if (rate != null && rate.signum() >= 0 && LocalDensity.current.fontScale <= 1.2f) SavingsRing(rate)
        }
    }
}

@Composable
internal fun MonthlyBreakdown(comparison: MonthlyComparison, currency: CurrencyOption, currentMonth: YearMonth?) {
    LedgerPanel {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(stringResource(R.string.transaction_trends_compare_with, comparison.month.label(), comparison.month.minusMonths(1).label()),
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            val note = when {
                comparison.month == currentMonth -> R.string.transaction_trends_partial_month
                currentMonth != null && comparison.month > currentMonth -> R.string.transaction_trends_future_month
                else -> null
            }
            if (note != null) Text(stringResource(note), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        ComparisonMetric(comparison.incomeChange, currency, income = true)
        HorizontalDivider(color = MaterialTheme.financeColors.cardBorder)
        ComparisonMetric(comparison.expenseChange, currency, income = false)
    }
}

@Composable
private fun ComparisonMetric(change: MetricChange, currency: CurrencyOption, income: Boolean) {
    val colors = MaterialTheme.colorScheme
    val tint = if (income) colors.primary else MaterialTheme.financeColors.expense
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (income) Icons.Outlined.SouthWest else Icons.Outlined.NorthEast, null,
            Modifier.background(tint.copy(alpha = .10f), CircleShape).padding(6.dp).size(18.dp), tint = tint)
        Text(stringResource(if (income) R.string.transaction_income else R.string.transaction_expense),
            style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    }
    LedgerAmount(change.current, currency,
        MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold), tint)
    Text(stringResource(R.string.transaction_trends_previous_value, MoneyFormatter.format(change.previous, currency)),
        style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
    change.percent?.let { percent ->
        val difference = MoneyFormatter.format(kotlin.math.abs(change.difference), currency)
        val label = when {
            change.difference == 0L -> stringResource(R.string.transaction_trends_unchanged)
            change.difference > 0 -> stringResource(R.string.transaction_trends_increase, difference, percent.abs().label())
            else -> stringResource(R.string.transaction_trends_decrease, difference, percent.abs().label())
        }
        val ink = when {
            change.difference == 0L -> colors.onSurfaceVariant
            (change.difference > 0L) == income -> colors.primary
            else -> MaterialTheme.financeColors.expense
        }
        Text(label, Modifier.background(ink.copy(alpha = .09f), MaterialTheme.shapes.small)
            .padding(horizontal = 10.dp, vertical = 6.dp), color = ink,
            style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
    }
}


@Composable
private fun SavingsRing(rate: BigDecimal) {
    val preview = LocalInspectionMode.current
    var visible by remember { mutableStateOf(preview) }
    LaunchedEffect(Unit) { visible = true }
    val sweep by animateFloatAsState(
        if (visible) rate.toFloat() * 3.6f else 0f, tween(WalletMotion.DURATION_LONG), label = "savingsSweep",
    )
    val mint = MaterialTheme.financeColors.heroGlow
    Box(Modifier.size(84.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(74.dp)) {
            val stroke = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round)
            drawCircle(Color.White.copy(alpha = .18f), style = stroke)
            if (sweep > 0f) drawArc(mint, -90f, sweep, false, style = stroke)
        }
        Icon(Icons.Outlined.Savings, null, Modifier.size(28.dp), tint = mint)
    }
}

private fun YearMonth.label(): String = format(DateTimeFormatter.ofPattern("MM/yyyy"))
@Composable
internal fun BigDecimal.label(): String {
    val locale = LocalAppLocale.current
    return remember(this, locale) {
        NumberFormat.getNumberInstance(locale).apply {
            minimumFractionDigits = 1
            maximumFractionDigits = 1
        }.format(this)
    }
}
