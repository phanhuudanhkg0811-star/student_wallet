package com.example.student_wallet.core.data.repository

import android.database.SQLException
import com.example.student_wallet.core.data.local.dao.CategoryDao
import com.example.student_wallet.core.data.local.dao.TransactionDao
import com.example.student_wallet.core.data.local.entity.CategoryEntity
import com.example.student_wallet.core.data.local.entity.TransactionEntity
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.repository.CategoryTotal
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineTransactionRepositoryTest {

    private val transactionDao = FakeTransactionDao()
    private val categoryDao = FakeCategoryDao()
    private val repository = OfflineTransactionRepository(transactionDao, categoryDao)

    @Test
    fun `addTransactions rejects invalid batches and returns generated ids for valid rows`() = runTest {
        val valid = sampleTransaction(id = 0L, amount = 25_000L, categoryId = 1L)

        assertThrows(IllegalArgumentException::class.java) {
            runBlockingThrow { repository.addTransactions(emptyList()) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlockingThrow { repository.addTransactions(listOf(valid.copy(id = 5L))) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlockingThrow { repository.addTransactions(listOf(valid.copy(categoryId = 0L))) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlockingThrow { repository.addTransactions(listOf(valid.copy(amount = 0L))) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlockingThrow { repository.addTransactions(listOf(valid.copy(isDeleted = true))) }
        }

        val ids = repository.addTransactions(listOf(valid, valid.copy(amount = 50_000L, note = "Dinner")))
        assertEquals(listOf(1L, 2L), ids)
        assertEquals(2, repository.observeTransactions().first().size)
    }

    @Test
    fun `restoreLinks chunks more than 900 ids into sqlite-safe batches`() = runTest {
        val ids = (1L..1_850L).toList()

        repository.restoreLinks("/receipts/batch.jpg", ids)

        assertEquals(listOf(900, 900, 50), transactionDao.restoreReceiptCalls.map { it.second.size })
        assertTrue(transactionDao.restoreReceiptCalls.all { it.first == "/receipts/batch.jpg" })
        assertEquals(ids, transactionDao.restoreReceiptCalls.flatMap { it.second })
    }

    @Test
    fun `update validates invariants and returns true only when one row updated`() = runTest {
        val valid = sampleTransaction(id = 10L, amount = 100_000L)

        assertThrows(IllegalArgumentException::class.java) {
            runBlockingThrow { repository.update(valid.copy(id = 0L)) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlockingThrow { repository.update(valid.copy(amount = 0L)) }
        }
        assertThrows(IllegalArgumentException::class.java) {
            runBlockingThrow { repository.update(valid.copy(isDeleted = true)) }
        }

        transactionDao.updateActiveResult = 1
        assertTrue(repository.update(valid))
        transactionDao.updateActiveResult = 0
        assertFalse(repository.update(valid))
    }

    @Test
    fun `softDelete restore and deletePermanently map row counts to booleans`() = runTest {
        transactionDao.softDeleteResult = 1
        assertTrue(repository.softDelete(1L))
        transactionDao.softDeleteResult = 0
        assertFalse(repository.softDelete(1L))

        transactionDao.restoreResult = 1
        assertTrue(repository.restore(1L))
        transactionDao.restoreResult = 0
        assertFalse(repository.restore(1L))

        transactionDao.deleteIfDeletedResult = 1
        assertTrue(repository.deletePermanently(1L))
        transactionDao.deleteIfDeletedResult = 0
        assertFalse(repository.deletePermanently(1L))
    }

    @Test
    fun `observeTransactions and observeCategories map entities to domain models`() = runTest {
        categoryDao.items.value = listOf(
            CategoryEntity(id = 3L, name = "Food", emoji = "🍜", type = "EXPENSE", colorHex = 0xFF006C51L),
        )
        transactionDao.items.value = listOf(
            TransactionEntity(
                id = 7L,
                amount = 42_000L,
                type = "EXPENSE",
                categoryId = 3L,
                categoryName = "Food",
                categoryEmoji = "🍜",
                note = "Pho",
                paymentMethod = "MOMO",
                timestampEpochMillis = 1_700_000_000_000L,
                receiptImagePath = "/receipts/pho.jpg",
                isDeleted = false,
            ),
            TransactionEntity(
                id = 8L,
                amount = 99_000L,
                type = "EXPENSE",
                categoryId = 3L,
                categoryName = "Food",
                categoryEmoji = "🍜",
                note = "Deleted",
                paymentMethod = "CASH",
                timestampEpochMillis = 1_700_000_010_000L,
                isDeleted = true,
            ),
        )

        val categories = repository.observeCategories().first()
        assertEquals(1, categories.size)
        assertEquals(3L, categories[0].id)
        assertEquals("Food", categories[0].name)
        assertEquals(TransactionType.EXPENSE, categories[0].type)
        assertEquals(0xFF006C51L, categories[0].colorHex)

        val transactions = repository.observeTransactions().first()
        assertEquals(1, transactions.size)
        assertEquals(7L, transactions[0].id)
        assertEquals(42_000L, transactions[0].amount)
        assertEquals(PaymentMethod.MOMO, transactions[0].paymentMethod)
        assertEquals("/receipts/pho.jpg", transactions[0].receiptImagePath)
        assertFalse(transactions[0].isDeleted)
    }

    @Test
    fun `createCategory trims name inserts via CategoryDao and returns generated id`() = runTest {
        val result = repository.createCategory(
            name = "  Coffee  ",
            emoji = "☕",
            type = TransactionType.EXPENSE,
            colorHex = 0xFF00654CL,
        )

        assertTrue(result.isSuccess)
        assertEquals(1L, result.getOrNull())
        val inserted = categoryDao.items.value.single()
        assertEquals("Coffee", inserted.name)
        assertEquals("☕", inserted.emoji)
        assertEquals("EXPENSE", inserted.type)
        assertEquals(0xFF00654CL, inserted.colorHex)
    }

    @Test
    fun `createCategory returns failure for blank name without invoking dao and on SQLException`() = runTest {
        val blankResult = repository.createCategory(
            name = "   ",
            emoji = "🏷️",
            type = TransactionType.EXPENSE,
            colorHex = 0xFF00654CL,
        )
        assertTrue(blankResult.isFailure)
        assertTrue(blankResult.exceptionOrNull() is IllegalArgumentException)
        assertEquals(0, categoryDao.insertCalls)

        val sqlFailure = SQLException("insert failed")
        categoryDao.insertException = sqlFailure
        val dbResult = repository.createCategory(
            name = "Rent",
            emoji = "🏠",
            type = TransactionType.EXPENSE,
            colorHex = 0xFF3A7495L,
        )
        assertTrue(dbResult.isFailure)
        assertEquals(sqlFailure, dbResult.exceptionOrNull())
        assertEquals(1, categoryDao.insertCalls)
    }

    @Test
    fun `updateCategoryColor returns true only when one row updated and false on SQLException`() = runTest {
        categoryDao.updateColorResult = 1
        assertTrue(repository.updateCategoryColor(categoryId = 3L, colorHex = 0xFF9B731FL))

        categoryDao.updateColorResult = 0
        assertFalse(repository.updateCategoryColor(categoryId = 3L, colorHex = 0xFF9B731FL))

        categoryDao.updateColorResult = 1
        categoryDao.updateColorException = SQLException("update failed")
        assertFalse(repository.updateCategoryColor(categoryId = 3L, colorHex = 0xFF9B731FL))
    }

    private fun runBlockingThrow(block: suspend () -> Unit) {
        kotlinx.coroutines.runBlocking { block() }
    }

    private fun sampleTransaction(
        id: Long = 0L,
        amount: Long = 10_000L,
        categoryId: Long = 1L,
        isDeleted: Boolean = false,
    ) = Transaction(
        id = id,
        amount = amount,
        type = TransactionType.EXPENSE,
        categoryId = categoryId,
        categoryName = "Food",
        categoryEmoji = "🍜",
        note = "Lunch",
        paymentMethod = PaymentMethod.CASH,
        timestampEpochMillis = 1_700_000_000_000L,
        isDeleted = isDeleted,
    )

    private class FakeTransactionDao : TransactionDao {
        override suspend fun linkSchedule(id: Long, scheduleId: String): Int = error("unused")
        val items = MutableStateFlow<List<TransactionEntity>>(emptyList())
        val restoreReceiptCalls = mutableListOf<Pair<String, List<Long>>>()
        var nextId = 1L
        var updateActiveResult = 0
        var softDeleteResult = 0
        var restoreResult = 0
        var deleteIfDeletedResult = 0

        override fun observeAll(): Flow<List<TransactionEntity>> =
            items.map { rows -> rows.filter { !it.isDeleted }.sortedByDescending { it.timestampEpochMillis } }

        override suspend fun findById(id: Long): TransactionEntity? = items.value.find { it.id == id }

        override fun observeById(id: Long): Flow<TransactionEntity?> =
            items.map { rows -> rows.find { it.id == id } }

        override suspend fun insert(entity: TransactionEntity): Long {
            val id = if (entity.id == 0L) nextId++ else entity.id
            items.value = items.value.filterNot { it.id == id } + entity.copy(id = id)
            return id
        }

        override suspend fun insertAll(rows: List<TransactionEntity>): List<Long> =
            rows.map { insert(it) }

        override suspend fun categoryTotals(start: Long, endExclusive: Long): List<CategoryTotal> = emptyList()

        override suspend fun between(start: Long, endExclusive: Long): List<TransactionEntity> =
            items.value.filter { !it.isDeleted && it.timestampEpochMillis in start until endExclusive }

        override suspend fun findSimilarActive(
            type: String,
            amount: Long,
            fromMillis: Long,
            toMillis: Long,
        ): TransactionEntity? = items.value.firstOrNull {
            !it.isDeleted && it.type == type && it.amount == amount && it.timestampEpochMillis in fromMillis..toMillis
        }

        override suspend fun findLatestActiveByNote(
            type: String,
            note: String,
        ): TransactionEntity? = items.value
            .filter { !it.isDeleted && it.type == type && it.note.trim().equals(note.trim(), ignoreCase = true) }
            .maxByOrNull { it.timestampEpochMillis }

        override suspend fun findActiveByIds(ids: List<Long>): List<TransactionEntity> =
            items.value.filter { !it.isDeleted && it.id in ids }

        override suspend fun recentActive(limit: Int): List<TransactionEntity> =
            items.value
                .filter { !it.isDeleted }
                .sortedWith(compareByDescending<TransactionEntity> { it.timestampEpochMillis }.thenByDescending { it.id })
                .take(limit)

        override suspend fun balanceBefore(endExclusive: Long): Long = 0L

        override suspend fun updateActive(
            id: Long,
            amount: Long,
            type: String,
            categoryId: Long,
            categoryName: String,
            categoryEmoji: String,
            note: String,
            paymentMethod: String,
            timestamp: Long,
            walletId: Long,
        ): Int = updateActiveResult

        override suspend fun receiptIds(path: String): List<Long> =
            items.value.filter { it.receiptImagePath == path }.map { it.id }

        override suspend fun clearReceipt(path: String) {
            items.value = items.value.map {
                if (it.receiptImagePath == path) it.copy(receiptImagePath = null) else it
            }
        }

        override suspend fun restoreReceipt(path: String, ids: List<Long>) {
            restoreReceiptCalls += path to ids
        }

        override suspend fun softDelete(id: Long): Int = softDeleteResult

        override suspend fun restore(id: Long): Int = restoreResult

        override suspend fun deleteIfDeleted(id: Long): Int = deleteIfDeletedResult
    }

    private class FakeCategoryDao : CategoryDao {
        val items = MutableStateFlow<List<CategoryEntity>>(emptyList())
        var nextId = 1L
        var insertCalls = 0
        var insertException: SQLException? = null
        var updateColorResult = 0
        var updateColorException: SQLException? = null

        override fun observeAll(): Flow<List<CategoryEntity>> = items

        override suspend fun findByName(type: String, name: String): CategoryEntity? =
            items.value.find { it.type == type && it.name == name }

        override suspend fun insert(category: CategoryEntity): Long {
            insertCalls++
            insertException?.let { throw it }
            val id = if (category.id == 0L) nextId++ else category.id
            items.value = items.value + category.copy(id = id)
            return id
        }

        override suspend fun insertAll(categories: List<CategoryEntity>) {
            items.value = items.value + categories
        }

        override suspend fun updateColor(id: Long, colorHex: Long): Int {
            updateColorException?.let { throw it }
            return updateColorResult
        }
    }
}
