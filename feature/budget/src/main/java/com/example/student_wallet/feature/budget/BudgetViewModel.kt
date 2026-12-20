package com.example.student_wallet.feature.budget

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.student_wallet.core.domain.repository.BudgetLimit
import com.example.student_wallet.core.domain.repository.BudgetPlan
import com.example.student_wallet.core.domain.repository.BudgetRepository
import com.example.student_wallet.core.domain.repository.SavingGoalRepository
import com.example.student_wallet.feature.budget.R
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class BudgetUiState(
    val workspace: BudgetWorkspace = BudgetWorkspace(),
    val ready: Boolean = false,
    val busy: Boolean = false,
    val message: String? = null,
    val messageRes: Int? = null,
)

class BudgetViewModel(
    private val budgets: BudgetRepository,
    private val savings: SavingGoalRepository,
) : ViewModel() {
    private val selection = MutableStateFlow<String?>(null)
    private val action = MutableStateFlow(BudgetUiState())
    private val workspace = combine(
        budgets.observePlans(), budgets.observeBudgets(), budgets.observeMoves(), savings.observeGoals(), selection,
    ) { plans, limits, moves, goals, selected ->
        val today = LocalDate.now()
        fun snapshot(plan: BudgetPlan) = SavedBudgetPlan(
            BudgetPeriod(plan.start, plan.end), plan.income,
            limits.filter { it.periodKey == plan.key }.map { Allocation(it.categoryId, it.name, it.amount, it.alerts) },
            moves.filter { it.periodKey == plan.key }.map {
                Reallocation(it.from, it.to, it.amount, Instant.ofEpochMilli(it.at).atZone(ZoneId.systemDefault()).toLocalDate())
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

    val state = combine(workspace, action) { data, status ->
        status.copy(workspace = data, ready = true)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BudgetUiState())

    fun message(value: String?) { action.value = action.value.copy(message = value, messageRes = null) }

    private fun change(@StringRes successRes: Int, operation: suspend () -> Unit) {
        if (action.value.busy || !state.value.ready) return
        action.value = BudgetUiState(busy = true)
        viewModelScope.launch {
            try {
                operation()
                action.value = BudgetUiState(messageRes = successRes)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val errorMessage = error.message
                if (errorMessage != null) {
                    action.value = BudgetUiState(message = errorMessage)
                } else {
                    action.value = BudgetUiState(messageRes = R.string.budget_save_failed)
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
    fun allocate(id: Long, name: String, limit: Long) = change(R.string.budget_saved_limit) {
        budgets.setLimit(BudgetLimit(activeKey(), id, name, limit))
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
}
