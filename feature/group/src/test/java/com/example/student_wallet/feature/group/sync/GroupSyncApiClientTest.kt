package com.example.student_wallet.feature.group.sync

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class GroupSyncApiClientTest {

    private lateinit var server: HttpServer
    private lateinit var baseUrl: String
    private val client = GroupSyncApiClient(allowCleartext = true)

    @Before
    fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.start()
        baseUrl = "http://127.0.0.1:${server.address.port}"
    }

    @After
    fun tearDown() {
        server.stop(0)
    }

    private fun sampleDetailJson(groupId: Long = 10L): String = JSONObject().apply {
        put(
            "group",
            JSONObject().apply {
                put("id", groupId)
                put("name", "Trip")
                put("groupType", "GENERAL")
                put("description", "Fun")
                put("inviteCode", "SW-ABC123")
                put("totalSpend", 100_000L)
                put("currentUserNetBalance", 50_000L)
                put("memberCount", 2)
                put("expenseCount", 1)
            },
        )
        put("members", org.json.JSONArray())
        put("expenses", org.json.JSONArray())
        put("suggestedTransfers", org.json.JSONArray())
        put("settlements", org.json.JSONArray())
        put("auditLogs", org.json.JSONArray())
    }.toString()

    @Test
    fun addExpense_sendsBearerAuthClientMutationId_andParsesDetail() = runTest {
        val capturedAuth = AtomicReference<String?>(null)
        val capturedMethod = AtomicReference<String?>(null)
        val capturedBody = AtomicReference<JSONObject?>(null)

        server.createContext("/api/groups/10/expenses") { exchange ->
            capturedAuth.set(exchange.requestHeaders.getFirst("Authorization"))
            capturedMethod.set(exchange.requestMethod)
            val bodyStr = exchange.requestBody.bufferedReader(StandardCharsets.UTF_8).readText()
            capturedBody.set(JSONObject(bodyStr))
            val resp = sampleDetailJson(10L).toByteArray(StandardCharsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, resp.size.toLong())
            exchange.responseBody.use { it.write(resp) }
        }

        val detail = client.addExpense(
            serverUrl = baseUrl,
            token = "jwt-abc",
            groupId = 10L,
            title = "Dinner",
            totalAmount = 120_000L,
            payerUserId = 1L,
            participantUserIds = listOf(1L, 2L),
            note = "Hotpot",
            clientMutationId = "mut-exp-1",
        )

        assertEquals("POST", capturedMethod.get())
        assertEquals("Bearer jwt-abc", capturedAuth.get())
        assertEquals("mut-exp-1", capturedBody.get()?.getString("clientMutationId"))
        assertEquals("Dinner", capturedBody.get()?.getString("title"))
        assertEquals(120_000L, capturedBody.get()?.getLong("totalAmount"))
        assertEquals(10L, detail.group.id)
        assertEquals("SW-ABC123", detail.group.inviteCode)
    }

    @Test
    fun submitAndOfflineConfirmSettlement_serializePayloadAndParseResponse() = runTest {
        val submitBody = AtomicReference<JSONObject?>(null)
        val offlineBody = AtomicReference<JSONObject?>(null)

        server.createContext("/api/groups/10/settlements/offline-confirm") { exchange ->
            val bodyStr = exchange.requestBody.bufferedReader(StandardCharsets.UTF_8).readText()
            offlineBody.set(JSONObject(bodyStr))
            val resp = JSONObject().apply {
                put("settlementId", 88L)
                put("verificationHash", "hash-offline-88")
                put(
                    "emailNotice",
                    JSONObject().apply {
                        put("status", "SENT")
                        put("recipientEmail", "guest@example.test")
                        put("detail", "Sent ok")
                    },
                )
                put("detail", JSONObject(sampleDetailJson(10L)))
            }.toString().toByteArray(StandardCharsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, resp.size.toLong())
            exchange.responseBody.use { it.write(resp) }
        }
        server.createContext("/api/groups/10/settlements") { exchange ->
            val bodyStr = exchange.requestBody.bufferedReader(StandardCharsets.UTF_8).readText()
            submitBody.set(JSONObject(bodyStr))
            val resp = JSONObject().apply {
                put("settlementId", 77L)
                put("verificationHash", "hash-77")
                put("detail", JSONObject(sampleDetailJson(10L)))
            }.toString().toByteArray(StandardCharsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, resp.size.toLong())
            exchange.responseBody.use { it.write(resp) }
        }

        val submitRes = client.submitSettlement(
            serverUrl = baseUrl,
            token = "jwt-1",
            groupId = 10L,
            toUserId = 2L,
            amount = 50_000L,
            transferMemo = "SW12AB34CD",
            transactionRef = "REF1",
            note = "Paid",
            proofImageBase64 = "aGVsbG8=",
            clientMutationId = "mut-settle-1",
        )
        assertEquals("mut-settle-1", submitBody.get()?.getString("clientMutationId"))
        assertEquals("aGVsbG8=", submitBody.get()?.getString("proofImageBase64"))
        assertEquals(77L, submitRes.settlementId)
        assertEquals("hash-77", submitRes.verificationHash)

        val offlineRes = client.confirmOfflineMemberSettlement(
            serverUrl = baseUrl,
            token = "jwt-1",
            groupId = 10L,
            fromUserId = 3L,
            toUserId = 1L,
            amount = 30_000L,
            transferMemo = "CASH",
            transactionRef = "REF2",
            note = "On spot",
            proofImageBase64 = "cHJvb2Y=",
            notifyEmail = "guest@example.test",
            clientMutationId = "mut-offline-1",
        )
        assertEquals("mut-offline-1", offlineBody.get()?.getString("clientMutationId"))
        assertEquals("cHJvb2Y=", offlineBody.get()?.getString("proofImageBase64"))
        assertEquals(88L, offlineRes.settlementId)
        assertEquals("hash-offline-88", offlineRes.verificationHash)
        assertNotNull(offlineRes.emailNotice)
    }

    @Test
    fun httpErrorCodes_throwGroupSyncApiExceptionWithStatusAndMessage() = runTest {
        for (code in listOf(401, 403, 409, 429)) {
            val path = "/api/groups/$code"
            server.createContext(path) { exchange ->
                val resp = JSONObject().put("error", "Err $code").toString().toByteArray(StandardCharsets.UTF_8)
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(code, resp.size.toLong())
                exchange.responseBody.use { it.write(resp) }
            }
            try {
                client.getGroupDetail(baseUrl, "tok", code.toLong())
                fail("Expected GroupSyncApiException for HTTP $code")
            } catch (e: GroupSyncApiException) {
                assertEquals(code, e.statusCode)
                assertTrue("Expected message to contain 'Err $code', got '${e.message}'", e.message.contains("Err $code"))
            }
        }
    }

    @Test
    fun parseInviteCode_handlesRawLowercaseAndDeepLink() {
        assertEquals("SW-ABC123", GroupSyncApiClient.parseInviteCode("SW-ABC123"))
        assertEquals("SW-ABC123", GroupSyncApiClient.parseInviteCode("  sw-abc123  "))
        assertEquals("SW-ABC123", GroupSyncApiClient.parseInviteCode("studentwallet://join?code=sw-abc123&src=qr"))
    }
}
