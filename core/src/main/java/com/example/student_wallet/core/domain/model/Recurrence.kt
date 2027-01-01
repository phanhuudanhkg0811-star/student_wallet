package com.example.student_wallet.core.domain.model

import java.time.LocalDate
import java.time.YearMonth
import org.json.JSONObject

enum class PeriodUnit { DAY, WEEK, MONTH, YEAR }

/** The original day remains the anchor across short months and leap years. */
data class Recurrence(
    val unit: PeriodUnit = PeriodUnit.MONTH,
    val interval: Int = 1,
    val type: TransactionType = TransactionType.EXPENSE,
    val until: LocalDate? = null,
    val remind: Int = 0,
    val paused: Boolean = false,
) {
    init {
        require(interval in 1..365 && remind in setOf(0, 1, 3, 7))
    }

    fun after(date: LocalDate, day: Int): LocalDate {
        val step = interval.toLong()
        return when (unit) {
            PeriodUnit.DAY -> date.plusDays(step)
            PeriodUnit.WEEK -> date.plusWeeks(step)
            PeriodUnit.MONTH, PeriodUnit.YEAR -> YearMonth.from(date)
                .plusMonths(if (unit == PeriodUnit.YEAR) 12 * step else step)
                .let { it.atDay(minOf(day, it.lengthOfMonth())) }
        }
    }

    fun dates(first: LocalDate, day: Int, through: LocalDate): Sequence<LocalDate> {
        if (paused) return emptySequence()
        val end = minOf(until ?: through, through)
        return generateSequence(first) { after(it, day) }.takeWhile { it <= end }
    }
}

fun Recurrence.toJson(): JSONObject = JSONObject().put("unit", unit.name).put("interval", interval)
    .put("type", type.name).put("until", until?.toString()).put("remind", remind).put("paused", paused)

fun JSONObject.readRecurrence(): Recurrence {
    val rule = optJSONObject("rule") ?: return Recurrence()
    return Recurrence(PeriodUnit.valueOf(rule.getString("unit")), rule.getInt("interval"),
        TransactionType.valueOf(rule.getString("type")),
        if (rule.isNull("until")) null else LocalDate.parse(rule.getString("until")),
        rule.getInt("remind"), rule.getBoolean("paused"))
}
