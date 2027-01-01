package com.example.student_wallet.feature.transaction.statement

import android.content.ContentResolver
import android.net.Uri
import android.content.SharedPreferences
import androidx.core.content.edit
import com.example.student_wallet.core.data.local.entity.StatementBatch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import java.time.ZoneId
import androidx.room.withTransaction
import com.example.student_wallet.core.data.local.AppDatabase
import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.repository.TransactionRepository
import java.io.InputStream
import kotlinx.coroutines.flow.first

internal fun interface StatementDocumentReader {
    fun open(uri: Uri): InputStream?
}

internal class ContentResolverStatementReader(
    private val resolver: ContentResolver,
) : StatementDocumentReader {
    override fun open(uri: Uri): InputStream? = resolver.openInputStream(uri)
}

/** Owns the read operations and atomic persistence used by statement import preparation/save. */
internal interface StatementImportStore {
    fun batches(walletId: Long): Flow<List<StatementBatch>> = flowOf(emptyList())
    suspend fun undo(batch: StatementBatch): Unit = error("Unsupported")
    fun loadMapping(file: Statement, fallback: Mapping): Mapping = fallback
    fun rememberMapping(file: Statement, mapping: Mapping) {}
    suspend fun transfers(id: Long, zone: ZoneId): Set<TransferKey> = emptySet()
    suspend fun record(items: List<Transaction>, bank: String?) = addTransactions(items)
    suspend fun deletedTransactionIds(): Set<Long>
    suspend fun categories(): List<Category>
    suspend fun transactions(): List<Transaction>
    suspend fun <T> atomic(block: suspend StatementImportStore.() -> T): T
    suspend fun addTransaction(transaction: Transaction): Long
    suspend fun addTransactions(items: List<Transaction>) {
        items.forEach { addTransaction(it) }
    }
}

internal class RoomStatementImportStore(
    private val database: AppDatabase,
    private val repository: TransactionRepository,
    private val mappings: SharedPreferences? = null,
) : StatementImportStore {
    override fun batches(walletId: Long) = database.statementBatchDao().batches(walletId)
    override suspend fun undo(batch: StatementBatch) = database.statementBatchDao().undoBatch(batch)

    // Persist column positions only. No account names, notes or raw headers.
    private fun key(file: Statement) = java.util.UUID.nameUUIDFromBytes(
        (file.bank.orEmpty() + "\u0000" + file.headers.joinToString("\u0000")).toByteArray()).toString()

    override fun loadMapping(file: Statement, fallback: Mapping): Mapping {
        if (file.reportCurrency != null) return fallback
        val values = mappings?.getString(key(file), null)?.split(",") ?: return fallback
        return runCatching {
            val (date, amount, note, credit) = values.take(4).map { it.toInt() }
            require(listOf(date, amount, note, credit).all { it in -1..file.headers.lastIndex })
            fallback.copy(date = date, amount = amount, note = note, credit = credit,
                direction = Direction.valueOf(values[4]), suggest = values[5].toBoolean()).also { require(it.valid) }
        }.getOrDefault(fallback)
    }

    override fun rememberMapping(file: Statement, mapping: Mapping) {
        if (file.reportCurrency == null) with(mapping) {
            mappings?.edit {
                putString(key(file), listOf(date, amount, note, credit, direction, suggest).joinToString(","))
            }
        }
    }

    override suspend fun transfers(id: Long, zone: ZoneId) =
        database.walletDao().history().first().mapNotNull { it.domain().transferKey(id, zone) }.toSet()

    override suspend fun record(items: List<Transaction>, bank: String?) {
        if (items.isEmpty()) return
        val dao = database.statementBatchDao()
        val wallet = items.first().walletId.takeIf { it != 0L } ?: requireNotNull(database.walletDao().defaultId())
        val batch = dao.createBatch(StatementBatch(walletId = wallet, created = System.currentTimeMillis(), bank = bank, size = items.size))
        val ops = repository as? com.example.student_wallet.core.domain.repository.LedgerOperations
        for (chunk in items.chunked(500)) {
            val ids = ops?.addTransactions(chunk) ?: chunk.map { addTransaction(it) }
            check(dao.tagBatch(batch, ids) == chunk.size)
        }
    }

    override suspend fun deletedTransactionIds(): Set<Long> = buildSet {
        database.openHelper.readableDatabase.query("SELECT id FROM transactions WHERE isDeleted = 1").use { cursor ->
            while (cursor.moveToNext()) add(cursor.getLong(0))
        }
    }

    override suspend fun categories(): List<Category> = repository.observeCategories().first()

    override suspend fun transactions(): List<Transaction> = repository.observeTransactions().first()

    override suspend fun <T> atomic(block: suspend StatementImportStore.() -> T): T =
        database.withTransaction { block(this@RoomStatementImportStore) }

    override suspend fun addTransaction(transaction: Transaction): Long = repository.addTransaction(transaction)

    override suspend fun addTransactions(items: List<Transaction>) {
        if (items.isEmpty()) return
        val ops = repository as? com.example.student_wallet.core.domain.repository.LedgerOperations
        if (ops != null) {
            items.chunked(500).forEach { ops.addTransactions(it) }
        } else {
            items.forEach { repository.addTransaction(it) }
        }
    }
}
