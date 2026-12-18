package com.example.student_wallet.feature.budget

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.student_wallet.core.domain.repository.BudgetLimit
import com.example.student_wallet.core.domain.repository.BudgetPlan
import com.example.student_wallet.core.domain.repository.BudgetRepository
import com.example.student_wallet.core.domain.repository.SavingGoalRepository
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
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
    val pendingRemoval: BudgetLimit? = null,
    val undoDeadline: Long? = null,
)

class BudgetViewModel(
    private val budgets: BudgetRepository,
    private val savings: SavingGoalRepository,
) : ViewModel() {
    internal var monotonicTime: () -> Long = { SystemClock.elapsedRealtime() }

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

    fun message(value: String?) { action.value = action.value.copy(message = value) }

    private fun change(success: String, operation: suspend () -> Unit) {
        if (action.value.busy || action.value.pendingRemoval != null || !state.value.ready) return
        action.value = action.value.copy(busy = true, message = null)
        viewModelScope.launch {
            try {
                operation()
                action.value = action.value.copy(busy = false, message = success)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                action.value = action.value.copy(busy = false, message = error.message ?: "Không lưu được thay đổi")
            }
        }
    }

    private fun activeKey(): String = state.value.workspace.period.let { "${it.start}/${it.end}" }

    fun plan(income: Long, start: LocalDate, end: LocalDate) = change("Đã lưu kỳ ngân sách") {
        val plan = BudgetPlan(start, end, income)
        budgets.savePlan(plan)
        selection.value = plan.key
    }
    fun allocate(id: Long, name: String, limit: Long, expectedPeriodKey: String? = null) = change("Đã lưu hạn mức") {
        val periodKey = activeKey()
        check(expectedPeriodKey == null || expectedPeriodKey == periodKey) { "Kỳ ngân sách đã thay đổi" }
        budgets.setLimit(BudgetLimit(periodKey, id, name, limit))
    }
    fun removeLimit(categoryId: Long) {
        if (action.value.busy || action.value.pendingRemoval != null || !state.value.ready) return
        action.value = action.value.copy(busy = true, message = null)
        viewModelScope.launch {
            try {
                val removed = budgets.removeLimit(activeKey(), categoryId)
                if (removed == null) {
                    action.value = action.value.copy(busy = false, message = "Không tìm thấy hạn mức")
                    return@launch
                }
                val deadline = monotonicTime() + UNDO_WINDOW_MILLIS
                action.value = action.value.copy(
                    busy = false,
                    message = null,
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
                action.value = action.value.copy(busy = false, message = error.message ?: "Không xóa được hạn mức")
            }
        }
    }

    fun undoRemoval() {
        val snapshot = action.value.pendingRemoval ?: return
        val deadline = action.value.undoDeadline ?: return
        if (action.value.busy || monotonicTime() >= deadline) return
        action.value = action.value.copy(busy = true, message = null)
        viewModelScope.launch {
            try {
                budgets.setLimit(snapshot)
                action.value = action.value.copy(
                    busy = false,
                    message = "Đã khôi phục hạn mức ${snapshot.name}",
                    pendingRemoval = null,
                    undoDeadline = null,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                action.value = action.value.copy(busy = false, message = error.message ?: "Không khôi phục được hạn mức")
            }
        }
    }
    fun toggleAlert(id: Long) = change("Đã cập nhật cảnh báo") {
        budgets.toggleAlerts(activeKey(), id)
    }
    fun transfer(from: Long, to: Long, amount: Long) = change("Đã điều chuyển hạn mức") {
        budgets.transfer(activeKey(), from, to, amount)
    }
    fun goal(name: String, target: Long, daily: Long) = change("Đã tạo hũ tiết kiệm") {
        savings.createGoal(name, target, daily)
    }
    fun updateGoal(id: Long, name: String, target: Long, daily: Long) = change("Đã cập nhật mục tiêu") {
        savings.updateGoal(id, name, target, daily)
    }
    fun contribute(id: Long, amount: Long) = change(if (amount < 0) "Đã rút về ví" else "Đã nạp vào hũ") {
        savings.contribute(id, amount)
    }

    private companion object {
        const val UNDO_WINDOW_MILLIS = 5_000L
    }
}
