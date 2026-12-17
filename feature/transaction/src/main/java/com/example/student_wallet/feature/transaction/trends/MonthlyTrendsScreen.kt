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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.ui.motion.WalletMotion
import com.example.student_wallet.core.ui.theme.financeColors
import com.example.student_wallet.feature.transaction.R
import com.example.student_wallet.feature.transaction.ui.LedgerHero
import com.example.student_wallet.feature.transaction.ui.LedgerPanel
import com.example.student_wallet.feature.transaction.ui.SheetHeading
import java.math.BigDecimal
import java.text.NumberFormat
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun MonthlyTrendsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MonthlyTrendsViewModel = koinViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            SheetHeading(stringResource(R.string.transaction_trends_title), onBack = onBack)
        }
        when {
            state.isLoading -> item { CircularProgressIndicator() }
            state.loadFailed -> item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.transaction_load_failed))
                    OutlinedButton(onClick = viewModel::retry) { Text(stringResource(R.string.transaction_retry)) }
                }
            }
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
                item {
                    Text(stringResource(R.string.transaction_trends_compare_with, comparison.month.minusMonths(1).label()),
                        style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(when {
                        comparison.month == state.currentMonth -> R.string.transaction_trends_partial_month
                        comparison.month > state.currentMonth!! -> R.string.transaction_trends_future_month
                        else -> R.string.transaction_trends_recorded_data
                    }), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (comparison.current.count == 0) item {
                    Text(stringResource(R.string.transaction_trends_empty), style = MaterialTheme.typography.bodyLarge)
                }
                item {
                    ComparisonCard(stringResource(R.string.transaction_income), comparison.incomeChange, state.currency)
                }
                item {
                    ComparisonCard(stringResource(R.string.transaction_expense), comparison.expenseChange, state.currency)
                }
                item { SavingsCard(comparison, state.currency) }
                item { InsightsCard(comparison) }
            }
        }
    }
}

@Composable
private fun ComparisonCard(title: String, change: MetricChange, currency: CurrencyOption) {
    LedgerPanel {
        Text(title, style = MaterialTheme.typography.titleMedium)
        MetricRow(stringResource(R.string.transaction_trends_selected_month), MoneyFormatter.format(change.current, currency))
        MetricRow(stringResource(R.string.transaction_trends_baseline_month), MoneyFormatter.format(change.previous, currency))
        HorizontalDivider()
        val difference = MoneyFormatter.format(kotlin.math.abs(change.difference), currency)
        val percent = change.percent
        Text(when {
            change.difference == 0L -> stringResource(R.string.transaction_trends_unchanged)
            percent == null -> stringResource(R.string.transaction_trends_new_amount, difference)
            change.difference > 0 -> stringResource(R.string.transaction_trends_increase, difference, percent.abs().label())
            else -> stringResource(R.string.transaction_trends_decrease, difference, percent.abs().label())
        }, style = MaterialTheme.typography.bodyMedium)
        if (change.previous == 0L) {
            Text(stringResource(R.string.transaction_trends_no_baseline), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun SavingsCard(comparison: MonthlyComparison, currency: CurrencyOption) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        LedgerHero {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.transaction_trends_net), style = MaterialTheme.typography.labelLarge)
                    AnimatedContent(MoneyFormatter.format(comparison.current.net, currency),
                        transitionSpec = { WalletMotion.rollingNumberTransition() }, label = "net") {
                        Text(it, Modifier.horizontalScroll(rememberScrollState()), maxLines = 1,
                            style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    }
                }
                val rate = comparison.current.savingsRate
                if (rate != null && rate.signum() >= 0 && LocalDensity.current.fontScale <= 1.2f) {
                    SavingsRing(rate)
                }
            }
        }
        LedgerPanel {
            MetricRow(stringResource(R.string.transaction_trends_savings_rate),
                comparison.current.savingsRate?.let { stringResource(R.string.transaction_trends_percent, it.label()) }
                    ?: stringResource(R.string.transaction_trends_undefined))
            MetricRow(stringResource(R.string.transaction_trends_baseline_rate),
                comparison.previous.savingsRate?.let { stringResource(R.string.transaction_trends_percent, it.label()) }
                    ?: stringResource(R.string.transaction_trends_undefined))
            Text(stringResource(R.string.transaction_trends_formula), style = MaterialTheme.typography.bodySmall)
            if (comparison.current.income == 0L) {
                Text(stringResource(R.string.transaction_trends_no_income), style = MaterialTheme.typography.bodySmall)
            }
        }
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
        Text(stringResource(R.string.transaction_trends_percent, rate.label()),
            style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun InsightsCard(comparison: MonthlyComparison) {
    LedgerPanel {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.AutoAwesome, null, tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.background(MaterialTheme.colorScheme.primaryContainer, CircleShape).padding(8.dp))
            Text(stringResource(R.string.transaction_trends_insights), style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold)
        }
        if (comparison.current.count == 0) {
            Text(stringResource(R.string.transaction_trends_no_insight))
        } else {
            Text(stringResource(when {
                comparison.previous.count == 0 -> R.string.transaction_trends_first_period
                comparison.expenseChange.difference > 0 -> R.string.transaction_trends_expense_up
                comparison.expenseChange.difference < 0 -> R.string.transaction_trends_expense_down
                else -> R.string.transaction_trends_expense_stable
            }))
            Text(stringResource(when {
                comparison.current.net < 0 -> R.string.transaction_trends_deficit
                comparison.current.net > 0 -> R.string.transaction_trends_surplus
                else -> R.string.transaction_trends_balanced
            }))
        }
        Text(pluralStringResource(R.plurals.transaction_trends_record_count, comparison.current.count, comparison.current.count))
    }
}

@Composable
private fun MetricRow(title: String, value: String) {
    // Stack labels and values to remain readable at large system font sizes.
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, Modifier.horizontalScroll(rememberScrollState()), maxLines = 1,
            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    }
}

private fun YearMonth.label(): String = format(DateTimeFormatter.ofPattern("MM/yyyy"))
internal fun BigDecimal.label(): String = NumberFormat.getNumberInstance(Locale.forLanguageTag("vi-VN")).apply {
    minimumFractionDigits = 1
    maximumFractionDigits = 1
}.format(this)
