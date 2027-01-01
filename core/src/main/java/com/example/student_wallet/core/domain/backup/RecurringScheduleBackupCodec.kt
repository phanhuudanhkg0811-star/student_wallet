package com.example.student_wallet.core.domain.backup

import com.example.student_wallet.core.domain.model.AmountPolicy
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.Recurrence
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.model.toJson
import com.example.student_wallet.core.domain.model.readRecurrence
import java.time.LocalDate
import java.time.YearMonth
import org.json.JSONArray
import org.json.JSONObject

data class RecurringScheduleSnapshot(
    val id: String,
    val name: String,
    val amount: Long,
    val dayOfMonth: Int,
    val categoryId: Long,
    val paymentMethod: PaymentMethod,
    val nextDueMonth: YearMonth,
    val walletId: Long = 1L,
    val rule: Recurrence = Recurrence(),
    val next: LocalDate? = null,
)

data class RecurringRestorePlan(
    val validSchedules: List<RecurringScheduleSnapshot>,
    val skippedCount: Int,
)

/**
 * Pure-Kotlin codec for optional `recurring_schedules.json` entries inside `.wallet` v2 backups.
 */
object RecurringScheduleBackupCodec {
    const val ARCHIVE_ENTRY_NAME = "recurring_schedules.json"
    const val SCHEMA_VERSION = 1
    const val MAX_SCHEDULES = 500

    fun encode(schedules: List<RecurringScheduleSnapshot>): String {
        require(schedules.size <= MAX_SCHEDULES) { "Too many recurring schedules (max $MAX_SCHEDULES)" }
        val array = JSONArray()
        for (schedule in schedules) {
            require(schedule.id.isNotBlank()) { "Schedule id must not be blank" }
            require(schedule.name.isNotBlank()) { "Schedule name must not be blank" }
            require(schedule.amount in 1L..AmountPolicy.MAX_AMOUNT) { "Schedule amount out of range" }
            require(schedule.dayOfMonth in 1..31) { "Schedule dayOfMonth must be in 1..31" }
            require(schedule.categoryId > 0L) { "Schedule categoryId must be positive" }
            array.put(
                JSONObject()
                    .put("id", schedule.id)
                    .put("name", schedule.name)
                    .put("amount", schedule.amount)
                    .put("dayOfMonth", schedule.dayOfMonth)
                    .put("categoryId", schedule.categoryId)
                    .put("paymentMethod", schedule.paymentMethod.name)
                    .put("walletId", schedule.walletId)
                    .put("rule", schedule.rule.toJson())
                    .put("next", schedule.next?.toString())
                    .put("nextDueMonth", schedule.nextDueMonth.toString()),
            )
        }
        return JSONObject()
            .put("schemaVersion", SCHEMA_VERSION)
            .put("schedules", array)
            .toString()
    }

    fun decode(rawJson: String): Result<List<RecurringScheduleSnapshot>> = runCatching {
        val root = JSONObject(rawJson)
        val version = root.getInt("schemaVersion")
        require(version == SCHEMA_VERSION) { "Unsupported recurring backup schemaVersion: $version" }
        val array = root.getJSONArray("schedules")
        require(array.length() <= MAX_SCHEDULES) { "Recurring schedule count exceeds $MAX_SCHEDULES" }

        val byId = LinkedHashMap<String, RecurringScheduleSnapshot>()
        for (i in 0 until array.length()) {
            val item = array.getJSONObject(i)
            val id = item.getString("id").trim()
            val name = item.getString("name").trim()
            val amount = item.getLong("amount")
            val dayOfMonth = item.getInt("dayOfMonth")
            val categoryId = item.getLong("categoryId")
            val paymentMethod = PaymentMethod.valueOf(item.getString("paymentMethod"))
            val nextDueMonth = YearMonth.parse(item.getString("nextDueMonth"))

            require(id.isNotEmpty()) { "Blank schedule id at index $i" }
            require(name.isNotEmpty()) { "Blank schedule name at index $i" }
            require(amount in 1L..AmountPolicy.MAX_AMOUNT) { "Invalid amount at index $i" }
            require(dayOfMonth in 1..31) { "Invalid dayOfMonth at index $i" }
            require(categoryId > 0L) { "Invalid categoryId at index $i" }

            byId.putIfAbsent(
                id,
                RecurringScheduleSnapshot(
                    id = id,
                    name = name,
                    amount = amount,
                    dayOfMonth = dayOfMonth,
                    categoryId = categoryId,
                    paymentMethod = paymentMethod,
                    nextDueMonth = nextDueMonth,
                    rule = item.readRecurrence(),
                    next = if (item.isNull("next")) null else LocalDate.parse(item.getString("next")).also {
                        require(YearMonth.from(it) == nextDueMonth && it.year in 1900..9999)
                    },
                    walletId = item.optLong("walletId", 1L).also { require(it > 0) },
                ),
            )
        }
        byId.values.toList()
    }

    fun reconcileAgainstCategories(
        schedules: List<RecurringScheduleSnapshot>,
        restoredExpenseCategoryIds: Set<Long>,
        restoredIncomeCategoryIds: Set<Long> = emptySet(),
    ): RecurringRestorePlan {
        val (valid, skipped) = schedules.partition {
            it.categoryId in (if (it.rule.type == TransactionType.INCOME) restoredIncomeCategoryIds else restoredExpenseCategoryIds)
        }
        return RecurringRestorePlan(validSchedules = valid, skippedCount = skipped.size)
    }
}
