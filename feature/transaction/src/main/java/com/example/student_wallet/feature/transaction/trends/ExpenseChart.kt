package com.example.student_wallet.feature.transaction.trends

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.ui.motion.WalletMotion
import com.example.student_wallet.core.ui.theme.Student_walletTheme
import com.example.student_wallet.feature.transaction.R
import com.example.student_wallet.feature.transaction.ui.LedgerPanel
import java.time.YearMonth
import java.time.format.DateTimeFormatter

private val monthFormat = DateTimeFormatter.ofPattern("MM/yyyy")

@Composable
internal fun ExpenseChart(
    bars: List<ExpenseBar>,
    comparison: MonthlyComparison,
    currency: CurrencyOption,
    onSelect: (YearMonth) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val peak = (bars.maxOfOrNull { it.amount } ?: 0L).coerceAtLeast(1L)
    val preview = LocalInspectionMode.current
    var revealed by remember { mutableStateOf(preview) }
    LaunchedEffect(Unit) { revealed = true }
    LedgerPanel {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.transaction_chart_expenses), Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall)
            Text(comparison.month.format(monthFormat), color = colors.primary,
                style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        }
        AnimatedContent(
            MoneyFormatter.format(comparison.current.expense, currency),
            transitionSpec = { WalletMotion.rollingNumberTransition() }, label = "selectedExpense",
        ) {
            Text(it, Modifier.horizontalScroll(rememberScrollState()), maxLines = 1,
                style = MaterialTheme.typography.headlineSmall, color = colors.primary, fontWeight = FontWeight.Bold)
        }
        comparison.expenseChange.percent?.let { delta ->
            val increased = delta.signum() > 0
            val ink = when {
                !increased -> colors.primary
                colors.surface.luminance() < .5f -> Color(0xFFFFC999)
                else -> Color(0xFF934314)
            }
            val sign = if (increased) "+" else ""
            val label = stringResource(R.string.transaction_trends_percent, sign + delta.label())
            Text(stringResource(R.string.transaction_compare_share, label),
                modifier = Modifier.background(ink.copy(alpha = .10f), CircleShape)
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                color = ink, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
        }
        Row(
            Modifier.fillMaxWidth().selectableGroup().drawBehind {
                repeat(4) { line ->
                    val y = 112.dp.toPx() * line / 3
                    drawLine(colors.outlineVariant, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
                }
            },
        ) {
            bars.forEachIndexed { index, bar ->
                val active = comparison.month == bar.month
                val ratio by animateFloatAsState(
                    if (revealed) bar.amount.toFloat() / peak else 0f,
                    tween(550, delayMillis = index * 38), label = "expenseHeight",
                )
                val tint by animateColorAsState(
                    if (active) colors.primary else colors.primary.copy(alpha = .33f), label = "expenseTint",
                )
                val description = stringResource(R.string.transaction_chart_month,
                    bar.month.format(monthFormat), MoneyFormatter.format(bar.amount, currency))
                Column(
                    Modifier.weight(1f).clip(MaterialTheme.shapes.extraSmall)
                        .selectable(active, enabled = bar.selectable, role = Role.Tab) { onSelect(bar.month) }
                        .semantics { contentDescription = description },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Canvas(Modifier.fillMaxWidth(.55f).height(112.dp)) {
                        val height = ratio * size.height
                        val top = size.height - height
                        if (height > 0f) drawRoundRect(
                            brush = Brush.verticalGradient(listOf(tint, tint.copy(alpha = tint.alpha * .68f)), startY = top),
                            topLeft = Offset(0f, top), size = Size(size.width, height), cornerRadius = CornerRadius(6.dp.toPx()),
                        )
                        if (active) {
                            val inside = top < 10.dp.toPx()
                            drawCircle(if (inside) colors.onPrimary else colors.primary, 3.dp.toPx(),
                                Offset(center.x, if (inside) top + 6.dp.toPx() else top - 6.dp.toPx()))
                        }
                    }
                    Text(bar.month.monthValue.toString().padStart(2, '0'),
                        Modifier.padding(top = 6.dp).background(if (active) colors.primaryContainer else Color.Transparent, CircleShape)
                            .padding(horizontal = 5.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMedium, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                        color = if (active) colors.primary else colors.onSurfaceVariant)
                }
            }
        }
    }
}

@Preview(widthDp = 340)
@Composable
private fun ExpenseChartPreview() {
    val month = YearMonth.of(2026, 12)
    val bars = listOf(850_000L, 560_000L, 980_000L, 0L, 750_000L, 900_000L).mapIndexed { index, value ->
        ExpenseBar(month.minusMonths(5L - index), value, true)
    }
    Student_walletTheme {
        ExpenseChart(bars, MonthlyComparison(month, MonthlyTotals(expense = bars.last().amount), MonthlyTotals()),
            CurrencyOption.VND) {}
    }
}
