package com.example.student_wallet.core.account

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountLivePushClientTest {

    private suspend fun awaitConnected(client: AccountLivePushClient, connected: Boolean, timeoutMs: Long = 2_000L): Boolean =
        runCatching {
            withTimeout(timeoutMs) {
                client.isConnected.first { it == connected }
            }
            true
        }.getOrDefault(false)

    @Test
    fun `logout disconnects active SSE stream and stops delivering subsequent events`() = runBlocking {
        val received = CopyOnWriteArrayList<String>()
        val closed = AtomicInteger(0)
        val allowLateEvent = CountDownLatch(1)
        val lateEventAttempted = CountDownLatch(1)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        val port = server.address.port
        server.createContext("/api/auth/push/stream") { exchange ->
            exchange.responseHeaders.add("Content-Type", "text/event-stream")
            exchange.sendResponseHeaders(200, 0)
            try {
                exchange.responseBody.use { out ->
                    out.write(": ping\n\n".toByteArray(StandardCharsets.UTF_8))
                    out.flush()
                    allowLateEvent.await(2, TimeUnit.SECONDS)
                    val lateEvent = "event: push\ndata: {\"title\":\"Late\",\"body\":\"Should not arrive\",\"groupId\":1,\"pushId\":\"p-late\"}\n\n"
                    out.write(lateEvent.toByteArray(StandardCharsets.UTF_8))
                    out.flush()
                }
            } catch (_: Exception) {
                closed.incrementAndGet()
            } finally {
                lateEventAttempted.countDown()
            }
        }
        server.start()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val session = MutableStateFlow(
                LinkedAccountSession(serverUrl = "http://127.0.0.1:$port", token = "tok-1"),
            )
            val client = AccountLivePushClient(
                sessionFlow = session,
                onPushNotification = { _, body, _, _ -> received.add(body) },
                scope = scope,
                allowCleartext = true,
                initialBackoffMs = 50L,
                maxBackoffMs = 200L,
                initialForeground = true,
            )
            client.start()
            assertTrue("Expected SSE client to connect", awaitConnected(client, true))

            session.value = LinkedAccountSession(serverUrl = "http://127.0.0.1:$port", token = null)
            assertTrue("Expected SSE client to disconnect on logout", awaitConnected(client, false, 1_000L))
            allowLateEvent.countDown()
            lateEventAttempted.await(1, TimeUnit.SECONDS)
            assertTrue("Logged-out client must not receive late events, got $received", received.isEmpty())
        } finally {
            allowLateEvent.countDown()
            scope.cancel()
            server.stop(0)
        }
    }

    @Test
    fun `401 response stops reconnect loop immediately`() {
        val hits = AtomicInteger(0)
        val firstHit = CountDownLatch(1)
        val secondHit = CountDownLatch(2)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        server.createContext("/api/auth/push/stream") { exchange ->
            hits.incrementAndGet()
            firstHit.countDown()
            secondHit.countDown()
            exchange.sendResponseHeaders(401, -1)
            exchange.close()
        }
        server.start()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val session = MutableStateFlow(
                LinkedAccountSession(serverUrl = "http://127.0.0.1:$port", token = "expired"),
            )
            val client = AccountLivePushClient(
                sessionFlow = session,
                onPushNotification = { _, _, _, _ -> },
                scope = scope,
                allowCleartext = true,
                initialBackoffMs = 30L,
                maxBackoffMs = 60L,
                initialForeground = true,
            )
            client.start()
            assertTrue(firstHit.await(2, TimeUnit.SECONDS))
            assertFalse("401 must be terminal until token changes", secondHit.await(250, TimeUnit.MILLISECONDS))
            assertEquals("401 must be terminal until token changes", 1, hits.get())
            assertFalse(client.isConnected.value)
        } finally {
            scope.cancel()
            server.stop(0)
        }
    }

    @Test
    fun `503 responses apply exponential backoff instead of constant retry`() {
        val timestamps = CopyOnWriteArrayList<Long>()
        val fourHits = CountDownLatch(4)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        server.createContext("/api/auth/push/stream") { exchange ->
            timestamps.add(System.currentTimeMillis())
            fourHits.countDown()
            exchange.sendResponseHeaders(503, -1)
            exchange.close()
        }
        server.start()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val session = MutableStateFlow(
                LinkedAccountSession(serverUrl = "http://127.0.0.1:$port", token = "tok"),
            )
            val client = AccountLivePushClient(
                sessionFlow = session,
                onPushNotification = { _, _, _, _ -> },
                scope = scope,
                allowCleartext = true,
                initialBackoffMs = 60L,
                maxBackoffMs = 480L,
                initialForeground = true,
            )
            client.start()
            assertTrue(fourHits.await(3, TimeUnit.SECONDS))
            val gap1 = timestamps[1] - timestamps[0]
            val gap3 = timestamps[3] - timestamps[2]
            assertTrue("Expected exponential growth (gap1=${gap1}ms, gap3=${gap3}ms)", gap3 > gap1 * 2)
        } finally {
            scope.cancel()
            server.stop(0)
        }
    }

    @Test
    fun `does not follow 302 redirect or forward Authorization header`() {
        val redirectHits = AtomicInteger(0)
        val initialHit = CountDownLatch(1)
        val evilHit = CountDownLatch(1)
        val leakedAuth = AtomicReference<String?>(null)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        server.createContext("/api/auth/push/stream") { exchange ->
            initialHit.countDown()
            exchange.responseHeaders.add("Location", "http://127.0.0.1:$port/evil")
            exchange.sendResponseHeaders(302, -1)
            exchange.close()
        }
        server.createContext("/evil") { exchange ->
            redirectHits.incrementAndGet()
            leakedAuth.set(exchange.requestHeaders.getFirst("Authorization"))
            evilHit.countDown()
            exchange.sendResponseHeaders(200, -1)
            exchange.close()
        }
        server.start()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val session = MutableStateFlow(
                LinkedAccountSession(serverUrl = "http://127.0.0.1:$port", token = "secret-jwt"),
            )
            val client = AccountLivePushClient(
                sessionFlow = session,
                onPushNotification = { _, _, _, _ -> },
                scope = scope,
                allowCleartext = true,
                initialBackoffMs = 1_000L,
                maxBackoffMs = 2_000L,
                initialForeground = true,
            )
            client.start()
            assertTrue(initialHit.await(2, TimeUnit.SECONDS))
            assertFalse("Must not follow 302 redirect", evilHit.await(200, TimeUnit.MILLISECONDS))
            assertEquals(0, redirectHits.get())
            assertEquals(null, leakedAuth.get())
        } finally {
            scope.cancel()
            server.stop(0)
        }
    }

    @Test
    fun `rejects cleartext HTTP when allowCleartext is false`() {
        val hits = AtomicInteger(0)
        val hitLatch = CountDownLatch(1)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        server.createContext("/api/auth/push/stream") { exchange ->
            hits.incrementAndGet()
            hitLatch.countDown()
            exchange.sendResponseHeaders(200, -1)
            exchange.close()
        }
        server.start()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val session = MutableStateFlow(
                LinkedAccountSession(serverUrl = "http://127.0.0.1:$port", token = "tok"),
            )
            val client = AccountLivePushClient(
                sessionFlow = session,
                onPushNotification = { _, _, _, _ -> },
                scope = scope,
                allowCleartext = false,
            )
            client.start()
            assertFalse("Must reject cleartext HTTP", hitLatch.await(200, TimeUnit.MILLISECONDS))
            assertEquals(0, hits.get())
            assertFalse(client.isConnected.value)
        } finally {
            scope.cancel()
            server.stop(0)
        }
    }

    @Test
    fun `drops oversized SSE event above 64KB and continues delivering normal events`() {
        val received = CopyOnWriteArrayList<String>()
        val delivered = CountDownLatch(1)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        val port = server.address.port
        server.createContext("/api/auth/push/stream") { exchange ->
            exchange.responseHeaders.add("Content-Type", "text/event-stream")
            exchange.sendResponseHeaders(200, 0)
            exchange.responseBody.use { out ->
                val huge = "event: push\ndata: {\"body\":\"" + "x".repeat(70_000) + "\"}\n\n"
                val ok = "event: push\ndata: {\"title\":\"OK\",\"body\":\"Small event\",\"groupId\":7,\"pushId\":\"p-ok\"}\n\n"
                out.write((huge + ok).toByteArray(StandardCharsets.UTF_8))
                out.flush()
                delivered.await(2, TimeUnit.SECONDS)
            }
        }
        server.start()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val session = MutableStateFlow(
                LinkedAccountSession(serverUrl = "http://127.0.0.1:$port", token = "tok"),
            )
            val client = AccountLivePushClient(
                sessionFlow = session,
                onPushNotification = { _, body, _, _ ->
                    received.add(body)
                    if (body == "Small event") delivered.countDown()
                },
                scope = scope,
                allowCleartext = true,
                initialBackoffMs = 500L,
                maxBackoffMs = 1_000L,
                initialForeground = true,
            )
            client.start()
            assertTrue(delivered.await(2, TimeUnit.SECONDS))
            assertEquals(listOf("Small event"), received.toList())
        } finally {
            delivered.countDown()
            scope.cancel()
            server.stop(0)
        }
    }

    @Test
    fun `setForeground pauses SSE in background and resumes in foreground`() = runBlocking {
        val received = CopyOnWriteArrayList<String>()
        val connections = AtomicInteger(0)
        val conn1Received = CountDownLatch(1)
        val conn2Received = CountDownLatch(1)
        val keepOpen = CountDownLatch(1)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        val port = server.address.port
        server.createContext("/api/auth/push/stream") { exchange ->
            val n = connections.incrementAndGet()
            exchange.responseHeaders.add("Content-Type", "text/event-stream")
            exchange.sendResponseHeaders(200, 0)
            try {
                exchange.responseBody.use { out ->
                    val evt = "event: push\ndata: {\"title\":\"T\",\"body\":\"Conn $n\",\"groupId\":1,\"pushId\":\"p-$n\"}\n\n"
                    out.write(evt.toByteArray(StandardCharsets.UTF_8))
                    out.flush()
                    keepOpen.await(3, TimeUnit.SECONDS)
                }
            } catch (_: Exception) {
                // expected on disconnect
            }
        }
        server.start()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val session = MutableStateFlow(
                LinkedAccountSession(serverUrl = "http://127.0.0.1:$port", token = "tok"),
            )
            val client = AccountLivePushClient(
                sessionFlow = session,
                onPushNotification = { _, body, _, _ ->
                    received.add(body)
                    if (body == "Conn 1") conn1Received.countDown()
                    if (body == "Conn 2") conn2Received.countDown()
                },
                scope = scope,
                allowCleartext = true,
                initialBackoffMs = 1_000L,
                maxBackoffMs = 2_000L,
                initialForeground = true,
            )
            client.start()
            assertTrue(conn1Received.await(2, TimeUnit.SECONDS))

            client.setForeground(false)
            assertTrue(awaitConnected(client, false, 1_000L))

            client.setForeground(true)
            assertTrue(conn2Received.await(2, TimeUnit.SECONDS))
        } finally {
            keepOpen.countDown()
            scope.cancel()
            server.stop(0)
        }
    }

    @Test
    fun `defaults to backgrounded and sends hasFcm query parameter`() {
        val queries = CopyOnWriteArrayList<String?>()
        val firstQuery = CountDownLatch(1)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        val port = server.address.port
        server.createContext("/api/auth/push/stream") { exchange ->
            queries.add(exchange.requestURI.rawQuery)
            firstQuery.countDown()
            exchange.sendResponseHeaders(401, -1)
            exchange.close()
        }
        server.start()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val session = MutableStateFlow(
                LinkedAccountSession(serverUrl = "http://127.0.0.1:$port", token = "tok-bg"),
            )
            val client = AccountLivePushClient(
                sessionFlow = session,
                onPushNotification = { _, _, _, _ -> },
                scope = scope,
                allowCleartext = true,
                hasFcmProvider = { false },
            )
            client.start()
            assertFalse("Must not connect while backgrounded", firstQuery.await(150, TimeUnit.MILLISECONDS))

            client.setForeground(true)
            assertTrue(firstQuery.await(2, TimeUnit.SECONDS))
            assertEquals("hasFcm=false", queries.first())
        } finally {
            scope.cancel()
            server.stop(0)
        }
    }
}
