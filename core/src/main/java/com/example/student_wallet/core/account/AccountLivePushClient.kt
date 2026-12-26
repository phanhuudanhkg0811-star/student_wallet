package com.example.student_wallet.core.account

import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean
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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Maintains an optional live Server-Sent Events (SSE) push stream (`GET /api/auth/push/stream`)
 * strictly while the user is signed into a Linked Account.
 *
 * - Strictly Offline-First: opens ZERO network connections when signed out.
 * - Immediately tears down the underlying HTTP socket on logout or account switch so a previous
 *   user's stream can never leak notifications onto the same device.
 * - Deduplicates against FCM via `pushId` inside [AccountPushManager] so users never see duplicate notifications.
 */
class AccountLivePushClient(
    private val sessionStore: AccountSessionStore,
    private val pushManager: AccountPushManager,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    private val started = AtomicBoolean(false)
    private var streamJob: Job? = null
    private val activeConnection = AtomicReference<HttpURLConnection?>(null)
    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    fun start() {
        if (!started.compareAndSet(false, true)) return
        scope.launch {
            sessionStore.session
                .map { it.token to it.serverUrl }
                .distinctUntilChanged()
                .collect { (token, serverUrl) ->
                    disconnectActiveStream()
                    streamJob?.cancel()
                    streamJob = null
                    _isConnected.value = false
                    if (!token.isNullOrBlank()) {
                        streamJob = scope.launch {
                            runReconnectLoop(serverUrl, token)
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
        val current = sessionStore.session.value.token
        return !current.isNullOrBlank() && current == token
    }

    private suspend fun runReconnectLoop(serverUrl: String, token: String) {
        var backoffMs = INITIAL_BACKOFF_MS
        while (currentCoroutineContext().isActive && isSessionStillActive(token)) {
            try {
                connectAndRead(serverUrl, token)
                backoffMs = INITIAL_BACKOFF_MS
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Handled in finally; retry with exponential backoff if session is still active
            }
            if (!currentCoroutineContext().isActive || !isSessionStillActive(token)) break
            delay(backoffMs)
            backoffMs = (backoffMs * 2).coerceAtMost(MAX_BACKOFF_MS)
        }
    }

    private suspend fun connectAndRead(serverUrl: String, token: String) {
        if (!isSessionStillActive(token)) return
        val base = AccountSessionStore.normalizeServerUrl(serverUrl)
        val connection = (URL("$base/api/auth/push/stream").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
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
        val cancelHook = currentCoroutineContext().job.invokeOnCompletion {
            runCatching { connection.disconnect() }
        }
        try {
            if (!isSessionStillActive(token)) return
            val code = connection.responseCode
            if (code !in 200..299 || !isSessionStillActive(token)) {
                return
            }
            _isConnected.value = true
            BufferedReader(InputStreamReader(connection.inputStream, Charsets.UTF_8)).use { reader ->
                var currentEvent = ""
                val dataBuffer = StringBuilder()
                while (currentCoroutineContext().isActive && isSessionStillActive(token)) {
                    val line = reader.readLine() ?: break
                    if (!isSessionStillActive(token)) break
                    when {
                        line.startsWith("event:") -> {
                            currentEvent = line.removePrefix("event:").trim()
                        }
                        line.startsWith("data:") -> {
                            if (dataBuffer.isNotEmpty()) dataBuffer.append('\n')
                            dataBuffer.append(line.removePrefix("data:").trim())
                        }
                        line.isEmpty() -> {
                            if (currentEvent == "push" && dataBuffer.isNotEmpty()) {
                                handlePushJson(dataBuffer.toString(), ownerToken = token)
                            }
                            currentEvent = ""
                            dataBuffer.setLength(0)
                        }
                    }
                }
            }
        } finally {
            cancelHook.dispose()
            if (activeConnection.compareAndSet(connection, null)) {
                _isConnected.value = false
            }
            runCatching { connection.disconnect() }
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
            pushManager.showSystemNotification(
                title = title,
                body = body,
                groupId = groupId,
                pushId = pushId,
            )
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
    }
}
