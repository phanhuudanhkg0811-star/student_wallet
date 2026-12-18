package com.example.student_wallet.core.data.repository

import androidx.room.withTransaction
import com.example.student_wallet.core.data.local.AppDatabase
import com.example.student_wallet.core.data.local.entity.*
import com.example.student_wallet.core.domain.repository.*
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

class RoomBudgetRepository(private val db: AppDatabase) : BudgetRepository, SavingGoalRepository, NewBudgetWriter {
    private val dao = db.budgetDao()

    override fun observePlans() = dao.observePlans().map { rows ->
        rows.map { BudgetPlan(LocalDate.parse(it.start), LocalDate.parse(it.end), it.income) }
    }
    override fun observeBudgets() = dao.observeLimits().map { rows ->
        rows.map { BudgetLimit(it.periodKey, it.categoryId, it.name, it.amount, it.alerts, it.lastNotifiedTier) }
    }
    override fun observeMoves() = dao.observeMoves().map { rows ->
        rows.map { BudgetMove(it.periodKey, it.fromCategoryId, it.toCategoryId, it.amount, it.at) }
    }
    override fun observeMonthlyTotalLimit(yearMonth: YearMonth) =
        combine(observePlans(), observeBudgets()) { plans, limits ->
            // A calendar-month plan is the canonical source for the monthly widget.
            val plan = plans.firstOrNull { it.start == yearMonth.atDay(1) && it.end == yearMonth.atEndOfMonth() }
            plan?.let { selected -> limits.filter { it.periodKey == selected.key }.sumOf { it.amount }.takeIf { it > 0 } }
        }

    override suspend fun create(plan: BudgetPlan, limits: List<BudgetLimit>) = db.withTransaction {
        require(dao.plan(plan.key) == null && dao.limits(plan.key).isEmpty()) {
            "Kỳ này đã có ngân sách. Bạn có thể điều chỉnh trong tab Ngân sách."
        }
        require(limits.map { it.categoryId }.distinct().size == limits.size)
        require(limits.all { it.periodKey == plan.key && it.categoryId > 0 })
        savePlan(plan)
        limits.forEach { setLimit(it) }
    }

    override suspend fun savePlan(plan: BudgetPlan) = db.withTransaction {
        require(!plan.end.isBefore(plan.start) && ChronoUnit.DAYS.between(plan.start, plan.end) < 366) { "Kỳ ngân sách tối đa 366 ngày" }
        require(plan.income in 1..MAX_AMOUNT && dao.limits(plan.key).sumOf { it.amount } <= plan.income) { "Thu nhập dự kiến phải đủ cho các hạn mức đã đặt" }
        dao.save(BudgetPlanEntity(plan.key, plan.start.toString(), plan.end.toString(), plan.income))
    }

    override suspend fun setLimit(limit: BudgetLimit) = db.withTransaction {
        val plan = requireNotNull(dao.plan(limit.periodKey)) { "Hãy lưu kỳ ngân sách trước" }
        val existing = dao.limits(limit.periodKey)
        require(limit.amount in 0..MAX_AMOUNT && existing.filterNot { it.categoryId == limit.categoryId }.sumOf { it.amount } + limit.amount <= plan.income) {
            "Tổng hạn mức không được vượt thu nhập dự kiến"
        }
        val before = existing.find { it.categoryId == limit.categoryId }
        dao.save(BudgetEntity(limit.periodKey, limit.categoryId, limit.name, limit.amount, before?.alerts ?: limit.alerts, before?.lastNotifiedTier ?: limit.lastNotifiedTier))
    }

    override suspend fun removeLimit(periodKey: String, categoryId: Long): BudgetLimit? = db.withTransaction {
        val existing = dao.limits(periodKey).find { it.categoryId == categoryId } ?: return@withTransaction null
        if (dao.removeLimit(periodKey, categoryId) == 0) return@withTransaction null
        BudgetLimit(existing.periodKey, existing.categoryId, existing.name, existing.amount, existing.alerts, existing.lastNotifiedTier)
    }

    override suspend fun toggleAlerts(periodKey: String, categoryId: Long) = dao.toggleAlerts(periodKey, categoryId)
    override suspend fun markNotified(periodKey: String, categoryId: Long, tier: Int) {
        require(tier in listOf(80, 90, 100))
        dao.markNotified(periodKey, categoryId, tier)
    }

    override suspend fun transfer(periodKey: String, from: Long, to: Long, amount: Long) = db.withTransaction {
        require(from != to && amount > 0) { "Chọn hai danh mục khác nhau và nhập số tiền dương" }
        val plan = requireNotNull(dao.plan(periodKey))
        val limits = dao.limits(periodKey)
        val source = requireNotNull(limits.find { it.categoryId == from })
        val target = requireNotNull(limits.find { it.categoryId == to })
        val zone = ZoneId.systemDefault()
        val start = LocalDate.parse(plan.start).atStartOfDay(zone).toInstant().toEpochMilli()
        val end = LocalDate.parse(plan.end).plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val now = System.currentTimeMillis()
        val spent = dao.spent(from, start, minOf(end, now + 1))
        require(amount <= source.amount - spent) { "Chỉ được chuyển phần ngân sách chưa sử dụng" }
        dao.save(source.copy(amount = source.amount - amount))
        dao.save(target.copy(amount = target.amount + amount))
        dao.insert(BudgetReallocationEntity(periodKey = periodKey, fromCategoryId = from, toCategoryId = to, amount = amount, at = now))
    }

    override fun observeGoals() = dao.observeGoals().map { rows ->
        rows.map { WalletSavingGoal(it.id, it.name, it.target, it.saved, it.daily) }
    }
    override fun observeTotalSavedAmount() = dao.observeTotalSaved()

    private fun validateGoalInput(name: String, target: Long, daily: Long) {
        require(name.isNotBlank() && name.length <= 100 && target in 1..MAX_AMOUNT && daily in 0..MAX_AMOUNT) {
            "Kiểm tra tên và số tiền mục tiêu"
        }
    }

    override suspend fun createGoal(name: String, target: Long, daily: Long) {
        validateGoalInput(name, target, daily)
        dao.save(SavingGoalEntity(name = name.trim(), target = target, saved = 0, daily = daily))
    }

    override suspend fun updateGoal(id: Long, name: String, target: Long, daily: Long) = db.withTransaction {
        validateGoalInput(name, target, daily)
        val goal = requireNotNull(dao.goal(id)) { "Không tìm thấy mục tiêu" }
        require(target >= goal.saved) { "Số tiền mục tiêu không được nhỏ hơn số đã tiết kiệm" }
        dao.save(goal.copy(name = name.trim(), target = target, daily = daily))
    }

    override suspend fun contribute(id: Long, amount: Long, note: String) = db.withTransaction {
        require(amount != 0L) { "Số tiền phải khác 0" }
        val goal = requireNotNull(dao.goal(id))
        val now = System.currentTimeMillis()
        if (amount > 0) {
            require(amount <= goal.target - goal.saved) { "Số tiền vượt phần còn thiếu của mục tiêu" }
            require(amount <= dao.walletBalance(now) - dao.totalSaved()) { "Ví không đủ số dư khả dụng" }
        } else {
            require(amount >= -goal.saved) { "Số tiền vượt số dư trong hũ" }
        }
        dao.save(goal.copy(saved = goal.saved + amount))
        dao.insert(SavingContributionEntity(goalId = id, amount = amount, at = now, note = note))
    }

    private companion object { const val MAX_AMOUNT = 999_000_000L }
}
