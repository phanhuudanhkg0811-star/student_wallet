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

    private fun sampleDetailJson(
        groupId: Long = 10L,
        includePagedMetadata: Boolean = false,
        expenseCount: Int = 1,
        confirmedSettlementTotal: Long = 0L,
        pendingConfirmationsForMe: Int = 0,
        hasPendingSettlement: Boolean = false,
        revision: String = "rev-1",
        pageSize: Int = 50,
        expensesNextCursor: String? = null,
        settlementsNextCursor: String? = null,
        pendingForMeNextCursor: String? = null,
    ): String = JSONObject().apply {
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
                put("expenseCount", expenseCount)
                put("pendingConfirmationsForMe", pendingConfirmationsForMe)
                if (includePagedMetadata) {
                    put("confirmedSettlementTotal", confirmedSettlementTotal)
                }
            },
        )
        put("members", org.json.JSONArray())
        put("expenses", org.json.JSONArray())
        put(
            "suggestedTransfers",
            org.json.JSONArray().apply {
                if (hasPendingSettlement) {
                    put(
                        JSONObject().apply {
                            put("fromUserId", 2L)
                            put("fromDisplayName", "Binh")
                            put("toUserId", 1L)
                            put("toDisplayName", "An")
                            put("amount", 50_000L)
                            put("suggestedMemo", "SW123")
                            put("isCurrentUserDebtor", false)
                            put("isCurrentUserCreditor", true)
                            put("hasPendingSettlement", true)
                        },
                    )
                }
            },
        )
        put("settlements", org.json.JSONArray())
        put("auditLogs", org.json.JSONArray())
        if (includePagedMetadata) {
            put("pendingSettlementsForMe", org.json.JSONArray())
            put(
                "historyPaging",
                JSONObject().apply {
                    put("mode", "paged")
                    put("revision", revision)
                    put("pageSize", pageSize)
                    put("expensesNextCursor", expensesNextCursor ?: JSONObject.NULL)
                    put("settlementsNextCursor", settlementsNextCursor ?: JSONObject.NULL)
                    put("pendingForMeNextCursor", pendingForMeNextCursor ?: JSONObject.NULL)
                },
            )
        }
    }.toString()

    private fun sampleSettlementJson(
        id: Long,
        status: String = "PENDING_CONFIRMATION",
        canConfirm: Boolean = true,
        amount: Long = 50_000L,
    ): JSONObject = JSONObject().apply {
        put("id", id)
        put("fromUserId", 2L)
        put("fromDisplayName", "Binh")
        put("toUserId", 1L)
        put("toDisplayName", "An")
        put("amount", amount)
        put("transferMemo", "MEMO-$id")
        put("transactionRef", "REF-$id")
        put("note", "")
        put("hasProofImage", true)
        put("status", status)
        put("submittedAt", 1_000L + id)
        put("confirmedAt", JSONObject.NULL)
        put("rejectedAt", JSONObject.NULL)
        put("rejectReason", "")
        put("verificationHash", "hash-$id")
        put("notifyEmail", "")
        put("canConfirm", canConfirm)
    }

    @Test
    fun oversizedLegacyResponse_rejectedByHttpReader() = runTest {
        val oversizedPad = "x".repeat(8 * 1024 * 1024 + 1024)
        server.createContext("/api/groups/10/expenses") { exchange ->
            exchange.requestBody.use { it.readBytes() }
            val resp = """{"pad":"$oversizedPad"}""".toByteArray(StandardCharsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, resp.size.toLong())
            exchange.responseBody.use { it.write(resp) }
        }

        try {
            client.addExpense(
                serverUrl = baseUrl,
                token = "jwt-abc",
                groupId = 10L,
                title = "Big",
                totalAmount = 100_000L,
                clientMutationId = "mut-oversized-1",
            )
            fail("Expected oversized response to be rejected")
        } catch (e: GroupSyncApiException) {
            assertTrue("Expected 'Response too large', got '${e.message}'", e.message.contains("Response too large"))
        }
    }

    @Test
    fun pagedAndLegacyDetailParse() = runTest {
        // Legacy response without historyPaging stays complete and derives pendingSettlementsForMe.
        val legacyObj = JSONObject(sampleDetailJson(groupId = 10L, includePagedMetadata = false)).apply {
            getJSONArray("settlements").put(sampleSettlementJson(id = 7L, status = "PENDING_CONFIRMATION", canConfirm = true))
            getJSONArray("settlements").put(sampleSettlementJson(id = 8L, status = "CONFIRMED", canConfirm = false, amount = 80_000L))
        }
        val legacy = GroupSyncApiClient.parseGroupDetail(legacyObj)
        assertEquals(null, legacy.historyPaging)
        assertEquals(null, legacy.group.confirmedSettlementTotal)
        assertEquals(80_000L, legacy.effectiveConfirmedSettlementTotal)
        assertEquals(listOf(7L), legacy.pendingSettlementsForMe.map { it.id })
        assertEquals(1, legacy.effectivePendingCountForMe)

        // Paged response parses totals, pending queue older than 50 newer settlements, and hasPendingSettlement flag.
        val pagedObj = JSONObject(
            sampleDetailJson(
                groupId = 10L,
                includePagedMetadata = true,
                expenseCount = 120,
                confirmedSettlementTotal = 5_000_000L,
                pendingConfirmationsForMe = 1,
                hasPendingSettlement = true,
                revision = "rev-42",
                pageSize = 50,
                expensesNextCursor = "exp-c1",
                settlementsNextCursor = "st-c1",
                pendingForMeNextCursor = "pfm-c1",
            ),
        ).apply {
            getJSONArray("pendingSettlementsForMe").put(sampleSettlementJson(id = 1L, status = "PENDING_CONFIRMATION", canConfirm = true))
            for (id in 52L downTo 3L) {
                getJSONArray("settlements").put(sampleSettlementJson(id = id, status = "CONFIRMED", canConfirm = false, amount = 10_000L))
            }
        }
        val paged = GroupSyncApiClient.parseGroupDetail(pagedObj)
        assertNotNull(paged.historyPaging)
        assertEquals("rev-42", paged.historyPaging?.revision)
        assertEquals(50, paged.historyPaging?.pageSize)
        assertEquals("exp-c1", paged.historyPaging?.expensesNextCursor)
        assertEquals("st-c1", paged.historyPaging?.settlementsNextCursor)
        assertEquals("pfm-c1", paged.historyPaging?.pendingForMeNextCursor)
        assertEquals(120, paged.group.expenseCount)
        assertEquals(120, paged.effectiveExpenseCount)
        assertEquals(5_000_000L, paged.group.confirmedSettlementTotal)
        assertEquals(5_000_000L, paged.effectiveConfirmedSettlementTotal)
        assertEquals(1, paged.effectivePendingCountForMe)
        assertEquals(listOf(1L), paged.pendingSettlementsForMe.map { it.id })
        assertTrue(paged.suggestedTransfers.single().hasPendingSettlement)

        // Nested detail wrapper in submitSettlement also parses paged metadata and opts in via query string.
        val capturedQuery = AtomicReference<String?>(null)
        server.createContext("/api/groups/10/settlements") { exchange ->
            capturedQuery.set(exchange.requestURI.rawQuery)
            exchange.requestBody.use { it.readBytes() }
            val resp = JSONObject().apply {
                put("settlementId", 99L)
                put("verificationHash", "hash-99")
                put("detail", pagedObj)
            }.toString().toByteArray(StandardCharsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, resp.size.toLong())
            exchange.responseBody.use { it.write(resp) }
        }
        val nested = client.submitSettlement(baseUrl, "tok", 10L, 2L, 50_000L, "M", "R", "", "", "mut-nested")
        assertEquals("history=paged", capturedQuery.get())
        assertEquals("rev-42", nested.detail.historyPaging?.revision)
        assertEquals(5_000_000L, nested.detail.effectiveConfirmedSettlementTotal)

        // Incomplete or malformed negotiated metadata MUST be rejected.
        val invalidPayloads = listOf(
            JSONObject(pagedObj.toString()).apply { getJSONObject("historyPaging").put("mode", "legacy") },
            JSONObject(pagedObj.toString()).apply { getJSONObject("historyPaging").put("revision", "  ") },
            JSONObject(pagedObj.toString()).apply { getJSONObject("historyPaging").put("pageSize", 0) },
            JSONObject(pagedObj.toString()).apply { getJSONObject("historyPaging").put("pageSize", 51) },
            JSONObject(pagedObj.toString()).apply { getJSONObject("historyPaging").put("expensesNextCursor", "") },
            JSONObject(pagedObj.toString()).apply { getJSONObject("historyPaging").remove("settlementsNextCursor") },
            JSONObject(pagedObj.toString()).apply { remove("pendingSettlementsForMe") },
            JSONObject(pagedObj.toString()).apply { getJSONObject("group").remove("expenseCount") },
            JSONObject(pagedObj.toString()).apply { getJSONObject("group").remove("confirmedSettlementTotal") },
        )
        invalidPayloads.forEachIndexed { idx, bad ->
            try {
                GroupSyncApiClient.parseGroupDetail(bad)
                fail("Expected invalid payload #$idx to throw")
            } catch (_: IllegalArgumentException) {
                // Expected.
            }
        }
    }

    @Test
    fun allDetailRequestsOptIn_andPageFetchHandlesRevisionConflict() = runTest {
        val seenQueries = mutableMapOf<String, String?>()
        val seenBodies = mutableMapOf<String, String>()
        server.createContext("/api/groups") { exchange ->
            val path = exchange.requestURI.path
            seenQueries[path] = exchange.requestURI.rawQuery
            val reqBody = exchange.requestBody.bufferedReader(StandardCharsets.UTF_8).readText()
            seenBodies[path] = reqBody
            val isWrapped = path.endsWith("/settlements") ||
                path.endsWith("/offline-confirm") ||
                path.endsWith("/confirm") ||
                path.endsWith("/reject")
            val detailJson = JSONObject(sampleDetailJson(groupId = 10L, includePagedMetadata = true))
            val respObj = if (isWrapped) {
                JSONObject().apply {
                    put("settlementId", 77L)
                    put("verificationHash", "h77")
                    put("detail", detailJson)
                }
            } else {
                detailJson
            }
            val resp = respObj.toString().toByteArray(StandardCharsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, resp.size.toLong())
            exchange.responseBody.use { it.write(resp) }
        }

        client.createGroup(baseUrl, "tok", "G", "GENERAL", "")
        client.joinGroup(baseUrl, "tok", "SW-ABC123")
        client.addGuestMember(baseUrl, "tok", 10L, "Guest", "")
        client.getGroupDetail(baseUrl, "tok", 10L)
        client.addExpense(baseUrl, "tok", 10L, "Tea", 20_000L, clientMutationId = "m1")
        client.submitSettlement(baseUrl, "tok", 10L, 2L, 20_000L, "M", "R", "", "", "m2")
        client.confirmOfflineMemberSettlement(baseUrl, "tok", 10L, 3L, 1L, 20_000L, "M", "R", "", "", "", "m3")
        client.confirmSettlement(baseUrl, "tok", 10L, 77L)
        client.rejectSettlement(baseUrl, "tok", 10L, 77L, "nope")

        val expectedPaths = listOf(
            "/api/groups",
            "/api/groups/join",
            "/api/groups/10/guests",
            "/api/groups/10",
            "/api/groups/10/expenses",
            "/api/groups/10/settlements",
            "/api/groups/10/settlements/offline-confirm",
            "/api/groups/10/settlements/77/confirm",
            "/api/groups/10/settlements/77/reject",
        )
        expectedPaths.forEach { path ->
            assertEquals("Missing ?history=paged on $path", "history=paged", seenQueries[path])
            val body = seenBodies[path].orEmpty()
            assertTrue("Paging param leaked into body of $path: $body", !body.contains("history") && !body.contains("cursor"))
        }

        // Follow-up page fetch URL-encodes cursor and revision.
        client.getGroupDetailPage(
            serverUrl = baseUrl,
            token = "tok",
            groupId = 10L,
            collection = LinkedHistoryCollection.PENDING_FOR_ME,
            cursor = "a+b/c=1",
            revision = "rev 1+2",
        )
        assertEquals(
            "history=paged&collection=pendingForMe&cursor=a%2Bb%2Fc%3D1&revision=rev+1%2B2",
            seenQueries["/api/groups/10"],
        )

        // HTTP 409 HISTORY_REVISION_CHANGED surfaces typed error code.
        server.createContext("/api/groups/11") { exchange ->
            val resp = JSONObject()
                .put("error", "History changed")
                .put("code", "HISTORY_REVISION_CHANGED")
                .toString()
                .toByteArray(StandardCharsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(409, resp.size.toLong())
            exchange.responseBody.use { it.write(resp) }
        }
        try {
            client.getGroupDetailPage(baseUrl, "tok", 11L, LinkedHistoryCollection.EXPENSES, "c1", "old-rev")
            fail("Expected GroupSyncApiException 409")
        } catch (e: GroupSyncApiException) {
            assertEquals(409, e.statusCode)
            assertEquals("HISTORY_REVISION_CHANGED", e.code)
            assertTrue(e.isHistoryRevisionChanged)
        }
    }

    @Test
    fun addExpense_sendsBearerAuthClientMutationId_andParsesDetail() = runTest {
        val capturedAuth = AtomicReference<String?>(null)
        val capturedMethod = AtomicReference<String?>(null)
        val capturedQuery = AtomicReference<String?>(null)
        val capturedBody = AtomicReference<JSONObject?>(null)

        server.createContext("/api/groups/10/expenses") { exchange ->
            capturedAuth.set(exchange.requestHeaders.getFirst("Authorization"))
            capturedMethod.set(exchange.requestMethod)
            capturedQuery.set(exchange.requestURI.rawQuery)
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
        assertEquals("history=paged", capturedQuery.get())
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
