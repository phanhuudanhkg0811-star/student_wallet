package com.example.student_wallet.core.account

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class AccountAuthApiClientTest {

    @Test
    fun `parses auth config, user profiles, push status, and test push responses`() = runTest {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        val userJson = """
            {
              "id": 7,
              "email": "an@student.edu.vn",
              "displayName": "Nguyen Van An",
              "authProvider": "google",
              "avatarUrl": "https://example.com/a.png",
              "personalProfile": {
                "phoneNumber": "0901234567",
                "schoolName": "UIT",
                "studentId": "22520001",
                "bio": "CS"
              },
              "bankProfile": {
                "bankBin": "970436",
                "bankName": "Vietcombank",
                "accountNumber": "0123456789",
                "accountName": "NGUYEN VAN AN"
              }
            }
        """.trimIndent()

        fun reply(exchange: com.sun.net.httpserver.HttpExchange, code: Int, json: String) {
            val bytes = json.toByteArray(StandardCharsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(code, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }

        server.createContext("/api/auth/config") { ex ->
            reply(ex, 200, """{"googleOidcEnabled":true,"googleWebClientId":"abc.apps.googleusercontent.com","fcmEnabled":true}""")
        }
        server.createContext("/api/auth/login") { ex ->
            reply(ex, 200, """{"token":"jwt-login","user":$userJson}""")
        }
        server.createContext("/api/auth/register") { ex ->
            reply(ex, 201, """{"token":"jwt-reg","user":$userJson}""")
        }
        server.createContext("/api/auth/google") { ex ->
            reply(ex, 200, """{"token":"jwt-google","user":$userJson}""")
        }
        server.createContext("/api/auth/me/profile") { ex ->
            reply(ex, 200, """{"user":$userJson}""")
        }
        server.createContext("/api/auth/me/push-status") { ex ->
            reply(ex, 200, """{"fcmConfigured":true,"registeredFcmDevices":2,"liveStreamsConnected":1}""")
        }
        server.createContext("/api/auth/me/test-push") { ex ->
            reply(ex, 200, """{"ok":true,"pushNotice":{"detail":"OK","deliveredTokens":2,"deliveredLiveStreams":1}}""")
        }
        server.start()
        try {
            val base = "http://127.0.0.1:$port"
            val api = AccountAuthApiClient(allowCleartext = true)

            val cfg = api.getAuthConfig(base)
            assertTrue(cfg.googleOidcEnabled)
            assertEquals("abc.apps.googleusercontent.com", cfg.googleWebClientId)
            assertTrue(cfg.fcmEnabled)

            val login = api.login(base, "an@student.edu.vn", "pw123456")
            assertEquals("jwt-login", login.token)
            assertEquals("UIT", login.user.personalProfile.schoolName)
            assertEquals("970436", login.user.bankProfile.bankBin)

            val reg = api.register(base, "an@student.edu.vn", "pw123456", "An")
            assertEquals("jwt-reg", reg.token)

            val google = api.loginWithGoogle(base, "id-token-value-1234567890")
            assertEquals("jwt-google", google.token)

            val updated = api.updateProfile(base, "jwt-login", "An", login.user.personalProfile, login.user.bankProfile)
            assertEquals(7L, updated.id)

            val pushStatus = api.getPushStatus(base, "jwt-login")
            assertTrue(pushStatus.fcmConfigured)
            assertEquals(2, pushStatus.registeredFcmDevices)
            assertEquals(1, pushStatus.liveStreamsConnected)

            val testPush = api.sendTestPush(base, "jwt-login")
            assertTrue(testPush.ok)
            assertEquals("OK", testPush.detail)
            assertEquals(2, testPush.deliveredTokens)
            assertEquals(1, testPush.deliveredLiveStreams)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `propagates HTTP 401 and 400 JSON error messages as AccountApiException`() = runTest {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        server.createContext("/api/auth/login") { ex ->
            val bytes = """{"error":"Sai email hoặc mật khẩu."}""".toByteArray(StandardCharsets.UTF_8)
            ex.sendResponseHeaders(401, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.createContext("/api/auth/register") { ex ->
            val bytes = """{"error":"Email không hợp lệ."}""".toByteArray(StandardCharsets.UTF_8)
            ex.sendResponseHeaders(400, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val base = "http://127.0.0.1:$port"
            val api = AccountAuthApiClient(allowCleartext = true)
            try {
                api.login(base, "a@b.com", "wrong")
                fail("Expected AccountApiException(401)")
            } catch (e: AccountApiException) {
                assertEquals(401, e.statusCode)
                assertEquals("Sai email hoặc mật khẩu.", e.message)
            }
            try {
                api.register(base, "bad", "123456", "X")
                fail("Expected AccountApiException(400)")
            } catch (e: AccountApiException) {
                assertEquals(400, e.statusCode)
                assertFalse(e.message.isBlank())
            }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `getNotifications sends cursor, parses nextCursor, handles legacy server omission, and propagates 400`() = runTest {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        val seenQueries = mutableListOf<String>()

        server.createContext("/api/auth/me/notifications") { ex ->
            val query = ex.requestURI.rawQuery.orEmpty()
            seenQueries += query
            val (code, json) = when {
                query.contains("cursor=bad-cursor") ->
                    400 to """{"error":"Con trỏ thông báo không hợp lệ."}"""
                query.contains("cursor=cursor-page-2") ->
                    200 to """{"notifications":[{"id":1,"groupId":10,"eventType":"REMINDER","title":"Oldest","body":"Pay","deliveryStatus":"SENT","createdAt":1000,"readAt":null}],"unreadCount":1,"nextCursor":null}"""
                query.contains("limit=15") ->
                    // Legacy server omitting nextCursor field completely
                    200 to """{"notifications":[{"id":2,"groupId":10,"eventType":"REMINDER","title":"Legacy","body":"Hi","deliveryStatus":"SENT","createdAt":2000,"readAt":2100}],"unreadCount":1}"""
                else ->
                    200 to """{"notifications":[{"id":2,"groupId":10,"eventType":"REMINDER","title":"Head","body":"Hi","deliveryStatus":"SENT","createdAt":2000,"readAt":2100}],"unreadCount":1,"nextCursor":"cursor-page-2"}"""
            }
            val bytes = json.toByteArray(StandardCharsets.UTF_8)
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(code, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val base = "http://127.0.0.1:$port"
            val api = AccountAuthApiClient(allowCleartext = true)

            val page1 = api.getNotifications(base, "jwt-token", limit = 30)
            assertEquals(1, page1.notifications.size)
            assertEquals(1, page1.unreadCount)
            assertEquals("cursor-page-2", page1.nextCursor)

            val page2 = api.getNotifications(base, "jwt-token", limit = 30, cursor = page1.nextCursor)
            assertEquals(listOf(1L), page2.notifications.map { it.id })
            assertEquals(1, page2.unreadCount)
            assertNull(page2.nextCursor)

            val legacy = api.getNotifications(base, "jwt-token", limit = 15)
            assertEquals(listOf(2L), legacy.notifications.map { it.id })
            assertNull(legacy.nextCursor)

            try {
                api.getNotifications(base, "jwt-token", limit = 30, cursor = "bad-cursor")
                fail("Expected AccountApiException(400)")
            } catch (e: AccountApiException) {
                assertEquals(400, e.statusCode)
                assertEquals("Con trỏ thông báo không hợp lệ.", e.message)
            }

            assertEquals(
                listOf(
                    "limit=30",
                    "limit=30&cursor=cursor-page-2",
                    "limit=15",
                    "limit=30&cursor=bad-cursor",
                ),
                seenQueries,
            )
        } finally {
            server.stop(0)
        }
    }
}
