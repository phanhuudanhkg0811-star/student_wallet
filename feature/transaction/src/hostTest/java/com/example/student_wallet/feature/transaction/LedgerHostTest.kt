package com.example.student_wallet.feature.transaction

import androidx.room.Room
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.example.student_wallet.feature.transaction.recurring.*
import com.example.student_wallet.core.data.repository.WalletRepository
import com.example.student_wallet.core.data.repository.OfflineGroupRepository
import com.example.student_wallet.core.data.repository.RoomBudgetRepository
import com.example.student_wallet.core.domain.budget.observePostedTransactions
import com.example.student_wallet.core.domain.budget.walletTotals
import java.time.Instant
import java.io.File
import java.time.ZonedDateTime
import com.example.student_wallet.core.data.local.AppDatabase
import com.example.student_wallet.core.data.local.DatabaseSeedCallback
import com.example.student_wallet.core.data.repository.OfflineTransactionRepository
import com.example.student_wallet.core.domain.model.*
import com.example.student_wallet.feature.transaction.search.*
import com.example.student_wallet.feature.transaction.statement.*
import java.time.ZoneId
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], manifest = Config.NONE)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class LedgerHostTest {
    private val zone = ZoneId.of("Asia/Ho_Chi_Minh")

    @Test fun prepaidAndScheduledRowsAreMatchedOnlyOnce() = runBlocking(Dispatchers.IO) {
        val context = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).addCallback(DatabaseSeedCallback()).build()
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val file = File(context.cacheDir, "ledger-${System.nanoTime()}.preferences_pb")
        try {
            val repo = OfflineTransactionRepository(db.transactionDao(), db.categoryDao(), database = db)
            val store = RecurringStore(PreferenceDataStoreFactory.create(scope = scope) { file }, db, repo,
                object : ExpenseScheduler {
                    override suspend fun ensure(now: ZonedDateTime) = Unit
                    override suspend fun reschedule(now: ZonedDateTime) = Unit
                    override suspend fun cancel() = Unit
                })
            val now = ZonedDateTime.parse("2027-01-15T13:00:00+07:00")
            val rule = MonthlyExpense("Rent", 500, 16, 1, PaymentMethod.CASH)
            store.add(rule, now)
            val first = store.schedules.first().single()
            val category = repo.observeCategories().first().first { it.id == 1L }
            val tx = first.transaction(category, now.zone).copy(scheduleId = null,
                timestampEpochMillis = now.plusDays(1).toInstant().toEpochMilli())
            val imports = RoomStatementImportStore(db, repo)
            imports.atomic { record(listOf(tx), null) }
            val batch = imports.batches(1).first().single()
            val paid = repo.observeTransactions().first().single().id
            // Room rolled back the link, but DataStore still points to an existing unlinked row.
            store.replaceAll(listOf(first.copy(pendingId = paid)))
            assertEquals(first.date, store.exportAll().single().date)
            store.postDue(now.plusDays(1))
            assertEquals(first.id, repo.observeTransactions().first().single().scheduleId)
            assertEquals(paid, repo.observeTransactions().first().single().id)
            assertTrue(runCatching { imports.undo(batch) }.isFailure)
            // A committed link must advance exactly once after a crash, including on export.
            store.replaceAll(listOf(first.copy(pendingId = paid)))
            val backup = RecurringBackupAdapter(store)
            val snapshot = backup.exportSnapshot()
            assertEquals(first.advance().date, snapshot.single().next)
            backup.withRestoreLock { session ->
                val journal = session.captureLocalState()
                session.replaceFromSnapshot(emptyList())
                session.restoreLocalState(journal)
            }
            assertEquals(snapshot, backup.exportSnapshot())
            backup.replaceFromSnapshot(snapshot)
            assertEquals(snapshot, backup.exportSnapshot())
            store.postDue(now.plusDays(1))
            assertEquals(1, repo.observeTransactions().first().size)
            store.add(rule, now)
            store.postDue(now.plusDays(1))
            assertEquals(2, repo.observeTransactions().first().map { it.scheduleId }.distinct().size)
            assertEquals(0, store.postDue(now.plusDays(1)))
        } finally { scope.cancel(); db.close(); file.delete() }
        Unit
    }

    @Test fun transferAndAdjustmentNeverInflateIncome() = runBlocking(Dispatchers.IO) {
        val db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), AppDatabase::class.java)
            .addCallback(DatabaseSeedCallback()).build()
        try {
            val wallets = WalletRepository(db)
            wallets.save(Wallet(name = "Cash", opening = 1000000))
            val from = db.walletDao().wallets().last().id
            val id = wallets.transfer(from, 1, 300000, 2000, "")
            assertEquals(998000L, db.transactionDao().balanceBefore(Long.MAX_VALUE))
            assertEquals(2000L, db.transactionDao().observeAll().first().single().amount)
            wallets.undo(id)
            assertTrue(runCatching { wallets.undo(id) }.isFailure)
            wallets.adjust(from, 1000000, 950000, "cash")
            assertEquals(950000L, db.transactionDao().balanceBefore(Long.MAX_VALUE))
            assertTrue(db.transactionDao().observeAll().first().isEmpty())
        } finally { db.close() }
    }

    @Test fun walletsSavingsAndLinkedGroupSettlementShareThePostedBalance() = runBlocking(Dispatchers.IO) {
        val db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), AppDatabase::class.java)
            .addCallback(DatabaseSeedCallback()).build()
        try {
            val repo = OfflineTransactionRepository(db.transactionDao(), db.categoryDao(), database = db)
            val budget = RoomBudgetRepository(db)
            val wallets = WalletRepository(db)
            val groups = OfflineGroupRepository(database = db, groupDao = db.groupDao())
            wallets.save(Wallet(name = "Study", opening = 1_000_000))
            val wallet = db.walletDao().wallets().last().id
            wallets.makeDefault(wallet)
            val category = repo.observeCategories().first().first { it.type == TransactionType.EXPENSE }
            repo.addTransaction(Transaction(amount = 45000, type = category.type, categoryId = category.id,
                categoryName = category.name, categoryEmoji = category.emoji, note = "Tomorrow", walletId = wallet,
                paymentMethod = PaymentMethod.CASH, timestampEpochMillis = System.currentTimeMillis() + 86_400_000))
            budget.createGoal("Laptop", 2_000_000, 0)
            val goal = db.budgetDao().observeGoals().first().single()
            budget.contribute(goal.id, 200_000, "Reserve")
            suspend fun checkBalances(gross: Long) {
                val rows = repo.observePostedTransactions().first()
                val now = Instant.now()
                val home = walletTotals(rows, budget.observeTotalSavedAmount().first(),
                    now.atZone(zone).toLocalDate(), zone, now, repo.observeBalanceOffset().first())
                assertEquals(gross, db.walletDao().balances(now.toEpochMilli()).sumOf { it.domain().balance })
                assertEquals(gross, db.budgetDao().walletBalance(now.toEpochMilli()))
                assertEquals(gross, repo.balanceBefore(now.toEpochMilli() + 1))
                assertEquals(gross - 200_000, home.available)
                assertTrue(rows.none { it.note == "Tomorrow" })
            }
            checkBalances(1_000_000)
            val transfer = wallets.transfer(wallet, 1, 300_000, 2_000, "")
            checkBalances(998_000)
            val group = groups.createGroup(name = "Trip", groupType = GroupType.TRAVEL, description = "",
                defaultSplitMode = SplitMode.EQUAL, members = listOf(
                    MemberDraft.New(displayName = "Me", avatarColorHex = 0xFF0A6847L, isCurrentUser = true),
                    MemberDraft.New(displayName = "Friend", avatarColorHex = 0xFF285F75L),
                )).getOrThrow()
            val members = groups.observeAllMembers().first()
            val settlement = groups.recordSettlement(DebtSettlementDraft(groupId = group,
                fromMemberId = members.single { it.displayName == "Me" }.id,
                toMemberId = members.single { it.displayName == "Friend" }.id,
                amount = 75_000, note = "Dinner", syncToPersonalLedger = true,
                preferredCategoryId = category.id)).getOrThrow()
            checkBalances(923_000)
            assertEquals(wallet, repo.observePostedTransactions().first().single { it.amount == 75_000L }.walletId)
            assertTrue(runCatching { budget.contribute(goal.id, 723_001, "") }.isFailure)
            assertTrue(groups.safeRevertSettlement(settlement) is SafeRevertResult.Reverted)
            checkBalances(998_000)
            wallets.undo(transfer)
            wallets.adjust(wallet, 1_000_000, 950_000, "Count")
            checkBalances(950_000)
        } finally { db.close() }
    }

    @Test fun warmSearch() = runBlocking(Dispatchers.IO) {
        val rows = List(10_000) { i ->
            Transaction(i + 1L, 45_000, TransactionType.EXPENSE, 1, "Ăn uống", "🍜",
                if (i % 10 == 0) "Cơm trưa $i" else "Cà phê $i", PaymentMethod.CASH, 0)
        }
        val query = LedgerSearch(text = "com tr", minimum = 40_000, payments = setOf(PaymentMethod.CASH))
        RoomLedgerIndex(RuntimeEnvironment.getApplication()).use { index ->
            fun search() = query.select(rows, index.find(rows, SearchWords.tokens(query.text)), zone)
            repeat(10) { assertEquals(1000, search().size) }
            val times = List(100) {
                val start = System.nanoTime()
                val size = search().size
                val ms = (System.nanoTime() - start) / 1e6
                assertEquals(1000, size)
                ms
            }.sorted()
            println("LEDGER_SEARCH 10000 rows, 100 queries: p50=${times[49]} ms, p95=${times[94]} ms")
        }
    }

    @Test fun importAndUndo() = runBlocking(Dispatchers.IO) {
        val db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), AppDatabase::class.java)
            .addCallback(DatabaseSeedCallback()).build()
        try {
            val repo = OfflineTransactionRepository(db.transactionDao(), db.categoryDao(), database = db)
            val store = RoomStatementImportStore(db, repo)
            val categories = store.categories()
            val csv = buildString {
                appendLine("Ngày giao dịch;Ghi nợ;Ghi có;Nội dung")
                repeat(5000) { appendLine("01/01/2027;1000;;Sách $it") }
            }
            val start = System.nanoTime()
            val file = readStatement(csv.byteInputStream())
            val mapping = file.mapping(categories)
            val preview = file.preview(mapping, categories, store.transactions(), zone)
            val ready = System.nanoTime()
            assertEquals(5000, preview.count { it.issue == null })
            store.atomic {
                val checked = file.preview(mapping, categories(), transactions(), zone)
                check(preview == checked)
                record(checked.map { requireNotNull(it.transaction).copy(walletId = 1) }, null)
            }
            val saved = System.nanoTime()
            println("LEDGER_IMPORT 5000 rows: preview=${(ready-start)/1e6} ms, recheck+write=${(saved-ready)/1e6} ms")
            assertEquals(5000, store.transactions().size)
            assertEquals(-5000000L, db.transactionDao().balanceBefore(Long.MAX_VALUE))
            val batch = store.batches(1).first().single()
            store.undo(batch)
            assertTrue(store.transactions().isEmpty())
            assertTrue(runCatching { store.undo(batch) }.isFailure)
        } finally { db.close() }
    }
}
