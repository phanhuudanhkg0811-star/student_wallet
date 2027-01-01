package com.example.student_wallet.feature.transaction.trends

import androidx.compose.foundation.layout.*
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
        val analysis by remember(walletId, vm) {
            vm.observe(walletId).map { Result.success(it) }.catch { emit(Result.failure(it)) }
        }.collectAsStateWithLifecycle(initialValue = null)
        val data = analysis?.getOrNull()
        if (data == null) {
            if (analysis == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            else Text(stringResource(R.string.transaction_load_failed))
        } else if (tab == 2) {
            ForecastCard(data.projection, currency)
        } else {
            val presets = listOf(R.string.plan_week, R.string.plan_month, R.string.plan_quarter, R.string.plan_year)
            LedgerPanel {
                for (pair in RangeKind.entries.chunked(2)) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { kind ->
                        val selection = Periods.preset(kind, LocalDate.now())
                        FilterChip(selected = periods == selection, onClick = { vm.periods.value = selection },
                            label = { Text(stringResource(presets[kind.ordinal])) }, modifier = Modifier.weight(1f))
                    }
                }
                for ((index, span) in listOf(periods.first, periods.second).withIndex()) {
                    fun set(value: Span) {
                        vm.periods.value = if (index == 0) periods.copy(first = value) else periods.copy(second = value)
                    }
                    Text(if (index == 0) "A" else "B", fontWeight = FontWeight.Bold)
                    PlanDate(R.string.transaction_start_date, span.start) { it?.let { set(span.copy(start = it)) } }
                    PlanDate(R.string.transaction_end_date, span.end) { it?.let { set(span.copy(end = it)) } }
                }
                if (periods.first.start > periods.first.end || periods.second.start > periods.second.end) {
                    Text(stringResource(R.string.transaction_invalid_dates), color = MaterialTheme.colorScheme.error)
                } else {
                    for ((title, stats) in listOf("A" to data.a, "B" to data.b)) {
                        HorizontalDivider()
                        Text(title + "  ·  " + MoneyFormatter.format(stats.net, currency), fontWeight = FontWeight.Bold)
                        Metric(R.string.transaction_income, stats.income, currency)
                        Metric(R.string.transaction_expense, stats.expense, currency)
                        Metric(R.string.plan_fixed, stats.fixed, currency)
                    }
                    Text("A − B   " + MoneyFormatter.format(data.a.net - data.b.net, currency),
                        style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                    if (data.a.top.isNotEmpty()) Text("A · " + stringResource(R.string.plan_top), fontWeight = FontWeight.Bold)
                    data.a.top.forEach {
                        Text((it.note.take(50).ifBlank { localizedCategoryName(it.categoryName) }) +
                            " · " + MoneyFormatter.format(it.amount, currency))
                    }
                }
            }
        }
    }
}

@Composable
private fun Metric(title: Int, amount: Long, currency: CurrencyOption) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(title), Modifier.weight(1f))
        Text(MoneyFormatter.format(amount, currency), Modifier.weight(1f), fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun ForecastCard(value: Projection, currency: CurrencyOption) {
    LedgerPanel {
        Text(stringResource(R.string.plan_forecast), style = MaterialTheme.typography.titleMedium)
        Text(MoneyFormatter.format(value.closing, currency), style = MaterialTheme.typography.headlineMedium,
            color = if (value.closing < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Bold)
        HorizontalDivider()
        Metric(R.string.plan_current, value.balance, currency)
        Metric(R.string.transaction_income, value.income, currency)
        Metric(R.string.transaction_expense, -value.upcoming, currency)
        Metric(R.string.plan_variable, -value.estimated, currency)
        value.shortage?.let { Text(stringResource(R.string.plan_low) + " · " + it.format(dateFormat),
            color = MaterialTheme.colorScheme.error) }
    }
}
