package com.example.student_wallet.feature.group.sync

enum class OutboxMutationKind {
    ADD_EXPENSE,
    SUBMIT_SETTLEMENT,
    OFFLINE_CONFIRM_SETTLEMENT,
}

enum class OutboxStatus {
    QUEUED,
    IN_FLIGHT,
    FAILED_RETRYABLE,
    FAILED_TERMINAL,
    PAUSED_AUTH,
}

data class OutboxEntry(
    val mutationId: String,
    val groupId: Long,
    val kind: OutboxMutationKind,
    val payloadJson: String,
    val createdAtMillis: Long,
    val status: OutboxStatus = OutboxStatus.QUEUED,
    val attemptCount: Int = 0,
    val nextAttemptAtMillis: Long = createdAtMillis,
    val lastError: String? = null,
    val ownerUserId: Long = 0L,
    val serverUrl: String = "",
)

sealed interface DeliveryOutcome {
    data object Acked : DeliveryOutcome
    data object MissingProof : DeliveryOutcome
    data class HttpError(val statusCode: Int, val message: String) : DeliveryOutcome
    data class TransportError(val message: String) : DeliveryOutcome
}

internal const val OUTBOX_ERROR_MISSING_PROOF = "outbox_missing_proof"

/**
 * Pure-Kotlin state-machine reducer for the offline-first Linked-Group sync outbox.
 *
 * Enforces idempotent enqueue by [OutboxEntry.mutationId], strict per-group FIFO
 * head-of-line ordering, auth pause/resume on HTTP 401, terminal classification for
 * non-retryable client/conflict responses, and capped exponential backoff on transient failures.
 */
object LinkedMutationQueueReducer {

    const val BASE_BACKOFF_MILLIS = 5_000L
    const val MAX_BACKOFF_MILLIS = 300_000L
    const val DEFAULT_MAX_ATTEMPTS = 8

    fun enqueue(queue: List<OutboxEntry>, entry: OutboxEntry): List<OutboxEntry> {
        if (queue.any { it.mutationId == entry.mutationId }) return queue
        return queue + entry
    }

    /**
     * Returns at most one head-of-line eligible entry per [OutboxEntry.groupId].
     *
     * If a group's earliest entry is IN_FLIGHT, FAILED_TERMINAL, PAUSED_AUTH, or waiting
     * until [OutboxEntry.nextAttemptAtMillis] > [nowMillis], later entries for that same
     * group are blocked and will not leapfrog it.
     */
    fun nextReadyForGroup(queue: List<OutboxEntry>, nowMillis: Long): List<OutboxEntry> {
        val seenGroups = mutableSetOf<Long>()
        val ready = mutableListOf<OutboxEntry>()
        for (entry in queue) {
            if (!seenGroups.add(entry.groupId)) continue
            val isEligibleStatus = entry.status == OutboxStatus.QUEUED ||
                entry.status == OutboxStatus.FAILED_RETRYABLE
            if (isEligibleStatus && entry.nextAttemptAtMillis <= nowMillis) {
                ready += entry
            }
        }
        return ready
    }

    fun markInFlight(queue: List<OutboxEntry>, mutationId: String): List<OutboxEntry> {
        return queue.map { entry ->
            if (entry.mutationId == mutationId) {
                entry.copy(status = OutboxStatus.IN_FLIGHT)
            } else {
                entry
            }
        }
    }

    fun applyOutcome(
        queue: List<OutboxEntry>,
        mutationId: String,
        outcome: DeliveryOutcome,
        nowMillis: Long,
        maxAttempts: Int = DEFAULT_MAX_ATTEMPTS,
    ): List<OutboxEntry> = when (outcome) {
        DeliveryOutcome.Acked -> queue.filterNot { it.mutationId == mutationId }
        DeliveryOutcome.MissingProof -> queue.map { entry ->
            if (entry.mutationId == mutationId) {
                entry.copy(status = OutboxStatus.FAILED_TERMINAL, lastError = OUTBOX_ERROR_MISSING_PROOF)
            } else {
                entry
            }
        }
        is DeliveryOutcome.HttpError -> queue.map { entry ->
            if (entry.mutationId == mutationId) {
                applyHttpError(entry, outcome, nowMillis, maxAttempts)
            } else {
                entry
            }
        }
        is DeliveryOutcome.TransportError -> queue.map { entry ->
            if (entry.mutationId == mutationId) {
                applyRetryableFailure(
                    entry = entry,
                    message = outcome.message,
                    nowMillis = nowMillis,
                    maxAttempts = maxAttempts,
                )
            } else {
                entry
            }
        }
    }

