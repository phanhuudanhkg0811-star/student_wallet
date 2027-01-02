package com.example.student_wallet.feature.transaction.trends

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import kotlin.math.roundToInt
import com.example.student_wallet.feature.transaction.ui.EmptyLedgerNote
import com.example.student_wallet.feature.transaction.ui.LedgerLoading
import com.example.student_wallet.feature.transaction.ui.LedgerFailure
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import com.example.student_wallet.core.ui.theme.financeColors
import com.example.student_wallet.feature.transaction.ui.AmountLine
import com.example.student_wallet.feature.transaction.ui.LedgerHero
import com.example.student_wallet.feature.transaction.ui.LedgerColors
import com.example.student_wallet.feature.transaction.ui.MoneyText
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.ui.locale.localizedCategoryName
import com.example.student_wallet.feature.transaction.R
import com.example.student_wallet.feature.transaction.ui.LedgerPanel
import com.example.student_wallet.feature.transaction.ui.PlanDate
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import org.koin.compose.viewmodel.koinViewModel

private val dateFormat = DateTimeFormatter.ofPattern("dd/MM/yyyy")

@Composable
internal fun PlanningPanel(walletId: Long?, currency: CurrencyOption, tab: Int) {
    key(walletId) {
        val vm: PlanningViewModel = koinViewModel()
        val periods by vm.periods.collectAsStateWithLifecycle()
        var retry by remember { mutableIntStateOf(0) }
        val analysis by remember(walletId, vm, retry) {
            vm.observe(walletId).map { Result.success(it) }.catch { emit(Result.failure(it)) }
        }.collectAsStateWithLifecycle(initialValue = null)
        val data = analysis?.getOrNull()
        if (data == null) {
            if (analysis == null) LedgerLoading() else LedgerFailure({ retry++ })
        } else if (tab == 2) {
            ForecastCard(data.projection, currency)
        } else {
            ComparePanel(periods, data, currency) { vm.periods.value = it }
        }
    }
}

private fun Span.label() = start.format(dateFormat) + " – " + end.format(dateFormat)

@Composable
internal fun ComparePanel(periods: Periods, data: Analysis, currency: CurrencyOption, change: (Periods) -> Unit) {
    var editing by rememberSaveable { mutableStateOf(false) }
    val presets = listOf(R.string.plan_week, R.string.plan_month, R.string.plan_quarter, R.string.plan_year)
    val valid = periods.first.start <= periods.first.end && periods.second.start <= periods.second.end
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        LedgerPanel {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RangeKind.entries.forEach { kind ->
                    val selection = Periods.preset(kind, LocalDate.now())
                    FilterChip(selected = periods == selection, onClick = { change(selection); editing = false },
                        label = { Text(stringResource(presets[kind.ordinal])) })
                }
            }
            OutlinedButton(onClick = { editing = !editing }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Outlined.DateRange, null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.transaction_pick_date))
                Spacer(Modifier.weight(1f))
                Icon(if (editing) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null)
            }
            for ((index, span) in listOf(periods.first, periods.second).withIndex()) {
                fun set(value: Span) {
                    change(if (index == 0) periods.copy(first = value) else periods.copy(second = value))
                }
                Text((if (index == 0) "A   " else "B   ") + span.label(), style = MaterialTheme.typography.labelLarge)
                if (editing) {
                    PlanDate(R.string.transaction_start_date, span.start, clearable = false) { it?.let { set(span.copy(start = it)) } }
                    PlanDate(R.string.transaction_end_date, span.end, clearable = false) { it?.let { set(span.copy(end = it)) } }
                }
            }
            if (!valid) Text(stringResource(R.string.transaction_invalid_dates), color = MaterialTheme.colorScheme.error)
        }
        if (valid) {
            val difference = data.a.net - data.b.net
            LedgerHero {
                Text(stringResource(R.string.transaction_net_change), style = MaterialTheme.typography.titleSmall)
                MoneyText(MoneyFormatter.formatSigned(kotlin.math.abs(difference), difference >= 0, currency),
                    color = if (difference >= 0) LedgerColors.Mint else LedgerColors.Apricot,
                    style = MaterialTheme.typography.headlineMedium)
                AmountLine("A", MoneyFormatter.format(data.a.net, currency))
                AmountLine("B", MoneyFormatter.format(data.b.net, currency))
            }
            val peak = maxOf(data.a.income, data.a.expense, data.b.income, data.b.expense, 1L)
            for ((title, stats) in listOf("A" to data.a, "B" to data.b)) {
                LedgerPanel {
                    val span = if (title == "A") periods.first else periods.second
                    Text(title + " · " + span.label(), Modifier.semantics { heading() },
                        style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    if (stats.income == 0L && stats.expense == 0L) EmptyLedgerNote(R.string.transaction_no_period_rows)
                    ComparisonBar(R.string.transaction_income, stats.income, peak, currency, MaterialTheme.financeColors.income)
                    ComparisonBar(R.string.transaction_expense, stats.expense, peak, currency, MaterialTheme.financeColors.expense)
                    AmountLine(stringResource(R.string.plan_fixed), MoneyFormatter.format(stats.fixed, currency))
                }
            }
            if (data.a.top.isNotEmpty()) LedgerPanel {
                Text("A · " + stringResource(R.string.plan_top), fontWeight = FontWeight.Bold)
                data.a.top.forEachIndexed { index, row ->
                    if (index > 0) HorizontalDivider()
                    val title = row.note.take(60).ifBlank { localizedCategoryName(row.categoryName) }
                    AmountLine("${index + 1}. $title", MoneyFormatter.format(row.amount, currency))
                }
            }
        }
    }
}

