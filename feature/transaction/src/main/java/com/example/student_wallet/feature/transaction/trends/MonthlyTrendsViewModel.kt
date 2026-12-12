package com.example.student_wallet.feature.transaction.trends

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.repository.SettingsRepository
import com.example.student_wallet.core.domain.repository.TransactionRepository
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn

data class ExpenseBar(val month: YearMonth, val amount: Long, val selectable: Boolean)

data class MonthlyTrendsState(
    val isLoading: Boolean = true,
    val loadFailed: Boolean = false,
    val bars: List<ExpenseBar> = emptyList(),
    val comparison: MonthlyComparison? = null,
    val currentMonth: YearMonth? = null,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val currency: CurrencyOption = CurrencyOption.VND,
)

@OptIn(ExperimentalCoroutinesApi::class)
class MonthlyTrendsViewModel(
    repository: TransactionRepository,
    settings: SettingsRepository,
    private val now: () -> Long = System::currentTimeMillis,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {
    private data class Calendar(val month: YearMonth, val zone: ZoneId)
    private data class Data(val index: MonthlyTrendIndex, val calendar: Calendar, val currency: CurrencyOption)

    private val selectedMonth = MutableStateFlow<YearMonth?>(null)
    private val reload = MutableStateFlow(0)
    // Re-evaluate on collection/resume, at month rollover and after a time-zone change.
    private val calendar = flow {
        while (true) {
            val timeZone = zone()
            emit(Calendar(YearMonth.from(Instant.ofEpochMilli(now()).atZone(timeZone)), timeZone))
            delay(60_000)
        }
    }.distinctUntilChanged()

    private val data = combine(repository.observeTransactions(), calendar) { rows, clock ->
        MonthlyTrendIndex.from(rows, clock.zone) to clock
    }.flowOn(dispatcher)

    val uiState = reload.flatMapLatest {
        combine(data, settings.observeSettings()) { (index, clock), preferences ->
            Data(index, clock, preferences.currency)
        }.combine(selectedMonth) { snapshot, selected ->
            val month = selected ?: snapshot.calendar.month
            val earliest = minOf(snapshot.index.earliest ?: month, snapshot.calendar.month, month)
            val latest = maxOf(snapshot.index.latest ?: month, snapshot.calendar.month, month)
            // Keep all six positions stable when picking a bar within the same page.
            val page = ChronoUnit.MONTHS.between(month, latest) / 6
            val first = latest.minusMonths(page * 6 + 5)
            val bars = List(6) { index ->
                val period = first.plusMonths(index.toLong())
                ExpenseBar(period, snapshot.index.compare(period).current.expense, period >= earliest)
            }
            MonthlyTrendsState(
                bars = bars,
                isLoading = false,
                comparison = snapshot.index.compare(month), currentMonth = snapshot.calendar.month,
                canGoBack = month > earliest, canGoForward = month < latest, currency = snapshot.currency,
            )
        }.catch { error ->
            if (error is CancellationException) throw error
            emit(MonthlyTrendsState(isLoading = false, loadFailed = true))
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(0), MonthlyTrendsState())

    fun selectBar(month: YearMonth) {
        if (uiState.value.bars.any { it.month == month && it.selectable }) selectedMonth.value = month
    }

    fun previousMonth() {
        val state = uiState.value
        if (state.canGoBack && !state.loadFailed) selectedMonth.value = state.comparison!!.month.minusMonths(1)
    }

    fun nextMonth() {
        val state = uiState.value
        if (state.canGoForward && !state.loadFailed) selectedMonth.value = state.comparison!!.month.plusMonths(1)
    }

    fun currentMonth() { selectedMonth.value = null }
    fun retry() { reload.value++ }
}
