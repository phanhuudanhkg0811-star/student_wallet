package com.example.student_wallet.feature.transaction.recurring

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.example.student_wallet.core.data.local.AppDatabase
import com.example.student_wallet.core.data.local.DatabaseSeedCallback
import com.example.student_wallet.core.data.local.entity.CategoryEntity
import com.example.student_wallet.core.data.repository.OfflineTransactionRepository
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.TransactionType
import java.io.File
import java.time.YearMonth
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecurringStoreTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
        .addCallback(DatabaseSeedCallback()).build()
    private val repository = OfflineTransactionRepository(db.transactionDao(), db.categoryDao())
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val file = File(context.cacheDir, "${UUID.randomUUID()}.preferences_pb")
    private val data = PreferenceDataStoreFactory.create(scope = scope) { file }
    private var scheduled = false
    private val scheduler = object : ExpenseScheduler {
        override suspend fun ensure(now: ZonedDateTime) { scheduled = true }
        override suspend fun reschedule(now: ZonedDateTime) { scheduled = true }
        override suspend fun cancel() { scheduled = false }
    }
    private val store = RecurringStore(data, db, repository, scheduler)
    private val january = ZonedDateTime.parse("2028-01-15T10:00:00+07:00")
    private val rent = MonthlyExpense("Tiền phòng", 2500000, 31, 1, PaymentMethod.BANK_TRANSFER)

    @After fun close() {
        db.close()
        scope.cancel()
        file.delete()
    }

    @Test fun lateAndConcurrentRunsPostEachMonthOnceAndRespectDeletion() = runBlocking {
        store.add(rent, january)
        assertTrue(scheduled)
        assertEquals(0, store.postDue(january))
        val now = january.plusMonths(3)
        val one = async { store.postDue(now) }
        val two = async { store.postDue(now) }
        assertEquals(3, one.await() + two.await())
        val rows = repository.observeTransactions().first()
        assertEquals(listOf(31, 29, 31), rows.map {
            java.time.Instant.ofEpochMilli(it.timestampEpochMillis).atZone(now.zone).dayOfMonth
        })
        assertTrue(rows.all { it.amount == rent.amount && it.type == TransactionType.EXPENSE &&
            it.note == rent.name && it.paymentMethod == rent.payment })
        repository.softDelete(rows.first().id)
        repository.deletePermanently(rows.first().id)
        val reopened = RecurringStore(data, db, repository, scheduler)
        assertEquals(0, reopened.postDue(now))
        val plan = reopened.schedules.first().single()
        assertEquals(YearMonth.of(2028, 4), plan.month)
        reopened.remove(plan.id)
        assertTrue(!scheduled)
        assertEquals(0, reopened.postDue(now.plusYears(1)))
        assertEquals(2, repository.observeTransactions().first().size)
    }

    @Test fun recoveryDistinguishesCommittedAndRolledBackInsertions() = runBlocking {
        store.add(rent, january)
        store.add(rent.copy(name = "Điện"), january)
        val plans = store.schedules.first()
        val category = repository.observeCategories().first().first { it.id == rent.categoryId }
        val id = repository.addTransaction(plans.first().transaction(category, january.zone))
        data.edit { prefs ->
            plans.forEachIndexed { index, plan ->
                val key = stringPreferencesKey(plan.id)
                prefs[key] = JSONObject(prefs[key]!!).put("pending", id + index).toString()
            }
        }
        store.postDue(january.plusMonths(1))
        assertEquals(listOf("Tiền phòng", "Điện"), repository.observeTransactions().first().map { it.note }.sorted())
        assertTrue(store.schedules.first().all { it.pendingId == null && it.month == YearMonth.of(2028, 2) })
    }

    @Test fun missingCategoryAdvancesEveryDueMonthWithoutBackfill() = runBlocking {
        store.add(rent, january)
        db.openHelper.writableDatabase.execSQL(
            "DELETE FROM categories WHERE id = ?",
            arrayOf<Any>(rent.categoryId),
        )

        assertEquals(0, store.postDue(january.plusMonths(2)))
        assertTrue(repository.observeTransactions().first().isEmpty())
        assertEquals(YearMonth.of(2028, 3), store.schedules.first().single().month)

        db.categoryDao().insert(CategoryEntity(
            id = rent.categoryId,
            name = "Food recreated",
            emoji = "F",
            type = TransactionType.EXPENSE.name,
            colorHex = 0xFF008000,
        ))
        assertEquals(0, store.postDue(january.plusMonths(2)))
        assertTrue(repository.observeTransactions().first().isEmpty())

        assertEquals(1, store.postDue(january.plusMonths(3)))
        assertEquals(1, repository.observeTransactions().first().size)
        assertEquals(YearMonth.of(2028, 4), store.schedules.first().single().month)
    }

    @Test fun recoveryDoesNotDuplicateWhenTimezoneChanges() = runBlocking {
        store.add(rent, january)
        val plan = store.schedules.first().single()
        val category = repository.observeCategories().first().first { it.id == rent.categoryId }
        val id = repository.addTransaction(plan.transaction(category, ZoneOffset.ofHours(7)))
        data.edit { prefs ->
            val key = stringPreferencesKey(plan.id)
            prefs[key] = JSONObject(prefs[key]!!).put("pending", id).toString()
        }
        val movedZoneNow = ZonedDateTime.parse("2028-02-15T10:00:00+09:00")
        store.postDue(movedZoneNow)
        assertEquals(1, repository.observeTransactions().first().size)
        val updated = store.schedules.first().single()
        assertEquals(null, updated.pendingId)
        assertEquals(YearMonth.of(2028, 2), updated.month)
    }
}
