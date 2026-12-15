package com.example.student_wallet.feature.scanner.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.repository.TransactionRepository
import com.example.student_wallet.feature.scanner.common.image.ReceiptImageStore
import com.example.student_wallet.feature.scanner.common.image.StoredReceipt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class ReceiptLibraryViewModel(
    private val imageStore: ReceiptImageStore,
    transactionRepository: TransactionRepository,
    private val deleteReceipt: suspend (String) -> Boolean,
    debtReceiptUsage: Flow<Map<String, List<RepaymentReceipt>>> = flowOf(emptyMap()),
) : ViewModel() {

    private data class LocalState(
        /** Null until the first listing has finished. */
        val files: List<StoredReceipt>? = null,
        val loadFailed: Boolean = false,
        val query: String = "",
        val filter: ReceiptFilter = ReceiptFilter.ALL,
        val viewerPath: String? = null,
        val selectedPaths: Set<String> = emptySet(),
        val pendingDeletePaths: Set<String> = emptySet(),
        val isDeleting: Boolean = false,
    )

    private val local = MutableStateFlow(LocalState())
    private var loadJob: Job? = null

    private val effectChannel = Channel<ReceiptLibraryEffect>(Channel.BUFFERED)
    val effects = effectChannel.receiveAsFlow()

    private val reload = MutableStateFlow(0)

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val usage = reload.flatMapLatest {
        val links: Flow<Map<String, List<RepaymentReceipt>>?> = debtReceiptUsage
        links.catch { error ->
            if (error !is java.io.IOException) throw error
            emit(null)
        }
    }

    val uiState: StateFlow<ReceiptLibraryUiState> = combine(
        local,
        transactionRepository.observeTransactions().map { transactions ->
            transactions.filter { !it.isDeleted && it.receiptImagePath != null }
                .groupBy { it.receiptImagePath }
                .mapValues { (_, linked) -> linked.sortedByDescending { it.timestampEpochMillis } }
        },
        usage,
    ) { state, transactions, debtUsage ->
        if (debtUsage == null) return@combine ReceiptLibraryUiState(isLoading = false, loadFailed = true)
        buildUiState(state, transactions, debtUsage)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ReceiptLibraryUiState(),
    )

    init {
        refresh()
    }

    fun onIntent(intent: ReceiptLibraryIntent) {
        when (intent) {
            is ReceiptLibraryIntent.Search -> local.update { state ->
                if (state.isDeleting || state.pendingDeletePaths.isNotEmpty()) state
                else state.copy(query = intent.query, selectedPaths = emptySet(), viewerPath = null)
            }
            is ReceiptLibraryIntent.Filter -> local.update { state ->
                if (state.isDeleting || state.pendingDeletePaths.isNotEmpty()) state
                else state.copy(filter = intent.filter, selectedPaths = emptySet(), viewerPath = null)
            }
            ReceiptLibraryIntent.Refresh -> {
                reload.update { it + 1 }
                refresh()
            }
            is ReceiptLibraryIntent.OpenReceipt -> open(intent.path)
            ReceiptLibraryIntent.ShowPrevious -> moveViewer(-1)
            ReceiptLibraryIntent.ShowNext -> moveViewer(1)
            ReceiptLibraryIntent.CloseViewer -> local.update { it.copy(viewerPath = null) }
            is ReceiptLibraryIntent.ToggleSelection -> toggleSelection(intent.path)
            ReceiptLibraryIntent.SelectAll -> local.update { state ->
                state.copy(selectedPaths = uiState.value.receipts.map { it.path }.toSet())
            }
            ReceiptLibraryIntent.ClearSelection -> local.update { it.copy(selectedPaths = emptySet()) }
            is ReceiptLibraryIntent.RequestDelete -> requestDelete(setOf(intent.path))
            ReceiptLibraryIntent.RequestDeleteSelected -> requestDelete(
                local.value.selectedPaths.intersect(uiState.value.receipts.map { it.path }.toSet()),
            )
            ReceiptLibraryIntent.ConfirmDelete -> confirmDelete()
            ReceiptLibraryIntent.DismissDelete ->
                local.update { it.copy(pendingDeletePaths = emptySet()) }
        }
    }

    private fun buildUiState(
        state: LocalState,
        linked: Map<String?, List<Transaction>>,
        debtUsage: Map<String, List<RepaymentReceipt>>,
    ): ReceiptLibraryUiState {
        val receipts = state.files.orEmpty().map { file ->
            ReceiptItem(
                path = file.path,
                sizeBytes = file.sizeBytes,
                lastModifiedMillis = file.lastModifiedMillis,
                transactions = linked[file.path].orEmpty(),
                repayments = debtUsage[file.path].orEmpty(),
            )
        }
        val query = state.query.searchKey()
        val visible = receipts.filter { state.filter.includes(it) && it.matches(query) }
            .sortedByDescending { it.month() }
        val pending = visible.filter { it.path in state.pendingDeletePaths }
        return ReceiptLibraryUiState(
            isLoading = state.files == null,
            loadFailed = state.loadFailed,
            filter = state.filter,
            query = state.query,
            receipts = visible,
            viewerPath = state.viewerPath,
            selectedPaths = visible.map { it.path }.toSet().intersect(state.selectedPaths),
            deleteConfirmation = if (pending.isEmpty()) {
                null
            } else {
                DeleteConfirmation(
                    receiptCount = pending.size,
                    freedBytes = pending.sumOf { it.sizeBytes },
                    linkedTransactionCount = pending.sumOf { it.transactions.size },
                    linkedDebtRequestCount = pending.sumOf { it.debtRequestCount },
                )
            },
            isDeleting = state.isDeleting,
        )
    }

    private fun refresh() {
        // Only the latest listing may win, otherwise a slow one could bring deleted files back.
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            try {
                val files = imageStore.listReceipts()
                val paths = files.map { it.path }.toSet()
                local.update { state ->
                    state.copy(
                        files = files,
                        loadFailed = false,
                        viewerPath = state.viewerPath?.takeIf { it in paths },
                        selectedPaths = state.selectedPaths.intersect(paths),
                        pendingDeletePaths = state.pendingDeletePaths.intersect(paths),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                local.update { it.copy(files = it.files.orEmpty(), loadFailed = true) }
                effectChannel.send(
                    ReceiptLibraryEffect.ShowMessage("Không đọc được thư viện ảnh."),
                )
            }
        }
    }

    private fun open(path: String) {
        local.update { state ->
            if (state.files.orEmpty().any { it.path == path }) {
                state.copy(viewerPath = path)
            } else {
                state
            }
        }
    }

    private fun moveViewer(step: Int) {
        local.update { state ->
            val files = uiState.value.receipts
            val index = files.indexOfFirst { it.path == state.viewerPath }
            val target = if (index < 0) null else files.getOrNull(index + step)
            if (target == null) state else state.copy(viewerPath = target.path)
        }
    }

    private fun toggleSelection(path: String) {
        local.update { state ->
            when {
                state.isDeleting || state.files.orEmpty().none { it.path == path } -> state
                path in state.selectedPaths -> state.copy(selectedPaths = state.selectedPaths - path)
                else -> state.copy(selectedPaths = state.selectedPaths + path)
            }
        }
    }

    private fun requestDelete(paths: Set<String>) {
        local.update { state ->
            if (state.isDeleting) state else state.copy(pendingDeletePaths = paths)
        }
    }

    private fun confirmDelete() {
        val state = local.value
        val targets = uiState.value.receipts.filter { it.path in state.pendingDeletePaths }
        if (state.isDeleting || targets.isEmpty()) return
        local.update { it.copy(pendingDeletePaths = emptySet(), isDeleting = true) }

        viewModelScope.launch {
            val deleted = targets.filter { deleteSafely(it.path) }
            val deletedPaths = deleted.map { it.path }.toSet()
            local.update { current ->
                current.copy(
                    files = current.files?.filterNot { it.path in deletedPaths },
                    viewerPath = current.viewerPath?.takeIf { it !in deletedPaths },
                    selectedPaths = current.selectedPaths - deletedPaths,
                    isDeleting = false,
                )
            }
            effectChannel.send(
                ReceiptLibraryEffect.ShowMessage(
                    deleteMessage(
                        deletedCount = deleted.size,
                        failedCount = targets.size - deleted.size,
                        freedBytes = deleted.sumOf { it.sizeBytes },
                    ),
                ),
            )
            refresh()
        }
    }

    private suspend fun deleteSafely(path: String): Boolean =
        try {
            deleteReceipt(path)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            false
        }

    private fun deleteMessage(deletedCount: Int, failedCount: Int, freedBytes: Long): String {
        val freed = StorageSizeFormatter.format(freedBytes)
        return when {
            failedCount == 0 -> "Đã xóa $deletedCount ảnh, giải phóng $freed."
            deletedCount == 0 -> "Không xóa được $failedCount ảnh. Hãy thử lại."
            else -> "Đã xóa $deletedCount ảnh ($freed), còn $failedCount ảnh không xóa được."
        }
    }
}