    fun resumeAfterAuth(queue: List<OutboxEntry>, nowMillis: Long): List<OutboxEntry> {
        return queue.map { entry ->
            if (entry.status == OutboxStatus.PAUSED_AUTH) {
                entry.copy(
                    status = OutboxStatus.QUEUED,
                    nextAttemptAtMillis = nowMillis,
                )
            } else {
                entry
            }
        }
    }

    /**
     * Deterministic capped exponential backoff: 5s, 15s, 45s, 135s, 300s (cap).
     */
    fun backoffMillis(attempt: Int): Long {
        val safeAttempt = attempt.coerceAtLeast(1)
        var delay = BASE_BACKOFF_MILLIS
        repeat(safeAttempt - 1) {
            if (delay >= MAX_BACKOFF_MILLIS) return MAX_BACKOFF_MILLIS
            delay = (delay * 3L).coerceAtMost(MAX_BACKOFF_MILLIS)
        }
        return delay
    }

    private fun applyHttpError(
        entry: OutboxEntry,
        outcome: DeliveryOutcome.HttpError,
        nowMillis: Long,
        maxAttempts: Int,
    ): OutboxEntry = when (outcome.statusCode) {
        401 -> entry.copy(
            status = OutboxStatus.PAUSED_AUTH,
            lastError = outcome.message,
        )
        400, 403, 404, 409, 422 -> entry.copy(
            status = OutboxStatus.FAILED_TERMINAL,
            lastError = outcome.message,
        )
        408, 429, in 500..599 -> applyRetryableFailure(
            entry = entry,
            message = outcome.message,
            nowMillis = nowMillis,
            maxAttempts = maxAttempts,
        )
        else -> entry.copy(
            status = OutboxStatus.FAILED_TERMINAL,
            lastError = outcome.message,
        )
    }

    private fun applyRetryableFailure(
        entry: OutboxEntry,
        message: String,
        nowMillis: Long,
        maxAttempts: Int,
    ): OutboxEntry {
        val nextAttempt = entry.attemptCount + 1
        return if (nextAttempt >= maxAttempts) {
            entry.copy(
                status = OutboxStatus.FAILED_TERMINAL,
                attemptCount = nextAttempt,
                lastError = message,
            )
        } else {
            entry.copy(
                status = OutboxStatus.FAILED_RETRYABLE,
                attemptCount = nextAttempt,
                nextAttemptAtMillis = nowMillis + backoffMillis(nextAttempt),
                lastError = message,
            )
        }
    }

    fun recoverInFlight(queue: List<OutboxEntry>, nowMillis: Long): List<OutboxEntry> =
        queue.map { entry ->
            if (entry.status == OutboxStatus.IN_FLIGHT) {
                entry.copy(
                    status = OutboxStatus.QUEUED,
                    nextAttemptAtMillis = minOf(entry.nextAttemptAtMillis, nowMillis),
                )
            } else {
                entry
            }
        }

    fun nextDelayedAttemptMillis(queue: List<OutboxEntry>, nowMillis: Long): Long? =
        queue
            .groupBy { it.groupId }
            .values
            .mapNotNull { groupEntries ->
                val head = groupEntries.firstOrNull() ?: return@mapNotNull null
                if ((head.status == OutboxStatus.QUEUED || head.status == OutboxStatus.FAILED_RETRYABLE) &&
                    head.nextAttemptAtMillis > nowMillis
                ) {
                    head.nextAttemptAtMillis
                } else {
                    null
                }
            }
            .minOrNull()
}
