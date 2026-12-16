package com.example.student_wallet.feature.transaction.statement

import android.content.ContentResolver
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import com.example.student_wallet.core.data.local.AppDatabase
import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.repository.TransactionRepository
import java.time.ZoneId
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal data class ImportState(
    val statement: Statement? = null,
    val categories: List<Category> = emptyList(),
    val mapping: Mapping? = null,
    val rows: List<PreviewRow> = emptyList(),
    val deletedAtOpen: Set<Long> = emptySet(),
    val waitingForUndo: Boolean = false,
    val keys: LedgerKeys? = null,
    val overrides: Set<Int> = emptySet(),
    val busy: Boolean = false,
    val failed: Boolean = false,
    val saved: Int? = null,
    val zone: ZoneId = ZoneId.systemDefault(),
)

internal class ImportViewModel(
    private val resolver: ContentResolver,
    private val db: AppDatabase,
    private val repository: TransactionRepository,
) : ViewModel() {
    private val mutable = MutableStateFlow(ImportState())
    val state = mutable.asStateFlow()

    fun reset() { if (!state.value.busy) mutable.value = ImportState() }

    // Room hides soft deletes from observeTransactions. Ignore abandoned tombstones that
    // already existed when the user opened the file, but wait for new undo windows to close.
    private fun deletedIds(): Set<Long> = buildSet {
        db.openHelper.readableDatabase.query("SELECT id FROM transactions WHERE isDeleted = 1").use { cursor ->
            while (cursor.moveToNext()) add(cursor.getLong(0))
        }
    }

    fun open(uri: Uri) = run(ImportState()) { initial ->
        val file = requireNotNull(resolver.openInputStream(uri)).use(::readStatement)
        val deleted = deletedIds()
        val categories = repository.observeCategories().first()
        val keys = LedgerKeys(repository.observeTransactions().first(), initial.zone, file.reportCurrency != null)
        initial.copy(statement = file, categories = categories, deletedAtOpen = deleted, keys = keys).mapped(file.mapping(categories))
    }

    private fun ImportState.mapped(map: Mapping) = copy(
        mapping = map, overrides = emptySet(),
        rows = requireNotNull(statement).preview(map, categories, requireNotNull(keys), zone),
    )

    fun change(map: Mapping) = run(state.value) { it.mapped(map) }

    fun toggleDuplicate(number: Int) {
        mutable.update { current ->
            if (current.busy) current else current.copy(overrides =
                if (number in current.overrides) current.overrides - number else current.overrides + number)
        }
    }

    fun save() = run(state.value) { current ->
        val file = requireNotNull(current.statement)
        val map = requireNotNull(current.mapping)
        val approved = current.rows.filter { it.issue == null || it.number in current.overrides }
            .associateBy { it.number }
        val count = db.withTransaction {
            if (!current.deletedAtOpen.containsAll(deletedIds())) return@withTransaction null
            val rows = file.preview(map, repository.observeCategories().first(), repository.observeTransactions().first(), current.zone)
                .filter { row ->
                    val original = approved[row.number]
                    original != null && row.transaction == original.transaction &&
                        (row.issue == null || (row.issue == Issue.DUPLICATE && row.number in current.overrides))
                }
            rows.forEach { repository.addTransaction(requireNotNull(it.transaction)) }
            rows.size
        }
        if (count == null) current.copy(waitingForUndo = true) else ImportState(saved = count)
    }

    private fun run(before: ImportState, block: suspend (ImportState) -> ImportState) {
        if (state.value.busy) return
        mutable.value = before.copy(busy = true, failed = false)
        viewModelScope.launch {
            mutable.value = try {
                withContext(Dispatchers.IO) { block(before.copy(failed = false, waitingForUndo = false)) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                before.copy(failed = true)
            }
        }
    }
}
