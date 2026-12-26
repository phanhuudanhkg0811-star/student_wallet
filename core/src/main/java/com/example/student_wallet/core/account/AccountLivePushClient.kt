package com.example.student_wallet.core.account

import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Maintains an optional live Server-Sent Events (SSE) push stream (`GET /api/auth/push/stream`)
 * strictly while the user is signed into a Linked Account and the app is in the foreground.
 *
 * - Strictly Offline-First: opens ZERO network connections when signed out or backgrounded.
 * - Immediately tears down the underlying HTTP socket on logout, account switch, or backgrounding
 *   so a previous user's stream can never leak notifications onto the same device.
 * - Instant real-time Remote Push alerts even before Firebase Admin credentials are configured.
 * - Deduplicates against FCM via `pushId` inside [AccountPushManager] so users never see duplicate notifications.
 */
class AccountLivePushClient internal constructor(
    private val sessionFlow: StateFlow<LinkedAccountSession>,
    private val onPushNotification: (title: String, body: String, groupId: Long, pushId: String) -> Unit,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val allowCleartext: Boolean = false,
    private val initialBackoffMs: Long = INITIAL_BACKOFF_MS,
    private val maxBackoffMs: Long = MAX_BACKOFF_MS,
    private val hasFcmProvider: () -> Boolean = { true },
    initialForeground: Boolean = false,
) {
    constructor(
        sessionStore: AccountSessionStore,
        pushManager: AccountPushManager,
        scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
        allowCleartext: Boolean = false,
    ) : this(
        sessionFlow = sessionStore.session,
        onPushNotification = { title, body, groupId, pushId ->
            pushManager.showSystemNotification(
                title = title,
                body = body,
                groupId = groupId,
                pushId = pushId,
            )
        },
        scope = scope,
        allowCleartext = allowCleartext,
        hasFcmProvider = { pushManager.isFirebaseConfigured() && pushManager.hasRegisteredFcmToken() },
        initialForeground = false,
    )

    private enum class ConnectOutcome {
        STREAM_ENDED,
        RETRYABLE_ERROR,
        TERMINAL_STOP,
    }

    private val started = AtomicBoolean(false)
    private val isForeground = MutableStateFlow(initialForeground)
    private val generationCounter = AtomicLong(0L)
    private var streamJob: Job? = null
    private val activeConnection = AtomicReference<HttpURLConnection?>(null)
    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    fun setForeground(foreground: Boolean) {
        isForeground.value = foreground
    }

    fun start() {
        if (!started.compareAndSet(false, true)) return
        scope.launch {
            combine(
                sessionFlow.map { it.token to it.serverUrl }.distinctUntilChanged(),
                isForeground,
            ) { (token, serverUrl), foreground ->
                Triple(token, serverUrl, foreground)
            }
                .distinctUntilChanged()
                .collect { (token, serverUrl, foreground) ->
                    val generation = generationCounter.incrementAndGet()
                    disconnectActiveStream()
                    streamJob?.cancel()
                    streamJob = null
                    _isConnected.value = false
                    if (foreground && !token.isNullOrBlank()) {
                        streamJob = scope.launch {
                            runReconnectLoop(serverUrl, token, generation)
                        }
                    }
                }
        }
    }

    private fun disconnectActiveStream() {
        val conn = activeConnection.getAndSet(null) ?: return
        scope.launch {
            runCatching { conn.disconnect() }
        }
    }

    private fun isSessionStillActive(token: String): Boolean {
        val current = sessionFlow.value.token
        return !current.isNullOrBlank() && current == token
    }

    private suspend fun runReconnectLoop(serverUrl: String, token: String, generation: Long) {
        var backoffMs = initialBackoffMs
        while (currentCoroutineContext().isActive &&
            generationCounter.get() == generation &&
            isSessionStillActive(token)
        ) {
            val outcome = try {
                connectAndRead(serverUrl, token, generation)
            } catch (cancelled: CancellationException) {
                clearConnectedIfCurrent(generation)
                throw cancelled
            } catch (_: Exception) {
                clearConnectedIfCurrent(generation)
                ConnectOutcome.RETRYABLE_ERROR
            }
            when (outcome) {
                ConnectOutcome.TERMINAL_STOP -> break
                ConnectOutcome.STREAM_ENDED -> backoffMs = initialBackoffMs
                ConnectOutcome.RETRYABLE_ERROR -> Unit
            }
            if (!currentCoroutineContext().isActive ||
                generationCounter.get() != generation ||
                !isSessionStillActive(token)
            ) {
                break
            }
            delay(backoffMs)
            backoffMs = (backoffMs * 2).coerceAtMost(maxBackoffMs)
        }
    }

    private suspend fun connectAndRead(
        serverUrl: String,
        token: String,
        generation: Long,
    ): ConnectOutcome {
        if (!isSessionStillActive(token)) return ConnectOutcome.TERMINAL_STOP
        val base = try {
            AccountSessionStore.requireAllowedServerUrl(serverUrl, allowCleartext)
        } catch (_: IllegalArgumentException) {
            clearConnectedIfCurrent(generation)
            return ConnectOutcome.TERMINAL_STOP
        }
        val hasFcm = hasFcmProvider()
        val connection = (URL("$base/api/auth/push/stream?hasFcm=$hasFcm").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            instanceFollowRedirects = false
            useCaches = false
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("Accept", "text/event-stream")
            setRequestProperty("Cache-Control", "no-cache")
            setRequestProperty("Authorization", "Bearer $token")
        }
        val previous = activeConnection.getAndSet(connection)
        if (previous != null && previous !== connection) {
            runCatching { previous.disconnect() }
        }
        val cancelHandle = currentCoroutineContext().job.invokeOnCompletion {
            runCatching { connection.disconnect() }
        }
        try {
            if (!isSessionStillActive(token)) return ConnectOutcome.TERMINAL_STOP
            val code = connection.responseCode
            if (code == HttpURLConnection.HTTP_UNAUTHORIZED || code == HttpURLConnection.HTTP_FORBIDDEN) {
                clearConnectedIfCurrent(generation)
                return ConnectOutcome.TERMINAL_STOP
            }
            if (code !in 200..299) {
                clearConnectedIfCurrent(generation)
                return ConnectOutcome.RETRYABLE_ERROR
            }
            if (!currentCoroutineContext().isActive ||
                generationCounter.get() != generation ||
                !isSessionStillActive(token)
            ) {
                return ConnectOutcome.TERMINAL_STOP
            }
            _isConnected.value = true
            BufferedReader(InputStreamReader(connection.inputStream, Charsets.UTF_8)).use { reader ->
                var currentEvent = ""
                val dataBuffer = StringBuilder()
                var dropCurrentEvent = false
                while (currentCoroutineContext().isActive &&
                    generationCounter.get() == generation &&
                    isSessionStillActive(token)
                ) {
                    val line = reader.readLine() ?: break
                    if (!isSessionStillActive(token)) break
                    when {
                        line.startsWith("event:") -> {
                            currentEvent = line.removePrefix("event:").trim()
                        }
                        line.startsWith("data:") -> {
                            if (dropCurrentEvent) continue
                            val chunk = line.removePrefix("data:").trim()
                            val extra = if (dataBuffer.isNotEmpty()) 1 else 0
                            if (dataBuffer.length + extra + chunk.length > MAX_EVENT_CHARS) {
                                dropCurrentEvent = true
                                dataBuffer.setLength(0)
                                continue
                            }
                            if (extra > 0) dataBuffer.append('\n')
                            dataBuffer.append(chunk)
                        }
                        line.isEmpty() -> {
                            if (!dropCurrentEvent &&
                                currentEvent == "push" &&
                                dataBuffer.isNotEmpty() &&
                                currentCoroutineContext().isActive &&
                                generationCounter.get() == generation &&
                                isSessionStillActive(token)
                            ) {
                                handlePushJson(dataBuffer.toString(), ownerToken = token)
                            }
                            currentEvent = ""
                            dropCurrentEvent = false
                            dataBuffer.setLength(0)
                        }
                    }
                }
            }
            return ConnectOutcome.STREAM_ENDED
        } finally {
            cancelHandle.dispose()
            activeConnection.compareAndSet(connection, null)
            clearConnectedIfCurrent(generation)
            runCatching { connection.disconnect() }
        }
    }

    private fun clearConnectedIfCurrent(generation: Long) {
        if (generationCounter.get() == generation) {
            _isConnected.value = false
        }
    }

    internal fun handlePushJson(rawJson: String, ownerToken: String? = null) {
        if (ownerToken != null && !isSessionStillActive(ownerToken)) return
        val obj = runCatching { JSONObject(rawJson) }.getOrNull() ?: return
        val title = obj.optString("title").ifBlank { "Student Wallet" }
        val body = obj.optString("body")
        if (body.isBlank()) return
        val groupId = obj.optString("groupId").toLongOrNull() ?: obj.optLong("groupId", -1L)
        val eventType = obj.optString("eventType")
        val pushId = obj.optString("pushId")
        val skipSystemBanner = obj.optString("skipSystemBanner").equals("true", ignoreCase = true)

        // When FCM already delivered natively to this user, skip showing a second SSE system banner
        // and only emit to the in-app event bus to live-refresh any open group screen.
        if (!skipSystemBanner) {
            onPushNotification(title, body, groupId, pushId)
        }
        AccountPushEventBus.emit(
            AccountPushEvent(
                groupId = groupId,
                eventType = eventType,
                title = title,
                body = body,
                pushId = pushId,
            ),
        )
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val READ_TIMEOUT_MS = 65_000
        private const val INITIAL_BACKOFF_MS = 2_000L
        private const val MAX_BACKOFF_MS = 30_000L
        private const val MAX_EVENT_CHARS = 64 * 1024
    }
}
