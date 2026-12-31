package com.example.student_wallet.feature.group.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.student_wallet.core.account.AccountSessionStore
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.koin.core.context.GlobalContext

internal sealed interface DrainResult {
    data object Complete : DrainResult
    data class ScheduleDelay(val delayMillis: Long) : DrainResult
}

internal suspend fun drainOutbox(
    outboxStore: LinkedOutboxStore,
    ownerUserId: Long,
    serverUrl: String,
    nowProvider: () -> Long = System::currentTimeMillis,
    dispatch: suspend (OutboxEntry, JSONObject, String) -> Unit,
): DrainResult {
    val owned = outboxStore.pruneEntriesNotOwnedBy(ownerUserId, serverUrl)
    if (owned.isEmpty()) return DrainResult.Complete

    outboxStore.update { LinkedMutationQueueReducer.recoverInFlight(it, nowProvider()) }

    while (true) {
        val ready = LinkedMutationQueueReducer.nextReadyForGroup(
            queue = outboxStore.snapshot(),
            nowMillis = nowProvider(),
        )
        if (ready.isEmpty()) break

        var anyAcked = false
        for (entry in ready) {
            outboxStore.update { LinkedMutationQueueReducer.markInFlight(it, entry.mutationId) }
            val payload = runCatching { JSONObject(entry.payloadJson) }.getOrNull()
            val proofFile = payload?.optString("proofFile").orEmpty()

            val outcome = try {
                if (payload == null) {
                    DeliveryOutcome.HttpError(400, "Corrupt outbox payload")
                } else {
                    val proofBase64 = when (entry.kind) {
                        OutboxMutationKind.ADD_EXPENSE -> ""
                        OutboxMutationKind.SUBMIT_SETTLEMENT,
                        OutboxMutationKind.OFFLINE_CONFIRM_SETTLEMENT -> outboxStore.readProofBase64(proofFile)
                    }
                    if (proofBase64 == null) {
                        DeliveryOutcome.MissingProof
                    } else {
                        dispatch(entry, payload, proofBase64)
                        DeliveryOutcome.Acked
                    }
                }
            } catch (cancelled: CancellationException) {
                withContext(NonCancellable) {
                    outboxStore.update { queue ->
                        queue.map { current ->
                            if (current.mutationId == entry.mutationId && current.status == OutboxStatus.IN_FLIGHT) {
                                current.copy(status = OutboxStatus.QUEUED)
                            } else {
                                current
                            }
                        }
                    }
                }
                throw cancelled
            } catch (err: Exception) {
                classifyOutboxFailure(err)
            }

            var removedEntry = false
            outboxStore.update { queue ->
                val existed = queue.any { it.mutationId == entry.mutationId }
                val next = LinkedMutationQueueReducer.applyOutcome(
                    queue = queue,
                    mutationId = entry.mutationId,
                    outcome = outcome,
                    nowMillis = nowProvider(),
                )
                removedEntry = existed && next.none { it.mutationId == entry.mutationId }
                next
            }
            anyAcked = anyAcked || outcome == DeliveryOutcome.Acked
            if (outcome == DeliveryOutcome.Acked && removedEntry) {
                outboxStore.deleteProofFile(proofFile)
                outboxStore.emitAcknowledged(OutboxAckEvent(entry.ownerUserId, entry.serverUrl, entry.groupId))
            }
        }
        if (!anyAcked) break
    }

    val remaining = outboxStore.snapshot()
    val now = nowProvider()
    if (LinkedMutationQueueReducer.nextReadyForGroup(remaining, now).isNotEmpty()) {
        return DrainResult.ScheduleDelay(1_000L)
    }
    val nextAt = LinkedMutationQueueReducer.nextDelayedAttemptMillis(remaining, now)
    return if (nextAt != null) {
        DrainResult.ScheduleDelay((nextAt - now).coerceAtLeast(1_000L))
    } else {
        DrainResult.Complete
    }
}

/**
 * WorkManager worker draining queued Linked-Group mutations in strict per-group FIFO order
 * when network connectivity returns.
 */
class LinkedOutboxDrainWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val koin = GlobalContext.getOrNull() ?: return Result.success()
        val sessionStore = runCatching { koin.get<AccountSessionStore>() }.getOrNull() ?: return Result.success()
        val api = runCatching { koin.get<GroupSyncApiClient>() }.getOrNull() ?: return Result.success()
        val outboxStore = runCatching { koin.get<LinkedOutboxStore>() }.getOrNull() ?: return Result.success()

        val session = sessionStore.session.value
        val token = session.token?.takeIf { it.isNotBlank() } ?: return Result.success()
        val currentUserId = session.user?.id?.takeIf { it > 0L } ?: return Result.success()
        val serverUrl = session.serverUrl

        return when (
            val result = drainOutbox(
                outboxStore = outboxStore,
                ownerUserId = currentUserId,
                serverUrl = serverUrl,
                dispatch = { entry, payload, proofBase64 ->
                    dispatchEntry(entry, payload, proofBase64, api, serverUrl, token)
                },
            )
        ) {
            is DrainResult.ScheduleDelay -> {
                enqueue(applicationContext, initialDelayMillis = result.delayMillis, replaceExisting = true)
                Result.success()
            }
            DrainResult.Complete -> Result.success()
        }
    }

    private suspend fun dispatchEntry(
        entry: OutboxEntry,
        payload: JSONObject,
        proofBase64: String,
        api: GroupSyncApiClient,
        serverUrl: String,
        token: String,
    ) {
        when (entry.kind) {
            OutboxMutationKind.ADD_EXPENSE -> {
                val participants = mutableListOf<Long>()
                val arr = payload.optJSONArray("participantUserIds") ?: JSONArray()
                for (i in 0 until arr.length()) participants.add(arr.getLong(i))
                api.addExpense(
                    serverUrl = serverUrl,
                    token = token,
                    groupId = entry.groupId,
                    title = payload.getString("title"),
                    totalAmount = payload.getLong("totalAmount"),
                    payerUserId = if (payload.has("payerUserId") && !payload.isNull("payerUserId")) payload.getLong("payerUserId") else null,
                    participantUserIds = participants,
                    note = payload.optString("note"),
                    clientMutationId = entry.mutationId,
                )
            }
            OutboxMutationKind.SUBMIT_SETTLEMENT -> {
                api.submitSettlement(
                    serverUrl = serverUrl,
                    token = token,
                    groupId = entry.groupId,
                    toUserId = payload.getLong("toUserId"),
                    amount = payload.getLong("amount"),
                    transferMemo = payload.optString("transferMemo"),
                    transactionRef = payload.optString("transactionRef"),
                    note = payload.optString("note"),
                    proofImageBase64 = proofBase64,
                    clientMutationId = entry.mutationId,
                )
            }
            OutboxMutationKind.OFFLINE_CONFIRM_SETTLEMENT -> {
                api.confirmOfflineMemberSettlement(
                    serverUrl = serverUrl,
                    token = token,
                    groupId = entry.groupId,
                    fromUserId = payload.getLong("fromUserId"),
                    toUserId = payload.getLong("toUserId"),
                    amount = payload.getLong("amount"),
                    transferMemo = payload.optString("transferMemo"),
                    transactionRef = payload.optString("transactionRef"),
                    note = payload.optString("note"),
                    proofImageBase64 = proofBase64,
                    notifyEmail = payload.optString("notifyEmail"),
                    clientMutationId = entry.mutationId,
                )
            }
        }
    }

    companion object {
        const val UNIQUE_WORK_NAME = "linked_group_outbox_drain"

        fun enqueue(
            context: Context,
            initialDelayMillis: Long = 0L,
            replaceExisting: Boolean = false,
        ) {
            val builder = OneTimeWorkRequestBuilder<LinkedOutboxDrainWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build(),
                )
            if (initialDelayMillis > 0L) {
                builder.setInitialDelay(initialDelayMillis, TimeUnit.MILLISECONDS)
            }
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_WORK_NAME,
                if (replaceExisting) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
                builder.build(),
            )
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_WORK_NAME)
        }
    }
}
