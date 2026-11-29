package com.example.student_wallet.feature.budget

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

data class SavedBudgetPlan(val period: BudgetPeriod, val income: Long, val allocations: List<Allocation>, val history: List<Reallocation>)
data class BudgetWorkspace(
    val period: BudgetPeriod = BudgetPeriod(LocalDate.now().withDayOfMonth(1), LocalDate.now().withDayOfMonth(1).plusMonths(1).minusDays(1)),
    val income: Long = 0,
    val allocations: List<Allocation> = emptyList(),
    val goals: List<SavingGoal> = emptyList(),
    val history: List<Reallocation> = emptyList(),
    val delivered: Set<String> = emptySet(),
    val reviewed: Set<String> = emptySet(),
    val otherPlans: List<SavedBudgetPlan> = emptyList(),
)

internal fun BudgetWorkspace.selectPlan(period: BudgetPeriod, income: Long): BudgetWorkspace {
    require(java.time.temporal.ChronoUnit.DAYS.between(period.start, period.end) < 366) { "Kỳ ngân sách tối đa 366 ngày" }
    if (period == this.period) {
        BudgetEngine.validate(income, allocations)
        return copy(income = income)
    }
    val previous = otherPlans.find { it.period == period }
    val selectedAllocations = previous?.allocations ?: emptyList()
    BudgetEngine.validate(income, selectedAllocations)
    val archived = otherPlans.filterNot { it.period == period } +
        if (this.income > 0) listOf(SavedBudgetPlan(this.period, this.income, allocations, history)) else emptyList()
    return copy(income = income, period = period, allocations = selectedAllocations, history = previous?.history ?: emptyList(), otherPlans = archived)
}

/** Feature-owned planning drafts only. Never updates wallet balances or the shared Room schema. */
class BudgetDraftStore(context: Context) {
    private val preferences = context.getSharedPreferences("budget_planning_drafts_v1", Context.MODE_PRIVATE)
    fun load(): BudgetWorkspace {
        val raw = preferences.getString("workspace", null) ?: return BudgetWorkspace()
        val root = JSONObject(raw)
        return BudgetWorkspace(
            period = BudgetPeriod(LocalDate.parse(root.getString("start")), LocalDate.parse(root.getString("end"))),
            income = root.getLong("income"),
            allocations = root.getJSONArray("allocations").objects().map {
                Allocation(it.getLong("id"), it.getString("name"), it.getLong("limit"), it.getBoolean("alerts"))
            },
            goals = root.getJSONArray("goals").objects().map {
                SavingGoal(it.getLong("id"), it.getString("name"), it.getLong("target"), it.getLong("saved"), it.getLong("daily"))
            },
            history = root.getJSONArray("history").objects().map {
                Reallocation(it.getLong("from"), it.getLong("to"), it.getLong("amount"), LocalDate.parse(it.getString("date")))
            },
            delivered = root.getJSONArray("delivered").strings(),
            reviewed = root.getJSONArray("reviewed").strings(),
            otherPlans = root.optJSONArray("otherPlans")?.objects()?.map { plan ->
                SavedBudgetPlan(
                    BudgetPeriod(LocalDate.parse(plan.getString("start")), LocalDate.parse(plan.getString("end"))),
                    plan.getLong("income"),
                    plan.getJSONArray("allocations").objects().map { Allocation(it.getLong("id"), it.getString("name"), it.getLong("limit"), it.getBoolean("alerts")) },
                    plan.getJSONArray("history").objects().map { Reallocation(it.getLong("from"), it.getLong("to"), it.getLong("amount"), LocalDate.parse(it.getString("date"))) },
                )
            } ?: emptyList(),
        )
    }
    fun save(workspace: BudgetWorkspace) {
        val root = JSONObject().put("start", workspace.period.start).put("end", workspace.period.end).put("income", workspace.income)
            .put("allocations", JSONArray().apply { workspace.allocations.forEach { add -> put(JSONObject()
                .put("id", add.categoryId).put("name", add.name).put("limit", add.limit).put("alerts", add.alerts)) } })
            .put("goals", JSONArray().apply { workspace.goals.forEach { goal -> put(JSONObject()
                .put("id", goal.id).put("name", goal.name).put("target", goal.target).put("saved", goal.saved).put("daily", goal.dailyDeposit)) } })
            .put("history", JSONArray().apply { workspace.history.forEach { row -> put(JSONObject()
                .put("from", row.from).put("to", row.to).put("amount", row.amount).put("date", row.date)) } })
            .put("delivered", JSONArray(workspace.delivered.toList())).put("reviewed", JSONArray(workspace.reviewed.toList()))
            .put("otherPlans", JSONArray().apply { workspace.otherPlans.forEach { plan -> put(JSONObject()
                .put("start", plan.period.start).put("end", plan.period.end).put("income", plan.income)
                .put("allocations", JSONArray().apply { plan.allocations.forEach { row -> put(JSONObject().put("id", row.categoryId).put("name", row.name).put("limit", row.limit).put("alerts", row.alerts)) } })
                .put("history", JSONArray().apply { plan.history.forEach { row -> put(JSONObject().put("from", row.from).put("to", row.to).put("amount", row.amount).put("date", row.date)) } })) } })
        check(preferences.edit().putString("workspace", root.toString()).commit()) { "Không lưu được bản nháp" }
    }
    private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }
    private fun JSONArray.strings() = (0 until length()).map { getString(it) }.toSet()
}
