package com.example.student_wallet.feature.transaction.recurring

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.withTransaction
import com.example.student_wallet.core.data.local.AppDatabase
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.repository.TransactionRepository
import java.time.YearMonth
import java.time.ZonedDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal val Context.expenseSchedules by preferencesDataStore("monthly_expenses")

internal interface RecurringScheduleStore {
    val schedules: Flow<List<ExpenseSchedule>>
    /** Strict read flow that propagates DataStore and corrupt-entry errors without returning empty. */
    val strictSchedules: Flow<List<ExpenseSchedule>> get() = schedules
    suspend fun add(expense: MonthlyExpense, now: ZonedDateTime = ZonedDateTime.now())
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
        .catch { emit(emptyList()) }

    override val strictSchedules: Flow<List<ExpenseSchedule>> = data.data
        .map { it.toSchedulesStrict() }

    private fun parseScheduleEntry(keyName: String, raw: String): ExpenseSchedule {
        val json = JSONObject(raw)
        val pending = if (json.has("pending") && !json.isNull("pending")) {
            json.optLong("pending").takeIf { it > 0L }
        } else {
            null
        }
        return ExpenseSchedule(
            keyName,
            MonthlyExpense(
                json.getString("name"),
                json.getLong("amount"),
                json.getInt("day"),
                json.getLong("category"),
                PaymentMethod.valueOf(json.getString("payment")),
            ),
            YearMonth.parse(json.getString("month")),
            pending,
        )
    }

    private fun Preferences.toSchedules(): List<ExpenseSchedule> =
        asMap().mapNotNull { (key, value) ->
            val raw = value as? String ?: return@mapNotNull null
            runCatching { parseScheduleEntry(key.name, raw) }.getOrNull()
        }.sortedBy { it.date }

    private fun Preferences.toSchedulesStrict(): List<ExpenseSchedule> =
        asMap().map { (key, value) ->
            val raw = value as? String
                ?: throw IllegalStateException("Non-string recurring entry for key ${key.name}")
            parseScheduleEntry(key.name, raw)
        }.sortedBy { it.date }

    private suspend fun save(plan: ExpenseSchedule) {
        val json = with(plan.expense) {
            JSONObject().put("name", name).put("amount", amount).put("day", day)
                .put("category", categoryId).put("payment", payment.name)
                .put("month", plan.month.toString()).put("pending", plan.pendingId)
        }
        data.edit { it[stringPreferencesKey(plan.id)] = json.toString() }
    }

    override suspend fun add(expense: MonthlyExpense, now: ZonedDateTime) = mutex.withLock {
        require(repository.observeCategories().first().any {
            it.id == expense.categoryId && it.type == TransactionType.EXPENSE
        })
        scheduler.ensure(now)
        save(expense.start(now))
    }

    override suspend fun remove(id: String) = mutex.withLock {
        val remaining = data.edit { it.remove(stringPreferencesKey(id)) }
        if (remaining.asMap().isEmpty()) scheduler.cancel()
    }

    suspend fun postDue(now: ZonedDateTime): Int = withContext(Dispatchers.IO) {
        mutex.withLock {
            val plans = exportAllLocked()
            if (plans.isEmpty()) {
                scheduler.cancel()
                return@withLock 0
            }
            val categories = repository.observeCategories().first()
                .filter { it.type == TransactionType.EXPENSE }.associateBy { it.id }
            var count = 0
            for (initial in plans) {
                var plan = initial
                while (plan.due(now.zone) <= now) {
                    val category = categories[plan.expense.categoryId]
                    if (category == null) {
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
                        val committed = plan.pendingId?.let { id ->
                            ledger.openHelper.writableDatabase.query(
                                "SELECT 1 FROM transactions WHERE id = ?",
                                arrayOf(id),
                            ).use { it.moveToFirst() }
                        } == true
                        if (!committed) {
                            val id = repository.addTransaction(transaction)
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
        exportAllLocked()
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

    /** Reads schedules under the existing lock without suppressing DataStore read errors. */
    suspend fun exportAllLocked(): List<ExpenseSchedule> = data.data.first().toSchedules()

    suspend fun pauseSchedulingLocked() = scheduler.cancel()

    /** Re-reads the real store (a read error throws instead of looking empty) and matches the worker to it. */
    suspend fun resumeSchedulingLocked(now: ZonedDateTime = ZonedDateTime.now()) {
        if (exportAllLocked().isNotEmpty()) {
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
                val json = with(plan.expense) {
                    JSONObject().put("name", name).put("amount", amount).put("day", day)
                        .put("category", categoryId).put("payment", payment.name)
                        .put("month", plan.month.toString())
                }
                prefs[stringPreferencesKey(plan.id)] = json.toString()
            }
        }
    }
}
