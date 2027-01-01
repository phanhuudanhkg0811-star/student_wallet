package com.example.student_wallet.core.data.repository

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.example.student_wallet.core.data.local.AppDatabase
import com.example.student_wallet.core.data.local.DatabaseSeedCallback
import com.example.student_wallet.core.data.local.entity.StatementBatch
import com.example.student_wallet.core.data.local.entity.TransactionEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class StatementBatchTest {
    @Test fun undoIsAtomicAndProtectsEdits() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .addCallback(DatabaseSeedCallback()).build()
        try {
            val batches = db.statementBatchDao()
            val ledger = db.transactionDao()
            val row = TransactionEntity(amount = 500, type = "EXPENSE", categoryId = 1, categoryName = "Food",
                categoryEmoji = "", note = "abc", paymentMethod = "CASH", timestampEpochMillis = 10)
            suspend fun insert(): Pair<StatementBatch, List<Long>> {
                val batch = StatementBatch(walletId = 1, created = 12, bank = null, size = 2)
                val id = batches.createBatch(batch)
                val ids = ledger.insertAll(listOf(row, row))
                assertEquals(2, batches.tagBatch(id, ids))
                return batch.copy(id = id) to ids
            }
            val (batch, ids) = insert()
            val (unchanged, others) = insert()
            ledger.updateActive(ids.first(), 600, row.type, 1, row.categoryName, "", "edited", "CASH", 10, 1)
            assertTrue(runCatching { batches.undoBatch(batch) }.isFailure)
            assertEquals(2, ledger.findActiveByIds(ids).size)
            batches.undoBatch(unchanged)
            assertTrue(ledger.findActiveByIds(others).isEmpty())
            assertTrue(runCatching { batches.undoBatch(unchanged) }.isFailure)
        } finally { db.close() }
    }
}
