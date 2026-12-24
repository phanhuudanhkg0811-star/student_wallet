package com.example.student_wallet.feature.scanner.debt

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/** Latest answer for one request. [payment] survives a failed attempt, so [checkedAt] dates it. */
data class ServerCheck(
    val requestId: String,
    val payment: ServerPayment? = null,
    val checkedAt: Long? = null,
    val failure: ServerFailure? = null,
    val checking: Boolean = false,
) {
    internal val settled: Boolean
        get() = if (failure != null) !failure.retry else payment != null && payment.status != ServerStatus.PENDING
}

/** Asks while a request is open, less and less often, and gives up within three minutes. */
internal class ServerChecks(private val server: PaymentServer, private val now: () -> Long) {
    private var last: ServerCheck? = null

    fun forget() {
        last = null
    }

    fun watch(request: RepaymentRequest): Flow<ServerCheck> = flow {
        var check = last?.takeIf { it.requestId == request.id } ?: ServerCheck(request.id)
        for (pause in PAUSES_SECONDS) {
            delay(pause * 1_000)
            emit(check.copy(checking = true))
            check = try {
                ServerCheck(request.id, server.check(request), now())
            } catch (e: ServerException) {
                check.copy(failure = e.failure)
            }
            last = check
            emit(check)
            if (check.settled) break
        }
    }

    private companion object {
        val PAUSES_SECONDS = listOf(0L, 5L, 10L, 20L, 40L, 60L)
    }
}
