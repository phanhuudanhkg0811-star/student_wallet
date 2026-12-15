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

    fun open(uri: Uri) = run(ImportState()) { initial ->
        val file = requireNotNull(resolver.openInputStream(uri)).use(::readStatement)
        val categories = repository.observeCategories().first()
        initial.copy(statement = file, categories = categories).mapped(file.mapping(categories))
    }

    private suspend fun ImportState.mapped(map: Mapping) = copy(
        mapping = map, rows = requireNotNull(statement).preview(map, categories, repository.observeTransactions().first(), zone),
    )

    fun change(map: Mapping) = run(state.value) { it.mapped(map) }

    fun save() = run(state.value) { current ->
        val file = requireNotNull(current.statement)
        val map = requireNotNull(current.mapping)
        val approved = current.rows.filter { it.issue == null }.mapTo(hashSetOf()) { it.number }
        val count = db.withTransaction {
            val rows = file.preview(map, repository.observeCategories().first(), repository.observeTransactions().first(), current.zone)
                .filter { it.issue == null && it.number in approved }
            rows.forEach { repository.addTransaction(requireNotNull(it.transaction)) }
            rows.size
        }
        ImportState(saved = count)
    }

    private fun run(before: ImportState, block: suspend (ImportState) -> ImportState) {
        if (state.value.busy) return
        mutable.value = before.copy(busy = true, failed = false)
        viewModelScope.launch {
            mutable.value = try {
                withContext(Dispatchers.IO) { block(before.copy(failed = false)) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                before.copy(failed = true)
            }
        }
    }
}
