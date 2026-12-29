package com.example.student_wallet.core.domain.budget

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/**
 * Availability-aware result of reading recurring commitments.
 *
 * Only [Verified] can establish a zero in-period commitment total. [Unavailable] and
 * [MissingAdapter] must suppress forecast figures and retain the posted-only fallback.
 */
sealed interface RecurringCommitmentSnapshot {
    /** Successful, strict read from the recurring store; [commitments] may legitimately be empty. */
    data class Verified(val commitments: List<RecurringCommitment>) : RecurringCommitmentSnapshot

    /** The recurring store read failed, encountered corrupt data, or did not stabilize. */
    data object Unavailable : RecurringCommitmentSnapshot

    /** No live recurring commitment adapter is bound (including [RecurringCommitmentObserver.Empty]). */
    data object MissingAdapter : RecurringCommitmentSnapshot
}

/**
 * Read-only port exposing active monthly recurring expense commitments to `:feature:budget`
 * and `:app` without introducing any cross-feature dependency on `:feature:transaction`.
 */
interface RecurringCommitmentObserver {
    fun observeCommitments(): Flow<List<RecurringCommitment>>

    /**
     * Read-only availability-aware state distinguishing a verified read (including empty),
     * an unavailable/failed read, and a missing adapter.
     *
     * Defaults to [RecurringCommitmentSnapshot.MissingAdapter] so legacy or stand-in observers
     * that only emit an empty list from [observeCommitments] cannot falsely prove zero commitments.
     */
    fun observeCommitmentSnapshot(): Flow<RecurringCommitmentSnapshot> =
        flowOf(RecurringCommitmentSnapshot.MissingAdapter)

    companion object {
        val Empty: RecurringCommitmentObserver = object : RecurringCommitmentObserver {
            override fun observeCommitments(): Flow<List<RecurringCommitment>> = flowOf(emptyList())
            override fun observeCommitmentSnapshot(): Flow<RecurringCommitmentSnapshot> =
                flowOf(RecurringCommitmentSnapshot.MissingAdapter)
        }
    }
}
