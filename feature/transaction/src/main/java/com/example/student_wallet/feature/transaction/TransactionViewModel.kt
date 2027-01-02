package com.example.student_wallet.feature.transaction

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.UserSettings
import com.example.student_wallet.core.domain.repository.SettingsRepository
import com.example.student_wallet.core.domain.repository.TransactionEditor
import com.example.student_wallet.core.domain.repository.TransactionRepository
import com.example.student_wallet.feature.transaction.entry.AmountException
import com.example.student_wallet.feature.transaction.entry.FinancialCalculator
import com.example.student_wallet.feature.transaction.entry.MissingCategoryException
import com.example.student_wallet.feature.transaction.entry.TransactionDraft
import com.example.student_wallet.feature.transaction.search.LedgerIndex
import com.example.student_wallet.feature.transaction.search.LedgerSearch
import com.example.student_wallet.feature.transaction.search.SearchWords
import com.example.student_wallet.feature.transaction.search.withQuery
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@OptIn(ExperimentalCoroutinesApi::class)
class TransactionViewModel internal constructor(
    private val repository: TransactionRepository,
    private val editor: TransactionEditor,
    settings: SettingsRepository,
    private val index: LedgerIndex,
    private val searchDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val now: () -> Long = System::currentTimeMillis,
    private val elapsedMillis: () -> Long = { System.nanoTime() / 1_000_000 },
) : ViewModel() {
    private data class LocalState(
        val draft: TransactionDraft? = null,
        val selectedId: Long? = null,
        val formError: TransactionMessage? = null,
        val activeMutations: Int = 0,
        val pending: List<PendingDeletion> = emptyList(),
    ) {
        val isMutating: Boolean get() = activeMutations > 0
    }

    private data class Snapshot(
        val transactions: List<Transaction> = emptyList(),
        val categories: List<Category> = emptyList(),
        val settings: UserSettings = UserSettings(),
        val failed: Boolean = false,
    )

    private data class Results(
        val data: Snapshot,
        val query: LedgerSearch,
        val rows: List<Transaction>,
        val tokens: List<String> = emptyList(),
        val failed: Boolean = false,
    ) {
        val summary = LedgerSummary(rows)
    }

    init { addCloseable(index) }

    private val criteria = MutableStateFlow(LedgerSearch())
    val search = criteria.asStateFlow()
    private val local = MutableStateFlow(LocalState())
    private val reload = MutableStateFlow(0)
    private val deletionJobs = mutableMapOf<Long, Job>()
    private val deletionMutex = Mutex()
    private val restoringIds = mutableSetOf<Long>()
    private var lastEntryRequest = 0
    private val notices = Channel<TransactionMessage>(Channel.BUFFERED)
    val messages = notices.receiveAsFlow()

    private val snapshot = reload.flatMapLatest {
        val active = repository.observeTransactions().mapLatest { rows ->
            rows.filterNot { it.isDeleted }.sortedWith(
                compareByDescending<Transaction> { it.timestampEpochMillis }.thenByDescending { it.id },
            )
        }.flowOn(searchDispatcher)
        combine(active, repository.observeCategories(), settings.observeSettings()) { rows, categories, preferences ->
            Snapshot(rows, categories, preferences)
        }.catch { error ->
            if (error is CancellationException) throw error
            emit(Snapshot(failed = true))
        }
    }

    // Editing a draft or counting down Undo must not restart a search.
    private val results = combine(snapshot, criteria) { data, query -> data to query }
        .mapLatest { (data, query) ->
            if (!query.active || data.failed) return@mapLatest Results(data, query, data.transactions)
            withContext(searchDispatcher) {
                try {
                    val tokens = SearchWords.tokens(query.text)
                    val ids = if (query.text.isBlank()) null else index.find(data.transactions, tokens)
                    Results(data, query, query.select(data.transactions, ids, ZoneId.systemDefault()), tokens)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    Results(data, query, emptyList(), failed = true)
                }
            }
        }.flowOn(searchDispatcher)

    val uiState = combine(results, local) { result, state ->
        val data = result.data
        TransactionUiState(
            isLoading = false, loadFailed = data.failed, transactions = data.transactions,
            categories = data.categories, currency = data.settings.currency,
            visibleTransactions = result.rows, appliedSearch = result.query, summary = result.summary,
            highlights = result.tokens, searchFailed = result.failed,
            draft = state.draft, selected = state.selectedId?.let { id -> data.transactions.find { it.id == id } },
            formError = state.formError, isMutating = state.isMutating, pendingDeletions = state.pending,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TransactionUiState())

    fun retry() { reload.value++ }
    fun prepareSearch() {
        val rows = uiState.value.transactions
        if (rows.isEmpty()) return
        viewModelScope.launch(searchDispatcher) {
            try {
                index.prepare(rows)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // The first search retries preparation and surfaces any persistent error.
            }
        }
    }
    // Query text may include sensitive notes. Keep only submitted terms, in memory.
    private val recent = MutableStateFlow<List<String>>(emptyList())
    val recentQueries = recent.asStateFlow()
    fun rememberQuery(text: String) { recent.update { it.withQuery(text) } }
    fun forgetQueries() { recent.value = emptyList() }

    fun search(value: LedgerSearch) { criteria.value = value }
    fun showDetails(id: Long) { local.update { it.copy(selectedId = id) } }
    fun closeDetails() { local.update { it.copy(selectedId = null) } }

    fun handleEntryRequest(request: Int, detailRequested: Boolean = false) {
        if (request <= lastEntryRequest) return
        lastEntryRequest = request
        // Home can restore an old quick-add counter alongside a newer detail request.
        if (!detailRequested && local.value.draft == null) create()
    }

    fun create() {
        if (local.value.isMutating) return
        local.update { it.copy(draft = TransactionDraft(timestamp = now()), selectedId = null, formError = null) }
    }

    fun edit(transaction: Transaction) {
        if (local.value.isMutating) return
        local.update { it.copy(draft = TransactionDraft.from(transaction), selectedId = null, formError = null) }
    }

    fun createSimilar(transaction: Transaction) {
        if (local.value.isMutating) return
        val draft = TransactionDraft.from(transaction).copy(original = null, timestamp = now())
        local.update { it.copy(draft = draft, selectedId = null, formError = null) }
    }

    fun dismissEditor() {
        if (!local.value.isMutating) local.update { it.copy(draft = null, formError = null) }
    }

    fun changeDraft(change: (TransactionDraft) -> TransactionDraft) {
        if (local.value.isMutating) return
        local.update { state -> state.copy(draft = state.draft?.let(change), formError = null) }
    }

    fun key(key: String) {
        if (key == "=") {
            val draft = local.value.draft ?: return
            try {
                val result = FinancialCalculator.amount(draft.expression).toString()
                changeDraft { it.copy(expression = result) }
            } catch (error: AmountException) {
                local.update { it.copy(formError = TransactionMessage.Amount(error.reason)) }
            }
        } else {
            changeDraft { it.copy(expression = FinancialCalculator.append(it.expression, key)) }
        }
    }

    fun save() {
        val state = local.value
        val draft = state.draft ?: return
        if (state.isMutating || uiState.value.isLoading || uiState.value.loadFailed) return
        val transaction = try {
            draft.transaction(uiState.value.categories)
        } catch (error: AmountException) {
            local.update { it.copy(formError = TransactionMessage.Amount(error.reason)) }
            return
        } catch (_: MissingCategoryException) {
            local.update { it.copy(formError = TransactionMessage.CategoryRequired) }
            return
        }
        local.update { it.copy(activeMutations = it.activeMutations + 1, formError = null) }
        viewModelScope.launch {
            try {
                val updating = transaction.id != 0L
                if (updating && !editor.update(transaction)) {
                    local.update { it.copy(formError = TransactionMessage.RowMissing) }
                } else {
                    if (!updating) repository.addTransaction(transaction)
                    local.update { it.copy(draft = null) }
                    notices.send(if (updating) TransactionMessage.Updated else TransactionMessage.Created)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                local.update { it.copy(formError = TransactionMessage.StorageFailure) }
            } finally {
                local.update { it.copy(activeMutations = it.activeMutations - 1) }
            }
        }
    }

    fun delete(transaction: Transaction) {
        if (local.value.isMutating || local.value.pending.any { it.transaction.id == transaction.id }) return
        local.update { it.copy(activeMutations = it.activeMutations + 1) }
        viewModelScope.launch {
            try {
                if (editor.softDelete(transaction.id)) {
                    local.update { it.copy(selectedId = null) }
                    scheduleDeletion(PendingDeletion(transaction, elapsedMillis() + UNDO_MILLIS))
                } else notices.send(TransactionMessage.RowMissing)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                notices.send(TransactionMessage.StorageFailure)
            } finally {
                local.update { it.copy(activeMutations = it.activeMutations - 1) }
            }
        }
    }

    fun undo(id: Long) {
        val pending = local.value.pending.find { it.transaction.id == id } ?: return
        if (elapsedMillis() >= pending.expiresAt || !restoringIds.add(id)) return
        deletionJobs.remove(id)?.cancel()
        local.update {
            it.copy(
                activeMutations = it.activeMutations + 1,
                pending = it.pending.filterNot { row -> row.transaction.id == id },
            )
        }
        viewModelScope.launch {
            try {
                val restored = deletionMutex.withLock { editor.restore(id) }
                if (!restored) notices.send(TransactionMessage.RowMissing)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                scheduleDeletion(pending)
                notices.send(TransactionMessage.StorageFailure)
            } finally {
                restoringIds.remove(id)
                local.update { it.copy(activeMutations = it.activeMutations - 1) }
            }
        }
    }

    private fun scheduleDeletion(pending: PendingDeletion) {
        val id = pending.transaction.id
        deletionJobs.remove(id)?.cancel()
        local.update { it.copy(pending = it.pending.filterNot { row -> row.transaction.id == id } + pending) }
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            delay((pending.expiresAt - elapsedMillis()).coerceAtLeast(0))
            deletionMutex.withLock {
                if (deletionJobs[id] !== currentCoroutineContext()[Job]) return@withLock
                local.update { it.copy(pending = it.pending.filterNot { row -> row.transaction.id == id }) }
                deletionJobs.remove(id)
                try {
                    editor.deletePermanently(id)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // The tombstone stays excluded from every balance even when cleanup fails.
                    notices.send(TransactionMessage.StorageFailure)
                }
            }
        }
        deletionJobs[id] = job
        job.start()
    }

    companion object { const val UNDO_MILLIS = 5_000L }
}
