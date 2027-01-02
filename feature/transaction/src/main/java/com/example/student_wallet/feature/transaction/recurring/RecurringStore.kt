package com.example.student_wallet.feature.transaction.recurring

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.withTransaction
import com.example.student_wallet.core.data.local.AppDatabase
import com.example.student_wallet.core.data.local.entity.toDomain
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.readRecurrence
import com.example.student_wallet.core.domain.model.toJson
import java.time.LocalDate
import com.example.student_wallet.core.domain.repository.TransactionRepository
import java.time.YearMonth
import java.time.ZonedDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal val Context.expenseSchedules by preferencesDataStore("monthly_expenses")

internal enum class PlanAction { EDIT, PAUSE, SKIP }

internal interface RecurringScheduleStore {
    val schedules: Flow<List<ExpenseSchedule>>
    suspend fun add(expense: MonthlyExpense, now: ZonedDateTime = ZonedDateTime.now())
    suspend fun change(plan: ExpenseSchedule, action: PlanAction, updated: MonthlyExpense?): Unit = error("Unsupported")
    suspend fun remove(id: String)
}

internal class RecurringStore(
    private val data: DataStore<Preferences>,
    private val ledger: AppDatabase,
    private val repository: TransactionRepository,
    private val scheduler: ExpenseScheduler,
) : RecurringScheduleStore {
    // One instance shared by the screen and WorkManager. Removal waits for an in-flight posting.
    private val mutex = Mutex()
    override val schedules: Flow<List<ExpenseSchedule>> = data.data
        .map { it.toSchedules() }

    private fun Preferences.toSchedules(): List<ExpenseSchedule> =
        asMap().mapNotNull { (key, value) ->
            val raw = value as? String ?: return@mapNotNull null
            runCatching {
                val json = JSONObject(raw)
                val pending = if (json.has("pending") && !json.isNull("pending")) {
                    json.optLong("pending").takeIf { it > 0L }
                } else {
                    null
                }
                ExpenseSchedule(
                    key.name,
                    MonthlyExpense(
                        json.getString("name"),
                        json.getLong("amount"),
                        json.getInt("day"),
                        json.getLong("category"),
                        PaymentMethod.valueOf(json.getString("payment")),
                        json.optLong("walletId", 1L), json.readRecurrence(),
                    ),
                    YearMonth.parse(json.getString("month")),
                    pending, if (json.isNull("next")) null else LocalDate.parse(json.getString("next")),
                )
            }.getOrNull()
        }.sortedBy { it.date }

    private fun ExpenseSchedule.encode(): String = with(expense) {
        JSONObject().put("name", name).put("amount", amount).put("day", day)
            .put("category", categoryId).put("payment", payment.name).put("walletId", walletId)
            .put("month", month.toString()).put("pending", pendingId)
            .put("next", next?.toString()).put("rule", rule.toJson()).toString()
    }

    private suspend fun save(plan: ExpenseSchedule) {
        data.edit { it[stringPreferencesKey(plan.id)] = plan.encode() }
    }

    private suspend fun validate(expense: MonthlyExpense) {
        require(repository.observeCategories().first().any {
            it.id == expense.categoryId && it.type == expense.rule.type
        })
        val wallets = ledger.walletDao().wallets()
        require(wallets.isEmpty() || wallets.any { it.id == expense.walletId && !it.archived })
    }

    override suspend fun add(expense: MonthlyExpense, now: ZonedDateTime) = mutex.withLock {
        validate(expense)
        scheduler.ensure(now)
        save(expense.start(now))
    }

    override suspend fun change(plan: ExpenseSchedule, action: PlanAction, updated: MonthlyExpense?) = mutex.withLock {
        val now = ZonedDateTime.now()
        require(plan.pendingId == null && plan in data.data.first().toSchedules())
        val result = when (action) {
            PlanAction.PAUSE -> plan.togglePause(now)
            PlanAction.SKIP -> { require(plan.active); plan.advance() }
            PlanAction.EDIT -> {
                validate(requireNotNull(updated))
                updated.start(now).copy(id = plan.id)
            }
        }
        scheduler.ensure(now)
        save(result)
    }

    override suspend fun remove(id: String) = mutex.withLock {
        val remaining = data.edit { it.remove(stringPreferencesKey(id)) }
        if (remaining.asMap().isEmpty()) scheduler.cancel()
    }

    suspend fun postDue(now: ZonedDateTime): Int = withContext(Dispatchers.IO) {
        mutex.withLock {
            val plans = data.data.first().toSchedules()
            if (plans.isEmpty()) {
                scheduler.cancel()
                return@withLock 0
            }
            val categories = repository.observeCategories().first()
                .associateBy { it.id }
            var count = 0
            for (initial in plans) {
                var plan = initial
                while (plan.active && plan.due(now.zone) <= now) {
                    val category = categories[plan.expense.categoryId]
                    if (category == null || category.type != plan.expense.rule.type) {
                        // Missing categories make this occurrence non-actionable. Persist each
                        // advance so a later category recreation cannot backfill skipped months.
                        plan = plan.advance().copy(pendingId = null)
                        save(plan)
                        continue
                    }
                    val transaction = plan.transaction(category, now.zone)
                    ledger.withTransaction {
                        // Journal Room's generated ID before commit. If the process dies between
                        // commit and advancing the month, only replay a rolled-back insertion.
                        val dao = ledger.transactionDao()
                        val pending = plan.pendingId?.let { dao.findById(it)?.toDomain() }
                        if (pending == null || !plan.ownsPending(pending)) {
                            val start = plan.date.atStartOfDay(now.zone).toInstant().toEpochMilli()
                            val end = plan.date.plusDays(1).atStartOfDay(now.zone).toInstant().toEpochMilli()
                            val match = dao.between(start, end).firstOrNull { plan.expense.matchesEntry(it.toDomain()) }
                            val id = if (match == null) repository.addTransaction(transaction) else {
                                check(dao.linkSchedule(match.id, plan.id) == 1)
                                match.id
                            }
                            save(plan.copy(pendingId = id))
                        }
                    }
                    plan = plan.advance()
                    save(plan)
                    count++
                }
            }
            scheduler.reschedule(now)
            count
        }
    }

    suspend fun exportAll(): List<ExpenseSchedule> = mutex.withLock {
        data.data.first().toSchedules().map { plan ->
            // A backup can begin after a committed posting but before the journal was cleared.
            val row = plan.pendingId?.let { ledger.transactionDao().findById(it)?.toDomain() }
            if (row != null && plan.ownsPending(row)) plan.advance() else plan.copy(pendingId = null)
        }
    }

    suspend fun replaceAll(next: List<ExpenseSchedule>) = mutex.withLock { replaceAllLocked(next) }

    suspend fun pauseScheduling() = mutex.withLock { pauseSchedulingLocked() }

    suspend fun resumeScheduling(now: ZonedDateTime = ZonedDateTime.now()) = mutex.withLock {
        resumeSchedulingLocked(now)
    }

    /**
     * Runs [block] under the store's only lock. The lock is not reentrant: inside [block] use only
     * the `*Locked` operations below, never the public ones that lock again.
     */
    suspend fun <T> locked(block: suspend () -> T): T = mutex.withLock { block() }

    suspend fun pauseSchedulingLocked() = scheduler.cancel()

    /** Re-reads the real store (a read error throws instead of looking empty) and matches the worker to it. */
    suspend fun resumeSchedulingLocked(now: ZonedDateTime = ZonedDateTime.now()) {
        if (data.data.first().toSchedules().isNotEmpty()) {
            scheduler.reschedule(now)
        } else {
            scheduler.cancel()
        }
    }

    /** Strict read of every raw string entry (schedule key -> stored JSON, journal included). */
    suspend fun readRawLocked(): Map<String, String> = buildMap {
        for ((key, value) in data.data.first().asMap()) {
            val raw = value as? String
                ?: throw IllegalStateException("Non-string recurring entry for key ${key.name}")
            put(key.name, raw)
        }
    }

    /** Replaces the whole raw store in a single DataStore edit. */
    suspend fun writeRawLocked(entries: Map<String, String>) {
        data.edit { prefs ->
            prefs.clear()
            for ((key, value) in entries) prefs[stringPreferencesKey(key)] = value
        }
    }

    suspend fun replaceAllLocked(next: List<ExpenseSchedule>) {
        data.edit { prefs ->
            prefs.clear()
            for (plan in next) {
                prefs[stringPreferencesKey(plan.id)] = plan.encode()
            }
        }
    }
}
