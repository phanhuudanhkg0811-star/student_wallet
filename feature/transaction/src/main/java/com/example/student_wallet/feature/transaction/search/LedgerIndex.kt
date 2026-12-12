package com.example.student_wallet.feature.transaction.search

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.student_wallet.core.domain.model.Transaction
import java.io.Closeable

@Fts4
@Entity(tableName = "ledger_search")
internal data class SearchDocument(
    @PrimaryKey @ColumnInfo(name = "rowid") val id: Long,
    val words: String,
)

@Dao
internal interface SearchDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun replace(documents: List<SearchDocument>)

    @Query("DELETE FROM ledger_search WHERE rowid IN (:ids)")
    fun remove(ids: List<Long>)

    @Query("SELECT rowid FROM ledger_search WHERE ledger_search MATCH :expression")
    fun find(expression: String): LongArray
}

// Disposable derived data only. The shared wallet remains the single source of truth.
@Database(entities = [SearchDocument::class], version = 1, exportSchema = false)
internal abstract class SearchDatabase : RoomDatabase() {
    abstract fun dao(): SearchDao
}

internal interface LedgerIndex : Closeable {
    fun find(rows: List<Transaction>, tokens: List<String>): Set<Long>
}

internal class RoomLedgerIndex(context: Context) : LedgerIndex {
    private val database = Room.inMemoryDatabaseBuilder(context.applicationContext, SearchDatabase::class.java).build()
    private var previous: List<Transaction>? = null
    private var indexed = emptyMap<Long, Transaction>()

    // Called from the ViewModel's background search flow. Reuse the index across keystrokes.
    override fun find(rows: List<Transaction>, tokens: List<String>): Set<Long> {
        if (tokens.isEmpty()) return emptySet()
        val dao = database.dao()
        if (previous !== rows) {
            val current = rows.asSequence().filterNot { it.isDeleted }.associateBy { it.id }
            val removed = indexed.keys.filterNot { it in current }
            val changed = current.values.mapNotNull { row ->
                val old = indexed[row.id]
                if (old?.note == row.note && old.categoryName == row.categoryName) return@mapNotNull null
                SearchDocument(row.id, SearchWords.tokens(row.note + " " + row.categoryName).joinToString(" "))
            }
            database.runInTransaction {
                removed.chunked(900).forEach(dao::remove)
                if (changed.isNotEmpty()) dao.replace(changed)
            }
            indexed = current
            previous = rows
        }
        return dao.find(SearchWords.expression(tokens)).toHashSet()
    }

    override fun close() = database.close()
}
