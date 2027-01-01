package com.example.student_wallet.feature.transaction.statement

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.student_wallet.core.domain.model.Category
import java.time.ZoneId
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.charset.CharacterCodingException
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.xml.sax.SAXException

internal data class ImportState(
    val statement: Statement? = null,
    val categories: List<Category> = emptyList(),
    val mapping: Mapping? = null,
    val rows: List<PreviewRow> = emptyList(),
    val deletedAtOpen: Set<Long> = emptySet(),
    val waitingForUndo: Boolean = false,
    val keys: LedgerKeys? = null,
    val overrides: Set<Int> = emptySet(),
    val categoryOverrides: Map<Int, Long> = emptyMap(),
    val busy: Boolean = false,
    val failure: StatementImportFailure? = null,
    val saved: Int? = null,
    val zone: ZoneId = ZoneId.systemDefault(),
    val walletId: Long = 0,
)

internal enum class StatementImportFailureKind { FILE_ACCESS, INVALID_FILE, SAVE, UNEXPECTED }
internal enum class StatementImportRecoveryAction { RESELECT_FILE, RETRY_SAVE }
internal data class StatementImportFailure(
    val failureKind: StatementImportFailureKind,
    val retainedState: Boolean,
    val recoveryAction: StatementImportRecoveryAction,
)

