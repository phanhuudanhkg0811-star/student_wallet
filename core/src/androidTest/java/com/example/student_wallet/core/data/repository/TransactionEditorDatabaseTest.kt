package com.example.student_wallet.core.data.repository

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.student_wallet.core.data.local.AppDatabase
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Exercises the generated DAO queries against SQLite, including the conditional mutation guards. */
@RunWith(AndroidJUnit4::class)
class TransactionEditorDatabaseTest {
    private lateinit var database: AppDatabase
    private lateinit var repository: OfflineTransactionRepository

    @Before fun setup() {
        database = Room.inMemoryDatabaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext, AppDatabase::class.java,
        ).build()
        repository = OfflineTransactionRepository(database.transactionDao(), database.categoryDao())
    }

    @After fun teardown() { database.close() }

    @Test fun updatePreservesReceiptAndDoesNotInsertAnotherRow() = runBlocking {
        val original = row()
        val id = repository.addTransaction(original)
        assertTrue(repository.update(original.copy(id = id, amount = 75_000, note = "Mới", receiptImagePath = "/ignored.webp")))
        val saved = repository.observeTransactions().first().single()
        assertEquals(id, saved.id)
        assertEquals(75_000L, saved.amount)
        assertEquals("Mới", saved.note)
        assertEquals(original.receiptImagePath, saved.receiptImagePath)
    }

    @Test fun softDeleteRestoreAndPurgeRespectTheCurrentRowState() = runBlocking {
        val original = row()
        val id = repository.addTransaction(original)
        assertFalse(repository.deletePermanently(id))
        assertTrue(repository.softDelete(id))
        assertFalse(repository.softDelete(id))
        assertTrue(repository.observeTransactions().first().isEmpty())
        assertFalse(repository.update(original.copy(id = id, amount = 100)))
        assertTrue(repository.restore(id))
        assertFalse(repository.restore(id))
        assertEquals(original.amount, repository.observeTransactions().first().single().amount)
        assertTrue(repository.softDelete(id))
        assertTrue(repository.deletePermanently(id))
        assertFalse(repository.restore(id))
        assertTrue(repository.observeTransactions().first().isEmpty())
    }

    @Test fun detachIncludesUndoAndRestoreOnlyMatchesTheOriginalRows() = runBlocking {
        val first = repository.addTransaction(row().copy(receiptImagePath = "/one.webp"))
        val second = repository.addTransaction(row().copy(receiptImagePath = "/one.webp"))
        val other = repository.addTransaction(row().copy(receiptImagePath = "/two.webp"))
        assertTrue(repository.softDelete(second))
        val detached = repository.detach("/one.webp")
        assertEquals(setOf(first, second), detached.toSet())
        assertTrue(repository.restore(second))
        assertTrue(repository.linkedIds("/one.webp").isEmpty())
        assertEquals(listOf(other), repository.linkedIds("/two.webp"))
        repository.restoreLinks("/one.webp", detached + other)
        assertEquals(detached.toSet(), repository.linkedIds("/one.webp").toSet())
        assertEquals(3, repository.observeTransactions().first().size)
    }

    @Test fun missingRowsAreNeverRecreatedByMutations() = runBlocking {
        assertFalse(repository.update(row().copy(id = 42)))
        assertFalse(repository.softDelete(42))
        assertFalse(repository.restore(42))
        assertFalse(repository.deletePermanently(42))
        assertTrue(repository.observeTransactions().first().isEmpty())
    }

    private fun row() = Transaction(
        amount = 50_000, type = TransactionType.EXPENSE, categoryId = 1, categoryName = "Ăn uống",
        categoryEmoji = "🍜", note = "Cũ", paymentMethod = PaymentMethod.CASH,
        timestampEpochMillis = 1_000, receiptImagePath = "/receipts/original.webp",
    )
}
