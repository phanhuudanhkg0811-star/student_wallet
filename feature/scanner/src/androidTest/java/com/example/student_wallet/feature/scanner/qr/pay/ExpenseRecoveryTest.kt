package com.example.student_wallet.feature.scanner.qr.pay

import android.content.Context
import android.os.Process
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.example.student_wallet.core.data.local.AppDatabase
import com.example.student_wallet.core.data.repository.OfflineTransactionRepository
import com.example.student_wallet.core.data.repository.RoomBankTransactionWriter
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Uses real files, because the promise is about what survives when the process does not. */
class ExpenseRecoveryTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val signals = listOf(
        DebitSignal(SignalSource.SEPAY, "101", 35_000, START + 1_000, CODE, "mb"),
        DebitSignal(SignalSource.NOTICE, "hash", 35_000, START + 1_000, CODE),
    )
    private val found = PayMatch.Found(signals, sure = true)
    private val waiting = PaySession(
        id = "s1", bankBin = "970436", accountNumber = "0011001234567", recipientName = "QUAN COM", amount = 35_000,
        content = null, codeAllowed = true, categoryId = 1, categoryName = "Ăn uống", categoryEmoji = "🍜", note = "Cơm trưa",
        createdAt = START, bankId = "mb", code = CODE, launch = LaunchKind.PREFILLED, registered = true, status = PayStatus.WAITING,
    )

    /** One app process: its own database connection and DataStore on shared files. */
    private inner class AppProcess(private val name: String, private val onUpdate: () -> Unit = {}) {
        private val job: Job = SupervisorJob()
        val db = Room.databaseBuilder(context, AppDatabase::class.java, "$name.db").build()
        val transactions = OfflineTransactionRepository(db.transactionDao(), db.categoryDao())
        val writer = RoomExpenseWriter(db)
        private val disk = DataStorePayStore(
            PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { file(name) },
        )
        val store = object : PayStore {
            override val data = disk.data
            override suspend fun update(transform: (PayData) -> PayData) {
                onUpdate()
                disk.update(transform)
            }
        }
        val payments = BankPayments(
            store, writer, VietQrLauncher(PayConfig(), { START }, NoApps, { false }),
            object : ExpenseEvidence {
                override val state = flowOf(EvidenceState(notices = true, banks = setOf("mb")))
                override suspend fun register(session: PaySession) = Unit
                override suspend fun find(session: PaySession) = Evidence(signals)
            },
            PayConfig(verifiedBanks = setOf("mb")), transactions, { START + 2_000 },
        )

        suspend fun rows() = transactions.observeTransactions().first()
        suspend fun session() = store.data.first().find("s1")!!
        suspend fun seed() = disk.update { PayData(listOf(waiting)) }
        suspend fun stop() {
            db.close()
            job.cancelAndJoin()
        }
    }

    private fun file(name: String) = File(context.noBackupFilesDir, "$name.preferences_pb")

    private fun clean(name: String) {
        context.deleteDatabase("$name.db")
        file(name).delete()
    }

    private fun expense() = Transaction(
        amount = 35_000, type = TransactionType.EXPENSE, categoryId = 1, categoryName = "Ăn uống", categoryEmoji = "🍜",
        note = "", paymentMethod = PaymentMethod.BANK_TRANSFER, timestampEpochMillis = START,
    )

    private fun test(name: String, body: suspend () -> Unit) = runBlocking {
        clean(name)
        try {
            body()
        } finally {
            clean(name)
        }
    }

    @Test fun roomCommittedButDataStoreWasNot() = test("recovery") {
        val first = AppProcess("recovery") { throw IOException("Stopped before the link was saved") }
        first.seed()
        val saved = first.payments.record("s1", found) as RecordResult.Done
        assertEquals(PayStatus.WAITING, first.session().status)
        first.stop()

        val second = AppProcess("recovery")
        assertEquals(PayStatus.WAITING, second.session().status)
        second.payments.recover()
        assertEquals(PayStatus.RECORDED, second.session().status)
        assertEquals(saved.transactionId, second.session().transactionId)
        assertEquals(RecordSource.SEPAY, second.session().recordedBy)
        second.payments.check("s1")
        second.payments.record("s1", null)
        assertEquals(1, second.rows().size)
        second.stop()
    }

    @Test fun failedInsertReleasesEveryClaim() = test("rollback") {
        val app = AppProcess("rollback")
        app.db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER stop BEFORE INSERT ON transactions BEGIN SELECT RAISE(ABORT, 'disk full'); END",
        )
        assertTrue(runCatching { app.writer.write("s1", expense(), RecordSource.SEPAY, listOf("sepay:101")) }.isFailure)
        assertNull(app.writer.recorded("s1"))
        app.db.openHelper.writableDatabase.execSQL("DROP TRIGGER stop")
        assertTrue(app.writer.write("s1", expense(), RecordSource.SEPAY, listOf("sepay:101")) is WriteResult.Saved)
        assertEquals(1, app.rows().size)
        app.stop()
    }

    @Test fun everyIdentityBlocksASecondEntry() = test("identities") {
        val app = AppProcess("identities")
        suspend fun write(session: String, vararg claims: String) = app.writer.write(session, expense(), RecordSource.SEPAY, claims.toList())
        val first = write("s1", "sepay:101", "hash")
        assertEquals(first, write("s1"))
        assertEquals(first, write("s1", "sepay:999"))
        assertEquals(WriteResult.Duplicate, write("s2", "sepay:101"))
        assertEquals(WriteResult.Duplicate, write("s2", "new", "hash"))
        // The failed attempt must not keep the claim it made before the conflict.
        assertTrue(write("s2", "new") is WriteResult.Saved)
        assertEquals(2, app.rows().size)

        // The Budget screen uses the plain fingerprint, in both directions.
        val budget = RoomBankTransactionWriter(app.db, app.transactions)
        assertEquals(false, budget.saveOnce("hash", expense()))
        assertEquals(true, budget.saveOnce("budget-first", expense()))
        assertEquals(WriteResult.Duplicate, write("s3", "budget-first"))

        // Deleting the entry does not free the session or the debit.
        val id = (first as WriteResult.Saved).recorded.transactionId
        app.transactions.softDelete(id)
        app.transactions.deletePermanently(id)
        assertEquals(first, write("s1", "sepay:101"))
        assertEquals(2, app.rows().size)
        app.stop()
    }

    @Test fun parallelPathsRecordOnce() = test("parallel") {
        val app = AppProcess("parallel")
        app.seed()
        app.store.update { it.copy(autoRecord = true, sessions = it.sessions.map { s -> s.copy(autoRecord = true) }) }
        val budget = RoomBankTransactionWriter(app.db, app.transactions)
        coroutineScopeAll(
            List(8) { suspend { app.payments.check("s1"); Unit } } +
                List(8) { suspend { app.payments.record("s1", found, acceptSimilar = true); Unit } } +
                List(8) { suspend { budget.saveOnce("hash", expense()); Unit } },
        )
        assertEquals(1, app.rows().size)
        app.stop()
    }

    private suspend fun coroutineScopeAll(actions: List<suspend () -> Unit>) = kotlinx.coroutines.coroutineScope {
        actions.shuffled().map { async(Dispatchers.IO) { it() } }.awaitAll()
    }

    /** Run by hand in two steps with `-e kill write` and `-e kill read`, because the first one ends the process. */
    @Test fun processKilledBetweenRoomAndDataStore() {
        val step = InstrumentationRegistry.getArguments().getString("kill")
        assumeTrue(step != null)
        runBlocking {
            if (step == "write") {
                clean("kill")
                val app = AppProcess("kill") { Process.killProcess(Process.myPid()) }
                app.seed()
                app.payments.record("s1", found)
            } else {
                val app = AppProcess("kill")
                assertEquals(PayStatus.WAITING, app.session().status)
                assertEquals(1, app.rows().size)
                app.payments.recover()
                assertEquals(PayStatus.RECORDED, app.session().status)
                assertEquals(app.rows().single().id, app.session().transactionId)
                app.payments.check("s1")
                assertEquals(1, app.rows().size)
                app.stop()
                clean("kill")
            }
        }
    }

    private companion object {
        const val START = 1_800_000_000_000L
        const val CODE = "SX12AB34CD"
    }
}

private object NoApps : InstalledApps {
    override fun has(app: String) = false
    override fun open(app: String) = false
}
