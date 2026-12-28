package com.example.student_wallet.feature.transaction.statement

import android.content.ContentResolver
import android.net.Uri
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
) : StatementImportStore {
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
