package com.example.student_wallet.feature.budget

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.ceil

data class BudgetPeriod(val start: LocalDate, val end: LocalDate) {
    init { require(!end.isBefore(start)) { "Ngày kết thúc phải sau ngày bắt đầu" } }
    fun contains(date: LocalDate) = !date.isBefore(start) && !date.isAfter(end)
}
data class Spending(val id: Long, val categoryId: Long, val name: String, val amount: Long, val date: LocalDate)
data class Allocation(val categoryId: Long, val name: String, val limit: Long, val alerts: Boolean = true)
data class BudgetSummary(val spent: Long, val remaining: Long, val dailySafe: Long, val daysLeft: Long)
data class Reallocation(val from: Long, val to: Long, val amount: Long, val date: LocalDate)
data class SavingGoal(val id: Long, val name: String, val target: Long, val saved: Long = 0, val dailyDeposit: Long = 0) {
    init { require(target > 0 && saved in 0..target && dailyDeposit >= 0) }
    fun forecast(today: LocalDate): LocalDate? = when {
        saved >= target -> today
        dailyDeposit == 0L -> null
        else -> today.plusDays(ceil((target - saved).toDouble() / dailyDeposit).toLong())
    }
}
data class AlertEvent(val key: String, val category: String, val threshold: Int)

object BudgetEngine {
    const val MAX_AMOUNT = 999_000_000L
    fun validate(income: Long, allocations: List<Allocation>) {
        require(income in 1..MAX_AMOUNT) { "Thu nhập kế hoạch phải từ 1 đến 999 triệu" }
        require(allocations.map { it.categoryId }.distinct().size == allocations.size)
        require(allocations.all { it.limit in 0..MAX_AMOUNT })
        require(allocations.sumOf { it.limit } <= income) { "Tổng hạn mức không được vượt thu nhập kế hoạch" }
    }
    fun summary(period: BudgetPeriod, limit: Long, spending: List<Spending>, today: LocalDate): BudgetSummary {
        require(limit >= 0)
        val spent = spending.filter { period.contains(it.date) && !it.date.isAfter(today) }.sumOf { it.amount }
        val remaining = limit - spent
        val start = if (today.isBefore(period.start)) period.start else today
        val days = if (start.isAfter(period.end)) 0 else ChronoUnit.DAYS.between(start, period.end) + 1
        return BudgetSummary(spent, remaining, if (days > 0) remaining.coerceAtLeast(0) / days else 0, days)
    }
    fun transfer(allocations: List<Allocation>, spending: List<Spending>, from: Long, to: Long, amount: Long): List<Allocation> {
        require(from != to && amount > 0) { "Chọn hai danh mục khác nhau và số tiền lớn hơn 0" }
        val source = allocations.single { it.categoryId == from }
        val target = allocations.single { it.categoryId == to }
        val spent = spending.filter { it.categoryId == from }.sumOf { it.amount }
        require(amount <= source.limit - spent) { "Chỉ được chuyển phần ngân sách chưa sử dụng" }
        require(target.limit <= MAX_AMOUNT - amount) { "Hạn mức nhận vượt 999 triệu" }
        return allocations.map { when (it.categoryId) {
            from -> it.copy(limit = it.limit - amount)
            to -> it.copy(limit = it.limit + amount)
            else -> it
        } }
    }
    fun alerts(period: BudgetPeriod, allocations: List<Allocation>, spending: List<Spending>, delivered: Set<String>): List<AlertEvent> =
        allocations.filter { it.alerts && it.limit > 0 }.mapNotNull { allocation ->
            val spent = spending.filter { it.categoryId == allocation.categoryId && period.contains(it.date) }.sumOf { it.amount }
            val threshold = listOf(100, 90, 80).firstOrNull { spent.toDouble() / allocation.limit >= it / 100.0 } ?: return@mapNotNull null
            val key = "${period.start}/${period.end}/${allocation.categoryId}/$threshold"
            // Sending the highest reached tier also consumes lower tiers in the controller.
            if (key in delivered) null else AlertEvent(key, allocation.name, threshold)
        }
    fun categoryTotals(spending: List<Spending>): Map<Long, Long> =
        spending.groupBy { it.categoryId }.mapValues { (_, rows) -> rows.sumOf { it.amount } }
    fun dailyTotals(period: BudgetPeriod, spending: List<Spending>): List<Pair<LocalDate, Long>> =
        generateSequence(period.start) { it.plusDays(1) }.takeWhile { !it.isAfter(period.end) }
            .map { date -> date to spending.filter { it.date == date }.sumOf { it.amount } }.toList()
}