@Composable
private fun ComparisonBar(label: Int, value: Long, peak: Long, currency: CurrencyOption, tint: Color) {
    AmountLine(stringResource(label), MoneyFormatter.format(value, currency))
    LinearProgressIndicator(progress = { value.toFloat() / peak }, modifier = Modifier.fillMaxWidth()
        .height(7.dp).clip(CircleShape), color = tint, trackColor = tint.copy(alpha = .13f), drawStopIndicator = {})
}

@Composable
internal fun ForecastCard(value: Projection, currency: CurrencyOption) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        LedgerHero {
            Text(stringResource(R.string.plan_forecast), style = MaterialTheme.typography.titleMedium)
            MoneyText(MoneyFormatter.format(value.closing, currency),
                color = if (value.closing < 0) LedgerColors.Apricot else LedgerColors.Mint,
                style = MaterialTheme.typography.headlineMedium)
            if (value.dailyBalances.size > 1) {
                val points = value.dailyBalances
                val low = points.min()
                val high = points.max()
                var selected by remember(value.startDate, points.size) { mutableIntStateOf(points.lastIndex) }
                val label = if (selected == 0) stringResource(R.string.plan_current)
                    else value.startDate.plusDays(selected - 1L).format(dateFormat)
                val amount = MoneyFormatter.format(points[selected], currency)
                val description = stringResource(R.string.transaction_daily_projection)
                fun select(x: Float, width: Int) {
                    selected = (x / width.coerceAtLeast(1) * points.lastIndex).roundToInt().coerceIn(points.indices)
                }
                Canvas(Modifier.fillMaxWidth().height(104.dp).padding(6.dp)
                    .pointerInput(points.size) { detectTapGestures { select(it.x, size.width) } }
                    .pointerInput(points.size) {
                        detectHorizontalDragGestures { change, _ -> select(change.position.x, size.width) }
                    }
                    .semantics {
                        contentDescription = description
                        stateDescription = "$label · $amount"
                        progressBarRangeInfo = ProgressBarRangeInfo(selected.toFloat(), 0f..points.lastIndex.toFloat(), points.size - 2)
                        setProgress { target ->
                            selected = target.roundToInt().coerceIn(points.indices)
                            true
                        }
                    }) {
                    fun y(amount: Long) = if (high == low) size.height / 2 else
                        size.height * (1 - (amount - low).toFloat() / (high - low))
                    fun point(i: Int) = Offset(size.width * i / points.lastIndex, y(points[i]))
                    if (low < 0 && high > 0) drawLine(Color.White.copy(alpha = .45f),
                        Offset(0f, y(0)), Offset(size.width, y(0)), 1.dp.toPx())
                    for (i in 1..points.lastIndex) {
                        drawLine(if (points[i] < 0) LedgerColors.Apricot else LedgerColors.Mint,
                            point(i - 1), point(i), 3.dp.toPx(), StrokeCap.Round)
                    }
                    val cursor = point(selected)
                    drawLine(Color.White.copy(alpha = .55f), Offset(cursor.x, 0f), Offset(cursor.x, size.height), 1.dp.toPx())
                    drawCircle(Color.White, 6.dp.toPx(), cursor)
                    drawCircle(LedgerColors.Ink, 3.dp.toPx(), cursor)
                }
                AmountLine(label, amount, if (points[selected] < 0) LedgerColors.Apricot else LedgerColors.Mint)
                AmountLine(stringResource(R.string.transaction_minimum_balance), MoneyFormatter.format(low, currency))
            }
        }
        value.shortage?.let {
            Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.errorContainer) {
                Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Warning, null)
                    Text(stringResource(R.string.plan_low) + " · " + it.format(dateFormat), fontWeight = FontWeight.Bold)
                }
            }
        }
        LedgerPanel {
            AmountLine(stringResource(R.string.plan_current), MoneyFormatter.format(value.balance, currency))
            AmountLine(stringResource(R.string.transaction_income), MoneyFormatter.formatSigned(value.income, true, currency))
            AmountLine(stringResource(R.string.transaction_expense), MoneyFormatter.format(-value.upcoming, currency))
            AmountLine(stringResource(R.string.plan_variable), MoneyFormatter.format(-value.estimated, currency))
            HorizontalDivider()
            AmountLine(stringResource(R.string.plan_forecast), MoneyFormatter.format(value.closing, currency))
        }
    }
}
