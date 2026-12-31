package com.example.student_wallet.feature.budget

import android.os.SystemClock
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.student_wallet.core.domain.budget.BudgetAllowanceSnapshot
import com.example.student_wallet.core.domain.budget.CashflowForecast
import com.example.student_wallet.core.domain.budget.CommitmentForecastResult
import com.example.student_wallet.core.domain.budget.RecurringCommitmentObserver
import com.example.student_wallet.core.domain.budget.RecurringCommitmentSnapshot
import com.example.student_wallet.core.domain.repository.BudgetLimit
import com.example.student_wallet.core.domain.repository.BudgetPlan
import com.example.student_wallet.core.domain.repository.BudgetRepository
import com.example.student_wallet.core.domain.repository.SavingGoalRepository
import com.example.student_wallet.core.domain.repository.TransactionRepository
import com.example.student_wallet.feature.budget.R
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class BudgetUiState(
    val workspace: BudgetWorkspace = BudgetWorkspace(),
    val ready: Boolean = false,
    val busy: Boolean = false,
    val message: String? = null,
    val messageRes: Int? = null,
    val pendingRemoval: BudgetLimit? = null,
    val undoDeadline: Long? = null,
    val cashflowForecast: CashflowForecast? = null,
)

class BudgetViewModel(
    private val budgets: BudgetRepository,
    private val savings: SavingGoalRepository,
    private val commitments: RecurringCommitmentObserver = RecurringCommitmentObserver.Empty,
    private val transactions: TransactionRepository? = null,
) : ViewModel() {
    internal var monotonicTime: () -> Long = { SystemClock.elapsedRealtime() }
    internal var currentDate: () -> LocalDate = { LocalDate.now() }
    internal var currentZone: () -> ZoneId = { ZoneId.systemDefault() }

    private val selection = MutableStateFlow<String?>(null)
    private val action = MutableStateFlow(BudgetUiState())
    private val workspace = combine(
        budgets.observePlans(), budgets.observeBudgets(), budgets.observeMoves(), savings.observeGoals(), selection,
    ) { plans, limits, moves, goals, selected ->
        val today = currentDate()
        val zone = currentZone()
        fun snapshot(plan: BudgetPlan) = SavedBudgetPlan(
            BudgetPeriod(plan.start, plan.end), plan.income,
            limits.filter { it.periodKey == plan.key }.map { Allocation(it.categoryId, it.name, it.amount, it.alerts) },
            moves.filter { it.periodKey == plan.key }.map {
                Reallocation(it.from, it.to, it.amount, Instant.ofEpochMilli(it.at).atZone(zone).toLocalDate())
            },
        )
        val active = plans.find { it.key == selected }
            ?: plans.find { !today.isBefore(it.start) && !today.isAfter(it.end) }
            ?: plans.firstOrNull()
        val current = active?.let(::snapshot)
        BudgetWorkspace(
            period = current?.period ?: BudgetWorkspace().period,
            income = current?.income ?: 0,
            allocations = current?.allocations.orEmpty(),
            history = current?.history.orEmpty(),
            goals = goals.map { SavingGoal(it.id, it.name, it.target, it.saved, it.daily) },
            otherPlans = plans.filterNot { it == active }.map(::snapshot),
        )
    }

    val state = combine(
        workspace,
        action,
        commitments.observeCommitmentSnapshot(),
        transactions?.observeTransactions() ?: flowOf(emptyList()),
    ) { data, status, commitmentSnapshot, txList ->
        val forecast = if (
            commitmentSnapshot is RecurringCommitmentSnapshot.Verified &&
            commitmentSnapshot.commitments.isNotEmpty() &&
            data.allocations.isNotEmpty()
        ) {
            val today = currentDate()
            val zone = currentZone()
            val totalLimit = data.allocations.sumOf { it.limit }
            val evaluation = BudgetAllowanceSnapshot.evaluatePeriod(
                planKey = "${data.period.start}/${data.period.end}",
                periodStart = data.period.start,
                periodEnd = data.period.end,
                budgetLimit = totalLimit,
                transactions = txList,
                commitments = commitmentSnapshot,
                asOfDate = today,
                zoneId = zone,
            )
            (evaluation.commitmentForecast as? CommitmentForecastResult.Available)?.forecast
        } else {
            null
        }
        status.copy(workspace = data, ready = true, cashflowForecast = forecast)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BudgetUiState())

    fun message(value: String?) { action.value = action.value.copy(message = value, messageRes = null) }

    private fun change(@StringRes successRes: Int, operation: suspend () -> Unit) {
        if (action.value.busy || action.value.pendingRemoval != null || !state.value.ready) return
        action.value = action.value.copy(busy = true, message = null, messageRes = null)
        viewModelScope.launch {
            try {
                operation()
                action.value = action.value.copy(busy = false, message = null, messageRes = successRes)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val errorMessage = error.message
                if (errorMessage != null) {
                    action.value = action.value.copy(busy = false, message = errorMessage, messageRes = null)
                } else {
                    action.value = action.value.copy(busy = false, message = null, messageRes = R.string.budget_save_failed)
                }
            }
        }
    }

    private fun activeKey(): String = state.value.workspace.period.let { "${it.start}/${it.end}" }

    fun plan(income: Long, start: LocalDate, end: LocalDate) = change(R.string.budget_saved_period) {
        val plan = BudgetPlan(start, end, income)
        budgets.savePlan(plan)
        selection.value = plan.key
    }
    fun allocate(id: Long, name: String, limit: Long, expectedPeriodKey: String? = null) = change(R.string.budget_saved_limit) {
        val periodKey = activeKey()
        check(expectedPeriodKey == null || expectedPeriodKey == periodKey) { "Kỳ ngân sách đã thay đổi" }
        budgets.setLimit(BudgetLimit(periodKey, id, name, limit))
    }
    fun removeLimit(categoryId: Long) {
        if (action.value.busy || action.value.pendingRemoval != null || !state.value.ready) return
        action.value = action.value.copy(busy = true, message = null, messageRes = null)
        viewModelScope.launch {
            try {
                val removed = budgets.removeLimit(activeKey(), categoryId)
                if (removed == null) {
                    action.value = action.value.copy(busy = false, message = "Không tìm thấy hạn mức", messageRes = null)
                    return@launch
                }
                val deadline = monotonicTime() + UNDO_WINDOW_MILLIS
                action.value = action.value.copy(
                    busy = false,
                    message = null,
                    messageRes = null,
                    pendingRemoval = removed,
                    undoDeadline = deadline,
                )
                delay(UNDO_WINDOW_MILLIS)
                if (action.value.pendingRemoval == removed && action.value.undoDeadline == deadline) {
                    action.value = action.value.copy(pendingRemoval = null, undoDeadline = null)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                action.value = action.value.copy(
                    busy = false,
                    message = error.message ?: "Không xóa được hạn mức",
                    messageRes = null,
                )
            }
        }
    }

    fun undoRemoval() {
        val snapshot = action.value.pendingRemoval ?: return
        val deadline = action.value.undoDeadline ?: return
        if (action.value.busy || monotonicTime() >= deadline) return
        action.value = action.value.copy(busy = true, message = null, messageRes = null)
        viewModelScope.launch {
            try {
                budgets.setLimit(snapshot)
                action.value = action.value.copy(
                    busy = false,
                    message = "Đã khôi phục hạn mức ${snapshot.name}",
                    messageRes = null,
                    pendingRemoval = null,
                    undoDeadline = null,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                action.value = action.value.copy(
                    busy = false,
                    message = error.message ?: "Không khôi phục được hạn mức",
                    messageRes = null,
                )
            }
        }
    }
    fun toggleAlert(id: Long) = change(R.string.budget_updated_alert) {
        budgets.toggleAlerts(activeKey(), id)
    }
    fun transfer(from: Long, to: Long, amount: Long) = change(R.string.budget_transferred_limit) {
        budgets.transfer(activeKey(), from, to, amount)
    }
    fun goal(name: String, target: Long, daily: Long) = change(R.string.budget_created_goal) {
        savings.createGoal(name, target, daily)
    }
    fun updateGoal(id: Long, name: String, target: Long, daily: Long) = change(R.string.budget_updated_goal) {
        savings.updateGoal(id, name, target, daily)
    }
    fun contribute(id: Long, amount: Long) = change(if (amount < 0) R.string.budget_withdrew_from_goal else R.string.budget_deposited_to_goal) {
        savings.contribute(id, amount)
    }

    private companion object {
        const val UNDO_WINDOW_MILLIS = 5_000L
    }
}
