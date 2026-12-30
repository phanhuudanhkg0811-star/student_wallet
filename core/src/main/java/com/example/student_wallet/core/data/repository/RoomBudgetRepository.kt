package com.example.student_wallet.core.data.repository

import androidx.room.withTransaction
import com.example.student_wallet.core.data.local.AppDatabase
import com.example.student_wallet.core.data.local.entity.*
import com.example.student_wallet.core.domain.repository.*
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

internal object BudgetAlertTierPolicy {
    fun reachedTier(spent: Long, limit: Long): Int {
        if (limit <= 0L || spent <= 0L) return 0
        return listOf(100, 90, 80).firstOrNull { spent >= (limit * it + 99) / 100 } ?: 0
    }

    fun reconciledTier(previousTier: Int, spent: Long, newLimit: Long): Int =
        minOf(previousTier.coerceAtLeast(0), reachedTier(spent, newLimit))
}

internal fun transferSpendingCutoffMillis(periodEndExclusive: Long, now: Instant, zone: ZoneId): Long {
    val tomorrow = now.atZone(zone).toLocalDate().plusDays(1)
    return minOf(periodEndExclusive, tomorrow.atStartOfDay(zone).toInstant().toEpochMilli())
}

class RoomBudgetRepository(
    private val db: AppDatabase,
    private val transferClock: () -> Clock = { Clock.systemDefaultZone() },
) : BudgetRepository, SavingGoalRepository, NewBudgetWriter {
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
        val now = System.currentTimeMillis()
        val (start, end) = periodBoundsMillis(plan)
        val cutoff = minOf(end, now + 1)
        val spent = dao.spent(limit.categoryId, start, cutoff)
        val previousTier = before?.lastNotifiedTier ?: limit.lastNotifiedTier
        val nextTier = BudgetAlertTierPolicy.reconciledTier(previousTier, spent, limit.amount)
        dao.save(BudgetEntity(limit.periodKey, limit.categoryId, limit.name, limit.amount, before?.alerts ?: limit.alerts, nextTier))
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
        val clock = transferClock()
        val now = clock.instant()
        val nowMillis = now.toEpochMilli()
        val zone = clock.zone
        val (start, end) = periodBoundsMillis(plan, zone)
        val transferCutoff = transferSpendingCutoffMillis(end, now, zone)
        val reservedSpending = dao.spent(from, start, transferCutoff)
        require(amount <= source.amount - reservedSpending) { "Chỉ được chuyển phần ngân sách chưa sử dụng" }
        val alertCutoff = minOf(end, nowMillis + 1)
        val sourceSpent = if (alertCutoff == transferCutoff) reservedSpending else dao.spent(from, start, alertCutoff)
        val targetSpent = dao.spent(to, start, alertCutoff)
        val newSourceAmount = source.amount - amount
        val newTargetAmount = target.amount + amount
        dao.save(source.copy(
            amount = newSourceAmount,
            lastNotifiedTier = BudgetAlertTierPolicy.reconciledTier(source.lastNotifiedTier, sourceSpent, newSourceAmount),
        ))
        dao.save(target.copy(
            amount = newTargetAmount,
            lastNotifiedTier = BudgetAlertTierPolicy.reconciledTier(target.lastNotifiedTier, targetSpent, newTargetAmount),
        ))
        dao.insert(BudgetReallocationEntity(periodKey = periodKey, fromCategoryId = from, toCategoryId = to, amount = amount, at = nowMillis))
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

    private fun periodBoundsMillis(
        plan: BudgetPlanEntity,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Pair<Long, Long> {
        val start = LocalDate.parse(plan.start).atStartOfDay(zone).toInstant().toEpochMilli()
        val end = LocalDate.parse(plan.end).plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        return start to end
    }

    private companion object { const val MAX_AMOUNT = 999_000_000L }
}
