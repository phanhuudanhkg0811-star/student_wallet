package com.example.student_wallet.feature.group.sync

import android.content.Context
import com.example.student_wallet.core.account.AccountSessionStore
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Classifies a failed linked-group sync attempt into a [DeliveryOutcome].
 *
 * CRITICAL (ADR-002 §1): [GroupSyncApiException] subclasses [IOException], so it MUST be
 * matched before generic [IOException] to prevent HTTP 400/401/403/409 from retrying forever.
 */
internal fun classifyOutboxFailure(error: Throwable): DeliveryOutcome = when (error) {
    is GroupSyncApiException -> DeliveryOutcome.HttpError(
        statusCode = error.statusCode,
        message = error.message,
    )
    is IOException -> DeliveryOutcome.TransportError(
        message = error.message ?: "Network error",
    )
    else -> DeliveryOutcome.HttpError(
        statusCode = 0,
        message = error.message ?: "Unexpected error",
    )
}

/**
 * Emitted only after an outbox entry was delivered successfully and removed from the persisted queue.
 * Carries identifiers only (no payloads).
 */
internal data class OutboxAckEvent(
    val ownerUserId: Long,
    val serverUrl: String,
    val groupId: Long,
)

/**
 * Persistent offline outbox backed by an atomic JSON file in `noBackupFilesDir`.
 * Proof images are stored as separate private cache files under `cacheDir/outbox_proofs/`.
 */