internal class ImportViewModel(
    private val documentReader: StatementDocumentReader,
    private val store: StatementImportStore,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val mutable = MutableStateFlow(ImportState())
    val state = mutable.asStateFlow()

    fun reset() { if (!state.value.busy) mutable.value = ImportState() }

    fun open(uri: Uri) = openFrom { documentReader.open(uri) }

    fun selectWallet(id: Long) {
        val current = state.value
        if (current.busy || id == current.walletId) return
        val file = current.statement
        if (file == null) {
            mutable.value = current.copy(walletId = id)
        } else run(current) {
            val keys = LedgerKeys(store.transactions().filter { it.walletId == id }, it.zone, file.reportCurrency != null)
            it.copy(walletId = id, keys = keys).mapped(requireNotNull(it.mapping))
        }
    }

    internal fun openFrom(openInputStream: () -> InputStream?) = run(ImportState(walletId = state.value.walletId)) { initial ->
        val stream = try {
            openInputStream() ?: throw DocumentAccessException()
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            throw DocumentAccessException(error)
        }
        val file = try {
            stream.use { readStatement(AccessAwareInputStream(it)) }
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            when (error) {
                is StreamAccessException -> throw DocumentAccessException(error)
                is IllegalArgumentException,
                is CharacterCodingException,
                is SAXException,
                is IOException,
                -> throw InvalidStatementException(error)
                else -> throw error
            }
        }
        val deleted = store.deletedTransactionIds()
        val categories = store.categories()
        val keys = LedgerKeys(store.transactions().filter { initial.walletId == 0L || it.walletId == initial.walletId }, initial.zone, file.reportCurrency != null)
        initial.copy(statement = file, categories = categories, deletedAtOpen = deleted, keys = keys).mapped(file.mapping(categories))
    }

    private fun ImportState.mapped(map: Mapping) = copy(
        mapping = map, overrides = emptySet(), categoryOverrides = emptyMap(),
        rows = requireNotNull(statement).preview(map, categories, requireNotNull(keys), zone),
    )

    fun change(map: Mapping) = run(state.value) { it.mapped(map) }

    fun toggleDuplicate(number: Int) {
        mutable.update { current ->
            if (current.busy) current else current.copy(overrides =
                if (number in current.overrides) current.overrides - number else current.overrides + number)
        }
    }

    fun overrideCategory(number: Int, categoryId: Long) {
        val current = state.value
        if (current.busy) return
        val row = current.rows.find { it.number == number } ?: return
        val type = row.transaction?.type ?: return
        if (current.categories.none { it.id == categoryId && it.type == type }) return
        run(current) { latest ->
            val overrides = latest.categoryOverrides + (number to categoryId)
            latest.copy(
                categoryOverrides = overrides,
                rows = requireNotNull(latest.statement).preview(
                    requireNotNull(latest.mapping), latest.categories, requireNotNull(latest.keys), latest.zone, overrides,
                ),
            )
        }
    }

    fun save() = run(state.value, StatementImportFailureKind.SAVE) { current ->
        val file = requireNotNull(current.statement)
        val map = requireNotNull(current.mapping)
        val approved = current.rows.filter { it.issue == null || it.number in current.overrides }
            .associateBy { it.number }
        val count = store.atomic {
            if (!current.deletedAtOpen.containsAll(deletedTransactionIds())) return@atomic null
            val latestCategories = categories()
            val freshRows = file.preview(map, latestCategories,
                transactions().filter { current.walletId == 0L || it.walletId == current.walletId }, current.zone, current.categoryOverrides)
            val freshByNumber = freshRows.associateBy { it.number }
            if (current.categoryOverrides.keys.any { number ->
                    freshByNumber[number]?.issue == Issue.CATEGORY
                }) {
                throw UnavailableCategoryOverrideException(freshRows, latestCategories)
            }
            val rows = freshRows
                .filter { row ->
                    val original = approved[row.number]
                    original != null && row.transaction == original.transaction &&
                        (row.issue == null || (row.issue == Issue.DUPLICATE && row.number in current.overrides))
                }
            addTransactions(rows.map { requireNotNull(it.transaction).copy(walletId = current.walletId) })
            rows.size
        }
        if (count == null) current.copy(waitingForUndo = true) else ImportState(saved = count, walletId = current.walletId)
    }

    private fun run(
        before: ImportState,
        operationFailure: StatementImportFailureKind = StatementImportFailureKind.UNEXPECTED,
        block: suspend (ImportState) -> ImportState,
    ) {
        if (state.value.busy) return
        mutable.value = before.copy(busy = true, failure = null)
        viewModelScope.launch {
            mutable.value = try {
                withContext(ioDispatcher) {
                    block(before.copy(failure = null, waitingForUndo = false))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val kind = when (error) {
                    is DocumentAccessException -> StatementImportFailureKind.FILE_ACCESS
                    is InvalidStatementException -> StatementImportFailureKind.INVALID_FILE
                    else -> operationFailure
                }
                before.copy(
                    rows = (error as? UnavailableCategoryOverrideException)?.rows ?: before.rows,
                    categories = (error as? UnavailableCategoryOverrideException)?.categories ?: before.categories,
                    failure = StatementImportFailure(
                        failureKind = kind,
                        retainedState = before.statement != null &&
                            kind != StatementImportFailureKind.INVALID_FILE &&
                            kind != StatementImportFailureKind.FILE_ACCESS,
                        recoveryAction = if (kind == StatementImportFailureKind.SAVE) {
                            StatementImportRecoveryAction.RETRY_SAVE
                        } else StatementImportRecoveryAction.RESELECT_FILE,
                    ),
                )
            }
        }
    }

    private class DocumentAccessException(cause: Throwable? = null) : Exception(cause)
    private class InvalidStatementException(cause: Throwable? = null) : Exception(cause)
    private class UnavailableCategoryOverrideException(
        val rows: List<PreviewRow>,
        val categories: List<Category>,
    ) : Exception()
    private class StreamAccessException(cause: IOException) : IOException(cause)

    private class AccessAwareInputStream(input: InputStream) : FilterInputStream(input) {
        override fun read(): Int = accessAware { super.read() }
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
            accessAware { super.read(buffer, offset, length) }
        override fun close() = accessAware { super.close() }

        private inline fun <T> accessAware(block: () -> T): T = try {
            block()
        } catch (error: IOException) {
            throw StreamAccessException(error)
        }
    }
}
