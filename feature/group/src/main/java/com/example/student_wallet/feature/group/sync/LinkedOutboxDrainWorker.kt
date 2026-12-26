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
import org.json.JSONArray
import org.json.JSONObject
import org.koin.core.context.GlobalContext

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

        val owned = outboxStore.pruneEntriesNotOwnedBy(currentUserId, serverUrl)
        if (owned.isEmpty()) return Result.success()

        val ready = LinkedMutationQueueReducer.nextReadyForGroup(
            queue = owned,
            nowMillis = System.currentTimeMillis(),
        )
        if (ready.isEmpty()) return Result.success()

        var hasRetryable = false
        for (entry in ready) {
            outboxStore.update { LinkedMutationQueueReducer.markInFlight(it, entry.mutationId) }
            val payload = runCatching { JSONObject(entry.payloadJson) }.getOrNull()
            val proofFile = payload?.optString("proofFile").orEmpty()

            val outcome = try {
                if (payload == null) {
                    DeliveryOutcome.HttpError(400, "Corrupt outbox payload")
                } else {
                    dispatchEntry(entry, payload, outboxStore, api, serverUrl, token)
                    DeliveryOutcome.Acked
                }
            } catch (err: Exception) {
                classifyOutboxFailure(err)
            }

            if (outcome == DeliveryOutcome.Acked) {
                outboxStore.deleteProofFile(proofFile)
            } else if (outcome is DeliveryOutcome.TransportError ||
                (outcome is DeliveryOutcome.HttpError && (outcome.statusCode == 408 || outcome.statusCode == 429 || outcome.statusCode in 500..599))
            ) {
                hasRetryable = true
            }

            outboxStore.update {
                LinkedMutationQueueReducer.applyOutcome(
                    queue = it,
                    mutationId = entry.mutationId,
                    outcome = outcome,
                    nowMillis = System.currentTimeMillis(),
                )
            }
        }

        return if (hasRetryable) Result.retry() else Result.success()
    }

    private suspend fun dispatchEntry(
        entry: OutboxEntry,
        payload: JSONObject,
        outboxStore: LinkedOutboxStore,
        api: GroupSyncApiClient,
        serverUrl: String,
        token: String,
    ) {
        val proofBase64 = outboxStore.readProofBase64(payload.optString("proofFile"))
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

        fun enqueue(context: Context) {
            val request = OneTimeWorkRequestBuilder<LinkedOutboxDrainWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build(),
                )
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_WORK_NAME,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                request,
            )
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(UNIQUE_WORK_NAME)
        }
    }
}
