package com.example.student_wallet.feature.budget

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

data class BudgetUiState(val workspace: BudgetWorkspace = BudgetWorkspace(), val ready: Boolean = false, val busy: Boolean = false, val message: String? = null)

class BudgetViewModel(application: Application) : AndroidViewModel(application) {
    private val store = BudgetDraftStore(application)
    private val mutableState = MutableStateFlow(BudgetUiState())
    val state = mutableState.asStateFlow()
    init {
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { store.load() } }
                .onSuccess { mutableState.value = BudgetUiState(workspace = it, ready = true) }
                .onFailure { mutableState.value = BudgetUiState(message = "Không đọc được bản nháp. Chưa cho phép ghi đè dữ liệu.") }
        }
    }
    fun message(value: String?) { mutableState.value = mutableState.value.copy(message = value) }
    private fun change(success: String, update: (BudgetWorkspace) -> BudgetWorkspace) {
        if (!mutableState.value.ready || mutableState.value.busy) return
        val next = runCatching { update(mutableState.value.workspace) }.getOrElse { message(it.message ?: "Dữ liệu không hợp lệ"); return }
        mutableState.value = mutableState.value.copy(busy = true)
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { store.save(next) } }
                .onSuccess { mutableState.value = BudgetUiState(next, ready = true, message = success) }
                .onFailure { mutableState.value = mutableState.value.copy(busy = false, message = it.message ?: "Lỗi lưu bản nháp") }
        }
    }
    fun plan(income: Long, start: LocalDate, end: LocalDate) = change("Đã lưu kỳ ngân sách nháp") { old ->
        old.selectPlan(BudgetPeriod(start, end), income)
    }
    fun allocate(id: Long, name: String, limit: Long) = change("Đã lưu hạn mức nháp") { old ->
        val allocations = old.allocations.filterNot { it.categoryId == id } + Allocation(id, name, limit, old.allocations.find { it.categoryId == id }?.alerts ?: true)
        BudgetEngine.validate(old.income, allocations)
        old.copy(allocations = allocations)
    }
    fun toggleAlert(id: Long) = change("Đã cập nhật cảnh báo") { old ->
        old.copy(allocations = old.allocations.map { if (it.categoryId == id) it.copy(alerts = !it.alerts) else it })
    }
    fun transfer(from: Long, to: Long, amount: Long, spending: List<Spending>) = change("Đã điều chuyển hạn mức nháp") { old ->
        val rows = spending.filter { old.period.contains(it.date) && !it.date.isAfter(LocalDate.now()) }
        old.copy(allocations = BudgetEngine.transfer(old.allocations, rows, from, to, amount), history = old.history + Reallocation(from, to, amount, LocalDate.now()))
    }
    fun goal(name: String, target: Long, daily: Long) = change("Đã tạo mục tiêu kế hoạch") { old ->
        require(name.isNotBlank() && name.length <= 100) { "Tên mục tiêu từ 1 đến 100 ký tự" }
        require(target in 1..BudgetEngine.MAX_AMOUNT && daily in 0..BudgetEngine.MAX_AMOUNT) { "Số tiền phải trong khoảng 0–999 triệu" }
        old.copy(goals = old.goals + SavingGoal((old.goals.maxOfOrNull { it.id } ?: 0) + 1, name.trim(), target, dailyDeposit = daily))
    }
    fun simulateDeposit(id: Long, amount: Long) = change("Đã cập nhật mô phỏng; ví thật không bị trừ tiền") { old ->
        require(amount > 0) { "Số tiền phải lớn hơn 0" }
        old.copy(goals = old.goals.map { goal -> if (goal.id != id) goal else {
            require(amount <= goal.target - goal.saved) { "Số tiền vượt phần còn thiếu của mục tiêu" }
            goal.copy(saved = goal.saved + amount)
        } })
    }
    fun markAlerts(events: List<AlertEvent>) = change("Đã ghi nhận các cảnh báo đang hiển thị") { old ->
        val keys = events.flatMap { event -> listOf(80, 90, 100).filter { it <= event.threshold }.map { event.key.substringBeforeLast('/') + "/$it" } }
        old.copy(delivered = old.delivered + keys)
    }
    fun review(draft: BankDraft) = change("Đã đánh dấu đã kiểm tra; chưa tạo giao dịch thật") { old ->
        require(draft.fingerprint !in old.reviewed) { "Thông báo này đã được kiểm tra" }
        old.copy(reviewed = old.reviewed + draft.fingerprint)
    }
}
