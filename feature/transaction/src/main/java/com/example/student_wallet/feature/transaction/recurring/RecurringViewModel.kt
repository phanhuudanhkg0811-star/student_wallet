package com.example.student_wallet.feature.transaction.recurring

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

internal data class ScheduleAction(val busy: Boolean = false, val failed: Boolean = false, val added: Int = 0)

internal class RecurringViewModel(private val store: RecurringScheduleStore) : ViewModel() {
    private val mutableAction = MutableStateFlow(ScheduleAction())
    val action = mutableAction.asStateFlow()
    private val refresh = MutableStateFlow(0)
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val schedules = refresh.flatMapLatest {
        store.schedules.map<List<ExpenseSchedule>, List<ExpenseSchedule>?> { it }.catch {
            mutableAction.value = mutableAction.value.copy(failed = true)
            emit(null)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun retry() {
        mutableAction.value = mutableAction.value.copy(failed = false)
        refresh.value++
    }

    fun add(expense: MonthlyExpense) = change(adding = true) { store.add(expense) }

    fun changePlan(plan: ExpenseSchedule, action: PlanAction, updated: MonthlyExpense?) =
        change(adding = action == PlanAction.EDIT) { store.change(plan, action, updated) }

    fun remove(id: String) = change(adding = false) { store.remove(id) }

    private fun change(adding: Boolean, block: suspend () -> Unit) {
        val previous = mutableAction.value
        if (previous.busy) return
        mutableAction.value = previous.copy(busy = true, failed = false)
        viewModelScope.launch {
            try {
                block()
                mutableAction.value = ScheduleAction(added = previous.added + if (adding) 1 else 0)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutableAction.value = previous.copy(failed = true)
            }
        }
    }
}
