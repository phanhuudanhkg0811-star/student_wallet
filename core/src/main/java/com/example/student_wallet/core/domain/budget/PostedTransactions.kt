package com.example.student_wallet.core.domain.budget

import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.repository.TransactionRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*

/** Backup includes future entries, while spending, balances and reports use posted entries. */
data class PostingSnapshot(val posted: List<Transaction>, val activeCount: Int)

fun TransactionRepository.observePostedTransactions(): Flow<List<Transaction>> =
    observeTransactions().postingSnapshots().map { it.posted }.distinctUntilChanged().flowOn(Dispatchers.Default)

/** Read the clock on each database update and wake up when the next entry becomes due. */
@OptIn(ExperimentalCoroutinesApi::class)
fun Flow<List<Transaction>>.postingSnapshots(
    clock: () -> Long = System::currentTimeMillis,
): Flow<PostingSnapshot> = transformLatest { transactions ->
    val active = transactions.filterNot { it.isDeleted }
    while (true) {
        val now = clock()
        var next = Long.MAX_VALUE
        val posted = active.filter {
            if (it.timestampEpochMillis > now) next = minOf(next, it.timestampEpochMillis)
            it.timestampEpochMillis <= now
        }
        emit(PostingSnapshot(posted, active.size))
        if (next == Long.MAX_VALUE) break
        delay((next - now).coerceIn(1L, 60_000L))
    }
}.distinctUntilChanged()
