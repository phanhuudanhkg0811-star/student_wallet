package com.example.student_wallet.feature.transaction.trends

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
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
import com.example.student_wallet.core.ui.theme.financeColors
import com.example.student_wallet.feature.transaction.R
import com.example.student_wallet.feature.transaction.ui.LedgerAmount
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
    val finance = MaterialTheme.financeColors
    val peak = (bars.maxOfOrNull { it.amount } ?: 0L).coerceAtLeast(1L)
    val preview = LocalInspectionMode.current
    var revealed by remember { mutableStateOf(preview) }
    LaunchedEffect(Unit) { revealed = true }
    LedgerPanel {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.transaction_chart_expenses), Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall)
            Text(comparison.month.format(monthFormat),
                modifier = Modifier.background(colors.primaryContainer, CircleShape)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                color = colors.onPrimaryContainer,
                style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        }
        LedgerAmount(
            comparison.current.expense, currency,
            MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.ExtraBold),
            color = colors.primary,
        )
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
                val dash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))
                repeat(4) { line ->
                    val y = 16.dp.toPx() + 96.dp.toPx() * line / 3
                    drawLine(colors.outlineVariant, Offset(0f, y), Offset(size.width, y), 1.dp.toPx(),
                        pathEffect = if (line < 3) dash else null)
                }
            },
        ) {
            bars.forEachIndexed { index, bar ->
                val active = comparison.month == bar.month
                val ratio by animateFloatAsState(
                    if (revealed) bar.amount.toFloat() / peak else 0f,
                    tween(550, delayMillis = index * 38), label = "expenseHeight",
                )
                val focus by animateFloatAsState(
                    if (active) 1f else 0f, WalletMotion.SmoothSpring, label = "monthFocus",
                )
                val tint by animateColorAsState(
                    if (active) colors.primary else lerp(colors.surface, colors.primary, .53f),
                    label = "expenseTint",
                )
                val description = stringResource(R.string.transaction_chart_month,
                    bar.month.format(monthFormat), MoneyFormatter.format(bar.amount, currency))
                Column(
                    Modifier.weight(1f).clip(MaterialTheme.shapes.extraSmall)
                        .drawBehind { drawRect(colors.primary.copy(alpha = .085f * focus.coerceIn(0f, 1f))) }
                        .selectable(active, enabled = bar.selectable, role = Role.Tab) { onSelect(bar.month) }
                        .semantics { contentDescription = description },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Canvas(Modifier.fillMaxWidth().height(112.dp)) {
                        val height = ratio * (size.height - 16.dp.toPx())
                        val top = size.height - height
                        val width = size.width * (.50f + .14f * focus)
                        val highlight = lerp(tint, finance.heroGlow, .40f * focus.coerceIn(0f, 1f))
                        if (height > 0f) drawRoundRect(
                            brush = Brush.verticalGradient(listOf(highlight, tint), startY = top),
                            topLeft = Offset(center.x - width / 2, top), size = Size(width, height),
                            cornerRadius = CornerRadius(8.dp.toPx()),
                        )
                        if (active) {
                            val point = Offset(center.x, top - 8.dp.toPx())
                            drawCircle(colors.primary, 4.dp.toPx(), point, style = Stroke(2.dp.toPx()))
                        }
                    }
                    Text(bar.month.monthValue.toString().padStart(2, '0'),
                        Modifier.padding(top = 6.dp).background(if (active) colors.primary else Color.Transparent, CircleShape)
                            .padding(horizontal = 2.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMedium, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                        color = if (active) colors.onPrimary else colors.onSurfaceVariant, maxLines = 1)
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
