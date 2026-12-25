package com.example.student_wallet.core.network

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class WalletHttpClientTest {

    @Test
    fun `rejects cleartext HTTP when allowCleartext is false`() {
        val client = WalletHttpClient(allowCleartext = false)
        try {
            client.requestJson("http://127.0.0.1:8080", "GET", "/health")
            fail("Expected WalletHttpException for cleartext HTTP")
        } catch (e: WalletHttpException) {
            assertEquals(0, e.statusCode)
        }
    }

    @Test
    fun `does not follow HTTP 302 redirects and does not forward Bearer token to redirect target`() {
        val secretHits = AtomicInteger(0)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        server.createContext("/start") { exchange ->
            exchange.responseHeaders.add("Location", "http://127.0.0.1:$port/secret")
            exchange.sendResponseHeaders(302, -1)
            exchange.close()
        }
        server.createContext("/secret") { exchange ->
            secretHits.incrementAndGet()
            val bytes = """{"leaked":true}""".toByteArray(StandardCharsets.UTF_8)
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val client = WalletHttpClient(allowCleartext = true)
            try {
                client.requestJson(
                    serverUrl = "http://127.0.0.1:$port",
                    method = "GET",
                    path = "/start",
                    token = "secret-bearer-token",
                )
                fail("Expected WalletHttpException on 302 redirect")
            } catch (e: WalletHttpException) {
                assertEquals(302, e.statusCode)
                assertTrue(e.message.orEmpty().contains("302"))
            }
            assertEquals(0, secretHits.get())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `rejects response bodies exceeding maxResponseBytes`() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        server.createContext("/large") { exchange ->
            val payload = """{"data":"${"x".repeat(200)}"}""".toByteArray(StandardCharsets.UTF_8)
            exchange.sendResponseHeaders(200, payload.size.toLong())
            exchange.responseBody.use { it.write(payload) }
        }
        server.start()
        try {
            val client = WalletHttpClient(allowCleartext = true, maxResponseBytes = 64)
            try {
                client.requestJson("http://127.0.0.1:$port", "GET", "/large")
                fail("Expected WalletHttpException for oversized response")
            } catch (e: WalletHttpException) {
                assertEquals(200, e.statusCode)
                assertEquals("Response too large", e.message)
            }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `parses JSON success and server error message`() {
        val authHeader = AtomicReference<String?>(null)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        server.createContext("/ok") { exchange ->
            authHeader.set(exchange.requestHeaders.getFirst("Authorization"))
            val bytes = """{"status":"ok","value":42}""".toByteArray(StandardCharsets.UTF_8)
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.createContext("/err") { exchange ->
            val bytes = """{"error":"Bad input"}""".toByteArray(StandardCharsets.UTF_8)
            exchange.sendResponseHeaders(400, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val client = WalletHttpClient(allowCleartext = true)
            val ok = client.requestJson(
                serverUrl = "http://127.0.0.1:$port",
                method = "GET",
                path = "/ok",
                token = "my-token",
            )
            assertEquals("ok", ok.getString("status"))
            assertEquals(42, ok.getInt("value"))
            assertEquals("Bearer my-token", authHeader.get())

            try {
                client.requestJson("http://127.0.0.1:$port", "GET", "/err")
                fail("Expected WalletHttpException for 400 response")
            } catch (e: WalletHttpException) {
                assertEquals(400, e.statusCode)
                assertEquals("Bad input", e.message)
            }
        } finally {
            server.stop(0)
        }
    }
}
