package com.example.student_wallet.feature.transaction.recurring

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.example.student_wallet.core.data.local.AppDatabase
import com.example.student_wallet.core.data.local.DatabaseSeedCallback
import com.example.student_wallet.core.data.local.entity.CategoryEntity
import com.example.student_wallet.core.data.repository.OfflineTransactionRepository
import com.example.student_wallet.core.domain.backup.RecurringScheduleSnapshot
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.repository.TransactionRepository
import java.io.File
import java.io.IOException
import java.time.YearMonth
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class RecurringStoreTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
        .addCallback(DatabaseSeedCallback()).build()
    private val repository = OfflineTransactionRepository(db.transactionDao(), db.categoryDao())
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val file = File(context.cacheDir, "${UUID.randomUUID()}.preferences_pb")
    private val preferences = PreferenceDataStoreFactory.create(scope = scope) { file }
    private val failNextRead = AtomicBoolean(false)
    private val data = object : DataStore<Preferences> by preferences {
        override val data = flow {
            if (failNextRead.getAndSet(false)) throw IOException("Injected recurring read failure")
            emitAll(preferences.data)
        }
    }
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

    @Test fun failedReadKeepsWorkerScheduled() = runBlocking {
        store.add(rent, january)
        val original = store.schedules.first().single()
        val now = january.plusMonths(1)
        assertTrue(scheduled)
        failNextRead.set(true)

        try {
            store.postDue(now)
            fail("Expected IOException from posting")
        } catch (_: IOException) {
            // Expected
        }
        assertTrue(scheduled)
        assertTrue(repository.observeTransactions().first().isEmpty())
        assertEquals(original.month, store.schedules.first().single().month)

        assertEquals(1, store.postDue(now))
        assertEquals(0, store.postDue(now))
        assertEquals(1, repository.observeTransactions().first().size)
    }

    @Test fun failedExportReadPropagates() = runBlocking {
        store.add(rent, january)
        val original = store.schedules.first().single()
        failNextRead.set(true)

        try {
            store.exportAll()
            fail("Expected IOException from export")
        } catch (_: IOException) {
            // Expected
        }
        assertEquals(listOf(original), store.exportAll())
    }

    @Test fun emptyStoreStillCancels() = runBlocking {
        scheduler.ensure(january)
        assertTrue(scheduled)

        assertEquals(0, store.postDue(january))
        assertFalse(scheduled)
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

    @Test fun exportWaitsForPost() = runBlocking {
        withTimeout(10_000) {
            val posterInside = CompletableDeferred<Unit>()
            val releasePoster = CompletableDeferred<Unit>()
            val gatedRepo = object : TransactionRepository by repository {
                override suspend fun addTransaction(transaction: Transaction): Long {
                    posterInside.complete(Unit)
                    releasePoster.await()
                    return repository.addTransaction(transaction)
                }
            }
            val gatedStore = RecurringStore(data, db, gatedRepo, scheduler)
            val adapter = RecurringBackupAdapter(gatedStore)
            gatedStore.add(rent, january)

            val post = async { gatedStore.postDue(january.plusMonths(1)) }
            posterInside.await()
            val exportEntered = CompletableDeferred<Unit>()
            val export = async(start = CoroutineStart.UNDISPATCHED) {
                adapter.withRestoreLock { session ->
                    exportEntered.complete(Unit)
                    session.exportSnapshotLocked()
                }
            }
            assertFalse("Export entered while posting held the lock", exportEntered.isCompleted)

            releasePoster.complete(Unit)
            assertEquals(1, post.await())
            val snapshots = export.await()
            assertEquals(adapter.exportSnapshot(), snapshots)
            assertEquals(YearMonth.of(2028, 2), snapshots.single().nextDueMonth)
            assertEquals(1, repository.observeTransactions().first().size)
        }
    }

    @Test fun postWaitsForExport() = runBlocking {
        withTimeout(10_000) {
            store.add(rent, january)
            val adapter = RecurringBackupAdapter(store)
            val before = adapter.exportSnapshot()
            val exportInside = CompletableDeferred<Unit>()
            val releaseExport = CompletableDeferred<Unit>()
            val export = async {
                adapter.withRestoreLock { session ->
                    exportInside.complete(Unit)
                    releaseExport.await()
                    session.exportSnapshotLocked()
                }
            }
            exportInside.await()

            val post = async { store.postDue(january.plusMonths(1)) }
            assertNull(
                "Posting completed while export held the lock",
                withTimeoutOrNull(200) { post.join() },
            )
            assertTrue(repository.observeTransactions().first().isEmpty())

            releaseExport.complete(Unit)
            assertEquals(before, export.await())
            assertEquals(1, post.await())
            assertEquals(1, repository.observeTransactions().first().size)
            assertEquals(
                YearMonth.of(2028, 2),
                adapter.exportSnapshot().single().nextDueMonth,
            )
        }
    }

    @Test fun exportFailureReleasesLock() = runBlocking {
        withTimeout(10_000) {
            store.add(rent, january)
            val adapter = RecurringBackupAdapter(store)
            failNextRead.set(true)

            val error = runCatching {
                adapter.withRestoreLock { session -> session.exportSnapshotLocked() }
            }.exceptionOrNull()

            assertTrue("Expected IOException, got $error", error is IOException)
            assertEquals(1, store.postDue(january.plusMonths(1)))
            assertEquals(1, repository.observeTransactions().first().size)

            val cancelled = runCatching {
                adapter.withRestoreLock { throw CancellationException("Injected cancellation") }
            }.exceptionOrNull()

            assertTrue("Expected CancellationException, got $cancelled", cancelled is CancellationException)
            assertEquals(1, store.postDue(january.plusMonths(2)))
            assertEquals(2, repository.observeTransactions().first().size)
        }
    }

    @Test fun restoreLockWaitsForBlockedPosterAndReleasesOnFailureOrCancellation() = runBlocking {
        val posterInside = CompletableDeferred<Unit>()
        val releasePoster = CompletableDeferred<Unit>()
        val gateEnabled = CompletableDeferred<Unit>()
        val gatedRepo = object : TransactionRepository by repository {
            override suspend fun addTransaction(transaction: Transaction): Long {
                if (gateEnabled.isCompleted) {
                    posterInside.complete(Unit)
                    releasePoster.await()
                }
                return repository.addTransaction(transaction)
            }
        }
        val gatedStore = RecurringStore(data, db, gatedRepo, scheduler)
        val adapter = RecurringBackupAdapter(gatedStore)
        gatedStore.add(rent, january)
        gateEnabled.complete(Unit)

        val dueNow = january.plusMonths(1)
        val firstPost = async { gatedStore.postDue(dueNow) }
        posterInside.await()

        val restoreEntered = CompletableDeferred<Unit>()
        val restoreDone = async {
            adapter.withRestoreLock { session ->
                restoreEntered.complete(Unit)
                session.pauseWorker()
                assertFalse(scheduled)
                session.resumeWorker()
                assertTrue(scheduled)
            }
        }
        kotlinx.coroutines.yield()
        assertFalse("Restore lock must wait for in-flight postDue()", restoreEntered.isCompleted)

        releasePoster.complete(Unit)
        assertEquals(1, firstPost.await())
        restoreDone.await()
        assertTrue(restoreEntered.isCompleted)

        // Failure and cancellation must both release the mutex so later postDue() calls proceed.
        try {
            adapter.withRestoreLock { throw IOException("Injected failure") }
            fail("Expected IOException")
        } catch (_: IOException) {
            // Expected
        }
        try {
            adapter.withRestoreLock { throw CancellationException("Injected cancellation") }
            fail("Expected CancellationException")
        } catch (_: CancellationException) {
            // Expected
        }

        val secondPost = gatedStore.postDue(january.plusMonths(2))
        assertEquals(1, secondPost)
        assertEquals(2, repository.observeTransactions().first().size)
    }

    @Test fun localStateRoundTripsEmptyPopulatedAndPendingJournalAndRejectsNonString() = runBlocking {
        val adapter = RecurringBackupAdapter(store)

        // Empty store captures explicit empty mapping and cancels worker on resume.
        val emptyState = adapter.withRestoreLock { session ->
            val raw = session.captureLocalState()
            assertEquals(emptyMap<String, String>(), RecurringLocalStateCodec.decode(raw))
            session.resumeWorker()
            assertFalse(scheduled)
            raw
        }
        assertEquals("""{"version":1,"entries":{}}""", emptyState)

        // Populated store with a committed pending journal survives capture -> overwrite -> restore.
        store.add(rent, january)
        val plan = store.schedules.first().single()
        val category = repository.observeCategories().first().first { it.id == rent.categoryId }
        val committedId = repository.addTransaction(plan.transaction(category, january.zone))
        data.edit { prefs ->
            val key = stringPreferencesKey(plan.id)
            prefs[key] = JSONObject(prefs[key]!!).put("pending", committedId).toString()
        }

        val capturedWithPending = adapter.withRestoreLock { session ->
            val raw = session.captureLocalState()
            session.replaceFromSnapshot(
                listOf(
                    RecurringScheduleSnapshot(
                        id = "other",
                        name = "Other",
                        amount = 500_000,
                        dayOfMonth = 1,
                        categoryId = category.id,
                        paymentMethod = PaymentMethod.CASH,
                        nextDueMonth = YearMonth.of(2030, 1),
                    ),
                ),
            )
            assertEquals(listOf("other"), store.schedules.first().map { it.id })
            session.restoreLocalState(raw)
            session.resumeWorker()
            assertTrue(scheduled)
            raw
        }
        val restoredPlan = store.schedules.first().single()
        assertEquals(plan.id, restoredPlan.id)
        assertEquals(committedId, restoredPlan.pendingId)

        // Re-running postDue must recognize the restored pendingId and avoid duplicate insert.
        store.postDue(january.plusMonths(1))
        assertEquals(1, repository.observeTransactions().first().size)
        assertEquals(null, store.schedules.first().single().pendingId)
        assertTrue(RecurringLocalStateCodec.decode(capturedWithPending).containsKey(plan.id))

        // Corrupt state payloads must be rejected.
        assertThrowsIllegal { RecurringLocalStateCodec.decode("""{"version":99,"entries":{}}""") }
        assertThrowsIllegal { RecurringLocalStateCodec.decode("""{"version":1,"entries":{"k":123}}""") }

        // Strict read must fail when DataStore contains a non-String preference entry.
        data.edit { prefs -> prefs[intPreferencesKey("bad_entry")] = 42 }
        try {
            adapter.withRestoreLock { session -> session.captureLocalState() }
            fail("Expected strict read failure for non-string entry")
        } catch (_: IllegalStateException) {
            // Expected
        }
    }

    private fun assertThrowsIllegal(block: () -> Unit) {
        try {
            block()
            fail("Expected exception")
        } catch (_: IllegalArgumentException) {
            // Expected
        }
    }
}