internal class LinkedOutboxStore(
    private val outboxFile: File,
    private val proofCacheDir: File,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    constructor(context: Context) : this(
        outboxFile = File(context.noBackupFilesDir, OUTBOX_FILE_NAME),
        proofCacheDir = File(context.cacheDir, PROOF_DIR_NAME),
    )

    private val mutex = Mutex()
    @Volatile
    private var loaded = false
    private val warmUpScope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val _entries = MutableStateFlow<List<OutboxEntry>>(emptyList())
    val entries: StateFlow<List<OutboxEntry>> = _entries.asStateFlow()

    // No replay: only collectors active at ack time see it, so a new login never receives old events.
    private val _acknowledged = MutableSharedFlow<OutboxAckEvent>(extraBufferCapacity = ACK_BUFFER)
    val acknowledged: SharedFlow<OutboxAckEvent> = _acknowledged.asSharedFlow()

    suspend fun emitAcknowledged(event: OutboxAckEvent) {
        _acknowledged.emit(event)
    }

    init {
        warmUpScope.launch { ensureLoaded() }
    }

    private suspend fun ensureLoaded() {
        if (loaded) return
        mutex.withLock { ensureLoadedLocked() }
    }

    private suspend fun ensureLoadedLocked() {
        if (loaded) return
        val initial = withContext(ioDispatcher) { readEntriesUnsafe() }
        _entries.value = initial
        loaded = true
    }

    suspend fun snapshot(): List<OutboxEntry> = mutex.withLock {
        ensureLoadedLocked()
        _entries.value
    }

    suspend fun update(transform: (List<OutboxEntry>) -> List<OutboxEntry>): List<OutboxEntry> =
        mutex.withLock {
            ensureLoadedLocked()
            val next = transform(_entries.value)
            withContext(ioDispatcher) { writeEntriesUnsafe(next) }
            _entries.value = next
            next
        }

    fun writeProofBase64(mutationId: String, base64: String): String {
        if (base64.isBlank()) return ""
        val safeName = mutationId.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".b64"
        if (!proofCacheDir.exists()) proofCacheDir.mkdirs()
        File(proofCacheDir, safeName).writeText(base64, Charsets.UTF_8)
        return safeName
    }

    // An empty string means no proof was requested; null means the referenced proof is unavailable.
    suspend fun readProofBase64(fileName: String): String? {
        if (fileName.isBlank()) return ""
        return withContext(ioDispatcher) {
            val file = File(proofCacheDir, File(fileName).name)
            try {
                if (file.isFile) file.readText(Charsets.UTF_8).takeIf { it.isNotBlank() } else null
            } catch (_: IOException) {
                null
            } catch (_: SecurityException) {
                null
            }
        }
    }

    fun deleteProofFile(fileName: String) {
        if (fileName.isBlank()) return
        runCatching { File(proofCacheDir, File(fileName).name).delete() }
    }

    suspend fun pruneEntriesNotOwnedBy(userId: Long, serverUrl: String): List<OutboxEntry> =
        mutex.withLock {
            ensureLoadedLocked()
            val (keep, drop) = _entries.value.partition { entry ->
                userId > 0L && entry.ownerUserId == userId && entry.serverUrl == serverUrl
            }
            if (drop.isNotEmpty()) {
                withContext(ioDispatcher) {
                    for (entry in drop) {
                        val proofFile = runCatching {
                            JSONObject(entry.payloadJson).optString("proofFile")
                        }.getOrDefault("")
                        deleteProofFile(proofFile)
                    }
                    writeEntriesUnsafe(keep)
                }
                _entries.value = keep
            }
            keep
        }

    suspend fun clearAll() = mutex.withLock {
        withContext(ioDispatcher) {
            runCatching { outboxFile.delete() }
            runCatching {
                if (proofCacheDir.exists()) {
                    proofCacheDir.deleteRecursively()
                }
            }
        }
        loaded = true
        _entries.value = emptyList()
    }

    private fun readEntriesUnsafe(): List<OutboxEntry> {
        if (!outboxFile.isFile) return emptyList()
        return runCatching {
            val arr = JSONArray(outboxFile.readText(Charsets.UTF_8))
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    add(
                        OutboxEntry(
                            mutationId = obj.getString("mutationId"),
                            groupId = obj.getLong("groupId"),
                            kind = OutboxMutationKind.valueOf(obj.getString("kind")),
                            payloadJson = obj.getString("payloadJson"),
                            createdAtMillis = obj.getLong("createdAtMillis"),
                            status = OutboxStatus.valueOf(obj.getString("status")),
                            attemptCount = obj.optInt("attemptCount", 0),
                            nextAttemptAtMillis = obj.optLong("nextAttemptAtMillis", obj.getLong("createdAtMillis")),
                            lastError = if (obj.isNull("lastError")) null else obj.optString("lastError"),
                            ownerUserId = obj.optLong("ownerUserId", 0L),
                            serverUrl = obj.optString("serverUrl", ""),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun writeEntriesUnsafe(entries: List<OutboxEntry>) {
        outboxFile.parentFile?.let { if (!it.exists()) it.mkdirs() }
        val arr = JSONArray()
        for (entry in entries) {
            arr.put(
                JSONObject()
                    .put("mutationId", entry.mutationId)
                    .put("groupId", entry.groupId)
                    .put("kind", entry.kind.name)
                    .put("payloadJson", entry.payloadJson)
                    .put("createdAtMillis", entry.createdAtMillis)
                    .put("status", entry.status.name)
                    .put("attemptCount", entry.attemptCount)
                    .put("nextAttemptAtMillis", entry.nextAttemptAtMillis)
                    .put("lastError", entry.lastError ?: JSONObject.NULL)
                    .put("ownerUserId", entry.ownerUserId)
                    .put("serverUrl", entry.serverUrl),
            )
        }
        val tmp = File(outboxFile.parentFile, "${outboxFile.name}.tmp")
        tmp.writeText(arr.toString(), Charsets.UTF_8)
        if (!tmp.renameTo(outboxFile)) {
            outboxFile.writeText(arr.toString(), Charsets.UTF_8)
            tmp.delete()
        }
    }

    companion object {
        const val OUTBOX_FILE_NAME = "linked_outbox.json"
        const val PROOF_DIR_NAME = "outbox_proofs"
        private const val ACK_BUFFER = 16
    }
}

/**
 * Ensures the offline linked-group outbox is wiped and its drain worker cancelled on any
 * logout or account switch, even when `GroupSyncViewModel` is not mounted.
 */
class LinkedOutboxSessionCleaner internal constructor(
    private val context: Context,
    private val sessionStore: AccountSessionStore,
    private val outboxStore: LinkedOutboxStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var started = false

    @Synchronized
    fun start() {
        if (started) return
        started = true
        sessionStore.addSessionClearedListener {
            runCatching { LinkedOutboxDrainWorker.cancel(context) }
            scope.launch { outboxStore.clearAll() }
        }
    }
}
