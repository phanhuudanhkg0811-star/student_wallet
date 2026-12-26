package com.example.student_wallet.core.domain.budget

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/**
 * Read-only port exposing active monthly recurring expense commitments to `:feature:budget`
 * without introducing any cross-feature dependency on `:feature:transaction`.
 */
interface RecurringCommitmentObserver {
    fun observeCommitments(): Flow<List<RecurringCommitment>>

    companion object {
        val Empty: RecurringCommitmentObserver = object : RecurringCommitmentObserver {
            override fun observeCommitments(): Flow<List<RecurringCommitment>> = flowOf(emptyList())
        }
    }
}
